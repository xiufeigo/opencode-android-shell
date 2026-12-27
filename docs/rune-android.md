# 原生 Android 构建和启动检查

`:nativeapp` 从 `_scratch/rune-android/bundle/` 读取原生库和提示音。`nativeapp/upstream-rune-android.json` 锁定上游源码。旧版 `src/main/jniLibs` 即使还留在本机也不会参与打包。`:webapp` 和 JVM 单元测试可以直接从源码检出运行。

## 复用 GitHub Actions 制品

在 `build` 工作流中找到与当前 pin 和补丁一致的成功运行。用 GitHub CLI 下载 `opencode-rune-native-bundle` 到空的制品目录。把命令里的 `RUN_ID` 换成该次运行的数字 ID。

```sh
gh run download RUN_ID -n opencode-rune-native-bundle -D _scratch/rune-android/bundle
node scripts/rune-android/build.mjs --verify
./gradlew :nativeapp:assembleRelease
```

Windows 使用 `gradlew.bat`。本地签名按 [AGENTS.md](../AGENTS.md) 提供。Gradle 合并原生库前自动检查补丁摘要、上游版本、构建类型、每个 ABI 的目标和文件长度，并校验 `.so` 和提示音的 SHA-256。只下载 ARM64 时，校验命令加 `--abis arm64-v8a`，Gradle 命令加 `-Pnativeapp.abis=arm64-v8a`。

CI 按 ABI 组合、平台、工具链、构建脚本、上游 pin 和补丁精确匹配缓存。命中后跳过 Rust 和 NDK 安装以及 Rust 编译。缓存和新构建都经过同一套制品校验。可下载制品保留 30 天。

## 从源码构建

工具版本和 SDK 组件见 [package.yml](../.github/workflows/package.yml)。准备 Rust Android 目标、NDK 和上游终端依赖后运行以下命令。

```sh
node scripts/rune-android/build.mjs
node scripts/rune-android/build.mjs --verify
```

脚本从 OpenCode 主仓库稀疏检出 `workspace`，先应用 `patches/rune-common/`，再按文件名顺序应用 `patches/rune-android/*.patch`，结束时逆序撤回。`--cache` 指向仓库根目录，Rust 工具链、Cargo 清单和提示音均从工作区读取。`--skip-checkout` 要求该目录下已有相同结构且打好补丁的源码。

原生 APK 采用标签驱动的日期版本号（CalVer，按北京时间 UTC+8）：发版 Tag 固定为 `vYYYYMMDD.N`（如 `v20261227.1`，`N` 为当天发版序号 `1..99`），CI 由 `scripts/rune-android/version.mjs` 自动校验并注入 `-Pnativeapp.versionName=YYYYMMDD.N` 与 `-Pnativeapp.versionCode=YYMMDDNN`（如 `26122701`），无需提前修改 `nativeapp/build.gradle.kts`。非 Tag 与本地未传参构建默认使用当天 `YYYYMMDD.0-dev`（CI 附带短提交号）与 `YYMMDD00`。可用 `node scripts/rune-android/version.mjs --next` 计算当天下一个可用 Tag。原生库独立记录源码版本，`tag` 保留迁移前的版本基线，检出和校验源码使用主仓库的 `commit`。

`0001-android-remote-only.patch` 保留工作区和桌面核心适配，`0001b` 至 `0001h` 分别处理 Android 宿主、网络、运行时、插件、浏览器和文件、工作区、界面。后续补丁在这些基础上应用。更新某一模块时可以单独重放对应补丁，最终构建仍需验证整组。

## 模拟器回归

使用专用测试模拟器。脚本会写入测试配对信息并重启应用。CI 在包含 x86_64 的构建中执行。下面是 PowerShell 本地示例，设备序列号按 `adb devices` 的实际结果填写。

```powershell
npm ci --prefix scripts/rune-web
$env:ANDROID_SERIAL = "emulator-5554"
adb install -r -g nativeapp/build/outputs/apk/release/nativeapp-x86_64-release.apk
node scripts/rune-android/smoke.mjs
```

测试在隔离的 CLI 项目中导入一条已有问答的会话，通过 ADB 动态端口转发访问。首次配对后从首页点击会话，检查用户名、密码和自定义请求头，确认历史消息已加载、正文已绘制、进程仍存活。切回前台和冷启动重开时再次检查正文。测试结束后关闭服务并移除本次转发。

只验证临时数据和认证可运行 `node scripts/rune-android/smoke.mjs --check-fixture`。需要手动点选会话时使用 `--manual`。测试不向模型发送请求。
