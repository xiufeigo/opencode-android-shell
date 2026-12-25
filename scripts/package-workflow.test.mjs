import test from "node:test"
import assert from "node:assert/strict"
import { createHash } from "node:crypto"
import { existsSync, readFileSync, statSync } from "node:fs"

const root = new URL("..", import.meta.url)
const workflow = readFileSync(new URL(".github/workflows/package.yml", root), "utf8")
const release = readFileSync(new URL(".github/workflows/build.yml", root), "utf8")
const runeWebWorkflow = readFileSync(new URL(".github/workflows/rune-web.yml", root), "utf8")
const gradle = readFileSync(new URL("webapp/build.gradle.kts", root), "utf8")
const nativeGradle = readFileSync(new URL("nativeapp/build.gradle.kts", root), "utf8")
const nativeManifest = readFileSync(new URL("nativeapp/src/main/AndroidManifest.xml", root), "utf8")
const pairingHtml = readFileSync(new URL("nativeapp/src/main/assets/pairing/index.html", root), "utf8")
const smoke = readFileSync(new URL("scripts/rune-android/smoke.mjs", root), "utf8")
const stage = readFileSync(new URL("scripts/stage-distribution.mjs", root), "utf8")

const sha256 = (url) => createHash("sha256").update(readFileSync(url)).digest("hex")

test("package workflow builds native APKs and server browser plugin without WebView outputs", () => {
  assert.equal(existsSync(new URL(".github/workflows/native-android.yml", root)), false)
  assert.match(runeWebWorkflow, /workflow_dispatch:/)
  assert.equal(/\n\s*push:/.test(runeWebWorkflow), false, "rune-web.yml must not trigger on push")
  assert.equal(/\n\s*pull_request:/.test(runeWebWorkflow), false, "rune-web.yml must not trigger on pull_request")

  assert.match(workflow, /npm test/)
  assert.match(workflow, /npm run typecheck/)
  assert.match(workflow, /npm run build/)
  assert.match(workflow, /node scripts\/stage-distribution\.mjs/)
  assert.match(workflow, /:nativeapp:testReleaseUnitTest/)
  assert.match(workflow, /:nativeapp:assembleRelease/)
  assert.match(workflow, /test "\$PKG" = "com\.xiufeigo\.opencodeshell"/)
  assert.match(workflow, /test "\$LABEL" = "OpenCode"/)
  assert.match(workflow, /760dc05fb4d1a125ed82cf9bff8eee622c7244d44b6ddc82a4c34e0b37b820e6/)
  assert.match(workflow, /opencode-arm64-\$\{NAME\}\.apk/)
  assert.match(workflow, /opencode-x86_64-\$\{NAME\}\.apk/)
  assert.match(workflow, /tee SHA256SUMS/)
  assert.match(workflow, /dist\/SHA256SUMS/)
  assert.match(workflow, /node scripts\/rune-android\/smoke\.mjs/)
  assert.match(workflow, /name:\s*OpenCode \$\{\{\s*github\.ref_name\s*\}\}/)

  for (const removed of [
    ":webapp:assembleRelease",
    ":webapp:testDebugUnitTest",
    "webapp-release.apk",
    "SHA256SUMS-native",
    "frontend/android/build.mjs",
    "oven-sh/setup-bun",
  ]) {
    assert.equal(workflow.includes(removed), false, removed)
  }
  assert.match(workflow, /if ls dist\/opencode-rune-web-\*\.zip/)
})

test("main branch releases native APKs under the main package id and OpenCode label", () => {
  assert.match(release, /branches: \[main\]/)
  assert.match(release, /tags: \['\*'\]/)
  assert.match(release, /pull_request:\r?\n\s+branches: \[main\]/)
  assert.match(release, /workflow_dispatch:/)
  assert.match(release, /uses: \.\/\.github\/workflows\/package\.yml/)
  assert.match(release, /publish: true/)

  const nativeCodeMatch = nativeGradle.match(/versionCode = (\d+)/)
  const nativeNameMatch = nativeGradle.match(/versionName = "(\d+\.\d+\.\d+)"/)
  assert.ok(nativeCodeMatch && Number(nativeCodeMatch[1]) >= 88, "nativeapp versionCode must be >= 88")
  assert.ok(nativeNameMatch, "nativeapp versionName must follow semver without suffix")
  assert.match(nativeGradle, /applicationId = "com\.xiufeigo\.opencodeshell"/)

  assert.match(nativeManifest, /android:label="OpenCode"/)
  assert.equal(nativeManifest.includes("OpenCode Native"), false)
  assert.match(pairingHtml, /<title>OpenCode<\/title>/)
  assert.equal(pairingHtml.includes("OpenCode Native"), false)
  assert.match(smoke, /const id = "com\.xiufeigo\.opencodeshell"/)
  assert.equal(/com\.xiufeigo\.opencodeshell\.native\b/.test(smoke), false)
})

