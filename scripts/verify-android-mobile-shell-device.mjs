import assert from "node:assert/strict"
import crypto from "node:crypto"
import fs from "node:fs"
import path from "node:path"
import { fileURLToPath } from "node:url"
import { execFileSync } from "node:child_process"
import { startBackend } from "./verify-android-backend.mjs"
import { base64url } from "./verify-android-common.mjs"

// Phone-form-factor verification for the Android three-surface shell: startup
// draft, left navigation overlay, and fullscreen desktop-style utility region.
const serial = process.env.ANDROID_SERIAL || "emulator-5554"
const adb = process.env.ADB || "adb"
const app = process.env.ANDROID_APP_ID || "com.xiufeigo.opencodeshell.debug"
const component = `${app}/com.xiufeigo.opencodeshell.web.WebHostActivity`
const root = fileURLToPath(new URL("../", import.meta.url))
const output = path.join(
  root,
  "research/tmp/verify-android-mobile-shell",
  new Date().toISOString().replace(/[:.]/g, "-") + "-" + crypto.randomBytes(2).toString("hex"),
)
fs.mkdirSync(output, { recursive: true })
const { _android } = await import(
  process.env.VERIFY_TERMINAL_PLAYWRIGHT || new URL("../plugins/server-browser/node_modules/playwright/index.mjs", import.meta.url).href
)
const native = (args) => execFileSync(adb, ["-s", serial, ...args], { encoding: "utf8" })
const checks = []
const errors = []
const pass = (name) => {
  checks.push(name)
  console.log("PASS mobile shell", name)
}

const backend = await startBackend()
backend.workspace = "C:\workspace\alpha-project"
const port = new URL(backend.origin).port

let device
let page
let cdp

async function attach() {
  const deadline = Date.now() + 30_000
  let last
  while (Date.now() < deadline) {
    try {
      const pid = native(["shell", "pidof", app]).trim()
      if (!/^\d+$/.test(pid)) throw new Error(`unexpected pid ${JSON.stringify(pid)}`)
      if (!device) device = (await _android.devices()).find((item) => item.serial() === serial)
      if (!device) throw new Error(`Android device ${serial} is unavailable`)
      const webview = await device.webView({ socketName: `webview_devtools_remote_${pid}` }, { timeout: 2_000 })
      const result = await webview.page()
      result.on("pageerror", (error) => errors.push(error.stack || error.message))
      return result
    } catch (error) {
      last = error
      await new Promise((resolve) => setTimeout(resolve, 500))
    }
  }
  throw last ?? new Error("WebView did not become debuggable")
}

async function seed() {
  await page.evaluate((url) => {
    localStorage.clear()
    const server = {
      list: [{ type: "http", http: { url }, displayName: "Alpha Server" }],
      hidden: {},
      lastProjectID: {},
      usedProjectIDs: {},
      hostnames: {},
      projects: {},
    }
    localStorage.setItem("opencode.global.dat:server", JSON.stringify(server))
    localStorage.setItem("opencode.global.dat:server.v3", JSON.stringify(server))
    localStorage.setItem(
      "settings.v3",
      JSON.stringify({ general: { tabGroups: true, sidebarOrganize: "list" }, appearance: { tabLayout: "vertical", sidebarOpen: true } }),
    )
    localStorage.setItem("opencode.window.browser.dat:tabs", JSON.stringify([]))
  }, backend.origin)
}

async function sendTouch(type, touchPoints) {
  cdp ??= await page.context().newCDPSession(page)
  await cdp.send("Input.dispatchTouchEvent", { type, touchPoints })
}

async function swipe(x1, y1, x2, y2, pause = 0) {
  await sendTouch("touchStart", [{ x: x1, y: y1, id: 1 }])
  for (let index = 1; index <= 8; index++)
    await sendTouch("touchMove", [{ x: x1 + ((x2 - x1) * index) / 8, y: y1 + ((y2 - y1) * index) / 8, id: 1 }])
  if (pause) await page.waitForTimeout(pause)
  await sendTouch("touchEnd", [])
  await page.waitForTimeout(900)
}

async function tap(x, y) {
  await sendTouch("touchStart", [{ x, y, id: 1 }])
  await sendTouch("touchEnd", [])
  await page.waitForTimeout(1_000)
}

