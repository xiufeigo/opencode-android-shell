#!/usr/bin/env node
// Builds the pinned anomalyco/opencode-rune web bundle (apps/web) into a local
// staging folder and records its identity in opencode-build.json.
//
//   node scripts/rune-web/build.mjs [--stage <dir>] [--cache <dir>]
//                                   [--clone-url <url>] [--dev] [--stage-android]
//
// The upstream checkout lives under _scratch/rune-web/upstream (gitignored via
// /_scratch*/), cloned with --filter=blob:none and checked out at the exact
// commit in upstream-rune.json. A pre-existing checkout that is dirty or not a
// git worktree is rejected, never cleaned. RUNE_WEB_STAGE, RUNE_WEB_CACHE and
// RUNE_WEB_CLONE_URL override the defaults; --clone-url exists for networks
// where github.com is unreachable (the recorded repository stays canonical).
import { spawnSync } from "node:child_process"
import { createHash } from "node:crypto"
import {
  cpSync,
  existsSync,
  mkdirSync,
  readdirSync,
  readFileSync,
  realpathSync,
  rmSync,
  statSync,
  writeFileSync,
} from "node:fs"
import { dirname, join, relative, resolve, sep } from "node:path"
import { fileURLToPath } from "node:url"

const SCRIPT_DIR = dirname(fileURLToPath(import.meta.url))
export const REPO_ROOT = resolve(SCRIPT_DIR, "..", "..")
export const DEFAULT_PIN_PATH = join(REPO_ROOT, "upstream-rune.json")
export const DEFAULT_CACHE_DIR = join(REPO_ROOT, "_scratch", "rune-web", "upstream")
export const DEFAULT_STAGING_DIR = join(REPO_ROOT, "_scratch", "rune-web", "staging")
export const PATCH_DIR = join(REPO_ROOT, "patches", "rune-web")
export const MANIFEST_NAME = "opencode-build.json"

const SAFE_PATH = /^[A-Za-z0-9][A-Za-z0-9._/-]*$/
const FULL_COMMIT = /^[0-9a-f]{40}$/

export class PinError extends Error {}

function isPlainObject(value) {
  return typeof value === "object" && value !== null && !Array.isArray(value)
}

function safeRelPath(value, label) {
  if (typeof value !== "string" || !SAFE_PATH.test(value) || value.includes("..") || value.includes("//")) {
    throw new PinError(`${label}: unsafe path ${JSON.stringify(value)}`)
  }
  return value
}

function exactKeys(obj, keys, label) {
  const actual = Object.keys(obj).sort()
  const expected = [...keys].sort()
  if (actual.length !== expected.length || actual.some((k, i) => k !== expected[i])) {
    throw new PinError(`${label}: keys must be exactly ${expected.join(", ")}`)
  }
}

export function validatePin(doc) {
  if (!isPlainObject(doc)) throw new PinError("pin must be a JSON object")
  exactKeys(doc, ["schema", "repository", "commit", "web"], "pin")
  if (doc.schema !== 1) throw new PinError(`pin.schema must be 1, got ${JSON.stringify(doc.schema)}`)
  if (typeof doc.repository !== "string" || !/^https:\/\/github\.com\/[^/\s]+\/[^/\s]+$/.test(doc.repository)) {
    throw new PinError(`pin.repository must be an https://github.com/<owner>/<repo> URL, got ${JSON.stringify(doc.repository)}`)
  }
  if (typeof doc.commit !== "string" || !FULL_COMMIT.test(doc.commit)) {
    throw new PinError(`pin.commit must be a full lowercase 40-hex SHA, got ${JSON.stringify(doc.commit)}`)
  }
  const web = doc.web
  if (!isPlainObject(web)) throw new PinError("pin.web must be an object")
  exactKeys(web, ["buildScript", "manifest", "requiredFiles", "hashedFiles", "toolchain"], "pin.web")
  safeRelPath(web.buildScript, "pin.web.buildScript")
  if (web.manifest !== MANIFEST_NAME) throw new PinError(`pin.web.manifest must be ${MANIFEST_NAME}`)
  for (const key of ["requiredFiles", "hashedFiles"]) {
    if (!Array.isArray(web[key]) || web[key].length === 0) throw new PinError(`pin.web.${key} must be a non-empty array`)
    for (const entry of web[key]) safeRelPath(entry, `pin.web.${key}`)
    if (new Set(web[key]).size !== web[key].length) throw new PinError(`pin.web.${key} has duplicates`)
  }
  for (const required of ["index.html", "app.js", "app_bg.wasm", "sw.js", "manifest.webmanifest", "i18n/zh.json", "i18n/zht.json"]) {
    if (!web.requiredFiles.includes(required)) throw new PinError(`pin.web.requiredFiles must include ${required}`)
  }
  for (const hashed of web.hashedFiles) {
    safeRelPath(hashed, "pin.web.hashedFiles")
  }
  const tool = web.toolchain
  if (!isPlainObject(tool)) throw new PinError("pin.web.toolchain must be an object")
  exactKeys(tool, ["node", "rust", "wasmBindgen", "wasmTarget", "binaryen", "binaryenWindowsSha256"], "pin.web.toolchain")
  for (const [key, value] of Object.entries(tool)) {
    if (typeof value !== "string" || !value) throw new PinError(`pin.web.toolchain.${key} must be a non-empty string`)
  }
  if (!/^version_\d+(?:\.[a-z])?$/.test(tool.binaryen) || !/^[0-9a-f]{64}$/.test(tool.binaryenWindowsSha256)) {
    throw new PinError("pin.web.toolchain requires a Binaryen release and Windows SHA-256")
  }
  return doc
}