test("distribution stages only the server browser plugin", () => {
  assert.match(stage, /opencode-server-browser-/)
  assert.equal(stage.includes("opencode-rune-web-"), false)
  assert.equal(stage.includes("webapp/src/main/assets/www/ui"), false)
  assert.equal(stage.includes("frontend/web"), false)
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

test("all Android launcher icons use the blue OpenCode artwork", () => {
  const icon192Hash = sha256(new URL("scripts/rune-web/dev-icons/icon-192.png", root))
  const favicon96Hash = sha256(new URL("scripts/rune-web/dev-icons/favicon-96.png", root))
  for (const density of ["mdpi", "hdpi", "xhdpi", "xxhdpi", "xxxhdpi"]) {
    const n = new URL(`nativeapp/src/main/res/mipmap-${density}/ic_launcher.png`, root)
    const nr = new URL(`nativeapp/src/main/res/mipmap-${density}/ic_launcher_round.png`, root)
    const w = new URL(`webapp/src/main/res/mipmap-${density}/ic_launcher_web.png`, root)
    const wr = new URL(`webapp/src/main/res/mipmap-${density}/ic_launcher_web_round.png`, root)
    assert.ok(statSync(n).size > 1000, `${density} native launcher icon looks like the flat dark icon`)
    const expected = sha256(n)
    assert.equal(sha256(nr), expected, `${density} native round icon mismatch`)
    assert.equal(sha256(w), expected, `${density} webapp launcher icon mismatch`)
    assert.equal(sha256(wr), expected, `${density} webapp round icon mismatch`)
    if (density === "xxxhdpi") assert.equal(expected, icon192Hash, "xxxhdpi icon must match dev-icons/icon-192.png")
    if (density === "xhdpi") assert.equal(expected, favicon96Hash, "xhdpi icon must match dev-icons/favicon-96.png")
  }
})

test("nativeapp performance optimization invariants hold", () => {
  const runeActivityMatch = nativeManifest.match(/<activity\b[^>]*android:name="\.OpenCodeRuneActivity"[\s\S]*?<\/activity>/)
  assert.ok(runeActivityMatch, "OpenCodeRuneActivity block must exist in AndroidManifest.xml")
  assert.match(runeActivityMatch[0], /android\.intent\.action\.MAIN/)
  assert.match(runeActivityMatch[0], /android\.intent\.category\.LAUNCHER/)
  assert.equal(nativeManifest.includes('android:process=":rune"'), false, "must not run Rune in separate :rune process")
  assert.match(nativeManifest, /android:process=":pairing"/)
  assert.match(nativeManifest, /androidx\.window\.extensions/)

  assert.match(nativeGradle, /isMinifyEnabled = true/)
  assert.match(nativeGradle, /isShrinkResources = true/)

  const proguardUrl = new URL("nativeapp/proguard-rules.pro", root)
  assert.equal(existsSync(proguardUrl), true, "nativeapp/proguard-rules.pro must exist")
  const proguard = readFileSync(proguardUrl, "utf8")
  assert.match(proguard, /-keep class dev\.rune\.\*\*/)
  assert.match(proguard, /-keep class com\.xiufeigo\.opencodeshell\.nativeapp\.\*\*/)

  assert.match(smoke, /OpenCodeRuneActivity/)
  assert.equal(smoke.includes(":rune"), false, "smoke.mjs must target main process, not :rune")

  const perfPatchUrl = new URL("patches/rune-android/0100-android-perf.patch", root)
  assert.equal(existsSync(perfPatchUrl), true, "patches/rune-android/0100-android-perf.patch must exist")
  const perfPatch = readFileSync(perfPatchUrl, "utf8")
  assert.match(perfPatch, /opt-level = 3/)
  assert.match(perfPatch, /g_any_key_deleted/)
  assert.match(perfPatch, /#\[cfg\(not\(target_arch = "wasm32"\)\)\]/)
})
