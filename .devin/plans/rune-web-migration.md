# 切换到 Rune Web 上游计划

把 Android 壳的界面上游从 `anomalyco/opencode` 的 Web UI 硬切到 `anomalyco/opencode-rune` 的 `apps/web`。
保留 Kotlin WebView 宿主、回环静态服务、签名和发布链。删除旧 UI 构建、补丁、终端适配、浏览器面板和 Electron 参考物。
每个 PR 必须同时通过单元、真机和性能验证。PR 顺序为 RUNE-1 到 RUNE-5。

## How to read this

One box is one unit of work. Every box names the evidence that checks it. A nested box is a sub-step of the box above it. Check a box only when its evidence exists, a file, a log line, a screenshot, a test run, or a SHA. The body is a how-to. The appendices explain and record.

The program invokes `/pstack:poteto-mode`, which loads its named nested playbook `playbooks/autopilot-stack.md` as a logical installed resource from the plugin root. 操作者负责合并。RUNE-2、RUNE-3、RUNE-4 改变交互，停在 merge-ready 等操作者评审。

Tests alone are not sufficient verification. A PR is verified only when its unit, live, and perf boxes are all checked.

## Program checklist

### Arm the program

- [ ] State the protocol and this plan to the operator, then stop. Start execution only on her explicit go.
- [ ] On her go, put this exact durable objective in `todo_write`. "执行 `.devin/plans/rune-web-migration.md`。按 RUNE-1、RUNE-2、RUNE-3、RUNE-4、RUNE-5 顺序推进。每个 PR 的单元、真机、性能框全部有证据才算完成。操作者合并，RUNE-2、RUNE-3、RUNE-4 停在 merge-ready。"
- [ ] Load these installed contracts at program start. Re-load them at every tick without assuming the consumer repository contains plugin files.
  - [ ] Invoke `/pstack:poteto-mode` and request its nested playbook `playbooks/autopilot-stack.md` by name.
  - [ ] Invoke `/pstack:swarm` for the fan-out contract.
  - [ ] Load `scripts/rune-web/verify.mjs` from the consumer project once RUNE-1 creates it.
  - [ ] Ask `/pstack:poteto-mode` to load its nested Opening a PR playbook by name.
  - [ ] Invoke `/pstack:principle-prove-it-works`, `/pstack:principle-outcome-oriented-execution`, and `/pstack:show-me-your-work` through their public skill names.
- [ ] Check `gt --version`. If `gt` is unavailable, return `capability: graphite-stack`, `status: unavailable` and stop for the operator to install Graphite. Do not flatten the stack into ad hoc merges.
- [ ] Arm the 30-minute audit tick with Devin's native `/loop`. Use PTY-backed `exec` plus `write_to_process` if its command is interactive. Treat Cloud wake chains as an unverified enhancement only.
- [ ] Use this tick prompt, verbatim. "Re-load the named execution playbook through `/pstack:poteto-mode` and the durable objective in todo_write. Audit the operation against both and fix drift in this tick. Check every active lane only through proven status or side effects. Classify unavailable liveness instead of guessing. A stuck writer must reach a terminal result or proven quiescence before a replacement gets its scope; otherwise emit the typed subagent-lifecycle capability refusal. Then send the operator a status message, whether or not anything changed, with the queue table of PR, owner, state, and head SHA, the verdicts since the last tick, what merged, open operator gates, and blockers."
- [ ] On the operator's hold or stand-down, stop new spawns. Wait for each writer's terminal result or proven quiescence; if unavailable, report the typed lifecycle refusal and do not claim cancellation or a delivered message.

### Spawn owners

- [ ] Spawn one owner per PR with the full lifecycle the execution playbook names.
- [ ] Follow this dependency graph. Start dependent work only after its parent merges, or base it on the parent branch when the execution playbook stacks.
  - [ ] RUNE-1 is first. It branches from `main`.
  - [ ] RUNE-2 after RUNE-1.
  - [ ] RUNE-3 after RUNE-2.
  - [ ] RUNE-4 after RUNE-3.
  - [ ] RUNE-5 after RUNE-4.
- [ ] Hold the file boundaries. RUNE-1 touches only `upstream-rune.json`, `scripts/rune-web/**`, `.github/workflows/rune-web.yml`, `docs/architecture/adr/0002-rune-web-upstream.md`, and `.devin/plans/**`. RUNE-2 touches only `webapp/**` and `upstream-rune.json`. RUNE-3 touches only deletions under `frontend/**`, `scripts/**`, and `webapp/src/test/**` plus the rewritten `scripts/check-architecture.mjs`. RUNE-4 touches only `webapp/**`, `frontend/rune-host/**`, and the new rune verify scripts. RUNE-5 touches only `.github/workflows/**`, `README.md`, `AGENTS.md`, `docs/**`, and `scripts/stage-distribution.mjs`.
- [ ] Hold the review gate. RUNE-2, RUNE-3, and RUNE-4 change an interaction. They wait for the operator's review in chat with the evidence artifacts applicable to their surfaces before merge.

### PR mechanics, for every PR

- [ ] Open the PR ready, never draft, with `gh pr create` through `exec`, or with Graphite `gt` for a stack. If `gt` is unavailable, return the typed `capability: graphite-stack`, `status: unavailable` refusal from the `devin-tools` logical installed resource loaded by `/pstack:poteto-mode`; never flatten the stack.
- [ ] Run the repo's lint and typecheck once before the PR-facing push. Push with hooks on.
- [ ] Run the internal Code deslop adapter from the `devin-tools` logical installed resource loaded by `/pstack:poteto-mode` before each commit and `/pstack:no-comments` before review. `/pstack:unslop` remains prose-only.
- [ ] Triage every Bugbot and security-reviewer comment per the `bugbot-triage` logical installed resource loaded by `/pstack:poteto-mode`.
- [ ] Rebase onto current trunk before babysit and again before the merge-ready report.