function shellState() {
  return page.evaluate(() => {
    const rect = (element) => {
      if (!element) return undefined
      const box = element.getBoundingClientRect()
      return { x: box.x, y: box.y, width: box.width, height: box.height }
    }
    const titlebar = document.querySelector('[data-slot="titlebar-v2"]')
    const shell = titlebar?.parentElement
    const aside = document.querySelector('[data-slot="vertical-tabs-sidebar"]')
    const mount = document.querySelector('[data-slot="vertical-tabs-mount"]')
    const chat = document.querySelector('[data-slot="session-chat-panel"]')
    const review = document.querySelector("#review-panel")
    const utility = document.querySelector('[data-slot="mobile-utility-empty"]')
    const utilityPanel = document.querySelector('[data-slot="session-side-panel-content"]')
    const utilityPresence = document.querySelector('[data-slot="session-side-panel-presence"]')
    return {
      url: location.href,
      width: innerWidth,
      height: innerHeight,
      titlebar: titlebar && { hidden: titlebar.hidden, display: getComputedStyle(titlebar).display, rect: rect(titlebar) },
      shell: shell && { rect: rect(shell) },
      aside: aside && { state: aside.dataset.state, rect: rect(aside) },
      mount: mount && { children: mount.children.length, text: mount.innerText, rect: rect(mount) },
      scrim: document.querySelectorAll('[data-slot="mobile-navigation-scrim"]').length,
      utility: utility ? { rect: rect(utility), text: utility.innerText, visibility: getComputedStyle(utility).visibility } : undefined,
      utilityPanel: utilityPanel && {
        rect: rect(utilityPanel),
        transform: getComputedStyle(utilityPanel).transform,
        opacity: getComputedStyle(utilityPanel).opacity,
      },
      utilityPresence: utilityPresence && { rect: rect(utilityPresence) },
      chat: chat && { display: getComputedStyle(chat).display, visibility: getComputedStyle(chat).visibility, inert: chat.inert, rect: rect(chat) },
      review: review && { rect: rect(review), text: review.innerText, hidden: review.getAttribute("aria-hidden") },
      mobileViewTabs: document.querySelectorAll('[data-component="mobile-view-tabs"], [data-slot="mobile-view-tabs"]').length,
      horizontalTabs: document.querySelectorAll('[data-slot="horizontal-tabs"]').length,
      sidebarToggles: [...document.querySelectorAll('button[aria-controls="vertical-tabs-sidebar"]')].map((button) => {
        const box = button.getBoundingClientRect()
        return { width: box.width, height: box.height, visible: box.width > 0 && box.height > 0 }
      }),
    }
  })
}

async function waitForMobileDraft() {
  await page.waitForFunction(() => location.pathname === "/new-session", undefined, { timeout: 60_000 })
  await page.waitForTimeout(1_500)
}

