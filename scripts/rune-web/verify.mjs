#!/usr/bin/env node
// Verifies a staged rune web bundle against an official @opencode/cli server.
//
//   node scripts/rune-web/verify.mjs [--stage <dir>] [--evidence <json>]
//     [--screenshot <png>] [--server <url>] [--password <pw>]
//     [--cpu-first] [--timeout-ms <ms>]
//
// Serves the staging dir on 127.0.0.1 (with application/wasm for .wasm),
// recomputes opencode-build.json hashes first, spawns `opencode serve` from
// the pinned @opencode/cli dependency (or uses --server), then drives headless
// Chromium to the bundle's first presented frame. Prints a line containing
// "first frame" and exits 0 only on success. The server password is never
// printed or written to evidence.
import { spawn, spawnSync } from "node:child_process"
import { once } from "node:events"
import { createServer as createHttpServer } from "node:http"
import { createServer as createNetServer } from "node:net"
import { createReadStream, existsSync, mkdirSync, mkdtempSync, readFileSync, realpathSync, rmSync, statSync, writeFileSync } from "node:fs"
import { tmpdir } from "node:os"
import { dirname, extname, join, resolve, sep } from "node:path"
import { fileURLToPath } from "node:url"
import { DEFAULT_STAGING_DIR, manifestMismatches, readBuildManifest } from "./build.mjs"

const SCRIPT_DIR = dirname(fileURLToPath(import.meta.url))
const PKG_DIR = SCRIPT_DIR

const MIME = {
  ".html": "text/html; charset=utf-8",
  ".js": "text/javascript; charset=utf-8",
  ".mjs": "text/javascript; charset=utf-8",
  ".css": "text/css; charset=utf-8",
  ".json": "application/json; charset=utf-8",
  ".map": "application/json",
  ".webmanifest": "application/manifest+json",
  ".wasm": "application/wasm",
  ".png": "image/png",
  ".jpg": "image/jpeg",
  ".jpeg": "image/jpeg",
  ".gif": "image/gif",
  ".webp": "image/webp",
  ".svg": "image/svg+xml",
  ".ico": "image/x-icon",
  ".txt": "text/plain; charset=utf-8",
  ".ttf": "font/ttf",
  ".otf": "font/otf",
  ".woff": "font/woff",
  ".woff2": "font/woff2",
  ".wav": "audio/wav",
  ".mp3": "audio/mpeg",
  ".flac": "audio/flac",
  ".ogg": "audio/ogg",
}

const USAGE = `usage: node scripts/rune-web/verify.mjs [options]
  --stage <dir>        staged bundle (env RUNE_WEB_STAGE; default ${DEFAULT_STAGING_DIR})
  --evidence <json>    write sanitized evidence JSON here
  --screenshot <png>   save a viewport screenshot here
  --server <url>       use an already-running opencode server instead of spawning one
  --password <pw>      server password for --server (env RUNE_WEB_PASSWORD); never printed
  --cpu-first          force the CPU canvas path (globalThis.RUNE_CPU_FIRST='only')
  --timeout-ms <ms>    first-frame timeout (default 120000)
  -h, --help           show this help

Environment:
  RUNE_CHROMIUM / CHROMIUM_PATH   chromium executable override for playwright
  OPENCODE_BIN                     override the @opencode/cli binary path
`

function parseArgs(argv) {
  const opts = { cpuFirst: false, timeoutMs: 120000 }
  for (let i = 0; i < argv.length; i++) {
    const arg = argv[i]
    if (arg === "--cpu-first") opts.cpuFirst = true
    else if (arg === "--help" || arg === "-h") opts.help = true
    else if (["--stage", "--evidence", "--screenshot", "--server", "--password", "--timeout-ms"].includes(arg)) {
      const value = argv[++i]
      if (value === undefined) throw new Error(`${arg} requires a value`)
      const key = { "--stage": "stage", "--evidence": "evidence", "--screenshot": "screenshot", "--server": "server", "--password": "password", "--timeout-ms": "timeoutMs" }[arg]
      opts[key] = arg === "--timeout-ms" ? Number(value) : value
      if (arg === "--timeout-ms" && (!Number.isFinite(opts.timeoutMs) || opts.timeoutMs <= 0)) {
        throw new Error("--timeout-ms must be a positive number")
      }
    } else {
      throw new Error(`unknown argument: ${arg}`)
    }
  }
  return opts
}

function serveFile(req, res, file) {
  const type = MIME[extname(file).toLowerCase()] || "application/octet-stream"
  let target = file
  let encoding
  const br = file + ".br"
  if (/\bbr\b/.test(req.headers["accept-encoding"] || "") && existsSync(br)) {
    target = br
    encoding = "br"
  }
  const headers = {
    "content-type": type,
    "content-length": statSync(target).size,
    "cache-control": "no-cache",
    "accept-ranges": "bytes",
  }
  if (encoding) headers["content-encoding"] = encoding
  if (req.method === "HEAD") {
    res.writeHead(200, headers)
    res.end()
    return
  }
  res.writeHead(200, headers)
  createReadStream(target).pipe(res)
}

