import test from "node:test"
import assert from "node:assert/strict"
import { mkdirSync, mkdtempSync, readFileSync, rmSync, writeFileSync } from "node:fs"
import { tmpdir } from "node:os"
import { join } from "node:path"
import {
  DEFAULT_PIN_PATH,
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
  assert.equal(pin.repository, "https://github.com/anomalyco/opencode-rune")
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
    [{ ...good, repository: "https://example.com/a/b" }, /repository/],
    [{ ...good, commit: "deadbeef" }, /40-hex/],
    [{ ...good, commitsAhead: -1 }, /commitsAhead/],
    [{ ...good, version: "" }, /version/],
  ]
  for (const [doc, pattern] of cases) {
    assert.throws(() => validatePin(doc), (e) => e instanceof PinError && pattern.test(e.message))
  }
})

test("deriveVersionInfo matches nativeapp/build.gradle.kts version rules", () => {
  const pin = loadPin(DEFAULT_PIN_PATH)
  const info = deriveVersionInfo(pin)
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

test("writeBuildManifest emits valid JSON manifest", () => {
  const dir = mkdtempSync(join(tmpdir(), "rune-android-manifest-"))
  try {
    const outPath = join(dir, "nested", "opencode-android-build.json")
    const pin = loadPin(DEFAULT_PIN_PATH)
    const versionInfo = deriveVersionInfo(pin)
    const written = writeBuildManifest({
      outPath,
      pin,
      versionInfo,
      profile: "release-android",
      abis: { "arm64-v8a": { target: "aarch64-linux-android", bytes: 1234, sha256: "ab", needed: ["libm.so"] } },
      soundsCount: 45,
    })
    const parsed = JSON.parse(readFileSync(outPath, "utf8"))
    assert.equal(parsed.schema, 1)
    assert.equal(parsed.versionName, written.versionName)
    assert.equal(parsed.versionCode, 58044)
    assert.equal(parsed.soundsCount, 45)
    assert.equal(parsed.abis["arm64-v8a"].bytes, 1234)
  } finally {
    mkdirSync(dir, { recursive: true })
    rmSync(dir, { recursive: true, force: true })
  }
})
