import test from "node:test"
import assert from "node:assert/strict"
import { readFileSync } from "node:fs"

const root = new URL("..", import.meta.url)
const workflow = readFileSync(new URL(".github/workflows/package.yml", root), "utf8")
const release = readFileSync(new URL(".github/workflows/build.yml", root), "utf8")
const gradle = readFileSync(new URL("webapp/build.gradle.kts", root), "utf8")
const stage = readFileSync(new URL("scripts/stage-distribution.mjs", root), "utf8")

test("package workflow ships the committed rune bundle and does not call the old UI build", () => {
  assert.match(workflow, /node --test scripts\/rune-web\/build\.test\.mjs/)
  assert.match(workflow, /node scripts\/stage-distribution\.mjs/)
  assert.match(workflow, /:webapp:testDebugUnitTest/)
  assert.match(workflow, /:webapp:assembleRelease/)
  assert.match(workflow, /760dc05fb4d1a125ed82cf9bff8eee622c7244d44b6ddc82a4c34e0b37b820e6/)
  for (const removed of [
    "frontend/android/build.mjs",
    "frontend/terminal",
    "oc-terminal.js",
    "verify-android-back.mjs",
    "verify-provider-icons.mjs",
    "oven-sh/setup-bun",
  ]) {
    assert.equal(workflow.includes(removed), false, removed)
  }
})

test("rune branch releases with the native development version", () => {
  assert.match(release, /branches: \[rune\]/)
  assert.match(release, /tags: \['\*'\]/)
  assert.match(release, /pull_request:\r?\n\s+branches: \[rune\]/)
  assert.match(release, /workflow_dispatch:/)
  assert.match(release, /publish: true/)
  assert.match(gradle, /versionCode = 56145/)
  assert.match(gradle, /versionName = "0\.0\.0-dev-561\+45\.g3ce880f4"/)
  assert.match(gradle, /applicationId = "com\.xiufeigo\.opencodeshell\.rune"/)
})

test("distribution stages the rune web folder and the server plugin", () => {
  assert.match(stage, /opencode-rune-web-/)
  assert.match(stage, /opencode-server-browser-/)
  assert.match(stage, /webapp\/src\/main\/assets\/www\/ui/)
  assert.equal(stage.includes("frontend/web"), false)
  assert.equal(stage.includes("opencode-web-"), false)
})