export function createStaticServer(rootDir) {
  const root = resolve(rootDir)
  const server = createHttpServer((req, res) => {
    try {
      const url = new URL(req.url || "/", "http://127.0.0.1")
      if (req.method === "POST" && url.pathname === "/diag") {
        res.writeHead(204)
        res.end()
        return
      }
      if (url.pathname === "/favicon.ico") {
        res.writeHead(204)
        res.end()
        return
      }
      if (req.method !== "GET" && req.method !== "HEAD") {
        res.writeHead(405)
        res.end()
        return
      }
      let pathname
      try {
        pathname = decodeURIComponent(url.pathname)
      } catch {
        res.writeHead(400)
        res.end("bad path")
        return
      }
      let file = resolve(root, "." + pathname)
      if (file !== root && !file.startsWith(root + sep)) {
        res.writeHead(403)
        res.end()
        return
      }
      if (existsSync(file) && statSync(file).isDirectory()) file = join(file, "index.html")
      if (!existsSync(file) || !statSync(file).isFile()) {
        res.writeHead(404)
        res.end("not found")
        return
      }
      serveFile(req, res, file)
    } catch (error) {
      if (!res.headersSent) res.writeHead(500)
      res.end(String(error && error.message ? error.message : error))
    }
  })
  return new Promise((resolvePromise, rejectPromise) => {
    server.once("error", rejectPromise)
    server.listen(0, "127.0.0.1", () => {
      const address = server.address()
      resolvePromise({ server, origin: `http://127.0.0.1:${address.port}`, port: address.port })
    })
  })
}

function freePort() {
  return new Promise((resolvePromise, rejectPromise) => {
    const probe = createNetServer()
    probe.once("error", rejectPromise)
    probe.listen(0, "127.0.0.1", () => {
      const { port } = probe.address()
      probe.close(() => resolvePromise(port))
    })
  })
}

function killProc(proc) {
  if (!proc || proc.exitCode !== null || proc.killed) return
  try {
    proc.kill("SIGTERM")
  } catch {}
  const killer = setTimeout(() => {
    try {
      proc.kill("SIGKILL")
    } catch {}
  }, 3000)
  killer.unref()
}

function opencodeBinCandidates() {
  const nm = join(PKG_DIR, "node_modules", "@opencode", "cli", "bin")
  return [join(nm, "opencode.exe"), join(nm, "opencode")]
}

export function opencodeCliVersion() {
  try {
    const pkg = JSON.parse(readFileSync(join(PKG_DIR, "node_modules", "@opencode", "cli", "package.json"), "utf8"))
    return typeof pkg.version === "string" ? pkg.version : null
  } catch {
    return null
  }
}

export function resolveOpencodeBin() {
  if (process.env.OPENCODE_BIN && existsSync(process.env.OPENCODE_BIN)) return process.env.OPENCODE_BIN
  for (const candidate of opencodeBinCandidates()) {
    if (existsSync(candidate)) return candidate
  }
  const postinstall = join(PKG_DIR, "node_modules", "@opencode", "cli", "postinstall.mjs")
  if (existsSync(postinstall)) {
    const ran = spawnSync(process.execPath, [postinstall], { cwd: PKG_DIR, stdio: "pipe", encoding: "utf8" })
    if (ran.status === 0) {
      for (const candidate of opencodeBinCandidates()) {
        if (existsSync(candidate)) return candidate
      }
    }
  }
  throw new Error(
    "@opencode/cli binary not found; run `npm ci` in scripts/rune-web (postinstall must be allowed) or set OPENCODE_BIN"
  )
}

