# 架构地图

`research/` 保留历史调查。本目录记录现在仍然成立的模块边界。现行构建命令在 `docs/rune-web.md`。

## 产品形态

仓库交付一个 Android WebView 宿主。APK 内嵌 rune web 静态包。页面连接用户自己的 OpenCode 服务器。宿主提供 WebView、回环静态服务、文件选择、相机和启动恢复。宿主不保存服务器凭据，也不代理 API。

## 当前权威来源

| 关注点 | 权威来源 | 说明 |
| --- | --- | --- |
| rune web 仓库、commit、工具链 | `upstream-rune.json` | 构建脚本只接受这份 pin。 |
| 已提交的静态包 | `webapp/src/main/assets/www/ui/` | `node scripts/rune-web/build.mjs --stage-android` 生成。架构检查比对 `opencode-build.json`。 |
| Android 版本与包名 | `webapp/build.gradle.kts` | CI 用 APK badging 反向校验。 |
| 页面诊断脚本 | `frontend/rune-host/rune-bootstrap.js` | document-start 安装。只上报有界诊断。 |
| 服务端浏览器插件 | `plugins/server-browser/` | 装在服务器上。壳里没有浏览器面板。 |
| Kotlin/JS 宿主桥契约 | `docs/architecture/host-bridge-contract.json` | `check-architecture` 校验字面量不漂移。 |
| Android 宿主组合根 | `webapp/src/main/java/com/xiufeigo/opencodeshell/web/WebHostActivity.kt` | 组装能力模块。 |
| 签名 | `AGENTS.md` 与 `.github/workflows/package.yml` | 凭据不进仓库。 |

## 依赖方向

```text
upstream-rune.json ──scripts/rune-web/build.mjs──> webapp/assets/www/ui
frontend/rune-host/rune-bootstrap.js ──Gradle 复制──> APK assets
WebHostActivity ──组合──> webapp/host 能力模块
webapp/host 能力模块 ──不依赖──> WebHostActivity 具体类
plugins/server-browser ──服务器工具──> 用户自己的 OpenCode 进程
```

## 已经退出的路径

`frontend/android`、`frontend/terminal`、`frontend/web`、`frontend/remote-browser`、`oc-host.js` 和通知宿主已删除。历史记录留在 `progress.md` 和 `research/`。不要把那些路径写回现行命令。