### Verdict and merge, for every PR

- [ ] At the merge-ready head SHA, invoke `/pstack:swarm`. One gates lane. The ten live lanes from the PR's **Verify, live** block. The perf lane from its **Verify, perf** block. One audit lane that reads the diff and the receipts and distrusts the PR body.
- [ ] Clean only when every lane is `PASS`. Findings go back to the owner. A new head gets a fresh swarm and a fresh verdict.
- [ ] Append the PR to the Graphite stack only after the root's clean verdict at the exact head SHA. The operator lands the stack.

### Boot recipe, for every live lane

Each live lane runs in an isolated local worktree at the PR head. Android lanes map `control-ui` intent to `browser_preview` plus ADB and CDP through `scripts/rune-web/verify.mjs`. Computer Use and recordings are an unverified Cloud enhancement only.

- [ ] `git fetch origin <head-branch> && git checkout <head SHA>`.
- [ ] Start the emulator with `"$ANDROID_HOME/emulator/emulator" -avd Pixel_10 -no-snapshot -no-boot-anim`. Wait for `adb shell getprop sys.boot_completed` to print `1`. Start a second lane set on `Pixel_Tablet_API35` where the lane names a tablet.
- [ ] Run `node scripts/rune-web/build.mjs` when the lane needs a fresh bundle, then `./gradlew :webapp:assembleDebug`. Install with `adb install -r webapp/build/outputs/apk/debug/webapp-debug.apk`. Start `com.xiufeigo.opencodeshell.debug/com.xiufeigo.opencodeshell.web.WebHostActivity`.
- [ ] Deliver input only through ADB and the CDP helpers in `scripts/android-webview-cdp.mjs`. Read diagnostics from `logcat`, `dumpsys meminfo`, and `Performance.getEntriesByType('mark')`.
- [ ] Save each required local evidence artifact under `/tmp/swarm-<pr-id>/worker-<n>/` with the applicable `.png`, `.txt`, `.log`, or `.json` extension and return the paths with the report.

## 固定 Rune Web 上游并建立可重复构建 (RUNE-1)

**Depends on.** None.

**Files.**

- [ ] Create `upstream-rune.json` as the only authority for the rune repository, `dev` commit, and expected web build identity.
- [ ] Create `scripts/rune-web/build.mjs`. It checks out the pinned commit, runs the upstream `scripts/web.ps1 -NoServe`, stages the static output, and writes `opencode-build.json`.
- [ ] Create `scripts/rune-web/package.json`, `scripts/rune-web/package-lock.json`, and `scripts/rune-web/verify.mjs` for headless Chromium smoke lanes.
- [ ] Create `.github/workflows/rune-web.yml` with Rust, Zig, wasm-bindgen, and cargo caches.
- [ ] Create `docs/architecture/adr/0002-rune-web-upstream.md`.

**Build.**

- [ ] Pin `upstream-rune.json` to `https://github.com/anomalyco/opencode-rune` at a `dev` commit. Record the commit, not a branch name. Reject a dirty or missing checkout.
- [ ] In `scripts/rune-web/build.mjs`, clone with `--filter=blob:none`, check out the pinned commit, and run `pwsh scripts/web.ps1 -NoServe -Out <staging>`. Use Node 18 or newer for the upstream `web-*.mjs` steps. Do not require Bun.
- [ ] Fail the build unless the staging folder contains `index.html`, `app.js`, `app_bg.wasm`, `sw.js`, `manifest.webmanifest`, `i18n/zh.json`, and `i18n/zht.json`. Record byte counts and SHA-256 for `app.js`, `app_bg.wasm`, and `index.html` in `opencode-build.json`.
- [ ] In `scripts/rune-web/verify.mjs`, serve the staging folder on `127.0.0.1`, launch headless Chromium, connect to a test OpenCode server, and fail on a missing first frame or a console exception.
- [ ] In `.github/workflows/rune-web.yml`, run the build and the smoke lane on `ubuntu-24.04`. Cache `~/.cargo`, `~/.rustup`, the wasm-bindgen binary, and the libghostty-vt cache.

**You see.**

- [ ] `node scripts/rune-web/build.mjs` prints the pinned commit, the staging path, and the `app_bg.wasm` byte count.
- [ ] `node scripts/rune-web/verify.mjs` prints `first frame` and exits 0. The evidence JSON contains the `web.first.presented` mark.

**Verify, unit.** Tests alone are not sufficient verification. A PR is verified only when its unit, live, and perf boxes are all checked.

- [ ] Add `scripts/rune-web/build.test.mjs`. It rejects a missing pin, a dirty checkout, and a staging folder without `app_bg.wasm`. Run `node --test scripts/rune-web/build.test.mjs`.
- [ ] Add a manifest test that recomputes SHA-256 from the staged files and compares it with `opencode-build.json`. Run `node --test scripts/rune-web/build.test.mjs`.

**Verify, live.** Tests alone are not sufficient verification. A PR is verified only when its unit, live, and perf boxes are all checked. Ten lanes using the configured `swarm workers` role at the PR head, per the boot recipe. Record the proven route without claiming that `run_subagent` selected a model.

