#!/usr/bin/env node
// Builds the remote-only native Android Rust cdylib (`libopencode_android.so` from
// apps/android) for anomalyco/opencode-rune, stages alert sounds, verifies ELF/TLS
// mux invariants, and writes a reusable bundle below _scratch/rune-android.
//
//   node scripts/rune-android/build.mjs [--abis arm64-v8a,x86_64]
//                                       [--profile release-android]
//                                       [--skip-checkout] [--apk]
import { spawnSync } from "node:child_process"
import { createHash } from "node:crypto"
import {
  closeSync,
  copyFileSync,
  existsSync,
  mkdirSync,
  openSync,
  readdirSync,
  readFileSync,
  readSync,
  realpathSync,
  rmSync,
  statSync,
  writeFileSync,
} from "node:fs"
import { homedir } from "node:os"
import { basename, dirname, join, resolve } from "node:path"
import { fileURLToPath } from "node:url"

const SCRIPT_DIR = dirname(fileURLToPath(import.meta.url))
export const REPO_ROOT = resolve(SCRIPT_DIR, "..", "..")
export const NATIVEAPP_DIR = join(REPO_ROOT, "nativeapp")
export const DEFAULT_PIN_PATH = join(NATIVEAPP_DIR, "upstream-rune-android.json")
export const DEFAULT_CACHE_DIR = join(REPO_ROOT, "_scratch", "rune-android", "upstream")
export const DEFAULT_TARGET_DIR = join(REPO_ROOT, "_scratch", "rune-android", "target")
export const BUNDLE_DIR = join(REPO_ROOT, "_scratch", "rune-android", "bundle")
export const DEFAULT_STAGING_SOUNDS_DIR = join(BUNDLE_DIR, "sounds")
export const PATCH_DIR = join(REPO_ROOT, "patches", "rune-android")
export const JNILIBS_DIR = join(BUNDLE_DIR, "jniLibs")
export const MANIFEST_PATH = join(BUNDLE_DIR, "opencode-android-build.json")
export const LIB_NAME = "libopencode_android.so"
export const ANDROID_API = 26

export const ABI_SPECS = Object.freeze({
  "arm64-v8a": {
    abi: "arm64-v8a",
    rustTarget: "aarch64-linux-android",
    clangTriple: "aarch64-linux-android",
    elfMachine: "AArch64",
  },
  x86_64: {
    abi: "x86_64",
    rustTarget: "x86_64-linux-android",
    clangTriple: "x86_64-linux-android",
    elfMachine: "Advanced Micro Devices X86-64",
  },
})

const FULL_COMMIT = /^[0-9a-f]{40}$/

export class PinError extends Error {}

