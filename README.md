# OpenCode Android

> **非官方项目**　本项目由社区独立开发和维护，并非 OpenCode 团队官方开发的客户端，与 OpenCode 团队不存在任何隶属关系。

Android 客户端以原生模块 `:nativeapp` 作为 CI 正式发版产品，应用名 `OpenCode`、包名 `com.xiufeigo.opencodeshell`，目标 SDK 35。仓库内保留的 `:webapp`（WebView 壳）与 rune web 静态包不再由 CI 发布。

Web 和原生 Android 均跟随 OpenCode 主仓库的 Rune 工作区。源码位置和提交分别由 [Web 配置](upstream-rune.json) 和 [原生配置](nativeapp/upstream-rune-android.json) 锁定。

原生版 `:nativeapp` 采用标签驱动的日期版本号（`vYYYYMMDD.N` → `versionName=YYYYMMDD.N`、`versionCode=YYMMDDNN`，按北京时间 UTC+8），规则见 [scripts/rune-android/version.mjs](scripts/rune-android/version.mjs) 与 [nativeapp/build.gradle.kts](nativeapp/build.gradle.kts)；`:webapp` 模块保留自身历史配置在 [webapp/build.gradle.kts](webapp/build.gradle.kts)。

## 宿主还做的事

回环地址 `http://127.0.0.1:4173` 只提供 APK 里的静态文件，拒绝 `/api/*`。API 和终端由页面直连所选服务器。端口绑定失败时显示诊断页。

文件选择和相机保留。启动恢复保留。返回键在 WebView 还有历史时调用 `goBack()`，到历史根之后交给 Android。屏幕只在 Activity 可见且系统屏幕亮着时保持常亮。

服务端浏览器插件仍是服务器上的工具。安装说明见 [plugins/server-browser/README.md](plugins/server-browser/README.md)。壳里不再有浏览器面板。

## 已经拿掉的行为

通知、`POST_NOTIFICATIONS`、按模型回合保持常亮，以及旧的终端适配、页面 facade 和浏览器面板。后台不再为了一次模型回合保住页面连接。

## 构建

原生版 `:nativeapp` 的制品下载、源码构建和模拟器测试见 [原生 Android 构建说明](docs/rune-android.md)。

日常检查不需要 Rust。源码重建工具链和命令写在 [docs/rune-web.md](docs/rune-web.md)。

```sh
node scripts/check-architecture.mjs
node --test scripts/rune-web/build.test.mjs scripts/package-workflow.test.mjs
./gradlew :webapp:testDebugUnitTest
./gradlew :webapp:assembleRelease
```

Windows 使用 `gradlew.bat`。本机签名按 [AGENTS.md](AGENTS.md) 把已有密钥只传给这一次 Gradle 进程。调试包使用 `:webapp:assembleDebug`。

标签构建由统一工作流发布 `opencode-arm64-<version>.apk`、`opencode-x86_64-<version>.apk`、`opencode-server-browser-<pluginVersion>.zip` 和 `SHA256SUMS`。

## 连接服务器

在自己的电脑或服务器上启动 OpenCode。在 rune 的连接页填写那台服务器的地址和认证。模拟器访问电脑上的服务时，先做端口反向映射，再填写回环地址。实体手机填写手机能够访问的地址。

官方服务器兼容的门槛是 `scripts/rune-web/verify.mjs` 所安装的 `@opencode/cli`。版本写在 `scripts/rune-web/package.json`。

## 目录

- `webapp/`：Android 宿主和已经打进包的 rune web。
- `frontend/rune-host/`：document-start 诊断脚本。
- `scripts/rune-web/`：按 pin 构建和冒烟。
- `plugins/server-browser/`：装在服务器上的 Chromium 插件。
- `upstream-rune.json`：UI pin。

MIT。rune 上游源码遵循其仓库许可证。
