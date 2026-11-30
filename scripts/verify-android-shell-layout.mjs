import assert from "node:assert/strict"
import fs from "node:fs"
import path from "node:path"
import crypto from "node:crypto"
import { fileURLToPath } from "node:url"
import { startBackend } from "./verify-android-backend.mjs"
import { startUiServer } from "./verify-android-ui-server.mjs"
import { nativeBridgeSource, ocHostLoaderSource, seedScript, base64url } from "./verify-android-common.mjs"

const root = fileURLToPath(new URL("../", import.meta.url))
const output = path.join(root, "research/tmp/verify-android-shell-layout", new Date().toISOString().replace(/[:.]/g, "-") + "-" + crypto.randomBytes(2).toString("hex"))
fs.mkdirSync(output, { recursive: true })
const { chromium } = await import(process.env.VERIFY_TERMINAL_PLAYWRIGHT || new URL("../plugins/server-browser/node_modules/playwright/index.mjs", import.meta.url).href)

const backend = await startBackend()
backend.workspace = "C:\workspace\shell-layout"
const command = 'Get-ChildItem -Path "$env:USERPROFILE\.config\opencode" -Force -ErrorAction Stop'
const now = Date.now()
backend.messages = [
  { id: "msg_user_shell_layout", type: "user", text: "Inspect the OpenCode config.", time: { created: now - 3_000 } },
  {
    id: "msg_assistant_shell_layout",
    type: "assistant",
    agent: "build",
    model: { id: "model", providerID: "provider" },
    finish: "tool-calls",
    content: [
      {
        type: "tool",
        id: "tool_shell_layout",
        name: "shell",
        state: {
          status: "completed",
          input: { command },
          content: [{ type: "text", text: "opencode.jsonc" }],
          metadata: { exit: 1 },
        },
        time: { created: now - 2_000, ran: now - 1_900, completed: now - 1_000 },
      },
    ],
    time: { created: now - 2_000, completed: now - 1_000 },
  },
]

const uiServer = await startUiServer()
const ui = `http://127.0.0.1:${uiServer.address().port}`
const browser = await chromium.launch({ executablePath: process.env.VERIFY_TERMINAL_CHROMIUM || "C:/Users/xiufe/AppData/Local/ms-playwright/chromium-1234/chrome-win64/chrome.exe", headless: true })
const report = { checks: [], output }
const record = (name, detail) => { report.checks.push({ name, status: "pass", detail }); console.log("PASS shell layout", name, JSON.stringify(detail)) }

try {
  for (const profile of [
    { name: "phone", width: 411, height: 914, isMobile: true },
    { name: "tablet", width: 1024, height: 768, isMobile: true },
  ]) {
    const context = await browser.newContext({ viewport: { width: profile.width, height: profile.height }, locale: "zh-CN", isMobile: profile.isMobile, hasTouch: true })
    const page = await context.newPage()
    await page.addInitScript({ content: seedScript({ serverOrigin: backend.origin, workspace: backend.workspace, sessionId: backend.sessionId }) + `;localStorage.setItem("opencode.window.browser.dat:tabs", ${JSON.stringify(JSON.stringify([{ type: "session", server: backend.origin, sessionId: backend.sessionId }]))});localStorage.setItem("settings.v3", JSON.stringify({ general: { newTimeline: true } }));` + nativeBridgeSource() + ";" + ocHostLoaderSource(fs.readFileSync(path.join(root, "webapp/src/main/assets/www/oc-host.js"), "utf8")) })
    await page.goto(`${ui}/server/${base64url(backend.origin)}/session/${backend.sessionId}`, { waitUntil: "domcontentloaded" })
    try {
      await page.locator('[data-component="tool-trigger"]').first().click()
      await page.locator('[data-component="shell-submessage"]').first().waitFor({ timeout: 30_000 })
      await page.locator('[data-component="tag"][data-variant="danger"]').first().waitFor({ timeout: 30_000 })
    } catch (error) {
      const state = await page.evaluate(() => ({ url: location.href, text: document.body.innerText.slice(0, 2000), tools: document.querySelectorAll('[data-component="tool-trigger"]').length, messages: localStorage.getItem("opencode.window.browser.dat:tabs") }))
      console.error("shell layout page state", JSON.stringify({ state, hits: backend.hits }, null, 2))
      await page.screenshot({ path: path.join(output, `${profile.name}-failure.png`), fullPage: true })
      throw error
    }
    await page.waitForTimeout(1_000)
    const layout = await page.evaluate(() => {
      const rect = (element) => {
        if (!element) return undefined
        const box = element.getBoundingClientRect()
        return { x: box.x, y: box.y, right: box.right, bottom: box.bottom, width: box.width, height: box.height }
      }
      const badge = document.querySelector('[data-component="tag"][data-variant="danger"]')
      const range = document.createRange()
      if (badge) range.selectNodeContents(badge)
      const textLines = badge ? [...new Set([...range.getClientRects()].map((box) => Math.round(box.y)))] : []
      const trigger = badge?.closest('[data-component="tool-trigger"]')
      return {
        badge: rect(badge),
        trigger: rect(trigger),
        command: rect(document.querySelector('[data-component="shell-submessage"]')),
        textLines: textLines.length,
        text: badge?.textContent,
        viewport: innerWidth,
      }
    })
    assert.equal(layout.textLines, 1, `exit badge wraps onto multiple lines: ${JSON.stringify(layout)}`)
    assert.ok(layout.badge.width > 30, `exit badge was compressed instead of the command truncating: ${JSON.stringify(layout)}`)
    assert.ok(layout.badge.right <= layout.trigger.right + 1, `exit badge escapes the tool row: ${JSON.stringify(layout)}`)
    await page.screenshot({ path: path.join(output, `${profile.name}-shell-layout.png`), fullPage: true })
    record(`${profile.name}-exit-badge-stays-inline`, layout)
    await context.close()
  }
} finally {
  await browser.close()
  backend.server.closeAllConnections()
  await new Promise((resolve) => backend.server.close(resolve))
  uiServer.closeAllConnections()
  await new Promise((resolve) => uiServer.close(resolve))
  fs.writeFileSync(path.join(output, "report.json"), JSON.stringify(report, null, 2))
}