- [ ] Lane 1. Build on a clean `ubuntu-24.04` worktree with cold caches. Save `cold-build.log`. Pass when the build exits 0 and the manifest hashes match.
- [ ] Lane 2. Build on a clean Windows worktree with the documented Rust, Zig, and wasm-bindgen toolchain. Save `windows-build.log`. Pass when the build exits 0 and the staged file list equals the Linux list.
- [ ] Lane 3. Serve the bundle on `127.0.0.1` and open it in headless Chromium with WebGPU enabled. Save `webgpu-frame.png`. Pass when the session list renders.
- [ ] Lane 4. Force the CPU renderer with `RUNE_CPU_FIRST=only`. Save `cpu-frame.png`. Pass when the session list renders and `web.first.presented` exists.
- [ ] Lane 5. Connect to the local `dev` server used by the prototype. Save `dev-server.json`. Pass when `/api/info` and the session list both succeed.
- [ ] Lane 6. Connect to an official `v2.4.3` server. Save `release-server.json`. Pass when the session list renders, or record the exact incompatible endpoint and stop the program for an operator decision.
- [ ] Lane 7. Open a session and send one prompt. Save `prompt-roundtrip.log`. Pass when the assistant reply appears.
- [ ] Lane 8. Open the terminal panel and run `echo rune-ok`. Save `terminal.log`. Pass when the output contains `rune-ok`.
- [ ] Lane 9. Reload with the network offline after the first load. Save `offline-reload.png`. Pass when the shell starts from the service worker cache and reports the server as unreachable.
- [ ] Lane 10. Run the smoke lane with a corrupted `app_bg.wasm`. Save `corrupt-wasm.log`. Pass when the verifier exits non-zero and names the hash mismatch.

**Verify, perf.** Tests alone are not sufficient verification. A PR is verified only when its unit, live, and perf boxes are all checked.

- [ ] Metric. Staged bundle bytes and warm build wall time.
- [ ] Probe. Run `node scripts/rune-web/build.mjs` three times on the same warm cache and record the median. Measure the staging folder with `du -sb`.
- [ ] Baseline. Record the current `node frontend/android/build.mjs` warm median and the current `webapp/src/main/assets/www/ui` byte count of 87,665,220 first.
- [ ] Rule. Fail when the staged bundle exceeds 90,000,000 bytes or the warm build exceeds 15 minutes.

**Review gate.** None. RUNE-1 is not review-gated.

**Merge.**

- [ ] Root's clean verdict at the exact head SHA.
- [ ] Bugbot triage done.
- [ ] Rebased onto current trunk after the verdict, patch-id unchanged.
- [ ] The owner appends RUNE-1 to the Graphite stack. The operator lands it.

## 硬切 APK 内界面到 Rune Web (RUNE-2)

**Depends on.** RUNE-1.

**Files.**

- [ ] Replace all files under `webapp/src/main/assets/www/ui/` with the staged rune bundle. Delete the old `oa/` directory and the old generated chunks.
- [ ] Edit `webapp/src/main/java/com/xiufeigo/opencodeshell/web/host/LocalUiOriginServer.kt` to add `.otf`, `.aff`, and `.dic` MIME types and to remove the `/oc-terminal.js` special case.
- [ ] Edit `webapp/src/main/java/com/xiufeigo/opencodeshell/web/host/WebViewPreflight.kt` to require the JSPI-capable WebView major version.
- [ ] Edit `webapp/src/main/java/com/xiufeigo/opencodeshell/web/host/WebViewBootstrapHost.kt` to stop installing the legacy facade, perf probe, and preflight probe. Install only the rune first-content probe.
- [ ] Edit `webapp/build.gradle.kts` to bump `versionCode` and `versionName`.
- [ ] Edit the affected files under `webapp/src/test/java/com/xiufeigo/opencodeshell/web/`.

**Build.**

- [ ] Copy the RUNE-1 staging output into `webapp/src/main/assets/www/ui/` with `scripts/rune-web/build.mjs --stage-android`. Keep the generated `opencode-build.json` at `ui/opencode-build.json`.
- [ ] In `WebViewPreflight.kt`, set `MIN_MAJOR` to 137. Update the diagnostic copy to name JSPI and the required WebView version. Keep the existing diagnostic query parameters.
- [ ] In `WebViewBootstrapHost.kt`, remove the `installFacade`, `installPerfProbe`, and `installPreflightProbe` calls. Add one document-start script that forwards the rune `runepresent` event to the native first-content callback.
- [ ] In `LocalUiOriginServer.kt`, serve `.wasm` as `application/wasm`, `.otf` as `font/otf`, and `.aff` and `.dic` as `application/octet-stream`. Remove the `/oc-terminal.js` branch.
- [ ] Set `versionCode` to 78 and `versionName` to `3.0.0` in `webapp/build.gradle.kts`.

**You see.**

- [ ] A debug APK opens `http://127.0.0.1:4173/` and renders the rune session list. `logcat` shows no request for `/oc-terminal.js`, `/oc-host.js`, or `/ui/oa/`.
- [ ] A WebView older than 137 shows the updated diagnostic page instead of a blank screen.

**Verify, unit.** Tests alone are not sufficient verification. A PR is verified only when its unit, live, and perf boxes are all checked.

- [ ] Update `LocalUiOriginServerTest.kt` to assert the rune `index.html`, `app.js`, and `app_bg.wasm` are served with the expected MIME types. Run `./gradlew :webapp:testDebugUnitTest --tests '*LocalUiOriginServerTest*'`.
- [ ] Update the preflight tests to assert that major 136 is blocked and major 137 is allowed. Run `./gradlew :webapp:testDebugUnitTest --tests '*WebViewPreflight*'`.
- [ ] Add a test that the document-start script contains the `runepresent` listener and no legacy `__ocAndroid` facade. Run `./gradlew :webapp:testDebugUnitTest --tests '*WebViewBootstrapHost*'`.
- [ ] Run `./gradlew :webapp:testDebugUnitTest` and `./gradlew :webapp:assembleDebug`.

