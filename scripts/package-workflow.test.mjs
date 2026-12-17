import test from "node:test"
import assert from "node:assert/strict"
import { readFileSync } from "node:fs"

const root = new URL("..", import.meta.url)
const workflow = readFileSync(new URL(".github/workflows/package.yml", root), "utf8")
const nativeWorkflow = readFileSync(new URL(".github/workflows/native-android.yml", root), "utf8")
const release = readFileSync(new URL(".github/workflows/build.yml", root), "utf8")
const gradle = readFileSync(new URL("webapp/build.gradle.kts", root), "utf8")
const nativeGradle = readFileSync(new URL("nativeapp/build.gradle.kts", root), "utf8")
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

test("main branch releases with the main package id and version line", () => {
  assert.match(release, /branches: \[main\]/)
  assert.match(release, /tags: \['\*'\]/)
  assert.match(release, /pull_request:\r?\n\s+branches: \[main\]/)
  assert.match(release, /workflow_dispatch:/)
  assert.match(release, /publish: true/)
  const codeMatch = gradle.match(/versionCode = (\d+)/)
  const nameMatch = gradle.match(/versionName = "(\d+\.\d+\.\d+)"/)
  assert.ok(codeMatch, "webapp/build.gradle.kts must set versionCode")
  assert.ok(Number(codeMatch[1]) >= 83, "webapp/build.gradle.kts versionCode must be >= 83")
  assert.ok(nameMatch, "webapp/build.gradle.kts versionName must follow semver without -dev/-rune")
  assert.match(gradle, /applicationId = "com\.xiufeigo\.opencodeshell"/)
  assert.match(workflow, /test "\$PKG" = "com\.xiufeigo\.opencodeshell"/)
  const nativeCodeMatch = nativeGradle.match(/versionCode = (\d+)/)
  const nativeNameMatch = nativeGradle.match(/versionName = "([^"]+)"/)
  assert.ok(nativeCodeMatch && Number(nativeCodeMatch[1]) > 0, "nativeapp/build.gradle.kts must set positive versionCode")
  assert.equal(nativeNameMatch?.[1], nameMatch[1], "nativeapp versionName must match webapp versionName")
  assert.match(nativeGradle, /applicationId = "com\.xiufeigo\.opencodeshell\.native"/)
  assert.match(nativeWorkflow, /test "\$PKG" = "com\.xiufeigo\.opencodeshell\.native"/)
})

test("distribution stages the rune web folder and the server plugin", () => {
  assert.match(stage, /opencode-rune-web-/)
  assert.match(stage, /opencode-server-browser-/)
  assert.ok(stage.includes('path.join(web, "LICENSE.android-shell")'))
  assert.ok(!stage.includes('path.join(web, "LICENSE")'))
  assert.match(stage, /webapp\/src\/main\/assets\/www\/ui/)
  assert.equal(stage.includes("frontend/web"), false)
  assert.equal(stage.includes("opencode-web-"), false)
})

test("webapp APK compresses wasm and excludes web-only brotli assets", () => {
  const noCompressMatch = gradle.match(/noCompress\s*\+=\s*listOf\(([^)]+)\)/)
  assert.ok(noCompressMatch, "noCompress configuration must exist")
  assert.match(noCompressMatch[1], /"woff"/)
  assert.match(noCompressMatch[1], /"woff2"/)
  assert.equal(noCompressMatch[1].includes("wasm"), false, "wasm must not be in noCompress")

  const ignoreMatch = gradle.match(/ignoreAssetsPatterns\s*\+=\s*listOf\(([^)]+)\)/s)
  assert.ok(ignoreMatch, "ignoreAssetsPatterns configuration must exist")
  for (const required of ['"!.git"', '"!.ds_store"', '"<dir>_*"', '"!*.br"']) {
    assert.ok(ignoreMatch[1].includes(required), `missing ignoreAssetsPatterns entry: ${required}`)
  }
})

test("native-android workflow auto-publishes on tag pushes without clobbering web checksums", () => {
  assert.match(nativeWorkflow, /startsWith\(github\.ref,\s*'refs\/tags\/'\)/)
  assert.match(nativeWorkflow, /github\.event_name == 'push'/)
  assert.match(nativeWorkflow, /github\.event\.inputs\.publish == 'true'/)
  assert.match(nativeWorkflow, /tee SHA256SUMS-native/)
  assert.match(nativeWorkflow, /dist\/SHA256SUMS-native/)
  assert.equal(nativeWorkflow.includes("dist/SHA256SUMS\n"), false)
  assert.equal(nativeWorkflow.includes("dist/SHA256SUMS\r\n"), false)
  assert.match(nativeWorkflow, /name:\s*OpenCode \$\{\{\s*github\.ref_name\s*\}\}/)
})
