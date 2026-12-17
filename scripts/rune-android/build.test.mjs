import test from "node:test"
import assert from "node:assert/strict"
import { mkdirSync, mkdtempSync, readFileSync, rmSync, writeFileSync } from "node:fs"
import { tmpdir } from "node:os"
import { join } from "node:path"
import {
  DEFAULT_PIN_PATH,
  LIB_NAME,
  sha256File,
  soundHashes,
  verifyBundle,
  PinError,
  deriveVersionInfo,
  ensurePinnedCheckout,
  loadPin,
  parseArgs,
  resolveAbiSpec,
  runGit,
  validatePin,
  writeBuildManifest,
} from "./build.mjs"

function makeRepo() {
  const dir = mkdtempSync(join(tmpdir(), "rune-android-repo-"))
  runGit(["init", "-q", dir])
  runGit(["-C", dir, "-c", "user.email=test@example.com", "-c", "user.name=test", "commit", "-q", "--allow-empty", "-m", "init"])
  return dir
}

test("loadPin reads and validates nativeapp/upstream-rune-android.json", () => {
  const pin = loadPin(DEFAULT_PIN_PATH)
  assert.equal(pin.schema, 1)
  assert.equal(pin.repository, "https://github.com/anomalyco/opencode")
  assert.equal(pin.workspace, "packages/desktop")
  assert.match(pin.commit, /^[0-9a-f]{40}$/)
  assert.ok(Number.isInteger(pin.commitsAhead) && pin.commitsAhead >= 0)
})

test("loadPin rejects missing pin file", () => {
  assert.throws(() => loadPin(join(tmpdir(), "no-such-upstream-rune-android.json")), PinError)
})

test("validatePin rejects malformed pins", () => {
  const good = loadPin(DEFAULT_PIN_PATH)
  const cases = [
    [{}, /keys must be exactly/],
    [{ ...good, schema: 2 }, /schema must be 1/],
    [{ ...good, workspace: "../desktop" }, /workspace/],
    [{ ...good, workspace: "/desktop" }, /workspace/],
    [{ ...good, repository: "https://example.com/a/b" }, /repository/],
    [{ ...good, commit: "deadbeef" }, /40-hex/],
    [{ ...good, commitsAhead: -1 }, /commitsAhead/],
    [{ ...good, version: "" }, /version/],
  ]
  for (const [doc, pattern] of cases) {
    assert.throws(() => validatePin(doc), (e) => e instanceof PinError && pattern.test(e.message))
  }
})

test("deriveVersionInfo preserves the pinned Rust bundle version independently of the APK", () => {
  const pin = loadPin(DEFAULT_PIN_PATH)
  const info = deriveVersionInfo({ ...pin, version: "0.0.0-dev-580", commitsAhead: 44, commit: "93cc5820c26441bd3f15303427c708d01fab8c56" })
  assert.equal(info.versionCode, 58044)
  assert.equal(info.versionName, "0.0.0-dev-580+44.g93cc5820")

  const exactDev = deriveVersionInfo({ ...pin, version: "0.0.0-dev-547", commitsAhead: 0 })
  assert.equal(exactDev.versionCode, 54700)
  assert.equal(exactDev.versionName, "0.0.0-dev-547")

  const semver = deriveVersionInfo({ ...pin, version: "1.2.3", commitsAhead: 0 })
  assert.equal(semver.versionCode, 1010203)
  assert.equal(semver.versionName, "1.2.3")
})

test("resolveAbiSpec parses deduplicated ABI list and rejects unknown ABIs", () => {
  const specs = resolveAbiSpec("arm64-v8a, x86_64, arm64-v8a")
  assert.deepEqual(
    specs.map((s) => [s.abi, s.rustTarget]),
    [
      ["arm64-v8a", "aarch64-linux-android"],
      ["x86_64", "x86_64-linux-android"],
    ],
  )
  assert.throws(() => resolveAbiSpec("constructor"), /unsupported Android ABI/)
  assert.throws(() => resolveAbiSpec("armeabi-v7a"), /unsupported Android ABI/)
  assert.throws(() => resolveAbiSpec(" , "), /at least one Android ABI/)
})

test("parseArgs parses build flags cleanly", () => {
  const opts = parseArgs(["--abis", "arm64-v8a", "--profile", "dev", "--skip-checkout", "--apk", "--universal", "--no-strip"])
  assert.equal(opts.abis, "arm64-v8a")
  assert.equal(opts.profile, "dev")
  assert.equal(opts.skipCheckout, true)
  assert.equal(opts.apk, true)
  assert.equal(opts.universal, true)
  assert.equal(opts.strip, false)
  assert.throws(() => parseArgs(["--unknown"]), /unknown argument/)
})

test("ensurePinnedCheckout rejects non-git and dirty directories", () => {
  const nonGit = mkdtempSync(join(tmpdir(), "rune-android-nongit-"))
  const repo = makeRepo()
  try {
    writeFileSync(join(nonGit, "file.txt"), "x")
    assert.throws(
      () => ensurePinnedCheckout({ dir: nonGit, cloneUrl: "https://example.com/a/b", commit: "0".repeat(40) }),
      /not a git checkout/,
    )
    const head = runGit(["-C", repo, "rev-parse", "HEAD"])
    writeFileSync(join(repo, "dirty.txt"), "x")
    assert.throws(
      () => ensurePinnedCheckout({ dir: repo, cloneUrl: "https://example.com/a/b", commit: head }),
      /dirty/,
    )
  } finally {
    rmSync(nonGit, { recursive: true, force: true })
    rmSync(repo, { recursive: true, force: true })
  }
})

test("verifyBundle checks selected ABIs, native inputs, library bytes and sounds", () => {
  const dir = mkdtempSync(join(tmpdir(), "rune-android-bundle-"))
  try {
    const abi = "arm64-v8a"
    const specs = resolveAbiSpec(abi)
    const pin = loadPin()
    const libs = join(dir, "jniLibs", abi)
    const sounds = join(dir, "sounds")
    const lib = join(libs, LIB_NAME)
    const sound = join(sounds, "alert.wav")
    const outPath = join(dir, "opencode-android-build.json")
    mkdirSync(libs, { recursive: true })
    mkdirSync(sounds)
    writeFileSync(lib, "abcd")
    writeFileSync(sound, "sound")
    assert.throws(() => verifyBundle({ dir, specs }), /missing/)
    const manifest = writeBuildManifest({
      outPath, pin, versionInfo: deriveVersionInfo(pin), profile: "release-android",
      abis: { [abi]: { target: specs[0].rustTarget, bytes: 4, sha256: sha256File(lib) } },
      sounds: soundHashes(sounds),
    })
    assert.equal(manifest.upstream.workspace, pin.workspace)
    assert.equal(verifyBundle({ dir, specs }).soundsCount, 1)
    assert.throws(() => verifyBundle({ dir }), /x86_64/)
    writeFileSync(lib, "wxyz")
    assert.throws(() => verifyBundle({ dir, specs }), /inconsistent/)
    writeFileSync(lib, "abcd")
    writeFileSync(sound, "other")
    assert.throws(() => verifyBundle({ dir, specs }), /sound files/)
    writeFileSync(sound, "sound")
    writeFileSync(outPath, JSON.stringify({ ...manifest, inputsSha256: "0".repeat(64) }))
    assert.throws(() => verifyBundle({ dir, specs }), /stale/)
  } finally {
    rmSync(dir, { recursive: true, force: true })
  }
})