**Verify, live.** Tests alone are not sufficient verification. A PR is verified only when its unit, live, and perf boxes are all checked. Ten lanes using the configured `swarm workers` role at the PR head, per the boot recipe. Record the proven route without claiming that `run_subagent` selected a model.

- [ ] Lane 1. Cold start on `Pixel_10`. Save `cold-start.png`. Pass when the rune session list is visible and `web.first.presented` is present.
- [ ] Lane 2. Cold start on `Pixel_Tablet_API35`. Save `tablet-start.png`. Pass when the layout uses the wide form and the session list is visible.
- [ ] Lane 3. Open a session and send one prompt. Save `prompt.png`. Pass when the assistant reply renders.
- [ ] Lane 4. Open the terminal and run `echo rune-ok`. Save `terminal.png`. Pass when `rune-ok` appears.
- [ ] Lane 5. Open settings and switch the theme. Save `theme.png`. Pass when the page and the system bars follow the selected theme.
- [ ] Lane 6. Rotate to landscape and back. Save `rotation.png`. Pass when the same session stays visible and the composer remains usable.
- [ ] Lane 7. Tap the composer and type with the IME. Save `ime.png`. Pass when the composer stays above the keyboard and the text is committed.
- [ ] Lane 8. Open a file from the session and use the file chooser. Save `file-chooser.log`. Pass when the selected file reaches the page.
- [ ] Lane 9. Force the CPU renderer by disabling WebGPU in the WebView debug flags. Save `cpu-renderer.png`. Pass when the session list renders and `web.gpu.failed` or the CPU-only mark is recorded.
- [ ] Lane 10. Install over the previous release APK without clearing data. Save `upgrade.png`. Pass when the app opens the rune UI and the old `oa/` assets are absent from the installed package.

**Verify, perf.** Tests alone are not sufficient verification. A PR is verified only when its unit, live, and perf boxes are all checked.

- [ ] Metric. Cold start time to first presented frame.
- [ ] Probe. Run `adb shell am start -W` five times after `am force-stop`, and read `web.first.presented` through CDP on the same runs.
- [ ] Baseline. Record the trunk's `am start -W` median and first-content median on the same AVD before the switch.
- [ ] Rule. Fail when the median `am start -W` time exceeds the baseline by more than 20 percent, or when `web.first.presented` exceeds 5,000 ms.

**Review gate.** The operator reviews before merge.

- [ ] Collect the applicable lane evidence artifacts under `.devin/plans/evidence/RUNE-2/`.
- [ ] State why each evidence type matches its surface. Android WebView lanes use `.png` for screens and `.log` or `.json` for marks and requests.
- [ ] Post the session list, prompt, terminal, IME, rotation, and upgrade artifacts for operator review. Stop at merge-ready. Wait for the operator's click.

**Merge.**

- [ ] Root's clean verdict at the exact head SHA.
- [ ] Bugbot triage done.
- [ ] Rebased onto current trunk after the verdict, patch-id unchanged.
- [ ] The owner appends RUNE-2 to the Graphite stack. The operator lands it.

## 删除旧上游和 Electron 适配层 (RUNE-3)

**Depends on.** RUNE-2.

**Files.**

- [ ] Delete `frontend/android/`, `frontend/terminal/`, `frontend/remote-browser/`, `frontend/embedded-ui/`, `frontend/web/`, and `frontend/host-runtime/`.
- [ ] Delete `webapp/src/main/assets/www/oc-host.js`, `oc-perf.js`, `oc-preflight.js`, and `oc-terminal.js`.
- [ ] Delete the old verify scripts and the old i18n and patch scripts under `scripts/`.
- [ ] Rewrite `scripts/check-architecture.mjs` for the rune upstream and the remaining host boundaries.
- [ ] Delete tests under `webapp/src/test/**` whose subject no longer exists.

**Build.**

- [ ] Remove every reference to `frontend/android/upstream.json`, `ui.patch`, `upstream.patch`, `_upstream`, and `packages/desktop` from tracked files.
- [ ] Keep `frontend/branding/` only if `SOURCE.md` and the launcher assets are still referenced. Otherwise delete it.
- [ ] Keep `plugins/server-browser/` as a server-side tool. Remove only its Android panel integration and the generated `frontend/remote-browser/rpc.ts` contract.
- [ ] Keep the generic ADB helpers `scripts/android-webview-cdp.mjs`, `scripts/verify-android-common.mjs`, and `scripts/verify-android-server-lifecycle.mjs` for RUNE-4.
- [ ] Rewrite `scripts/check-architecture.mjs` to assert the rune pin, the `ui/opencode-build.json` hashes, the absence of `oa/`, and the host module boundaries.
- [ ] Delete `scripts/verify-android-back.mjs`, `verify-android-backend.mjs`, `verify-android-file-picker.mjs`, `verify-android-fonts.mjs`, `verify-android-menus-device.mjs`, `verify-android-mobile-shell-device.mjs`, `verify-android-navigation.mjs`, `verify-android-navigation-device.mjs`, `verify-android-resize.mjs`, `verify-android-resize-device.mjs`, `verify-android-scheme.mjs`, `verify-android-shell-layout.mjs`, `verify-android-sidebar-groups-device.mjs`, `verify-android-terminal-device.mjs`, `verify-android-terminal-release.mjs`, `verify-android-terminal-session-recovery.mjs`, `verify-android-ui-server.mjs`, `verify-provider-icons.mjs`, `verify-server-browser-ui.mjs`, `verify-server-browser-unavailable.mjs`, `regenerate-android-ui-patch.mjs`, `extract-i18n.mjs`, and `start-server-browser-test.mjs`.
- [ ] Keep `scripts/verify-server-browser.mjs` and the server plugin tests. Keep `scripts/log-decision.mjs`.