export function startOpencodeServer({ port, corsOrigin, cwd, timeoutMs = 60000 }) {
  const bin = resolveOpencodeBin()
  return new Promise((resolvePromise, rejectPromise) => {
    const proc = spawn(bin, ["serve", "--hostname", "127.0.0.1", "--port", String(port), "--cors", corsOrigin], {
      cwd,
      env: process.env,
      stdio: ["ignore", "pipe", "pipe"],
      windowsHide: true,
    })
    let buffered = ""
    let serverUrl = null
    let password = null
    let settled = false
    const tail = () => buffered.split("\n").slice(-15).join("\n")
    const timer = setTimeout(() => {
      killProc(proc)
      finish(
        rejectPromise,
        new Error(
          `opencode serve did not report url+password within ${timeoutMs}ms\noutput (redacted):\n${redact(tail().replace(/server password \S+/g, "server password ***"), password)}`
        )
      )
    }, timeoutMs)
    function finish(fn, value) {
      if (settled) return
      settled = true
      clearTimeout(timer)
      fn(value)
    }
    const onChunk = (chunk) => {
      buffered += chunk.toString("utf8")
      if (!serverUrl) {
        const match = buffered.match(/server listening on (https?:\/\/[^\s]+)/)
        if (match) serverUrl = match[1].replace(/\/+$/, "")
      }
      if (!password) {
        const match = buffered.match(/server password ([^\s]+)/)
        if (match) password = match[1]
      }
      if (serverUrl && password) {
        finish(resolvePromise, { proc, bin, serverUrl, password, log: buffered })
      }
    }
    proc.stdout?.on("data", onChunk)
    proc.stderr?.on("data", onChunk)
    proc.once("error", (error) => finish(rejectPromise, new Error(`failed to start opencode: ${error.message}`)))
    proc.once("exit", (code) => {
      if (!settled) {
        const masked = tail().replace(/server password \S+/g, "server password ***")
        finish(rejectPromise, new Error(`opencode serve exited early (code ${code})\noutput (redacted):\n${masked}`))
      }
    })
  })
}

function redact(text, password) {
  if (!password) return String(text)
  return String(text).split(password).join("***")
}

async function fetchServerInfo(serverUrl, password) {
  try {
    const headers = {}
    if (password) headers.authorization = `Basic ${Buffer.from(`opencode:${password}`).toString("base64")}`
    const res = await fetch(`${serverUrl}/api/info`, { headers, signal: AbortSignal.timeout(10000) })
    let version = null
    try {
      const body = await res.json()
      version = body && typeof body.version === "string" ? body.version : null
    } catch {}
    return { httpStatus: res.status, version }
  } catch (error) {
    return { httpStatus: null, version: null, error: String(error && error.message ? error.message : error) }
  }
}

const PRESENTED_FN = () =>
  globalThis.__runeVerify?.presented === true || performance.getEntriesByName("web.first.presented").length > 0

export async function runBrowserCheck({ staticOrigin, serverUrl, password, cpuFirst, timeoutMs, screenshotPath }) {
  const { chromium } = await import("playwright")
  const executablePath = process.env.RUNE_CHROMIUM || process.env.CHROMIUM_PATH || undefined
  // chromium-headless-shell 159 kills the renderer when the page's warming workers trap;
  // the full Chromium build runs them like Chrome does.
  const browser = await chromium.launch({
    headless: true,
    channel: executablePath ? undefined : "chromium",
    executablePath,
    args: ["--enable-unsafe-webgpu", "--enable-unsafe-swiftshader"],
  })
  const context = await browser.newContext({ viewport: { width: 1280, height: 800 } })
  const initLines = [
    "globalThis.__runeVerify = { presented: false }",
    "document.addEventListener('runepresent', () => { globalThis.__runeVerify.presented = true })",
  ]
  if (cpuFirst) initLines.push("globalThis.RUNE_CPU_FIRST = 'only'")
  await context.addInitScript(initLines.join("\n"))
  const page = await context.newPage()
  const errors = []
  page.on("pageerror", (error) => errors.push(`pageerror: ${error.message}`))
  page.on("console", (msg) => {
    if (msg.type() === "error") errors.push(`console.error: ${msg.text()}`)
  })
  try {
    const target = new URL("/", staticOrigin)
    target.searchParams.set("server", serverUrl)
    if (password) target.searchParams.set("password", password)
    await page.goto(target.toString(), { waitUntil: "domcontentloaded", timeout: timeoutMs })
    const presented = await page
      .waitForFunction(PRESENTED_FN, undefined, { timeout: timeoutMs, polling: 100 })
      .then(() => true)
      .catch(() => false)
    await new Promise((resolvePromise) => setTimeout(resolvePromise, 2000))
    const marks = await page.evaluate(() =>
      performance
        .getEntriesByType("mark")
        .filter((mark) => mark.name.startsWith("web."))
        .map((mark) => ({ name: mark.name, startTime: Math.round(mark.startTime * 100) / 100 }))
    )
    const userAgent = await page.evaluate(() => navigator.userAgent)
    if (screenshotPath) {
      mkdirSync(dirname(resolve(screenshotPath)), { recursive: true })
      await page.screenshot({ path: screenshotPath })
    }
    return { presented, marks, userAgent, errors, executablePath: executablePath || "playwright-chromium" }
  } finally {
    await browser.close().catch(() => {})
  }
}

