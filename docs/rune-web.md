# Rune web

APK 内的界面是 `anomalyco/opencode-rune` 的 `apps/web` 静态包。仓库、commit 和工具链只写在 `upstream-rune.json`。

## 工具链

源码重建使用 pin 里的 Node、Rust、wasm32 target 和 wasm-bindgen。不需要 Bun。Android 打包另需 SDK 35，以及 JDK 17 或 21。

## 构建

```sh
node scripts/rune-web/build.mjs
node scripts/rune-web/build.mjs --stage-android
```

第一条把产物放到 `_scratch/rune-web/staging`，并写下 `opencode-build.json`。第二条把同一份产物复制进 `webapp/src/main/assets/www/ui`。检出缺失、变脏或不在 pin 的 commit 上时，构建直接失败。

日常 APK 使用已经提交的 `ui/`。

```sh
node scripts/check-architecture.mjs
./gradlew :webapp:testDebugUnitTest :webapp:assembleRelease
```

签名按 `AGENTS.md`。证书指纹也写在那里。不要新建密钥库。

## 服务器

用户连接自己的 OpenCode 服务器。兼容门槛是 `scripts/rune-web/verify.mjs`。它启动 `scripts/rune-web/package.json` 里钉住的官方 `@opencode/cli`，打开静态包，并要求出现第一帧。页面异常或控制台异常会使它失败。

## 闪退诊断

Android 11 起，系统会记录每个进程的退出原因（`ApplicationExitInfo`），原生崩溃还带 tombstone。宿主在启动时读取它：上一次是崩溃、ANR，或应用正在屏幕上被系统结束时，弹一次对话框，可以把退出原因和现场复制出来。渲染进程消失、页面异常和未捕获异常另外记在应用私有目录的 `oc-incidents.log`，一并进报告。停在后台被回收、被用户强制停止不问。

判据和报告格式在 `webapp/src/main/java/com/xiufeigo/opencodeshell/web/host/ExitReport.kt`，只在 JVM 上测。接了电脑时，同样的信息可以直接看：`adb shell dumpsys activity exit-info <包名>`。

## 设备车道

手机车道是 `Pixel_10`。平板车道是 `Pixel_Tablet_API35`。两条都需要带 KVM 的模拟器。没有 KVM 的环境不能把这些车道当作证据。

## 回滚

这条命令把 UI pin 和已提交的静态包退回某个 git 引用。它不改签名，也不改 `AGENTS.md`。

```sh
git checkout <ref> -- upstream-rune.json webapp/src/main/assets/www/ui
```

`<ref>` 是要恢复的 tag 或 commit。
