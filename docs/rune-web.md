# Rune web

APK 内的界面来自 OpenCode 主仓库中 Rune 工作区的 `apps/web`。仓库、工作区路径、提交和工具链以 [upstream-rune.json](../upstream-rune.json) 为准。

## 工具链

源码重建使用 pin 里的 Node、Rust、wasm32 target、wasm-bindgen 和 Binaryen。Android 打包另需 SDK 35，以及 JDK 17 或 21。

Windows 重建正式包时，从 [Binaryen Releases](https://github.com/WebAssembly/binaryen/releases) 下载 pin 中 `web.toolchain.binaryen` 指定的 x86_64 Windows 压缩包，按 `binaryenWindowsSha256` 校验后解压。把 `bin/wasm-opt.exe` 的绝对路径传给当前进程的 `WASM_OPT`，让上游脚本执行体积优化。Linux x86_64 由上游脚本自动准备该工具。

## 构建

```sh
node scripts/rune-web/build.mjs
node scripts/rune-web/build.mjs --stage-android
```

第一条把产物放到 `_scratch/rune-web/staging`，并写下 `opencode-build.json`。第二条重新构建并用新产物替换 `webapp/src/main/assets/www/ui`。构建脚本在独立目录中稀疏检出 `workspace`，先应用 `patches/rune-common/`，再应用 `patches/rune-web/`，构建结束后逆序撤回。`--cache` 指向上游仓库根目录，`web.buildScript` 相对于工作区解析。已有检出目录含本地修改时会停止。

日常 APK 使用已经提交的 `ui/`。更新上游时，从主仓库 `dev` 分支选择提交，核对工具链并重放补丁。上游已包含的修复应从补丁中移除。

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
