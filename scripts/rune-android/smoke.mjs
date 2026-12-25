#!/usr/bin/env node
// Run only on a disposable emulator. The test pairs the installed app and restarts it.
// --manual waits for you to tap the Rune smoke row. --check-fixture runs without a device.
import assert from "node:assert/strict"
import { execFile } from "node:child_process"
import { randomBytes } from "node:crypto"
import { mkdirSync, mkdtempSync, realpathSync } from "node:fs"
import { createServer, request } from "node:http"
import { join, resolve } from "node:path"
import { setTimeout as delay } from "node:timers/promises"
import { fileURLToPath } from "node:url"
import { promisify } from "node:util"
import { startOpencodeServer } from "../rune-web/verify.mjs"
import { REPO_ROOT } from "./build.mjs"

const serial = process.env.ANDROID_SERIAL
const manual = process.argv.includes("--manual")
const fixtureOnly = process.argv.includes("--check-fixture")
const id = "com.xiufeigo.opencodeshell"
const component = `${id}/com.xiufeigo.opencodeshell.nativeapp.OpenCodeRuneActivity`
const run = promisify(execFile)
export function safeAdbLabel(args) {
  if (args[0] === "shell") {
    if (args[1] === "am" && ["start", "force-stop"].includes(args[2])) {
      return `adb shell am ${args[2]}`
    }
    if (args[1] === "input" && args[2]) {
      return `adb shell input ${args[2]}`
    }
    return ["adb", "shell", args[1]].filter(Boolean).join(" ")
  }
  if (args[0] === "reverse") {
    return args[1] === "--remove" ? "adb reverse --remove" : "adb reverse"
  }
  return ["adb", args[0]].filter(Boolean).join(" ")
}

export async function runBestEffortCleanup(steps, warn = console.warn) {
  for (const step of steps) {
    try {
      await step.run()
    } catch (error) {
      warn(`native smoke cleanup (${step.name}): ${error?.message ?? error}`)
    }
  }
}

async function adb(...args) {
  try {
    const { stdout } = await run("adb", ["-s", serial, ...args], { timeout: 45000 })
    return stdout.trim()
  } catch (error) {
    // Do not log the pairing intent or its temporary credentials.
    const label = safeAdbLabel(args)
    const detail = (redact(String(error.stderr ?? "")).trim().split(/\r?\n/).find(Boolean) ?? "").slice(0, 200)
    throw new Error(detail ? `${label} failed (${error.code ?? error.signal}): ${detail}` : `${label} failed (${error.code ?? error.signal})`)
  }
}

async function adbText(...args) {
  try {
    const { stdout, stderr } = await run("adb", ["-s", serial, ...args], { timeout: 20000, maxBuffer: 2 * 1024 * 1024 })
    return `${stdout ?? ""}${stderr ? `\n${stderr}` : ""}`.trim()
  } catch (error) {
    const stdout = error.stdout?.toString?.() ?? ""
    const stderr = error.stderr?.toString?.() ?? ""
    return `${stdout}\n${stderr}`.trim()
  }
}

function redact(text) {
  const masked = token ? text.split(token).join("[redacted]") : text
  return masked.split("\n")
    .filter((line) => !/password|authorization|x-test-workspace/i.test(line))
    .join("\n")
}

