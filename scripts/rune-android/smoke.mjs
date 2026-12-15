#!/usr/bin/env node
// Run only on a disposable emulator. The test pairs the installed app and restarts it.
import assert from "node:assert/strict"
import { execFile } from "node:child_process"
import { randomBytes } from "node:crypto"
import { mkdirSync, mkdtempSync } from "node:fs"
import { createServer, request } from "node:http"
import { join } from "node:path"
import { promisify } from "node:util"
import { startOpencodeServer } from "../rune-web/verify.mjs"
import { REPO_ROOT } from "./build.mjs"

const serial = process.env.ANDROID_SERIAL
assert.match(serial ?? "", /^emulator-\d+$/, "Select a disposable emulator with ANDROID_SERIAL=emulator-<port>")
const id = "com.xiufeigo.opencodeshell.rune.native"
const component = `${id}/com.xiufeigo.opencodeshell.nativeapp.PairingActivity`
const run = promisify(execFile)
async function adb(...args) {
  try {
    const { stdout } = await run("adb", ["-s", serial, ...args], { timeout: 45000 })
    return stdout.trim()
  } catch (error) {
    // Do not log the pairing intent or its temporary credentials.
    throw new Error(`adb ${args[0]} failed (${error.code ?? error.signal})`)
  }
}

async function listen(server) {
  await new Promise((resolve, reject) => {
    server.once("error", reject)
    server.listen(0, "127.0.0.1", resolve)
  })
  return server.address().port
}

const token = randomBytes(16).toString("hex")
const basic = (user, password) => "Basic " + Buffer.from(`${user}:${password}`).toString("base64")
let phase
function relay(cli) {
  return createServer((req, res) => {
    const current = phase
    if (req.headers.authorization !== basic("rune-test", token) || req.headers["x-test-workspace"] !== "mobile") {
      current.rejected++
      res.writeHead(401).end()
      return
    }
    const target = new URL(cli.serverUrl)
    const upstream = request({
      hostname: target.hostname, port: target.port, path: req.url, method: req.method,
      headers: { ...req.headers, host: target.host, authorization: basic("opencode", cli.password) },
    }, (response) => {
      if (response.statusCode === 200) {
        current.pending.delete(req.url.split("?")[0])
        if (!current.pending.size) current.ready()
      }
      res.writeHead(response.statusCode, response.headers)
      response.pipe(res)
    })
    upstream.on("error", () => res.destroy())
    res.on("close", () => upstream.destroy())
    req.pipe(upstream)
  })
}

async function launch(label, extras) {
  await adb("shell", "am", "force-stop", id)
  const pending = new Set(["/api/info", "/api/project", "/api/session", "/api/event"])
  const connected = new Promise((ready) => { phase = { pending, ready, rejected: 0 } })
  const status = await adb("shell", "am", "start", "-W", "-a", "android.intent.action.MAIN",
    "-c", "android.intent.category.LAUNCHER", "-n", component, ...extras)
  assert.match(status, /^Status: ok\r?$/m, `${label}: Activity did not draw in time`)
  let timeout
  try {
    await Promise.race([connected, new Promise((_, reject) => {
      timeout = setTimeout(() => reject(new Error(`${label}: missing ${[...pending]}, rejected ${phase.rejected}`)), 30000)
    })])
  } finally {
    clearTimeout(timeout)
  }
  assert.equal(phase.rejected, 0, `${label}: missing custom headers or authentication`)
  const pid = await adb("shell", "pidof", `${id}:rune`)
  assert.match(pid, /^\d+$/)
  const foreground = (await adb("shell", "dumpsys", "activity", "activities"))
    .split("\n").find((line) => line.includes("topResumedActivity"))
  assert.ok(foreground?.includes(`${id}/`) && foreground.includes("OpenCodeRuneActivity"), `${label}: Rune is not active`)
  console.log(`${label}: native activity and authenticated project, session, info and event requests OK`)
  return pid
}

async function main() {
  assert.equal(await adb("shell", "getprop", "ro.kernel.qemu"), "1", "Emulator required")
  assert.ok((await adb("shell", "pm", "path", id)).includes("base.apk"), "Install the native APK with adb install -g first")
  const scratch = join(REPO_ROOT, "_scratch", "rune-android")
  mkdirSync(scratch, { recursive: true })
  const root = mkdtempSync(join(scratch, "smoke-"))
  for (const key of ["XDG_DATA_HOME", "XDG_STATE_HOME", "XDG_CACHE_HOME", "XDG_CONFIG_HOME"]) {
    process.env[key] = join(root, key)
    mkdirSync(process.env[key])
  }
  delete process.env.OPENCODE_SERVER_PASSWORD
  process.env.OPENCODE_DISABLE_AUTOUPDATE = "true"
  const reserved = createServer()
  const port = await listen(reserved)
  await new Promise((resolve) => reserved.close(resolve))
  const cli = await startOpencodeServer({ port, corsOrigin: "http://127.0.0.1", cwd: root, timeoutMs: 30000 })
  const proxy = relay(cli)
  let remote
  try {
    const local = await listen(proxy)
    remote = await adb("reverse", "tcp:0", `tcp:${local}`)
    assert.match(remote, /^\d+$/)
    const pid = await launch("pair", [
      "--es", "server_url", `http://127.0.0.1:${remote}`, "--es", "username", "rune-test",
      "--es", "password", token, "--es", "headers_json", `'[{"name":"X-Test-Workspace","value":"mobile"}]'`,
    ])
    await adb("shell", "input", "keyevent", "KEYCODE_HOME")
    await adb("shell", "am", "start", "-W", "-a", "android.intent.action.MAIN",
      "-c", "android.intent.category.LAUNCHER", "-n", component)
    assert.equal(await adb("shell", "pidof", `${id}:rune`), pid, "Background resume lost the Rune process")
    const restarted = await launch("restore", [])
    assert.notEqual(pid, restarted, "Expected a cold start")
  } finally {
    try {
      await adb("shell", "am", "force-stop", id)
    } finally {
      proxy.close()
      proxy.closeAllConnections()
      try {
        if (/^\d+$/.test(remote)) await adb("reverse", "--remove", `tcp:${remote}`)
      } finally {
        cli.proc.kill()
      }
    }
  }
}

main().catch((error) => {
  console.error(`native smoke: ${error.message}`)
  process.exitCode = 1
})