export function loadPin(path = DEFAULT_PIN_PATH) {
  if (!existsSync(path)) throw new PinError(`pin file not found: ${path}`)
  let doc
  try {
    doc = JSON.parse(readFileSync(path, "utf8"))
  } catch (error) {
    throw new PinError(`pin file is not valid JSON: ${path} (${error.message})`)
  }
  return validatePin(doc)
}

export function runGit(args, { cwd } = {}) {
  const result = spawnSync("git", args, { cwd, encoding: "utf8" })
  if (result.error) throw new Error(`git ${args[0]} failed to start: ${result.error.message}`)
  if (result.status !== 0) {
    throw new Error(`git ${args.join(" ")} failed (${result.status}): ${(result.stderr || result.stdout || "").trim()}`)
  }
  return (result.stdout || "").trim()
}

export function checkoutState(dir) {
  const head = runGit(["-C", dir, "rev-parse", "HEAD"])
  const dirty = runGit(["-C", dir, "status", "--porcelain"])
  return { head, dirty: dirty.length > 0 }
}

function checkoutCommit(dir, commit) {
  let lastError
  for (let attempt = 1; attempt <= 2; attempt++) {
    try {
      runGit(["-C", dir, "checkout", "-f", commit])
      return
    } catch (error) {
      lastError = error
    }
  }
  throw lastError
}

export function ensurePinnedCheckout({ dir, cloneUrl, commit }) {
  const dotGit = join(dir, ".git")
  if (!existsSync(dotGit)) {
    if (existsSync(dir) && readdirSync(dir).length > 0) {
      throw new Error(`refusing to reuse ${dir}: it exists but is not a git checkout`)
    }
    mkdirSync(dirname(dir), { recursive: true })
    runGit(["clone", "--filter=blob:none", "--no-checkout", cloneUrl, dir])
    checkoutCommit(dir, commit)
  } else {
    let state
    try {
      state = checkoutState(dir)
    } catch {
      throw new Error(`refusing to reuse ${dir}: .git exists but the checkout cannot be read`)
    }
    if (state.dirty) {
      throw new Error(`refusing to reuse ${dir}: checkout is dirty; clean it or remove the directory`)
    }
    if (state.head !== commit) {
      try {
        checkoutCommit(dir, commit)
      } catch {
        runGit(["-C", dir, "fetch", "--no-tags", cloneUrl, commit])
        checkoutCommit(dir, commit)
      }
    }
  }
  const state = checkoutState(dir)
  if (state.head !== commit) throw new Error(`checkout at ${dir} is at ${state.head}, expected ${commit}`)
  if (state.dirty) throw new Error(`checkout at ${dir} is dirty after checkout`)
  return dir
}

export function patchFiles(dir = PATCH_DIR) {
  if (!existsSync(dir)) return []
  return readdirSync(dir)
    .filter((name) => name.endsWith(".patch"))
    .sort((a, b) => a.localeCompare(b))
    .map((name) => join(dir, name))
}

function reversePatchSeries(dir, applied) {
  const failures = []
  for (const patch of [...applied].reverse()) {
    const whitespace = process.platform === "win32" ? ["--ignore-whitespace"] : []
    const result = spawnSync("git", ["-C", dir, "apply", "-R", ...whitespace, patch], { encoding: "utf8" })
    if (result.status !== 0) failures.push(`${patch}: ${(result.stderr || result.stdout || "").trim()}`)
  }
  if (failures.length) throw new Error(`failed to restore pristine upstream checkout after patching: ${failures.join("; ")}`)
}

