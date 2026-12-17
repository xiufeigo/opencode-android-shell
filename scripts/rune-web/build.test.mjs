import test from "node:test"
import assert from "node:assert/strict"
import { createHash } from "node:crypto"
import { existsSync, mkdirSync, mkdtempSync, readFileSync, rmSync, writeFileSync } from "node:fs"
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

import { applyPatchSeries, reversePatchSeries } from "../rune-upstream.mjs"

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
  assert.equal(pin.repository, "https://github.com/anomalyco/opencode")
  assert.equal(pin.workspace, "packages/desktop")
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
    [{ ...good, workspace: "../desktop" }, /workspace/],
    [{ ...good, workspace: "/desktop" }, /workspace/],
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

test("sparse checkout applies and rolls back patches inside the pinned workspace", () => {
  const repo = makeRepo()
  const workspace = "packages/desktop"
  const dir = join(repo, "cache")
  const path = join(repo, workspace, "Cargo.toml")
  const patch = join(repo, "workspace.patch")
  try {
    mkdirSync(dirname(path), { recursive: true })
    writeFileSync(path, "before\n")
    writeFileSync(join(repo, "Cargo.toml"), "root\n")
    runGit(["-C", repo, "add", "."])
    runGit(["-C", repo, "-c", "user.email=test@example.com", "-c", "user.name=test", "commit", "-qm", "workspace"])
    const commit = runGit(["-C", repo, "rev-parse", "HEAD"])
    const root = ensurePinnedCheckout({ dir, cloneUrl: repo, commit, workspace })
    assert.equal(root, join(dir, workspace))
    assert.equal(existsSync(join(dir, "Cargo.toml")), false)
    writeFileSync(patch, "--- a/Cargo.toml\n+++ b/Cargo.toml\n@@ -1 +1 @@\n-before\n+after\n")
    const contents = () => readFileSync(join(root, "Cargo.toml"), "utf8").trim()
    const applied = applyPatchSeries(dir, workspace, [patch])
    assert.equal(contents(), "after")
    reversePatchSeries(dir, workspace, applied)
    assert.equal(contents(), "before")
    assert.throws(() => applyPatchSeries(dir, workspace, [patch, patch]), /patch failed/)
    assert.equal(contents(), "before")
    assert.equal(ensurePinnedCheckout({ dir, cloneUrl: repo, commit, workspace }), root)
  } finally {
    rmSync(repo, { recursive: true, force: true })
  }
})

test("a sparse cache recovers from a failed fetch and advances to a new commit", () => {
  const repo = makeRepo()
  const dir = mkdtempSync(join(tmpdir(), "rune-upstream-cache-"))
  const workspace = "packages/desktop"
  const config = { dir, cloneUrl: repo, workspace }
  try {
    const path = join(repo, workspace, "Cargo.toml")
    mkdirSync(dirname(path), { recursive: true })
    assert.throws(() => ensurePinnedCheckout({ ...config, commit: "1".repeat(40) }), /fetch/)
    for (const text of ["first", "second"]) {
      writeFileSync(path, text + "\n")
      runGit(["-C", repo, "add", "."])
      runGit(["-C", repo, "-c", "user.email=test@example.com", "-c", "user.name=test", "commit", "-qm", text])
      const commit = runGit(["-C", repo, "rev-parse", "HEAD"])
      const root = ensurePinnedCheckout({ ...config, commit })
      assert.equal(readFileSync(join(root, "Cargo.toml"), "utf8").trim(), text)
    }
  } finally {
    rmSync(dir, { recursive: true, force: true })
    rmSync(repo, { recursive: true, force: true })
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
    assert.equal(manifest.upstream.workspace, pin.workspace)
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
