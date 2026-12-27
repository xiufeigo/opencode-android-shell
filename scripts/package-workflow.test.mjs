import test from "node:test"
import assert from "node:assert/strict"
import { createHash } from "node:crypto"
import { existsSync, readFileSync, statSync } from "node:fs"
import { runBestEffortCleanup, safeAdbLabel } from "./rune-android/smoke.mjs"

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

  assert.match(workflow, /node scripts\/rune-android\/version\.mjs/)
  assert.match(workflow, /scripts\/rune-android\/version\.test\.mjs/)
  assert.match(workflow, /-Pnativeapp\.versionName="\$\{\{\s*steps\.version\.outputs\.version_name\s*\}\}"/)
  assert.match(workflow, /-Pnativeapp\.versionCode="\$\{\{\s*steps\.version\.outputs\.version_code\s*\}\}"/)
  assert.match(workflow, /EXPECTED_CODE="\$\{\{\s*steps\.version\.outputs\.version_code\s*\}\}"/)
  assert.match(workflow, /EXPECTED_NAME="\$\{\{\s*steps\.version\.outputs\.version_name\s*\}\}"/)
  assert.match(workflow, /test "\$GITHUB_REF_NAME" = "v\$EXPECTED_NAME"/)
  assert.match(workflow, /steps\.version\.outputs\.upstream_tag/)
  assert.match(workflow, /steps\.version\.outputs\.upstream_commit_short/)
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

  assert.match(nativeGradle, /fun resolveNativeAppVersion/)
  assert.match(nativeGradle, /ZoneOffset\.ofHours\(8\)/)
  assert.match(nativeGradle, /versionCode = appVersion\.versionCode/)
  assert.match(nativeGradle, /versionName = appVersion\.versionName/)
  assert.equal(/versionName = "2\.0\./.test(nativeGradle), false, "nativeapp must not hardcode legacy 2.0.x versionName")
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
  assert.match(runeActivityMatch[0], /android:hardwareAccelerated="false"/)
  const appOpenTagMatch = nativeManifest.match(/<application\b[^>]*>/)
  assert.ok(appOpenTagMatch, "<application> tag must exist in AndroidManifest.xml")
  assert.equal(appOpenTagMatch[0].includes('android:hardwareAccelerated="false"'), false, "must not disable hardware acceleration globally on <application>")
  assert.equal(nativeManifest.includes('android:process=":rune"'), false, "must not run Rune in separate :rune process")
  assert.match(nativeManifest, /android:process=":pairing"/)
  assert.match(nativeManifest, /androidx\.window\.extensions/)

  const storeSource = readFileSync(new URL("nativeapp/src/main/java/com/xiufeigo/opencodeshell/nativeapp/NativeServerStore.kt", root), "utf8")
  assert.match(storeSource, /oc_native_server_vault/)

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
  assert.match(perfPatch, /--icf=safe/)
  assert.match(perfPatch, /max-page-size=16384/)
})

test("smoke script cleanup preserves primary errors and redacts adb command labels", async () => {
  const ran = []
  const warnings = []
  await assert.rejects(async () => {
    try {
      throw new Error("primary failure")
    } finally {
      await runBestEffortCleanup([
        { name: "force-stop", run: () => { ran.push("force-stop"); throw new Error("device offline") } },
        { name: "proxy", run: () => { ran.push("proxy") } },
        { name: "reverse-remove", run: () => { ran.push("reverse-remove"); throw new Error("adb reverse --remove failed (1)") } },
        { name: "cli", run: () => { ran.push("cli") } },
      ], (msg) => warnings.push(msg))
    }
  }, /primary failure/)
  assert.deepEqual(ran, ["force-stop", "proxy", "reverse-remove", "cli"])
  assert.equal(warnings.length, 2)
  assert.match(warnings[0], /force-stop.*device offline/)
  assert.match(warnings[1], /reverse-remove.*adb reverse --remove failed \(1\)/)

  assert.equal(safeAdbLabel(["reverse", "--remove", "tcp:12345"]), "adb reverse --remove")
  assert.equal(safeAdbLabel(["reverse", "tcp:0", "tcp:54321"]), "adb reverse")
  const startLabel = safeAdbLabel(["shell", "am", "start", "-W", "--es", "password", "secret-token"])
  assert.equal(startLabel, "adb shell am start")
  assert.equal(startLabel.includes("secret-token"), false)
  assert.equal(startLabel.includes("password"), false)
  assert.equal(safeAdbLabel(["shell", "pidof", "com.xiufeigo.opencodeshell"]), "adb shell pidof")

  assert.equal(smoke.includes('adb("shell", "pidof"'), false, "all pidof probes must use adbText")
  assert.match(smoke, /runBestEffortCleanup\(/)
})