try {
  native(["reverse", `tcp:${port}`, `tcp:${port}`])
  native(["shell", "am", "force-stop", app])
  native(["shell", "am", "start", "-W", "-n", component])
  page = await attach()
  await page.waitForTimeout(1_500)
  await seed()
  await page.evaluate(() => {
    location.href = "/?ocStartup=launcher"
  })
  await waitForMobileDraft()

  let state = await shellState()
  assert.equal(state.horizontalTabs, 0, "phone renders no horizontal tab strip")
  assert.ok(state.sidebarToggles?.some((toggle) => toggle.visible), "phone keeps a visible sidebar toggle")
  assert.equal(state.aside?.state, "closed")
  pass("launcher cold start opens a draft without horizontal tabs")

  const startupUrl = page.url()
  const startupTabs = await page.evaluate(() => localStorage.getItem("opencode.window.browser.dat:tabs"))
  native(["shell", "am", "force-stop", app])
  native(["shell", "am", "start", "-W", "-n", component])
  cdp = undefined
  page = await attach()
  await waitForMobileDraft()
  const restartedTabs = await page.evaluate(() => localStorage.getItem("opencode.window.browser.dat:tabs"))
  assert.equal(
    page.url(),
    startupUrl,
    `launcher restart returns to the same draft route; startupTabs=${startupTabs}; restartedTabs=${restartedTabs}`,
  )
  assert.equal(
    restartedTabs,
    startupTabs,
    "launcher restart reuses the startup draft instead of accumulating empty drafts",
  )
  state = await shellState()
  pass("launcher cold restart reuses the same draft")

  const width = state.width
  const height = state.height
  await swipe(width * 0.35, height * 0.5, width * 0.43, height * 0.5, 120)
  state = await shellState()
  assert.equal(state.aside?.state, "closed", "short navigation drag settles back closed")
  pass("short navigation drag reverses without opening")

  await sendTouch("touchStart", [{ x: width * 0.35, y: height * 0.5, id: 1 }])
  for (let index = 1; index <= 8; index++)
    await sendTouch("touchMove", [{ x: width * (0.35 + (0.35 * index) / 8), y: height * 0.5, id: 1 }])
  const draggingNavigation = await shellState()
  assert.ok(
    draggingNavigation.aside.rect.width > 40 && draggingNavigation.aside.rect.width < width * 0.8,
    `navigation follows the finger before settling: ${JSON.stringify(draggingNavigation.aside)}`,
  )
  await sendTouch("touchEnd", [])
  await page.waitForTimeout(900)
  state = await shellState()
  assert.equal(state.aside?.state, "open")
  assert.ok(state.aside.rect.width > 250, `navigation width ${state.aside.rect.width}`)
  assert.ok(state.aside.rect.width <= width * 0.88 + 1, `navigation width ${state.aside.rect.width} <= 88vw`)
  assert.equal(state.scrim, 1)
  assert.ok(state.mount?.children > 0, "desktop sidebar portal has content")
  assert.ok(state.mount.text.length > 20, "desktop sidebar content has visible text")
  await page.screenshot({ path: path.join(output, "navigation-overlay.png") })
  pass("right swipe opens a populated non-fullscreen navigation overlay")

  native(["shell", "input", "keyevent", "4"])
  await page.waitForTimeout(900)
  state = await shellState()
  assert.equal(state.aside?.state, "closed")
  pass("Android Back closes the navigation overlay before route navigation")

  await swipe(width * 0.35, height * 0.5, width * 0.9, height * 0.5)
  state = await shellState()
  assert.equal(state.aside?.state, "open")
  await swipe(width * 0.55, height * 0.5, width * 0.18, height * 0.5)
  state = await shellState()
  assert.equal(state.aside?.state, "closed", "left drag inside navigation closes it")
  pass("reverse drag closes navigation")

  await swipe(width * 0.35, height * 0.5, width * 0.9, height * 0.5)
  state = await shellState()
  assert.equal(state.aside?.state, "open")
  await tap(width - 12, height * 0.5)
  state = await shellState()
  assert.equal(state.aside?.state, "closed")
  assert.equal(state.scrim, 0)
  pass("scrim tap closes navigation")

  await swipe(width * 0.65, height * 0.5, width * 0.08, height * 0.5)
  state = await shellState()
  assert.ok(state.utility, "draft utility surface exists")
  assert.ok(state.utility.rect.width >= width - 4, `draft utility width ${state.utility.rect.width}`)
  assert.ok(state.utility.text.includes("New tab"), "draft utility uses the desktop-style new-tab strip")
  pass("left swipe opens a fullscreen utility surface over a draft")

  native(["shell", "input", "keyevent", "4"])
  await page.waitForTimeout(900)
  state = await shellState()
  assert.ok(!state.utility || state.utility.rect.width <= 2 || state.utility.visibility === "hidden", JSON.stringify(state.utility))
  pass("Android Back closes the utility surface before navigation")

  await page.evaluate(
    ({ url, session, href }) => {
      localStorage.setItem("opencode.window.browser.dat:tabs", JSON.stringify([{ type: "session", server: url, sessionId: session }]))
      location.href = href
    },
    { url: backend.origin, session: backend.sessionId, href: `/server/${base64url(backend.origin)}/session/${backend.sessionId}` },
  )
  await page.waitForFunction(
    () => !!document.querySelector('[data-slot="session-chat-panel"]'),
    undefined,
    { timeout: 60_000 },
  )
  await page.waitForTimeout(2_000)
  state = await shellState()
  assert.equal(state.mobileViewTabs, 0, "legacy mobile view switcher is absent")
  assert.equal(state.chat?.display, "flex")
  assert.equal(state.titlebar?.display, "none", `vertical phone titlebar must not reserve blank height: ${JSON.stringify(state.titlebar)}`)
  assert.ok(state.chat.rect.y - state.shell.rect.y < 12, `session panel starts at the shell inset, got delta=${state.chat.rect.y - state.shell.rect.y}`)
  await page.screenshot({ path: path.join(output, "session.png") })
  pass("session uses the desktop conversation surface without mobile view tabs")

  await sendTouch("touchStart", [{ x: width * 0.65, y: height * 0.5, id: 1 }])
  for (let index = 1; index <= 8; index++)
    await sendTouch("touchMove", [{ x: width * (0.65 - (0.3 * index) / 8), y: height * 0.5, id: 1 }])
  const draggingUtility = await shellState()
  assert.ok(
    draggingUtility.utilityPresence &&
      draggingUtility.utilityPresence.rect.width > width * 0.15 &&
      draggingUtility.utilityPresence.rect.width < width * 0.55,
    `utility follows the finger before settling: ${JSON.stringify(draggingUtility.utilityPresence)}`,
  )
  await page.waitForTimeout(120)
  await sendTouch("touchEnd", [])
  await page.waitForTimeout(900)
  state = await shellState()
  assert.equal(state.chat?.visibility, "visible", JSON.stringify({ panel: draggingUtility.utilityPresence, state }))
  pass("short utility drag follows the finger and reverses closed")

  await swipe(width * 0.65, height * 0.5, width * 0.08, height * 0.5)
  state = await shellState()
  assert.equal(state.chat?.visibility, "hidden", JSON.stringify(state.chat))
  assert.equal(state.chat?.inert, true)
  assert.ok(state.review, "side region exists")
  assert.ok(state.review.rect.width >= width - 8, `side region width ${state.review.rect.width}`)
  assert.ok(state.review.rect.y - state.shell.rect.y < 12, `utility region starts at the shell inset, got delta=${state.review.rect.y - state.shell.rect.y}`)
  assert.ok(state.review.text.includes("New tab"), "desktop-style new tab launcher renders")
  assert.ok(state.review.text.includes("Terminal"), "terminal launcher renders")
  assert.ok(state.review.text.includes("Browser"), "browser launcher renders")
  await page.screenshot({ path: path.join(output, "utility-region.png") })
  pass("left swipe replaces the session with the fullscreen desktop-style utility region")

  await page.getByRole("button", { name: /Terminal/ }).first().click()
  await page.waitForSelector("#terminal-panel", { state: "attached", timeout: 15_000 })
  await page.waitForTimeout(1_500)
  const terminalLayout = await page.evaluate(() => ({
    terminals: document.querySelectorAll("#terminal-panel").length,
    panes: document.querySelectorAll('[data-slot="session-side-pane"]').length,
    regions: document.querySelectorAll('[data-slot="session-side-region"]').length,
  }))
  assert.equal(terminalLayout.terminals, 1, "phone utility mounts one terminal panel")
  assert.equal(terminalLayout.regions, 1, "phone utility mounts one side region")
  assert.equal(terminalLayout.panes, 1, "phone utility foregrounds exactly one side pane")
  await page.evaluate(() => {
    window.__mobileTerminalRoot = document.querySelector("#terminal-panel")
  })
  await page.screenshot({ path: path.join(output, "terminal-panel.png") })
  pass("terminal opens inside the utility surface")

  await page.evaluate(() => {
    window.__touchDebug = []
    for (const type of ["touchstart", "touchmove", "touchend"])
      document.addEventListener(type, event => {
        const touch = event.changedTouches[0]
        const target = event.target instanceof Element ? event.target : undefined
        window.__touchDebug.push({
          type,
          x: touch?.clientX,
          target: target ? `${target.tagName}.${target.className}#${target.id}` : undefined,
          defaultPrevented: event.defaultPrevented,
        })
      }, { capture: true })
  })
  await swipe(12, height * 0.5, width * 0.75, height * 0.5)
  state = await shellState()
  const touches = await page.evaluate(() => window.__touchDebug)
  assert.equal(state.chat?.display, "flex", JSON.stringify({ touches, state }))
  assert.ok(!state.review || state.review.rect.width <= 2, `closed side region width ${state.review?.rect.width}`)
  pass("reverse swipe restores the session without destroying it")

  await swipe(width * 0.65, height * 0.5, width * 0.08, height * 0.5)
  await page.waitForTimeout(1_000)
  const terminalKept = await page.evaluate(() => {
    const terminal = document.querySelector("#terminal-panel")
    return !!terminal && terminal === window.__mobileTerminalRoot
  })
  assert.equal(terminalKept, true, "terminal panel remains mounted across utility close/reopen")
  pass("terminal state is preserved across utility close and reopen")

  assert.deepEqual(errors, [])
  fs.writeFileSync(path.join(output, "report.json"), JSON.stringify({ status: "pass", checks, output }, null, 2))
  console.log(`mobile shell verification passed: ${checks.length} checks; report ${output}`)
  process.exit(0)
} catch (error) {
  if (page) await page.screenshot({ path: path.join(output, "failure.png") }).catch(() => {})
  fs.writeFileSync(
    path.join(output, "report.json"),
    JSON.stringify({ status: "fail", checks, errors, failure: error.stack || String(error), output }, null, 2),
  )
  console.error(error)
  process.exit(1)
}