**You see.**

- [ ] `node scripts/check-architecture.mjs` exits 0 on the new tree.
- [ ] `git grep -n "opencode-android-shell\|_upstream\|oc-terminal\|ui\.patch" -- ':!research' ':!docs/architecture/decisions.tsv'` returns nothing except historical notes that the operator approves.

**Verify, unit.** Tests alone are not sufficient verification. A PR is verified only when its unit, live, and perf boxes are all checked.

- [ ] Run `node scripts/check-architecture.mjs`.
- [ ] Run `./gradlew :webapp:testDebugUnitTest`. Delete or rewrite every test that referenced the removed assets, then run it again.
- [ ] Run `node --test scripts/rune-web/build.test.mjs` and the server plugin tests.

**Verify, live.** Tests alone are not sufficient verification. A PR is verified only when its unit, live, and perf boxes are all checked. Ten lanes using the configured `swarm workers` role at the PR head, per the boot recipe. Record the proven route without claiming that `run_subagent` selected a model.

- [ ] Lane 1. Cold start on `Pixel_10`. Save `clean-start.png`. Pass when the rune session list renders with no console 404.
- [ ] Lane 2. Open a session and send one prompt. Save `clean-prompt.png`. Pass when the assistant reply renders.
- [ ] Lane 3. Open the terminal and run `ls`. Save `clean-terminal.png`. Pass when the command output renders.
- [ ] Lane 4. Open settings and change the model. Save `clean-settings.png`. Pass when the change persists after reload.
- [ ] Lane 5. Attach an image through the file chooser. Save `clean-attach.png`. Pass when the image appears in the composer.
- [ ] Lane 6. Use the browser tool from a session with `plugins/server-browser` installed on the server. Save `server-browser.log`. Pass when the tool returns a result.
- [ ] Lane 7. Reload the page. Save `clean-reload.png`. Pass when the service worker serves the shell and the app reconnects.
- [ ] Lane 8. Kill and relaunch the app. Save `clean-relaunch.png`. Pass when the last server and session restore.
- [ ] Lane 9. Run `git status --short` in the PR worktree. Save `clean-tree.txt`. Pass when no deleted path is referenced by a tracked file.
- [ ] Lane 10. Build the release APK with `:webapp:assembleRelease`. Save `clean-release.log`. Pass when the build succeeds and `apksigner verify --print-certs` shows the expected certificate.

**Verify, perf.** Tests alone are not sufficient verification. A PR is verified only when its unit, live, and perf boxes are all checked.

- [ ] Metric. Release APK bytes and tracked file count under `webapp/src/main/assets/www`.
- [ ] Probe. Run `./gradlew :webapp:assembleRelease`, then `stat -c%s webapp/build/outputs/apk/release/webapp-release.apk` and `git ls-files webapp/src/main/assets/www | wc -l`.
- [ ] Baseline. Record the trunk APK bytes and asset file count first. The current release APK is 60,184,125 bytes.
- [ ] Rule. Fail when the release APK grows above the baseline, or when the tracked asset file count does not fall below 100.

**Review gate.** The operator reviews before merge.

- [ ] Collect the applicable lane evidence artifacts under `.devin/plans/evidence/RUNE-3/`.
- [ ] State why each evidence type matches its surface. Android WebView lanes use `.png` for screens and `.log` or `.txt` for build and tree checks.
- [ ] Post the clean start, prompt, terminal, release, and tree artifacts for operator review. Stop at merge-ready. Wait for the operator's click.

**Merge.**

- [ ] Root's clean verdict at the exact head SHA.
- [ ] Bugbot triage done.
- [ ] Rebased onto current trunk after the verdict, patch-id unchanged.
- [ ] The owner appends RUNE-3 to the Graphite stack. The operator lands it.

## 在 Rune 上重建 Android 宿主集成 (RUNE-4)

**Depends on.** RUNE-3.

**Files.**

- [ ] Create `frontend/rune-host/rune-bootstrap.js` and `frontend/rune-host/README.md`.
- [ ] Edit `webapp/src/main/java/com/xiufeigo/opencodeshell/web/host/WebViewBootstrapHost.kt` to install the rune bootstrap with the capability-token channel.
- [ ] Edit `webapp/src/main/java/com/xiufeigo/opencodeshell/web/host/BackNavigationHost.kt` to use WebView history.
- [ ] Edit `webapp/src/main/java/com/xiufeigo/opencodeshell/web/host/InsetsHost.kt`, `ImeViewportResizeHost.kt`, `SystemUiThemeHost.kt`, and `WebViewViewportFactory.kt` only where the rune page needs host values.
- [ ] Delete `NotifierHost.kt`, `NotificationLaunchHost.kt`, `NotificationPermissionHost.kt`, `RoundActivityTracker.kt`, and their tests.
- [ ] Edit `webapp/src/main/java/com/xiufeigo/opencodeshell/web/WebHostActivity.kt`, `WebHostApp.kt`, `web/host/WebHostBridge.kt`, `WebHostBridgeHost.kt`, `BackgroundLifecycleHost.kt`, `KeepScreenOnHost.kt`, and `AndroidManifest.xml` to remove the notification and round-power wiring and the `POST_NOTIFICATIONS` permission.
- [ ] Create `scripts/verify-rune-back.mjs`, `scripts/verify-rune-ime.mjs`, `scripts/verify-rune-theme.mjs`, and `scripts/verify-rune-upgrade.mjs`.

**Build.**