export function applyPatchSeries(dir, patches = patchFiles()) {
  const applied = []
  try {
    for (const patch of patches) {
      const whitespace = process.platform === "win32" ? ["--ignore-whitespace"] : []
      runGit(["-C", dir, "apply", "--check", ...whitespace, patch])
      runGit(["-C", dir, "apply", ...whitespace, patch])
      applied.push(patch)
    }
  } catch (error) {
    reversePatchSeries(dir, applied)
    throw error
  }
  return applied
}

export function listFilesRecursive(dir, base = dir) {
  const out = []
  for (const entry of readdirSync(dir, { withFileTypes: true }).sort((a, b) => a.name.localeCompare(b.name))) {
    const full = join(dir, entry.name)
    if (entry.isDirectory()) out.push(...listFilesRecursive(full, base))
    else if (entry.isFile()) out.push(relative(base, full).split(sep).join("/"))
  }
  return out
}

export function sha256File(path) {
  return createHash("sha256").update(readFileSync(path)).digest("hex")
}

export function missingRequiredFiles(stagingDir, requiredFiles) {
  return requiredFiles.filter((rel) => {
    const full = join(stagingDir, ...rel.split("/"))
    return !existsSync(full) || !statSync(full).isFile()
  })
}

export function buildFileEntries(stagingDir) {
  return listFilesRecursive(stagingDir)
    .filter((rel) => rel !== MANIFEST_NAME)
    .map((rel) => {
      const full = join(stagingDir, ...rel.split("/"))
      const bytes = statSync(full).size
      return { path: rel, bytes, sha256: sha256File(full) }
    })
    .sort((a, b) => (a.path < b.path ? -1 : a.path > b.path ? 1 : 0))
}

export function writeBuildManifest(stagingDir, pin) {
  const files = buildFileEntries(stagingDir)
  const manifest = {
    schema: 1,
    upstream: { repository: pin.repository, commit: pin.commit },
    builtAt: new Date().toISOString(),
    totalBytes: files.reduce((sum, f) => sum + f.bytes, 0),
    files,
  }
  writeFileSync(join(stagingDir, MANIFEST_NAME), JSON.stringify(manifest, null, 2) + "\n")
  return manifest
}

export function manifestPath(stagingDir) {
  return join(stagingDir, MANIFEST_NAME)
}

export function readBuildManifest(stagingDir) {
  const path = manifestPath(stagingDir)
  if (!existsSync(path)) throw new Error(`manifest missing: ${path} (run build.mjs first)`)
  const manifest = JSON.parse(readFileSync(path, "utf8"))
  if (manifest.schema !== 1 || !Array.isArray(manifest.files)) {
    throw new Error(`manifest ${path} has unsupported schema`)
  }
  return manifest
}

export function manifestMismatches(stagingDir) {
  const manifest = readBuildManifest(stagingDir)
  const mismatches = []
  for (const entry of manifest.files) {
    const full = join(stagingDir, ...entry.path.split("/"))
    if (!existsSync(full)) {
      mismatches.push({ path: entry.path, expected: entry.sha256, actual: null, bytesExpected: entry.bytes, bytesActual: null })
      continue
    }
    const bytes = statSync(full).size
    const sha256 = sha256File(full)
    if (sha256 !== entry.sha256 || bytes !== entry.bytes) {
      mismatches.push({ path: entry.path, expected: entry.sha256, actual: sha256, bytesExpected: entry.bytes, bytesActual: bytes })
    }
  }
  return mismatches
}

function parseArgs(argv) {
  const opts = { dev: false, stageAndroid: false }
  for (let i = 0; i < argv.length; i++) {
    const arg = argv[i]
    if (arg === "--dev") opts.dev = true
    else if (arg === "--stage-android") opts.stageAndroid = true
    else if (arg === "--help" || arg === "-h") opts.help = true
    else if (["--stage", "--cache", "--clone-url"].includes(arg)) {
      const value = argv[++i]
      if (!value) throw new Error(`${arg} requires a value`)
      opts[{ "--stage": "stage", "--cache": "cache", "--clone-url": "cloneUrl" }[arg]] = value
    } else {
      throw new Error(`unknown argument: ${arg}`)
    }
  }
  return opts
}

const USAGE = `usage: node scripts/rune-web/build.mjs [options]
  --stage <dir>       staging output (env RUNE_WEB_STAGE; default ${DEFAULT_STAGING_DIR})
  --cache <dir>       upstream checkout cache (env RUNE_WEB_CACHE; default ${DEFAULT_CACHE_DIR})
  --clone-url <url>   clone source override (env RUNE_WEB_CLONE_URL; default pin.repository)
  --dev               pass -Dev to web.ps1 (debug wasm build)
  --stage-android     copy the staged bundle into webapp/src/main/assets/www/ui
  -h, --help          show this help
`