async function diagnostics(label) {
  const pid = await adbText("shell", "pidof", id)
  const crash = await adbText("logcat", "-d", "-b", "crash", "-t", "80")
  const errors = await adbText("logcat", "-d", "-t", "200", "*:E")
  const text = redact([`${label} pid=${pid || "dead"}`, "--- crash ---", crash, "--- errors ---", errors].join("\n"))
  const lines = text.split("\n")
  return lines.length > 160 ? lines.slice(-160).join("\n") : text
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
const session = `ses_${randomBytes(13).toString("hex")}`
const messages = `/api/session/${session}/message`
const titleBars = 14
const messageBars = 26
const title = `${"|".repeat(titleBars)} Rune smoke`
// The first line fades under the message disclosure button. Keep the marker on line two.
const question = `Is this saved?\n${"|".repeat(messageBars)}`
const answer = "Yes. This is the saved Rune smoke reply."

async function startFixtureServer() {
  const scratch = join(REPO_ROOT, "_scratch", "fix565-smoke")
  mkdirSync(scratch, { recursive: true })
  const root = mkdtempSync(join(scratch, "run-"))
  const cwd = join(root, "Rune")
  mkdirSync(cwd)
  // Keep inherited provider keys, config overrides and service paths out of the CLI.
  const original = process.env
  const env = {
    HOME: root, USERPROFILE: root, APPDATA: root, LOCALAPPDATA: root, TEMP: root, TMP: root, TMPDIR: root,
    OPENCODE_TEST_HOME: root, OPENCODE_DB: join(root, "smoke.db"), OPENCODE_DISABLE_AUTOUPDATE: "true",
    OPENCODE_DISABLE_MODELS_FETCH: "true", OPENCODE_DISABLE_PROJECT_CONFIG: "true", OPENCODE_DISABLE_FILEWATCHER: "true",
  }
  for (const key of ["PATH", "PATHEXT", "SystemRoot", "WINDIR", "ComSpec", "OPENCODE_BIN"]) {
    if (original[key]) env[key] = original[key]
  }
  for (const key of ["XDG_DATA_HOME", "XDG_STATE_HOME", "XDG_CACHE_HOME", "XDG_CONFIG_HOME"]) {
    env[key] = join(root, key)
    mkdirSync(env[key])
  }
  // Without a nested repository the CLI discovers the checkout containing _scratch.
  await run("git", ["init", "--quiet", "--template="], { cwd, env })
  const reserved = createServer()
  const port = await listen(reserved)
  await new Promise((resolve) => reserved.close(resolve))
  try {
    process.env = env
    return await startOpencodeServer({ port, corsOrigin: "http://127.0.0.1", cwd, timeoutMs: 30000 })
  } finally {
    process.env = original
  }
}

// Import a finished turn directly. No prompt, provider or execution is needed.
async function seed(cli) {
  const now = Date.now()
  const headers = { authorization: basic("opencode", cli.password), "content-type": "application/json" }
  const location = await fetch(`${cli.serverUrl}/api/location`, { headers, signal: AbortSignal.timeout(10000) })
  assert.equal(location.status, 200, "Fixture location failed")
  const { directory, project } = await location.json()
  assert.equal(project.directory, directory, "Fixture escaped its private project")
  const info = {
    id: session, projectID: project.id, location: { directory }, title, outcome: "succeeded",
    time: { created: now - 2000, updated: now, idle: now }, cost: 0,
    tokens: { input: 0, output: 0, reasoning: 0, cache: { read: 0, write: 0 } },
  }
  const response = await fetch(`${cli.serverUrl}/api/experimental/session/import`, {
    method: "POST", headers, signal: AbortSignal.timeout(10000),
    body: JSON.stringify({ location: info.location, info, messages: [
      { id: "msg_smoke000001", type: "user", time: { created: now - 2000 }, text: question },
      { id: "msg_smoke000002", type: "assistant", agent: "build", model: { providerID: "mock", id: "smoke" },
        time: { created: now - 1000, completed: now }, finish: "stop", content: [{ type: "text", text: answer }] },
    ] }),
  })
  assert.equal(response.status, 200, "Fixture import failed")
  assert.equal((await response.json()).data.id, session)
}

async function checkFixture(port) {
  const origin = `http://127.0.0.1:${port}`
  const headers = { authorization: basic("rune-test", token), "x-test-workspace": "mobile" }
  for (const missing of ["authorization", "x-test-workspace"]) {
    const incomplete = { ...headers }
    delete incomplete[missing]
    const response = await fetch(origin + messages, { headers: incomplete, signal: AbortSignal.timeout(10000) })
    assert.equal(response.status, 401, `History accepted without ${missing}`)
  }
  const get = async (path) => {
    const response = await fetch(origin + path, { headers, signal: AbortSignal.timeout(10000) })
    assert.equal(response.status, 200, `Fixture GET ${path} failed`)
    return (await response.json()).data
  }
  const rows = await get("/api/session?parentID=null&archived=false&order=desc&limit=500")
  assert.ok(rows.length === 1 && rows[0].id === session && rows[0].title === title, "Expected one smoke row on Home")
  const [reply, user] = await get(`${messages}?limit=80&order=desc`)
  assert.equal(user.text, question)
  assert.equal(reply.content[0].text, answer)
  console.log("fixture: authenticated Home list and two saved messages OK")
}

let phase
function relay(cli) {
  return createServer((req, res) => {
    const current = phase
    if (req.headers.authorization !== basic("rune-test", token) || req.headers["x-test-workspace"] !== "mobile") {
      if (current) current.rejected++
      res.writeHead(401).end()
      return
    }
    const path = req.url.split("?")[0]
    if (path === "/api/experimental/client-mcp") {
      // Validate upgrade headers above, then report an unsupported socket instead of opening a live MCP session.
      res.writeHead(404).end()
      return
    }
    if (req.method !== "GET" && !(req.method === "POST" && path === `/api/session/${session}/view`)) {
      res.writeHead(405).end()
      return
    }
    const target = new URL(cli.serverUrl)
    const upstream = request({
      hostname: target.hostname, port: target.port, path: req.url, method: req.method,
      headers: { ...req.headers, host: target.host, authorization: basic("opencode", cli.password) },
    }, (response) => {
      if (current && response.statusCode === 200) {
        if (path === messages) res.once("finish", () => { current.messages = true })
        current.pending.delete(path)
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
  await adbText("logcat", "-c")
  const pending = new Set(["/api/info", "/api/project", "/api/session", "/api/event"])
  const connected = new Promise((ready) => { phase = { pending, ready, rejected: 0, messages: false } })
  const status = await adb("shell", "am", "start", "-W", "-a", "android.intent.action.MAIN",
    "-c", "android.intent.category.LAUNCHER", "-n", component, ...extras)
  assert.match(status, /^Status: ok\r?$/m, `${label}: Activity did not draw in time`)
  let timeout
  let settled = false
  try {
    await Promise.race([
      connected.then(() => { settled = true }),
      new Promise((_, reject) => {
        timeout = setTimeout(() => reject(new Error(`${label}: missing ${[...pending]}, rejected ${phase.rejected}`)), 30000)
      }),
      (async () => {
        for (;;) {
          await delay(2000)
          if (settled) return
          const pid = (await adbText("shell", "pidof", id)).trim()
          if (/^\d+$/.test(pid)) continue
          await delay(1500)
          if (settled) return
          const again = (await adbText("shell", "pidof", id)).trim()
          if (!/^\d+$/.test(again)) throw new Error(`${label}: Rune process exited before the server answered`)
        }
      })(),
    ])
  } catch (error) {
    throw new Error(`${error.message}\n${await diagnostics(label)}`)
  } finally {
    settled = true
    clearTimeout(timeout)
  }
  const pid = await activePid(label)
  console.log(`${label}: native activity and authenticated project, session, info and event requests OK`)
  return pid
}

async function resumedPid() {
  const pid = (await adbText("shell", "pidof", id)).trim()
  if (!/^\d+$/.test(pid)) return ""
  const foreground = (await adbText("shell", "dumpsys", "activity", "activities"))
    .split("\n").find((line) => line.includes("topResumedActivity")) ?? ""
  if (!foreground.includes(`${id}/`) || !foreground.includes("OpenCodeRuneActivity")) return ""
  return pid
}

async function activePid(label) {
  assert.equal(phase.rejected, 0, `${label}: missing custom headers or authentication`)
  const pid = await resumedPid()
  assert.match(pid, /^\d+$/, `${label}: Rune is not active`)
  return pid
}

// Rune draws into a SurfaceView. Locate our two runs of vertical bars on the actual
// display, independent of density, language, insets and theme. Keep frames in memory.
function marker(frame) {
  const w = frame.readUInt32LE(0)
  const h = frame.readUInt32LE(4)
  const offset = frame.length - w * h * 4
  assert.ok([12, 16].includes(offset) && [1, 2].includes(frame.readUInt32LE(8)), "Expected raw RGBA/RGBX screencap")
  let best
  let previous = new Map()
  for (let y = 0; y < h; y += 2) {
    const row = new Map()
    let first = 0, last = 0, count = 0
    const start = offset + y * w * 4
    for (let x = 1; x < w; x++) {
      const i = start + x * 4
      if (frame[i - 4] >= 128 || frame[i] < 128) continue
      // One rising edge per bar. Subpixel advances round to neighboring pixel widths.
      const gap = x - last
      if (count >= 2 && Math.abs(gap - (last - first) / (count - 1)) > 1.25) {
        first = last
        count = 1
      }
      if (!count) first = x
      last = x
      count++
      if (count < titleBars - 2) continue
      // The edges must persist vertically for at least one bar spacing.
      const key = first * w + x
      const top = previous.get(key) ?? y
      row.set(key, top)
      if (y - top >= (x - first) / (count - 1) && count > (best?.count ?? 0)) {
        best = { x: Math.round((first + x) / 2), y, count }
      }
    }
    previous = row
  }
  return best
}

// One sample per cell, so a missed tap still shows whether Home or the transcript is up.
function sketch(frame) {
  if (!frame || frame.length < 16) return ""
  const w = frame.readUInt32LE(0)
  const h = frame.readUInt32LE(4)
  const offset = frame.length - w * h * 4
  if (offset < 12 || w < 8 || h < 8) return ""
  const cols = 40
  const rows = 24
  const cw = Math.max(1, Math.floor(w / cols))
  const ch = Math.max(1, Math.floor(h / rows))
  const ramp = " .:-=+*#%@"
  let out = `${w}x${h}`
  for (let row = 0; row < rows; row++) {
    const y = Math.min(h - 1, row * ch + (ch >> 1))
    let line = ""
    for (let col = 0; col < cols; col++) {
      const x = Math.min(w - 1, col * cw + (cw >> 1))
      const i = offset + (y * w + x) * 4
      const lum = Math.max(frame[i] ?? 0, frame[i + 1] ?? 0, frame[i + 2] ?? 0)
      line += ramp[Math.min(ramp.length - 1, Math.floor((lum * ramp.length) / 256))]
    }
    out += `\n${line}`
  }
  return out
}

async function openSession(label, pid) {
  const deadline = Date.now() + (manual ? 90000 : 30000)
  let tapped = false
  let taps = 0
  let titleSeen = 0
  let best = 0
  let last
  if (manual && label !== "resume") console.log(`${label}: tap "${title}" if Home is visible`)
  try {
    while (Date.now() < deadline) {
      assert.equal(phase.rejected, 0, `${label}: missing custom headers or authentication`)
      assert.equal((await adbText("shell", "pidof", id)).trim(), pid, `${label}: Rune restarted`)
      const { stdout } = await run("adb", ["-s", serial, "exec-out", "screencap"], {
        encoding: "buffer", maxBuffer: 64 * 1024 * 1024, timeout: 15000,
      })
      last = stdout
      const hit = marker(stdout)
      if (hit) best = Math.max(best, hit.count)
      if (hit?.count >= messageBars - 3) {
        assert.ok(manual || tapped || label !== "pair", `${label}: expected to open the session from Home`)
        // A frame can still show the previous surface after Home. Count it only while Rune is resumed.
        if (phase.messages && await resumedPid() === pid) {
          // Give a late native crash a chance to surface after the first rendered turn.
          await delay(manual ? 5000 : 1500)
          assert.equal(await activePid(label), pid, `${label}: Rune restarted with the transcript open`)
          console.log(`${label}: authenticated history loaded, saved message visible and Rune still active`)
          return
        }
        titleSeen = 0
      } else if (hit && hit.count <= titleBars + 2 && !manual && label !== "resume" && taps < 3) {
        // A dropped tap leaves the Home title on screen. Wait through the transition, then tap again.
        if (!tapped || ++titleSeen >= 3) {
          console.log(`${label}: tapping Rune smoke at ${hit.x},${hit.y} (try ${taps + 1})`)
          await adb("shell", "input", "tap", String(hit.x), String(hit.y))
          tapped = true
          taps++
          titleSeen = 0
        }
      } else {
        titleSeen = 0
      }
      await delay(400)
    }
    throw new Error(`${label}: saved message not visible (tapped=${tapped}, taps=${taps}, best=${best}, history=${phase.messages}, rejected=${phase.rejected})\n${sketch(last)}`)
  } catch (error) {
    throw new Error(`${error.message}\n${await diagnostics(label)}`)
  }
}

async function main() {
  if (!fixtureOnly) {
    assert.match(serial ?? "", /^emulator-\d+$/, "Select a disposable emulator with ANDROID_SERIAL=emulator-<port>")
    assert.equal(await adb("shell", "getprop", "ro.kernel.qemu"), "1", "Emulator required")
    assert.ok((await adb("shell", "pm", "path", id)).includes("base.apk"), "Install the native APK with adb install -g first")
  }
  const cli = await startFixtureServer()
  const proxy = relay(cli)
  let remote
  try {
    await seed(cli)
    const local = await listen(proxy)
    await checkFixture(local)
    if (fixtureOnly) return
    remote = await adb("reverse", "tcp:0", `tcp:${local}`)
    assert.match(remote, /^\d+$/)
    const pid = await launch("pair", [
      "--es", "server_url", `http://127.0.0.1:${remote}`, "--es", "username", "rune-test",
      "--es", "password", token, "--es", "headers_json", `'[{"name":"X-Test-Workspace","value":"mobile"}]'`,
    ])
    await openSession("pair", pid)
    try {
      await adb("shell", "input", "keyevent", "KEYCODE_HOME")
      const homeDeadline = Date.now() + 8000
      while (Date.now() < homeDeadline && await resumedPid()) await delay(300)
      await adb("shell", "am", "start", "-W", "-a", "android.intent.action.MAIN",
        "-c", "android.intent.category.LAUNCHER", "-n", component)
    } catch (error) {
      throw new Error(`resume: ${error.message}\n${await diagnostics("resume")}`)
    }
    await openSession("resume", pid)
    const restarted = await launch("restore", [])
    assert.notEqual(pid, restarted, "Expected a cold start")
    await openSession("restore", restarted)
  } finally {
    await runBestEffortCleanup([
      { name: "force-stop", run: () => (remote ? adb("shell", "am", "force-stop", id) : undefined) },
      { name: "proxy", run: () => { proxy.close(); proxy.closeAllConnections() } },
      { name: "reverse-remove", run: () => (/^\d+$/.test(remote ?? "") ? adb("reverse", "--remove", `tcp:${remote}`) : undefined) },
      { name: "cli", run: () => cli.proc.kill() },
    ])
  }
}

let invokedAsScript = false
try {
  invokedAsScript = !!process.argv[1] && realpathSync(resolve(process.argv[1])) === realpathSync(fileURLToPath(import.meta.url))
} catch {}
if (invokedAsScript) {
  main().catch((error) => {
    console.error(`native smoke: ${error.message}`)
    process.exitCode = 1
  })
}