function isPlainObject(value) {
  return typeof value === "object" && value !== null && !Array.isArray(value)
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
  exactKeys(doc, ["schema", "repository", "tag", "version", "commitsAhead", "commit"], "pin")
  if (doc.schema !== 1) throw new PinError(`pin.schema must be 1, got ${JSON.stringify(doc.schema)}`)
  if (typeof doc.repository !== "string" || !/^https:\/\/github\.com\/[^/\s]+\/[^/\s]+$/.test(doc.repository)) {
    throw new PinError(`pin.repository must be an https://github.com/<owner>/<repo> URL, got ${JSON.stringify(doc.repository)}`)
  }
  for (const key of ["tag", "version"]) {
    if (typeof doc[key] !== "string" || !doc[key].trim()) {
      throw new PinError(`pin.${key} must be a non-empty string`)
    }
  }
  if (!Number.isInteger(doc.commitsAhead) || doc.commitsAhead < 0) {
    throw new PinError(`pin.commitsAhead must be a non-negative integer, got ${JSON.stringify(doc.commitsAhead)}`)
  }
  if (typeof doc.commit !== "string" || !FULL_COMMIT.test(doc.commit)) {
    throw new PinError(`pin.commit must be a full lowercase 40-hex SHA, got ${JSON.stringify(doc.commit)}`)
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

export function deriveVersionInfo(pin) {
  const version = pin.version.trim()
  const commitsAhead = pin.commitsAhead
  const versionName = commitsAhead > 0 ? `${version}+${commitsAhead}.g${pin.commit.slice(0, 8)}` : version
  const devMatch = /^0\.0\.0-dev-(\d+)$/.exec(version)
  if (devMatch) {
    const devNum = Number(devMatch[1])
    return {
      versionName,
      versionCode: devNum * 100 + Math.min(99, Math.max(0, commitsAhead)),
    }
  }
  const semverMatch = /^(\d+)\.(\d+)\.(\d+)(?:[-+].*)?$/.exec(version)
  if (semverMatch) {
    const [, maj, min, pat] = semverMatch.map(Number)
    return {
      versionName,
      versionCode: 1_000_000 + maj * 10_000 + min * 100 + pat,
    }
  }
  throw new PinError(`unsupported upstream version format: ${version}`)
}

export function resolveAbiSpec(csv = "arm64-v8a,x86_64") {
  const parts = String(csv)
    .split(",")
    .map((s) => s.trim())
    .filter(Boolean)
  if (!parts.length) throw new Error("at least one Android ABI must be specified")
  const seen = new Set()
  const out = []
  for (const abi of parts) {
    const spec = ABI_SPECS[abi]
    if (!Object.hasOwn(ABI_SPECS, abi)) {
      throw new Error(`unsupported Android ABI "${abi}" (expected one of: ${Object.keys(ABI_SPECS).join(", ")})`)
    }
    if (!seen.has(abi)) {
      seen.add(abi)
      out.push(spec)
    }
  }
  return out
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

export function ensurePinnedCheckout({ dir, cloneUrl, commit }) {
  const dotGit = join(dir, ".git")
  if (!existsSync(dotGit)) {
    if (existsSync(dir) && readdirSync(dir).length > 0) {
      throw new Error(`refusing to reuse ${dir}: it exists but is not a git checkout`)
    }
    mkdirSync(dirname(dir), { recursive: true })
    runGit(["clone", "--filter=blob:none", "--no-checkout", cloneUrl, dir])
    runGit(["-C", dir, "checkout", "-f", commit])
  } else {
    let state
    try {
      state = checkoutState(dir)
    } catch {
      throw new Error(`refusing to reuse ${dir}: .git exists but the checkout cannot be read`)
    }
    if (state.dirty) {
      throw new Error(`refusing to reuse ${dir}: checkout is dirty; clean it, remove it, or pass --skip-checkout`)
    }
    if (state.head !== commit) {
      try {
        runGit(["-C", dir, "checkout", "-f", commit])
      } catch {
        runGit(["-C", dir, "fetch", "--no-tags", cloneUrl, commit])
        runGit(["-C", dir, "checkout", "-f", commit])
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
    const result = spawnSync("git", ["-C", dir, "apply", "-R", patch], { encoding: "utf8" })
    if (result.status !== 0) failures.push(`${patch}: ${(result.stderr || result.stdout || "").trim()}`)
  }
  if (failures.length) throw new Error(`failed to restore upstream checkout after patching: ${failures.join("; ")}`)
}

export function applyPatchSeries(dir, patches = patchFiles()) {
  const applied = []
  try {
    for (const patch of patches) {
      runGit(["-C", dir, "apply", "--check", patch])
      runGit(["-C", dir, "apply", patch])
      applied.push(patch)
    }
  } catch (error) {
    reversePatchSeries(dir, applied)
    throw error
  }
  return applied
}

export function sha256File(path) {
  const hash = createHash("sha256")
  const buffer = Buffer.allocUnsafe(1024 * 1024)
  const fd = openSync(path, "r")
  try {
    let count
    while ((count = readSync(fd, buffer)) > 0) hash.update(buffer.subarray(0, count))
    return hash.digest("hex")
  } finally {
    closeSync(fd)
  }
}

export function parseArgs(argv) {
  const opts = {
    abis: "arm64-v8a,x86_64",
    profile: "release-android",
    skipCheckout: false,
    apk: false,
    universal: false,
    strip: true,
  }
  for (let i = 0; i < argv.length; i++) {
    const arg = argv[i]
    if (arg === "--verify") opts.verify = true
    else if (arg === "--skip-checkout") opts.skipCheckout = true
    else if (arg === "--apk") opts.apk = true
    else if (arg === "--universal") opts.universal = true
    else if (arg === "--no-strip") opts.strip = false
    else if (arg === "--help" || arg === "-h") opts.help = true
    else if (["--abis", "--profile", "--cache", "--target-dir", "--ndk", "--rust", "--clone-url"].includes(arg)) {
      const value = argv[++i]
      if (!value) throw new Error(`${arg} requires a value`)
      const map = {
        "--abis": "abis",
        "--profile": "profile",
        "--cache": "cache",
        "--target-dir": "targetDir",
        "--ndk": "ndk",
        "--rust": "rust",
        "--clone-url": "cloneUrl",
      }
      opts[map[arg]] = value
    } else {
      throw new Error(`unknown argument: ${arg}`)
    }
  }
  return opts
}

const USAGE = `usage: node scripts/rune-android/build.mjs [options]
  --abis <csv>         comma-separated ABIs (default: arm64-v8a,x86_64)
  --profile <name>     cargo profile (default: release-android; "dev" uses debug)
  --verify             validate the native bundle without an NDK or Rust toolchain
  --cache <dir>        upstream checkout (env RUNE_ANDROID_CACHE; default ${DEFAULT_CACHE_DIR})
  --target-dir <dir>   cargo target dir (env CARGO_TARGET_DIR; default ${DEFAULT_TARGET_DIR})
  --ndk <dir>          Android NDK root (default: auto-detect from SDK / env)
  --rust <toolchain>   rustup toolchain override (e.g. 1.99.1)
  --clone-url <url>    git clone URL override (env RUNE_ANDROID_CLONE_URL)
  --skip-checkout      build directly in existing --cache without checkout/patch/reverse
  --no-strip           skip llvm-strip on output .so files
  --apk                also run Gradle :nativeapp:assembleRelease after building .so files
  --universal          when combined with --apk, build universal APK instead of ABI splits
  -h, --help           show this help
`

function ndkHostTag() {
  if (process.platform === "win32") return "windows-x86_64"
  if (process.platform === "darwin") {
    return process.arch === "arm64" ? "darwin-arm64" : "darwin-x86_64"
  }
  return "linux-x86_64"
}

export function findNdkBinDir(explicitNdk) {
  const candidates = []
  for (const direct of [explicitNdk, process.env.ANDROID_NDK_HOME, process.env.ANDROID_NDK_ROOT]) {
    if (direct) candidates.push(resolve(direct))
  }
  const sdkRoots = [
    process.env.ANDROID_SDK_ROOT,
    process.env.ANDROID_HOME,
    process.env.LOCALAPPDATA ? join(process.env.LOCALAPPDATA, "Android", "Sdk") : null,
    join(homedir(), "Android", "Sdk"),
    join(homedir(), "Library", "Android", "sdk"),
  ].filter(Boolean)

  for (const sdk of sdkRoots) {
    const ndkParent = join(sdk, "ndk")
    if (!existsSync(ndkParent)) continue
    const versions = readdirSync(ndkParent).sort((a, b) => b.localeCompare(a, undefined, { numeric: true }))
    for (const ver of versions) candidates.push(join(ndkParent, ver))
  }

  const hostCandidates = ndkHostTag() === "darwin-arm64"
    ? ["darwin-arm64", "darwin-x86_64"]
    : [ndkHostTag()]

  for (const ndkDir of candidates) {
    for (const hostTag of hostCandidates) {
      const bin = join(ndkDir, "toolchains", "llvm", "prebuilt", hostTag, "bin")
      if (existsSync(bin)) return bin
    }
  }
  throw new Error("Android NDK LLVM bin directory not found (pass --ndk or set ANDROID_NDK_HOME / ANDROID_SDK_ROOT)")
}

function resolveToolchainSpec(cacheDir, explicit) {
  if (explicit) return explicit
  const file = join(cacheDir, "rust-toolchain.toml")
  if (existsSync(file)) {
    const text = readFileSync(file, "utf8")
    const match = /channel\s*=\s*"([^"]+)"/.exec(text)
    if (match?.[1]) {
      const probe = spawnSync("rustup", ["run", match[1], "rustc", "--version"], { encoding: "utf8" })
      if (probe.status === 0) return match[1]
    }
  }
  return null
}

function cargoPrefix(toolchain) {
  return toolchain ? [`+${toolchain}`] : []
}

function ndkTool(binDir, baseName) {
  const ext = process.platform === "win32" ? ".exe" : ""
  const candidate = join(binDir, `${baseName}${ext}`)
  if (!existsSync(candidate)) throw new Error(`NDK tool missing: ${candidate}`)
  return candidate
}

function ndkBuildEnv(baseEnv, ndkBinDir, spec, targetDir, versionName) {
  const env = { ...baseEnv }
  const targetUnder = spec.rustTarget.replace(/-/g, "_")
  const targetUpper = targetUnder.toUpperCase()
  const arTool = ndkTool(ndkBinDir, "llvm-ar")

  if (process.platform === "win32") {
    const tmpDir = join(targetDir, ".tmp")
    mkdirSync(tmpDir, { recursive: true })
    for (const key of Object.keys(env)) {
      if (/^(temp|tmp|tmpdir)$/i.test(key)) delete env[key]
    }
    env.TEMP = tmpDir
    env.TMP = tmpDir
    env.TMPDIR = tmpDir
    const clang = ndkTool(ndkBinDir, "clang")
    const clangxx = ndkTool(ndkBinDir, "clang++")
    const linkerCmd = join(ndkBinDir, `${spec.clangTriple}${ANDROID_API}-clang.cmd`)
    if (!existsSync(linkerCmd)) throw new Error(`NDK linker missing: ${linkerCmd}`)
    env[`CC_${targetUnder}`] = clang
    env[`CFLAGS_${targetUnder}`] = `--target=${spec.clangTriple}${ANDROID_API}`
    env[`CXX_${targetUnder}`] = clangxx
    env[`CXXFLAGS_${targetUnder}`] = `--target=${spec.clangTriple}${ANDROID_API}`
    env[`AR_${targetUnder}`] = arTool
    env[`CARGO_TARGET_${targetUpper}_LINKER`] = linkerCmd
  } else {
    const wrapper = join(ndkBinDir, `${spec.clangTriple}${ANDROID_API}-clang`)
    const wrapperXx = join(ndkBinDir, `${spec.clangTriple}${ANDROID_API}-clang++`)
    if (!existsSync(wrapper)) throw new Error(`NDK clang wrapper missing: ${wrapper}`)
    env[`CC_${targetUnder}`] = wrapper
    env[`CXX_${targetUnder}`] = wrapperXx
    env[`AR_${targetUnder}`] = arTool
    env[`CARGO_TARGET_${targetUpper}_LINKER`] = wrapper
  }
  env.CARGO_TARGET_DIR = targetDir
  env.OPENCODE_RUNE_VERSION = versionName
  return env
}

function stripSymbolVersion(symbol) {
  const at = symbol.indexOf("@")
  return at === -1 ? symbol : symbol.slice(0, at)
}

function parseNmSymbols(nmOutput, wantUndefined) {
  const symbols = new Set()
  for (const line of nmOutput.split(/\r?\n/)) {
    const parts = line.trim().split(/\s+/)
    let kind
    let name
    if (parts.length === 2) [kind, name] = parts
    else if (parts.length >= 3) [, kind, name] = parts
    else continue
    if (wantUndefined) {
      if (kind === "U") symbols.add(stripSymbolVersion(name))
    } else if (!["U", "u", "w", "v"].includes(kind)) {
      symbols.add(stripSymbolVersion(name))
    }
  }
  return symbols
}

function parseDtNeeded(readelfOutput) {
  const libs = []
  const seen = new Set()
  for (const match of readelfOutput.matchAll(/Shared library:\s+\[([^\]]+)\]/g)) {
    const lib = match[1].trim()
    if (lib && !seen.has(lib)) {
      seen.add(lib)
      libs.push(lib)
    }
  }
  return libs
}

function runNdkTool(tool, args) {
  const res = spawnSync(tool, args, { encoding: "utf8", maxBuffer: 32 * 1024 * 1024 })
  if (res.error) throw new Error(`${tool} failed to start: ${res.error.message}`)
  if (res.status !== 0) {
    throw new Error(`${tool} ${args.join(" ")} failed: ${(res.stderr || res.stdout || "").trim()}`)
  }
  return res.stdout
}

export function verifySharedLibrary({ soPath, spec, ndkBinDir, versionName }) {
  const readelf = ndkTool(ndkBinDir, "llvm-readelf")
  const nm = ndkTool(ndkBinDir, "llvm-nm")
  const clang = ndkTool(ndkBinDir, "clang")

  const headerStdout = runNdkTool(readelf, ["-h", soPath])
  if (!headerStdout.includes(spec.elfMachine)) {
    throw new Error(`${soPath}: expected ELF machine "${spec.elfMachine}"`)
  }

  const dynsym = runNdkTool(readelf, ["--dyn-syms", "-W", soPath])

  const requiredDefined = [
    "JNI_OnLoad",
    "Java_com_xiufeigo_opencodeshell_nativeapp_OpenCodeRuneActivity_nativeSetLaunchConfig",
    "Java_com_xiufeigo_opencodeshell_nativeapp_OpenCodeRuneActivity_nativeSetHostCallback",
  ]
  for (const sym of requiredDefined) {
    if (!dynsym.includes(sym)) throw new Error(`${soPath}: missing exported JNI symbol ${sym}`)
  }

  for (const sym of ["pthread_key_create", "calloc", "free"]) {
    const re = new RegExp(`\\bUND\\b[^\\n]*\\b${sym}(?:@[A-Z0-9_]+)?\\b`)
    if (!re.test(dynsym)) {
      throw new Error(`${soPath}: missing undefined Bionic import ${sym} in .dynsym`)
    }
  }

  if (dynsym.includes("__wrap_pthread_")) {
    throw new Error(`${soPath}: TLS mux symbol __wrap_pthread_* leaked into .dynsym`)
  }

  const relocs = runNdkTool(readelf, ["-r", "-W", soPath])
  const elfTlsMatch = /\b(R_AARCH64_TLSDESC|R_AARCH64_TLS_TPREL64|R_X86_64_TPOFF64|R_X86_64_DTPMOD64|R_X86_64_DTPOFF64)\b/.exec(relocs)
  if (elfTlsMatch) {
    throw new Error(`${soPath}: unsupported API 29+ ELF TLS relocation ${elfTlsMatch[1]} for minSdk < 29 (ANDROID_API=${ANDROID_API})`)
  }

  const dynStdout = runNdkTool(readelf, ["-d", soPath])
  const needed = parseDtNeeded(dynStdout)

  const definedInSo = parseNmSymbols(runNdkTool(nm, ["-D", "--defined-only", soPath]), false)
  const undefinedSyms = parseNmSymbols(runNdkTool(nm, ["-D", "--undefined-only", soPath]), true)
  for (const sym of definedInSo) undefinedSyms.delete(sym)

  const queue = [...needed]
  const visited = new Set()
  const provided = new Set()
  while (queue.length > 0) {
    const lib = queue.shift()
    if (visited.has(lib)) continue
    visited.add(lib)
    const resolved = runNdkTool(clang, [`--target=${spec.clangTriple}${ANDROID_API}`, `-print-file-name=${lib}`]).trim()
    if (!resolved || resolved === lib || !existsSync(resolved)) {
      throw new Error(`${soPath}: DT_NEEDED library not found in NDK sysroot: ${lib}`)
    }
    for (const sym of parseNmSymbols(runNdkTool(nm, ["-D", "--defined-only", resolved]), false)) {
      provided.add(sym)
    }
    for (const transitive of parseDtNeeded(runNdkTool(readelf, ["-d", resolved]))) {
      if (!visited.has(transitive)) queue.push(transitive)
    }
  }

  const unresolved = [...undefinedSyms].filter((sym) => !provided.has(sym)).sort()
  if (unresolved.length > 0) {
    throw new Error(`${soPath}: unresolved strong undefined symbol(s) against NDK sysroot: ${unresolved.slice(0, 10).join(", ")}`)
  }

  const bytes = readFileSync(soPath)
  if (!bytes.includes(Buffer.from(versionName, "utf8"))) {
    throw new Error(`${soPath}: embedded OPENCODE_RUNE_VERSION "${versionName}" not found`)
  }

  return { bytes: bytes.length, sha256: createHash("sha256").update(bytes).digest("hex"), needed }
}

export function stageSounds(cacheDir, outDir = DEFAULT_STAGING_SOUNDS_DIR) {
  const srcDir = join(cacheDir, "apps", "desktop", "assets", "sounds")
  if (!existsSync(srcDir)) throw new Error(`upstream sounds directory missing: ${srcDir}`)
  rmSync(outDir, { recursive: true, force: true })
  mkdirSync(outDir, { recursive: true })
  const wavs = readdirSync(srcDir)
    .filter((f) => f.toLowerCase().endsWith(".wav"))
    .sort((a, b) => a.localeCompare(b))
  if (!wavs.length) throw new Error(`no .wav files found in ${srcDir}`)
  for (const name of wavs) {
    copyFileSync(join(srcDir, name), join(outDir, name))
  }
  return wavs.length
}

// Normalize Git checkout line endings so a Linux CI bundle can be used on Windows.
export function buildInputsHash() {
  const hash = createHash("sha256")
  for (const path of [DEFAULT_PIN_PATH, ...patchFiles()]) {
    hash.update(basename(path)).update("\0").update(readFileSync(path, "utf8").replace(/\r\n/g, "\n")).update("\0")
  }
  return hash.digest("hex")
}

export function soundHashes(dir) {
  const names = readdirSync(dir).filter((name) => name.toLowerCase().endsWith(".wav")).sort()
  if (!names.length) throw new Error(`no sounds in ${dir}`)
  return Object.fromEntries(names.map((name) => [name, sha256File(join(dir, name))]))
}

export function verifyBundle({ dir = BUNDLE_DIR, specs = resolveAbiSpec(), profile = "release-android" } = {}) {
  const path = join(dir, "opencode-android-build.json")
  if (!existsSync(path)) throw new Error(`missing ${path}. Download the native bundle or run node scripts/rune-android/build.mjs`)
  const manifest = JSON.parse(readFileSync(path, "utf8"))
  const pin = loadPin()
  const version = deriveVersionInfo(pin)
  if (manifest.schema !== 2 || manifest.inputsSha256 !== buildInputsHash() || manifest.profile !== profile) {
    throw new Error(`${path}: stale native bundle (schema, upstream, patches or profile changed)`)
  }
  for (const key of ["repository", "commit", "version", "tag", "commitsAhead"]) {
    if (manifest.upstream?.[key] !== pin[key]) throw new Error(`${path}: upstream.${key} differs from native pin`)
  }
  if (manifest.versionCode !== version.versionCode || manifest.versionName !== version.versionName) {
    throw new Error(`${path}: expected ${version.versionName} (${version.versionCode})`)
  }
  for (const { abi, rustTarget } of specs) {
    const entry = manifest.abis?.[abi]
    const libDir = join(dir, "jniLibs", abi)
    const lib = join(libDir, LIB_NAME)
    if (entry?.target !== rustTarget || !existsSync(lib) || statSync(lib).size !== entry.bytes || sha256File(lib) !== entry.sha256) {
      throw new Error(`${lib}: missing or inconsistent with native bundle manifest`)
    }
    if (readdirSync(libDir).some((name) => name !== LIB_NAME)) throw new Error(`unexpected file in ${libDir}`)
  }
  const sounds = soundHashes(join(dir, "sounds"))
  if (manifest.soundsCount !== Object.keys(sounds).length || JSON.stringify(sounds) !== JSON.stringify(manifest.sounds)) {
    throw new Error(`${dir}: sound files differ from native bundle manifest`)
  }
  return manifest
}

export function writeBuildManifest({
  outPath = MANIFEST_PATH,
  pin,
  versionInfo,
  profile,
  abis,
  sounds,
}) {
  const manifest = {
    schema: 2,
    inputsSha256: buildInputsHash(),
    upstream: {
      repository: pin.repository,
      tag: pin.tag,
      version: pin.version,
      commitsAhead: pin.commitsAhead,
      commit: pin.commit,
    },
    versionName: versionInfo.versionName,
    versionCode: versionInfo.versionCode,
    profile,
    builtAt: new Date().toISOString(),
    soundsCount: Object.keys(sounds).length,
    sounds,
    abis,
  }
  mkdirSync(dirname(outPath), { recursive: true })
  writeFileSync(outPath, JSON.stringify(manifest, null, 2) + "\n")
  return manifest
}

function runGradleApk({ specs, universal, profile }) {
  const gradlew = join(REPO_ROOT, process.platform === "win32" ? "gradlew.bat" : "gradlew")
  const args = [
    "--no-daemon",
    ":nativeapp:testReleaseUnitTest",
    ":nativeapp:assembleRelease",
    `-Pnativeapp.profile=${profile}`,
    `-Pnativeapp.abis=${specs.map((s) => s.abi).join(",")}`,
  ]
  if (universal) args.push("-Pnativeapp.universal=true")
  const res = spawnSync(gradlew, args, {
    cwd: REPO_ROOT,
    stdio: "inherit",
    shell: process.platform === "win32",
  })
  if (res.error) throw new Error(`failed to run gradle: ${res.error.message}`)
  if (res.status !== 0) throw new Error(`gradle :nativeapp:assembleRelease failed (${res.status})`)
}

function main() {
  const opts = parseArgs(process.argv.slice(2))
  if (opts.help) {
    console.log(USAGE)
    return
  }
  const nodeMajor = Number(process.versions.node.split(".")[0])
  if (nodeMajor < 18) throw new Error(`build.mjs needs Node 18+ (running ${process.version})`)

  const pin = loadPin()
  const versionInfo = deriveVersionInfo(pin)
  const specs = resolveAbiSpec(opts.abis)
  if (opts.verify) {
    const manifest = verifyBundle({ specs, profile: opts.profile })
    console.log(`verified ${manifest.versionName} (${specs.map((s) => s.abi).join(", ")}), ${manifest.soundsCount} sounds`)
    return
  }
  const cacheDir = resolve(opts.cache || process.env.RUNE_ANDROID_CACHE || DEFAULT_CACHE_DIR)
  const targetDir = resolve(opts.targetDir || process.env.CARGO_TARGET_DIR || DEFAULT_TARGET_DIR)
  const cloneUrl = opts.cloneUrl || process.env.RUNE_ANDROID_CLONE_URL || pin.repository
  const ndkBinDir = findNdkBinDir(opts.ndk)

  if (!opts.skipCheckout) {
    ensurePinnedCheckout({ dir: cacheDir, cloneUrl, commit: pin.commit })
    console.log(`upstream checkout: ${cacheDir} @ ${pin.commit}`)
  } else {
    if (!existsSync(join(cacheDir, "Cargo.toml"))) {
      throw new Error(`--skip-checkout passed but ${join(cacheDir, "Cargo.toml")} is missing`)
    }
    console.log(`using existing checkout: ${cacheDir}`)
  }

  const toolchain = resolveToolchainSpec(cacheDir, opts.rust)
  const prefix = cargoPrefix(toolchain)
  const manifestToml = join(cacheDir, "Cargo.toml")
  const profileDir = opts.profile === "dev" ? "debug" : opts.profile
  const abiResults = {}

  let applied = []
  try {
    if (!opts.skipCheckout) {
      applied = applyPatchSeries(cacheDir, patchFiles())
      if (applied.length) console.log(`applied ${applied.length} rune-android patch(es)`)
    }

    for (const spec of specs) {
      console.log(`building opencode-android (${spec.abi} / ${spec.rustTarget}, profile=${opts.profile})...`)
      const cargoArgs = [
        ...prefix,
        "build",
        "--manifest-path",
        manifestToml,
        "-p",
        "opencode-android",
        "--target",
        spec.rustTarget,
        "--profile",
        opts.profile,
      ]
      const buildEnv = ndkBuildEnv(process.env, ndkBinDir, spec, targetDir, versionInfo.versionName)
      const built = spawnSync("cargo", cargoArgs, {
        cwd: cacheDir,
        stdio: "inherit",
        env: buildEnv,
      })
      if (built.error) throw new Error(`cargo failed to start: ${built.error.message}`)
      if (built.status !== 0) throw new Error(`cargo build failed for ${spec.abi} (${built.status})`)

      const builtSo = join(targetDir, spec.rustTarget, profileDir, LIB_NAME)
      if (!existsSync(builtSo)) throw new Error(`expected built shared object missing: ${builtSo}`)

      const destDir = join(JNILIBS_DIR, spec.abi)
      mkdirSync(destDir, { recursive: true })
      const destSo = join(destDir, LIB_NAME)
      copyFileSync(builtSo, destSo)

      if (opts.strip) {
        const stripTool = ndkTool(ndkBinDir, "llvm-strip")
        const stripRes = spawnSync(stripTool, ["--strip-unneeded", destSo], { encoding: "utf8" })
        if (stripRes.status !== 0) throw new Error(`llvm-strip failed: ${stripRes.stderr || stripRes.stdout}`)
      }

      const verified = verifySharedLibrary({
        soPath: destSo,
        spec,
        ndkBinDir,
        versionName: versionInfo.versionName,
      })
      abiResults[spec.abi] = {
        target: spec.rustTarget,
        bytes: verified.bytes,
        sha256: verified.sha256,
        needed: verified.needed,
      }
      console.log(`verified ${spec.abi}: ${destSo} (${verified.bytes} bytes, DT_NEEDED=${verified.needed.join(",")})`)
    }

    const soundsCount = stageSounds(cacheDir)
    console.log(`staged ${soundsCount} alert sound(s) into ${DEFAULT_STAGING_SOUNDS_DIR}`)

    const manifest = writeBuildManifest({
      pin,
      versionInfo,
      profile: opts.profile,
      abis: abiResults,
      sounds: soundHashes(DEFAULT_STAGING_SOUNDS_DIR),
    })
    console.log(`wrote manifest: ${MANIFEST_PATH} (version=${manifest.versionName}, versionCode=${manifest.versionCode})`)
  } finally {
    if (!opts.skipCheckout && applied.length) {
      reversePatchSeries(cacheDir, applied)
    }
  }

  if (opts.apk) {
    runGradleApk({ specs, universal: opts.universal, profile: opts.profile })
  }
}

let invokedAsScript = false
try {
  invokedAsScript = !!process.argv[1] && realpathSync(resolve(process.argv[1])) === realpathSync(fileURLToPath(import.meta.url))
} catch {}
if (invokedAsScript) {
  try {
    main()
  } catch (error) {
    console.error(`rune-android build: ${error.message}`)
    process.exit(1)
  }
}