function copyStagingToAndroidAssets(stagingDir) {
  const target = join(REPO_ROOT, "webapp", "src", "main", "assets", "www", "ui")
  if (!existsSync(target)) throw new Error(`android assets dir missing: ${target}`)
  for (const entry of readdirSync(target)) rmSync(join(target, entry), { recursive: true, force: true })
  mkdirSync(target, { recursive: true })
  for (const entry of readdirSync(stagingDir)) {
    cpSync(join(stagingDir, entry), join(target, entry), { recursive: true })
  }
  console.log(`staged android assets: ${target}`)
}

function rustLlvmAr(cwd) {
  if (process.env.AR) return null
  const rustc = spawnSync("rustc", ["--print", "sysroot"], { cwd, encoding: "utf8" })
  if (rustc.status !== 0) return null
  const rustlib = join(rustc.stdout.trim(), "lib", "rustlib")
  if (!existsSync(rustlib)) return null
  const name = process.platform === "win32" ? "llvm-ar.exe" : "llvm-ar"
  for (const target of readdirSync(rustlib)) {
    const candidate = join(rustlib, target, "bin", name)
    if (existsSync(candidate)) return candidate
  }
  return null
}

function buildEnvironment(cacheDir) {
  const env = { ...process.env }
  // The Codex/Windows sandbox cannot write MSVC lib.exe's scratch response file in the normal
  // temp directory. llvm-ar (rustup's llvm-tools component) archives the same objects without
  // that scratch file; use it only when the caller has not chosen an archiver.
  const ar = rustLlvmAr(cacheDir)
  if (ar) env.AR = ar
  return env
}

function main() {
  const opts = parseArgs(process.argv.slice(2))
  if (opts.help) {
    console.log(USAGE)
    return
  }
  const pin = loadPin()
  const nodeMajor = Number(process.versions.node.split(".")[0])
  if (nodeMajor < 18) throw new Error(`build.mjs needs Node 18+ (running ${process.version})`)

  const cacheDir = resolve(opts.cache || process.env.RUNE_WEB_CACHE || DEFAULT_CACHE_DIR)
  const stagingDir = resolve(opts.stage || process.env.RUNE_WEB_STAGE || DEFAULT_STAGING_DIR)
  const cloneUrl = opts.cloneUrl || process.env.RUNE_WEB_CLONE_URL || pin.repository

  ensurePinnedCheckout({ dir: cacheDir, cloneUrl, commit: pin.commit })
  console.log(`upstream checkout: ${cacheDir} @ ${pin.commit}`)

  const buildScript = join(cacheDir, ...pin.web.buildScript.split("/"))
  if (!existsSync(buildScript)) throw new Error(`upstream build script missing: ${buildScript}`)
  const pwsh = process.platform === "win32" ? "pwsh.exe" : "pwsh"
  const args = [buildScript, "-NoServe", "-Out", stagingDir]
  if (opts.dev) args.push("-Dev")
  mkdirSync(dirname(stagingDir), { recursive: true })
  const patches = patchFiles()
  let applied = []
  let built
  try {
    applied = applyPatchSeries(cacheDir, patches)
    if (applied.length) console.log(`applied ${applied.length} rune-web patch(es) from ${PATCH_DIR}`)
    built = spawnSync(pwsh, args, { cwd: cacheDir, stdio: "inherit", env: buildEnvironment(cacheDir) })
  } finally {
    reversePatchSeries(cacheDir, applied)
  }
  if (built?.error) throw new Error(`failed to start pwsh: ${built.error.message}`)
  if (built?.status !== 0) throw new Error(`upstream web build failed (${built?.status ?? "not started"})`)

  const missing = missingRequiredFiles(stagingDir, pin.web.requiredFiles)
  if (missing.length) {
    throw new Error(`staging is missing required files: ${missing.join(", ")}`)
  }
  const manifest = writeBuildManifest(stagingDir, pin)
  if (opts.stageAndroid) copyStagingToAndroidAssets(stagingDir)

  const wasmEntry = manifest.files.find((f) => f.path === "app_bg.wasm")
  console.log(`pinned commit: ${pin.commit}`)
  console.log(`staging: ${stagingDir}`)
  console.log(`app_bg.wasm: ${wasmEntry ? wasmEntry.bytes : "?"} bytes`)
  console.log(`manifest: ${manifestPath(stagingDir)} (${manifest.files.length} files, ${manifest.totalBytes} bytes)`)
}

let invokedAsScript = false
try {
  invokedAsScript = !!process.argv[1] && realpathSync(resolve(process.argv[1])) === realpathSync(fileURLToPath(import.meta.url))
} catch {}
if (invokedAsScript) {
  try {
    main()
  } catch (error) {
    console.error(`rune-web build: ${error.message}`)
    process.exit(1)
  }
}