- [ ] In `rune-bootstrap.js`, listen for `runepresent`, `runeStages`, and page errors. Send only bounded diagnostics through the existing capability-token channel. Do not expose a general native API to the page.
- [ ] In `BackNavigationHost.kt`, call `webView.goBack()` when `webView.canGoBack()` is true. Otherwise return to Android's default back behavior. Do not call `window.__ocAndroid.onBack()`.
- [ ] Remove the old safe-area overrides that force `--safe-area-inset-bottom` to zero. Let the rune page use `env(safe-area-inset-*)`. Keep a host override only when a device lane proves it necessary.
- [ ] Delete `NotifierHost.kt`, `NotificationLaunchHost.kt`, `NotificationPermissionHost.kt`, `RoundActivityTracker.kt`, and the notification shim pieces. In the same change, remove their imports, fields, and calls from `WebHostActivity.kt`, `WebHostApp.kt`, `WebHostBridge.kt`, `WebHostBridgeHost.kt`, `BackgroundLifecycleHost.kt`, and `KeepScreenOnHost.kt`. Remove `POST_NOTIFICATIONS` from `AndroidManifest.xml` and delete the notification and round-activity tests. Record the lost behavior in Appendix C.
- [ ] Remove the round-based keep-screen sensor. Keep `FLAG_KEEP_SCREEN_ON` only while the Activity is visible and the screen is on. Record the behavior change in Appendix C.
- [ ] Keep `FileChooserHost`, `CameraPermissionHost`, `LocalUiOriginServer`, `LegacyBridgeChannel`, and the startup recovery hosts.
- [ ] In the new verify scripts, drive real APK WebViews through ADB and CDP and save screenshots, marks, and logs.

**You see.**

- [ ] Android back closes the current rune surface, then leaves the app at the root. No `__ocAndroid` object exists in the page.
- [ ] The composer stays above the IME on the phone AVD in both gesture and three-button navigation.
- [ ] `adb shell dumpsys package com.xiufeigo.opencodeshell.debug` shows no `POST_NOTIFICATIONS` permission.

**Verify, unit.** Tests alone are not sufficient verification. A PR is verified only when its unit, live, and perf boxes are all checked.

- [ ] Add `BackNavigationHostTest.kt` for the history and root cases. Run `./gradlew :webapp:testDebugUnitTest --tests '*BackNavigationHostTest*'`.
- [ ] Add `RuneBootstrapTest.kt` for the bounded `runepresent` message and the capability token. Run `./gradlew :webapp:testDebugUnitTest --tests '*RuneBootstrapTest*'`.
- [ ] Update `ImeViewportResizeTest.kt`, `NavigationBarVisualTest.kt`, and `SystemUiThemeHost` tests for the rune page. Run `./gradlew :webapp:testDebugUnitTest`.
- [ ] Run the four new `scripts/verify-rune-*.mjs` scripts against a local AVD.

**Verify, live.** Tests alone are not sufficient verification. A PR is verified only when its unit, live, and perf boxes are all checked. Ten lanes using the configured `swarm workers` role at the PR head, per the boot recipe. Record the proven route without claiming that `run_subagent` selected a model.

- [ ] Lane 1. Open a session, then press Android back. Save `back-session.png`. Pass when the session list returns and the app does not exit.
- [ ] Lane 2. Press Android back at the root. Save `back-root.log`. Pass when the Activity finishes.
- [ ] Lane 3. Open a dialog, then press Android back. Save `back-dialog.png`. Pass when the dialog closes and the session stays open.
- [ ] Lane 4. Use gesture navigation on `Pixel_10` with the IME open. Save `gesture-ime.png`. Pass when the composer sits above the keyboard and clear of the gesture handle.
- [ ] Lane 5. Switch to three-button navigation with the IME open. Save `three-button-ime.png`. Pass when the composer sits above the keyboard and the navigation bar.
- [ ] Lane 6. Repeat the IME lane on `Pixel_Tablet_API35`. Save `tablet-ime.png`. Pass when the composer stays visible and no content is clipped.
- [ ] Lane 7. Toggle dark and light theme. Save `theme-system-bars.png`. Pass when the page and the system bar icons both change.
- [ ] Lane 8. Rotate during an active response. Save `rotate-stream.png`. Pass when the stream continues and no duplicate message appears.
- [ ] Lane 9. Background the app during an active response, then return. Save `background-resume.png`. Pass when the response completes once and the app does not crash.
- [ ] Lane 10. Upgrade from the RUNE-2 APK to the RUNE-4 APK without clearing data. Save `upgrade-cache.png`. Pass when the new bundle loads, the old service worker cache is removed, and the saved server remains.

**Verify, perf.** Tests alone are not sufficient verification. A PR is verified only when its unit, live, and perf boxes are all checked.

- [ ] Metric. Rune wasm linear memory after opening 20 sessions, and back-navigation latency.
- [ ] Probe. Read `globalThis.__runeWasm.memory.buffer.byteLength` through CDP. Measure `history.back()` to the next `runepresent` or frame callback with `performance.now()`.
- [ ] Baseline. Record both values on the RUNE-3 head first.
- [ ] Rule. Fail when wasm memory grows more than 10 percent over the RUNE-3 baseline, or when back latency exceeds 500 ms at the median.

**Review gate.** The operator reviews before merge.

- [ ] Collect the applicable lane evidence artifacts under `.devin/plans/evidence/RUNE-4/`.
- [ ] State why each evidence type matches its surface. Android WebView lanes use `.png` for screens and `.log` or `.json` for latency, memory, and permission checks.
- [ ] Post the back, IME, theme, rotation, and upgrade artifacts for operator review. Call out the removed notification and keep-screen behavior. Stop at merge-ready. Wait for the operator's click.

**Merge.**

- [ ] Root's clean verdict at the exact head SHA.
- [ ] Bugbot triage done.
- [ ] Rebased onto current trunk after the verdict, patch-id unchanged.
- [ ] The owner appends RUNE-4 to the Graphite stack. The operator lands it.

