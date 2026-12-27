# UI 权威

`upstream-rune.json` 是 APK 内 rune web 的唯一权威来源。仓库、commit 和工具链以该文件为准。README 和文档不复制这些会变的值。

# APK 静态资源体积约定

- `webapp/src/main/assets/www/ui/` 保留完整的 rune web 构建产物（含 `*.br` 与 `opencode-build.json`），以确保 `scripts/check-architecture.mjs` 的清单校验不受影响（CI 不再产出 `opencode-rune-web-*.zip`）。
- `webapp/build.gradle.kts` 在 `androidResources` 中按 Android 端实际读取方式控制 APK 打包：
  - `noCompress` 仅保留已压缩的字体格式（`woff`、`woff2`），不得包含 `wasm`；`LocalUiOriginServer` 通过 `assets.open()` 流式读取静态资源（不走 `openFd`/mmap），应允许 APK 对 `app_bg.wasm` 做 deflate 压缩。
  - `ignoreAssetsPatterns` 通过 `!*.br` 在打包 APK 时排除仅用于独立 Web 部署的 `*.br` 副本；由于配置 `ignoreAssetsPatterns` 会覆盖 AGP/AAPT 默认过滤规则，必须显式保留所有默认忽略项（`!.svn`、`!.git`、`!.ds_store`、`!*.scc`、`.*`、`<dir>_*`、`!CVS`、`!thumbs.db`、`!picasa.ini`、`!*~`）。

# 版本号与发版 Tag 规则

- 原生版 `:nativeapp` 采用标签驱动的日期版本号（CalVer，北京时间 UTC+8）：
  - 发版 Git Tag 固定为 `vYYYYMMDD.N`（`N` 为当天从 `1` 开始递增的发版次数，范围 `1..99`，不补前导零，如 `v20261227.1`），与 `.github/workflows/package.yml` 和 `scripts/rune-android/version.mjs` 的校验规则一致。
  - `versionName` 与去掉 `v` 前缀的 Tag 一致（如 `20261227.1`）；`versionCode` 自动推导为 `YYMMDDNN`（如 `20261227.1` → `26122701`），保证大于历史版本并严格递增支持原地升级。
  - 发版无需提前修改 `nativeapp/build.gradle.kts`；CI 通过 `-Pnativeapp.versionName` 与 `-Pnativeapp.versionCode` 自动注入。非 Tag 构建及本地未传参构建默认使用当天 UTC+8 的 `YYYYMMDD.0-dev`（CI 附带短提交号 `YYYYMMDD.0-dev.<sha7>`）与 `YYMMDD00`。
  - 可用 `node scripts/rune-android/version.mjs --next`（或加 `--remote` 查询远端 Tag）计算当天下一个可用 Tag。
- CI 仅发布原生 Android 模块 `:nativeapp`（正式包名 `com.xiufeigo.opencodeshell`，应用名 `OpenCode`）和服务端浏览器插件，不再发布 WebView APK 或 `opencode-rune-web-*.zip`。
- 发版产物固定为 `opencode-arm64-<versionName>.apk`、`opencode-x86_64-<versionName>.apk`、`opencode-server-browser-<pluginVersion>.zip` 与统一的 `SHA256SUMS`。

# 本地 Android 签名

用户指定本机打包使用以下文件：

- 密钥：`C:/sensorsdata/main/packages/debug.keystore`。
- 同一密钥的备份：`C:/sensorsdata/main/packages/android-debug-keystore-cursor.zip`；其中的 `README.txt` 提供 alias、storepass 和 keypass。

后续本机 Gradle 打包必须通过现有的 `DEBUG_KEYSTORE_PATH`、`DEBUG_KEYSTORE_PASSWORD`、`DEBUG_KEY_ALIAS`、`DEBUG_KEY_PASSWORD` 环境变量使用这份密钥。凭据从压缩包说明读取，仅传给本次 Gradle 进程；不得输出凭据、提交密钥或密码，也不要修改用户全局环境或 `~/.android/debug.keystore`。

预期证书 SHA-256：`760dc05fb4d1a125ed82cf9bff8eee622c7244d44b6ddc82a4c34e0b37b820e6`，与现有 GitHub Release 的 CI 签名一致。文件缺失或证书不匹配时明确报错，不自行生成或改用另一把密钥。CI 继续使用仓库已有的签名 Secrets。

产品打包入口为 `:nativeapp:assembleRelease`；只有明确需要 debug 构建时使用 `:nativeapp:assembleDebug`。打包后用 `apksigner verify --print-certs` 核对证书。

# 本机验证补充

Gradle 8.11.1 不能使用本机 PATH 里的 JDK 25；本机跑 Gradle 时把 `JAVA_HOME` 指到 `C:/Program Files/Android/Android Studio/jbr`（当前为 JDK 21）。Windows 沙箱里 MSVC `lib.exe` 不能写 `lnk{GUID}.tmp` 临时响应文件；为 Rust 1.99.1 安装 `llvm-tools` 后，`scripts/rune-web/build.mjs` 会自动优先使用 toolchain 内的 `llvm-ar`。

`llvm-ar`。`wasm-bindgen` 不在 PATH 时，把 `_scratch_root/rune-tools/wasm-bindgen/bin` 加到本次 shell 的 PATH 后再跑 `scripts/rune-web/build.mjs`。
