import test from "node:test"
import assert from "node:assert/strict"
import { createHash } from "node:crypto"
import { mkdirSync, mkdtempSync, readFileSync, rmSync, writeFileSync } from "node:fs"
import { tmpdir } from "node:os"
import { dirname, join } from "node:path"
import {
  DEFAULT_PIN_PATH,
  MANIFEST_NAME,
  PinError,
  buildFileEntries,
  ensurePinnedCheckout,
  loadPin,
  manifestMismatches,
  missingRequiredFiles,
  runGit,
  validatePin,
  writeBuildManifest,
} from "./build.mjs"

const FIXTURE_FILES = {
  "index.html": "<!doctype html><title>rune</title>",
  "app.js": "export default async () => ({})",
  "app_bg.wasm": "\u0000asm fake wasm bytes",
  "sw.js": "self.addEventListener('fetch', () => {})",
  "manifest.webmanifest": '{"name":"rune"}',
  "i18n/zh.json": '{"rune.web.title":"测试"}',
  "i18n/zht.json": '{"rune.web.title":"測試"}',
}

function makeStaging(files = FIXTURE_FILES) {
  const dir = mkdtempSync(join(tmpdir(), "rune-web-stage-"))
  for (const [rel, content] of Object.entries(files)) {
    const full = join(dir, ...rel.split("/"))
    mkdirSync(dirname(full), { recursive: true })
    writeFileSync(full, content)
  }
  return dir
}

function makeRepo() {
  const dir = mkdtempSync(join(tmpdir(), "rune-web-repo-"))
  runGit(["init", "-q", dir])
  runGit(["-C", dir, "-c", "user.email=test@example.com", "-c", "user.name=test", "commit", "-q", "--allow-empty", "-m", "init"])
  return dir
}

test("loadPin reads and validates the repository pin", () => {
  const pin = loadPin(DEFAULT_PIN_PATH)
  assert.match(pin.commit, /^[0-9a-f]{40}$/)
  assert.equal(pin.repository, "https://github.com/anomalyco/opencode-rune")
  assert.ok(pin.web.requiredFiles.includes("app_bg.wasm"))
})

test("loadPin rejects a missing pin file", () => {
  assert.throws(() => loadPin(join(tmpdir(), "no-such-upstream-rune.json")), PinError)
})

test("validatePin rejects malformed pins", () => {
  const good = loadPin(DEFAULT_PIN_PATH)
  const cases = [
    [{}, /keys must be exactly/],
    [{ ...good, schema: 2 }, /schema must be 1/],
    [{ ...good, repository: "https://example.com/x/y" }, /repository/],
    [{ ...good, repository: "https://github.com/x/y", commit: "abc123" }, /40-hex/],
    [{ ...good, web: { ...good.web, requiredFiles: ["index.html"] } }, /must include app\.js/],
    [{ ...good, web: { ...good.web, requiredFiles: ["../escape", "app.js"] } }, /unsafe path/],
    [{ ...good, web: { ...good.web, buildScript: "scripts/../web.ps1" } }, /unsafe path/],
    [{ ...good, web: { ...good.web, toolchain: { node: ">=18" } } }, /keys must be exactly/],
  ]
  for (const [doc, pattern] of cases) {
    assert.throws(() => validatePin(doc), (error) => error instanceof PinError && pattern.test(error.message), JSON.stringify(doc).slice(0, 120))
  }
})

test("ensurePinnedCheckout rejects a non-git directory", () => {
  const dir = mkdtempSync(join(tmpdir(), "rune-web-nongit-"))
  writeFileSync(join(dir, "file.txt"), "not a checkout")
  assert.throws(
    () => ensurePinnedCheckout({ dir, cloneUrl: "https://example.com/x/y", commit: "0".repeat(40) }),
    /not a git checkout/,
  )
})

test("ensurePinnedCheckout rejects a dirty checkout", () => {
  const repo = makeRepo()
  const head = runGit(["-C", repo, "rev-parse", "HEAD"])
  writeFileSync(join(repo, "untracked.txt"), "dirt")
  assert.throws(
    () => ensurePinnedCheckout({ dir: repo, cloneUrl: "https://example.com/x/y", commit: head }),
    /dirty/,
  )
})

test("ensurePinnedCheckout rejects a clean checkout missing the pinned commit", () => {
  const repo = makeRepo()
  assert.throws(
    () => ensurePinnedCheckout({ dir: repo, cloneUrl: "https://example.com/x/y", commit: "1".repeat(40) }),
  )
})

test("missingRequiredFiles reports absent staging files", () => {
  const staging = makeStaging()
  try {
    assert.deepEqual(missingRequiredFiles(staging, ["index.html", "app_bg.wasm"]), [])
    rmSync(join(staging, "app_bg.wasm"))
    assert.deepEqual(missingRequiredFiles(staging, ["index.html", "app_bg.wasm"]), ["app_bg.wasm"])
  } finally {
    rmSync(staging, { recursive: true, force: true })
  }
})

test("manifest hashes every staged file and detects corruption", () => {
  const staging = makeStaging()
  try {
    const pin = loadPin(DEFAULT_PIN_PATH)
    const manifest = writeBuildManifest(staging, pin)
    const wasm = manifest.files.find((f) => f.path === "app_bg.wasm")
    assert.equal(wasm.sha256, createHash("sha256").update(FIXTURE_FILES["app_bg.wasm"]).digest("hex"))
    assert.equal(wasm.bytes, Buffer.byteLength(FIXTURE_FILES["app_bg.wasm"]))
    assert.equal(manifest.upstream.commit, pin.commit)
    assert.equal(manifest.totalBytes, manifest.files.reduce((sum, f) => sum + f.bytes, 0))
    assert.ok(!manifest.files.some((f) => f.path === MANIFEST_NAME))
    assert.deepEqual(buildFileEntries(staging).map((f) => f.path).sort(), Object.keys(FIXTURE_FILES).sort())
    assert.deepEqual(manifestMismatches(staging), [])

    const wasmPath = join(staging, "app_bg.wasm")
    writeFileSync(wasmPath, FIXTURE_FILES["app_bg.wasm"] + "corrupted")
    const mismatches = manifestMismatches(staging)
    assert.equal(mismatches.length, 1)
    assert.equal(mismatches[0].path, "app_bg.wasm")
    assert.equal(mismatches[0].expected, wasm.sha256)
    assert.equal(mismatches[0].actual, createHash("sha256").update(readFileSync(wasmPath)).digest("hex"))
  } finally {
    rmSync(staging, { recursive: true, force: true })
  }
})

test("manifestMismatches reports a missing file and a missing manifest", () => {
  const staging = makeStaging({ "index.html": "x", "app.js": "y", "app_bg.wasm": "z" })
  try {
    const pin = loadPin(DEFAULT_PIN_PATH)
    writeBuildManifest(staging, pin)
    rmSync(join(staging, "index.html"))
    const mismatches = manifestMismatches(staging)
    assert.equal(mismatches.length, 1)
    assert.equal(mismatches[0].path, "index.html")
    assert.equal(mismatches[0].actual, null)

    const empty = mkdtempSync(join(tmpdir(), "rune-web-empty-"))
    try {
      assert.throws(() => manifestMismatches(empty), /manifest missing/)
    } finally {
      rmSync(empty, { recursive: true, force: true })
    }
  } finally {
    rmSync(staging, { recursive: true, force: true })
  }
})