## 更新 CI、发布物和文档 (RUNE-5)

**Depends on.** RUNE-4.

**Files.**

- [ ] Edit `.github/workflows/package.yml`, `.github/workflows/build.yml`, and `.github/workflows/rune-web.yml`.
- [ ] Rewrite `scripts/stage-distribution.mjs` for the rune web bundle.
- [ ] Edit `README.md`, `AGENTS.md`, and `docs/architecture/`.
- [ ] Create `docs/rune-web.md`.

**Build.**

- [ ] In `package.yml`, replace the old `frontend/android/build.mjs`, terminal, and old verify steps with the RUNE-1 build and the RUNE-4 verify scripts. Keep the server plugin build only if the operator keeps `plugins/server-browser`.
- [ ] Keep `actions/setup-java`, the Android SDK setup, the signing environment, `:webapp:testDebugUnitTest`, `:webapp:assembleRelease`, and the certificate checks unchanged.
- [ ] In `stage-distribution.mjs`, zip the staged rune web folder as `opencode-rune-web-<version>.zip`. Keep the server plugin zip only when the plugin stays.
- [ ] Update `README.md` to describe the rune upstream, the JSPI requirement, the build commands, and the removed features. Do not duplicate the mutable pin values that `upstream-rune.json` owns.
- [ ] Update `AGENTS.md` to name `upstream-rune.json` as the UI authority and to keep the existing keystore rules unchanged.
- [ ] In `docs/rune-web.md`, record the local toolchain, the build command, the AVD lanes, the server compatibility matrix, and the rollback command.
- [ ] Add a release check that installs the release APK on a clean emulator and verifies the certificate SHA-256 `760dc05fb4d1a125ed82cf9bff8eee622c7244d44b6ddc82a4c34e0b37b820e6`.

**You see.**

- [ ] A tag build publishes the APK, the rune web zip, the optional server plugin zip, and `SHA256SUMS`.
- [ ] `README.md` and `docs/rune-web.md` contain no Electron or `packages/app` build instructions.

**Verify, unit.** Tests alone are not sufficient verification. A PR is verified only when its unit, live, and perf boxes are all checked.

- [ ] Run `node scripts/check-architecture.mjs`.
- [ ] Run `node --test scripts/rune-web/build.test.mjs` and the server plugin tests.
- [ ] Run `./gradlew :webapp:testDebugUnitTest`.
- [ ] Add a workflow test that asserts `package.yml` calls the rune build and does not call `frontend/android/build.mjs`. Run it in CI.

**Verify, live.** Tests alone are not sufficient verification. A PR is verified only when its unit, live, and perf boxes are all checked. Ten lanes using the configured `swarm workers` role at the PR head, per the boot recipe. Record the proven route without claiming that `run_subagent` selected a model.

- [ ] Lane 1. Run the full workflow on a branch with cold caches. Save `ci-cold.log`. Pass when every job succeeds.
- [ ] Lane 2. Run the full workflow again with warm caches. Save `ci-warm.log`. Pass when every job succeeds and the cache restores.
- [ ] Lane 3. Build a release candidate from a tag on a clean runner. Save `release-build.log`. Pass when the APK and the zips are produced.
- [ ] Lane 4. Verify the release APK signature. Save `apksigner.txt`. Pass when the certificate SHA-256 equals the expected value.
- [ ] Lane 5. Install the release APK on a clean `Pixel_10` AVD. Save `release-install.png`. Pass when the rune session list renders.
- [ ] Lane 6. Install the release APK on a clean `Pixel_Tablet_API35` AVD. Save `release-tablet.png`. Pass when the wide layout renders.
- [ ] Lane 7. Download the rune web zip and serve it locally. Save `web-zip.png`. Pass when the session list renders in desktop Chromium.
- [ ] Lane 8. Install the server plugin zip on a test server and run the browser tool. Save `plugin-install.log`. Pass when the tool returns a result.
- [ ] Lane 9. Check the release notes and `SHA256SUMS`. Save `release-notes.txt`. Pass when every published file has a checksum and the notes name the rune commit.
- [ ] Lane 10. Run the documented rollback command on a test branch. Save `rollback.log`. Pass when the previous APK and UI pin are restored without touching signing.

**Verify, perf.** Tests alone are not sufficient verification. A PR is verified only when its unit, live, and perf boxes are all checked.

- [ ] Metric. End-to-end CI wall time for the release workflow.
- [ ] Probe. Read the workflow duration from `gh run view --json jobs` for the PR head and for the baseline runs.
- [ ] Baseline. Record the median duration of the last five successful `package.yml` runs on `main` first.
- [ ] Rule. Fail when the warm release workflow exceeds 45 minutes, or when it exceeds the baseline by more than 15 minutes.

**Review gate.** None. RUNE-5 is not review-gated.

**Merge.**

- [ ] Root's clean verdict at the exact head SHA.
- [ ] Bugbot triage done.
- [ ] Rebased onto current trunk after the verdict, patch-id unchanged.
- [ ] The owner appends RUNE-5 to the Graphite stack. The operator lands it.

## Close the program

- [ ] Every box above is checked with its evidence.
- [ ] Reply to the operator with the stack root and tip links, one verdict line per PR, the removed feature list, and any parked item.

## Appendix A. Prototype evidence

The prototype ran on branch `rune` at base SHA `414374ff11ab871cde1db06077cfaf9f00e88457`. It did not change tracked files. It loaded the upstream `dev` web artifact into the existing debuggable Android WebView through CDP.

Evidence files produced in this session.