async function main() {
  const opts = parseArgs(process.argv.slice(2))
  if (opts.help) {
    console.log(USAGE)
    process.exit(0)
  }
  const stageDir = resolve(opts.stage || process.env.RUNE_WEB_STAGE || DEFAULT_STAGING_DIR)
  if (!existsSync(stageDir)) throw new Error(`staging dir not found: ${stageDir} (run build.mjs first)`)

  const mismatches = manifestMismatches(stageDir)
  if (mismatches.length) {
    for (const m of mismatches) {
      console.error(
        `manifest mismatch: ${m.path} sha256 expected=${m.expected} actual=${m.actual} bytes expected=${m.bytesExpected} actual=${m.bytesActual}`
      )
    }
    throw new Error(`staging failed manifest verification (${mismatches.length} file(s) differ from opencode-build.json)`)
  }
  const manifest = readBuildManifest(stageDir)

  const staticSite = await createStaticServer(stageDir)
  const staticOrigin = staticSite.origin
  console.log(`static server: ${staticOrigin} (serving ${stageDir})`)

  let spawned = null
  let serverUrl = opts.server ? opts.server.replace(/\/+$/, "") : null
  let password = opts.password || process.env.RUNE_WEB_PASSWORD || null
  let tempCwd = null
  let exitCode = 1
  try {
    if (!serverUrl) {
      tempCwd = mkdtempSync(join(tmpdir(), "rune-verify-"))
      const port = await freePort()
      spawned = await startOpencodeServer({ port, corsOrigin: staticOrigin, cwd: tempCwd })
      serverUrl = spawned.serverUrl
      password = spawned.password
      console.log(`opencode server: ${serverUrl} (spawned @opencode/cli ${opencodeCliVersion() || "unknown"}, pid ${spawned.proc.pid})`)
    } else {
      console.log(`opencode server: ${serverUrl} (external)`)
    }

    const result = await runBrowserCheck({
      staticOrigin,
      serverUrl,
      password,
      cpuFirst: opts.cpuFirst,
      timeoutMs: opts.timeoutMs,
      screenshotPath: opts.screenshot ? resolve(opts.screenshot) : null,
    })

    const serverInfo = await fetchServerInfo(serverUrl, password)
    const firstPresented = result.marks.find((mark) => mark.name === "web.first.presented")
    const evidence = {
      schema: 1,
      verifiedAt: new Date().toISOString(),
      stage: {
        dir: stageDir,
        upstream: manifest.upstream || null,
        builtAt: manifest.builtAt || null,
        totalBytes: manifest.totalBytes ?? null,
        fileCount: Array.isArray(manifest.files) ? manifest.files.length : null,
      },
      server: {
        mode: spawned ? "spawned" : "external",
        url: serverUrl,
        cliVersion: spawned ? opencodeCliVersion() : null,
        apiInfo: serverInfo,
      },
      browser: {
        engine: "chromium",
        executablePath: result.executablePath,
        userAgent: result.userAgent,
        cpuFirst: opts.cpuFirst,
      },
      result: {
        presented: result.presented,
        firstPresentedMs: firstPresented ? firstPresented.startTime : null,
        marks: result.marks,
        errors: result.errors,
      },
      screenshot: opts.screenshot ? resolve(opts.screenshot) : null,
    }
    const serialized = redact(JSON.stringify(evidence, null, 2), password)
    if (opts.evidence) {
      const evidencePath = resolve(opts.evidence)
      mkdirSync(dirname(evidencePath), { recursive: true })
      writeFileSync(evidencePath, serialized + "\n")
      console.log(`evidence: ${evidencePath}`)
    } else {
      console.log(serialized)
    }

    if (!result.presented) {
      console.error(`FAIL: first frame not presented within ${opts.timeoutMs}ms`)
    } else if (result.errors.length) {
      console.error(`FAIL: page reported ${result.errors.length} error(s):`)
      for (const error of result.errors.slice(0, 10)) console.error(`  ${redact(error, password)}`)
    } else {
      exitCode = 0
      console.log(`first frame: presented${firstPresented ? ` at ${firstPresented.startTime}ms` : ""} (web.first.presented)`)
    }
  } catch (error) {
    const detail = redact(error && error.message ? error.message : String(error), password)
    console.error(`FAIL: ${detail}`)
    if (spawned && spawned.log) {
      const tail = spawned.log.split("\n").slice(-15).join("\n")
      console.error(`opencode serve output (redacted):\n${redact(tail, spawned.password)}`)
    }
  } finally {
    if (spawned) {
      killProc(spawned.proc)
      if (spawned.proc.exitCode === null) {
        await Promise.race([once(spawned.proc, "exit").catch(() => {}), new Promise((r) => setTimeout(r, 3000))])
      }
    }
    staticSite.server.close()
    if (tempCwd) rmSync(tempCwd, { recursive: true, force: true })
  }
  process.exit(exitCode)
}

let invokedAsScript = false
try {
  invokedAsScript = !!process.argv[1] && realpathSync(fileURLToPath(import.meta.url)) === realpathSync(resolve(process.argv[1]))
} catch {}
if (invokedAsScript) {
  main().catch((error) => {
    console.error(`rune-web verify: ${error.message}`)
    process.exit(1)
  })
}