- `.devin/plans/evidence/rune-prototype-metrics.json` records the artifact hashes, device, server, and marks.
- `.devin/plans/evidence/rune-webview-probe.log` records the CDP probe output.
- `C:/tmp/rune-shot2.png` shows the rune session list on `Pixel_10`. It contains private session titles and stays local.
- Upstream workflow run `https://github.com/anomalyco/opencode-rune/actions/runs/47324712459` supplied the tested artifact at commit `51567bcb028ba0525109dd9cae0e60cfbd480c98`.

What the prototype proved.

- Android WebView `145.0.7632.218` on API 35 exposes `WebAssembly.Suspending`. The page reached `compiled` at 685 ms and `web.first.presented` at 938 ms.
- `navigator.gpu` exists on this AVD, but the page recorded `web.gpu.failed` at 1,046 ms and stayed on the CPU canvas. The session list rendered, a prompt round-trip worked, and a five-second `requestAnimationFrame` sample ran at 60 fps.
- The tested `app_bg.wasm` is 44,030,270 bytes with SHA-256 `ce7a1ac645de57feb925003137b4bf160f96a20b65e8f03b7fcb5f45ecc5c9d0`. The full staging folder is 76,976,788 bytes.
- The page connected to the local OpenCode server with a password, loaded the session list, and registered its service worker.

What stays unproven.

- A source build of `apps/web` on this Windows machine. Rust, Zig, Bun, and wasm-bindgen are not installed here. RUNE-1 must prove the source build on Windows and Ubuntu.
- Compatibility with an official `v2.4.3` server. The prototype used the local `dev` server.
- Behavior on a WebView older than 137, on low-memory devices, and on GPUs that fail the CPU renderer's performance needs.
- Safe-area, IME, back, and upgrade behavior inside the actual APK. The prototype ran in the existing WebView but not through the new `4173` origin and the new host bootstrap.

## Appendix B. Alternatives rejected

- **Native rune embedding through winit and android-activity.** The upstream `rune` framework has Android examples, but `opencode-rune` has no Android target, no JNI surface, and no app-level Android CI. The web path is already proven on the device. Native embedding would add a new platform port before it could replace the UI.
- **Load the rune web app from the OpenCode server.** This removes the bundled asset problem but makes the UI version depend on the server, breaks offline start, and gives up the shell's self-contained release. The current architecture deliberately ships the UI in the APK.
- **Keep the old host facade as a compatibility layer.** The old facade patches fetch, notifications, terminal settings, and upstream routes. Rune does not call it. Keeping it would add dead code and a second behavior path for no user benefit.
- **Download upstream CI artifacts at build time.** The upstream artifact has a 14-day retention and requires cross-repository authentication. A pinned source build matches this repository's existing reproducibility rule.
- **Keep Android notifications through host-side SSE.** The host would need the server credential and the session event stream. That violates the current red line that the host never holds or forwards credentials.
- **Stay on the old UI and only rename the upstream.** This does not deliver the requested switch and leaves the Electron-era patch and terminal stack in place.

## Appendix C. Risks

- **JSPI floor.** WebView 136 and older cannot start rune. RUNE-2 raises the preflight to 137. Watch the diagnostic rate and the user reports from devices with frozen WebViews.
- **CPU rendering.** Many devices will not have a usable WebGPU adapter. The CPU canvas works, but it costs battery and memory. RUNE-2 and RUNE-4 measure memory and frame rate. Stop if a mid-tier device cannot hold 30 fps in a normal session.
- **Server compatibility.** Rune may require a newer or different server API than `v2.4.3`. RUNE-1 lane 6 is the gate. If it fails, the operator must choose between shipping a matching server requirement and pausing the migration.
- **Build toolchain.** Rust, Zig, wasm-bindgen, and libghostty-vt make cold builds long and fragile. RUNE-1 owns the caches and the Windows proof.
- **Service worker upgrades.** The rune service worker caches the shell under the same `127.0.0.1:4173` origin across APK upgrades. RUNE-4 lane 10 must prove that a new build replaces the old cache. If it does not, disable registration in the APK and rely on the bundled assets.
- **Lost Android features.** Notifications, round-based keep-screen, system font selection, the remote browser panel, and the old terminal settings do not carry over. RUNE-4 calls these out in review. The operator must accept the loss or fund a rune-side replacement.
- **Untracked local directories.** `_upstream`, `_scratch_root`, `browser-companion`, `.delta`, and `app/build` are not tracked. The PRs do not delete them. The operator can approve a separate local cleanup after the migration.
- **Private prototype evidence.** The prototype screenshot contains real session titles. Keep it out of git and out of PR comments.

## Appendix D. Links and reading list

- `C:/Users/xiufe/AppData/Local/Temp/rune-inspect/apps/web/README.md` and `apps/web/src/web.rs` explain the web entry, the server password, and the CPU fallback.
- `C:/Users/xiufe/AppData/Local/Temp/rune-inspect/scripts/web.ps1` is the upstream build entry that RUNE-1 wraps.
- `frontend/android/README.md` records the old build and the reasons for the old patch stack. Read it before deleting it in RUNE-3.
- `webapp/src/main/java/com/xiufeigo/opencodeshell/web/host/LocalUiOriginServer.kt` records the loopback origin and the no-proxy red lines. Preserve those red lines.
- `AGENTS.md` keeps the signing rules. RUNE-5 must not change them.
- Invoke `/pstack:how` in RUNE-2 and RUNE-4 before editing the host. Invoke `/pstack:interrogate` on RUNE-2 and RUNE-4 before their merge-ready reports.
- The trail uses `/pstack:show-me-your-work`. Keep `decisions.tsv` local unless the operator asks for it in the PR.
- Internal playbooks and references are logical installed resources loaded by `/pstack:poteto-mode`, never consumer-repository paths.