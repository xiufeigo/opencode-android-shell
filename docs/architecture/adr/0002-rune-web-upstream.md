# ADR 0002：rune web 上游包与官方服务兼容门禁

日期：2026-12-04

## 状态

已接受，作为 RUNE-1 的交付约束；RUNE-2 起按本决策演进。

## 背景

Android 壳迁移到 rune web 形态后，APK 内嵌的 UI 不再是对官方 OpenCode 前端的手工改写，而是 `anomalyco/opencode-rune` 仓库 `apps/web` 的 wasm 静态产物。用户连接的是**自己**的 OpenCode v2 服务，而不是我们托管的实例，因此"内嵌包能在真实服务上跑出第一帧"是产品级硬门槛，不能靠 mock 或截图拼接证明。

上游是活跃开发仓库，提交每天都在移动；不钉死就无法重建、无法审计、无法回归。

## 决策

1. `upstream-rune.json` 是 rune web 上游的唯一权威来源：仓库地址、dev commit（当前 `89fc19b5`）、web 构建脚本、必需文件清单、哈希文件清单与工具链期望（Node、Rust 1.99.1、wasm32 target、wasm-bindgen 0.2.129）。schema 严格校验，字段不认不收。
2. APK 内嵌 rune web 静态包（`apps/web` 构建产物），不内嵌服务端；用户在壳内填写并连接自己的 OpenCode v2 服务地址。
3. 与官方 `@opencode/cli` **v2.4.3** 的兼容是硬门槛：`scripts/rune-web/verify.mjs` 用官方二进制起真实 `opencode serve`，在无头 Chromium 中打开内嵌包并要求出现第一帧（`runepresent` / `web.first.presented`），任何 pageerror 或 console error 即失败。
4. 上游以 commit 精确钉死；本地缓存 checkout 脏或缺 commit 一律拒绝，绝不自动清理覆盖。每次构建产物写 `opencode-build.json`（逐文件字节数 + SHA-256 + 总字节），verify 先重算哈希再开浏览器，篡改即拒。
5. 构建链路不依赖 Bun：`build.mjs` 为 Node 18+ ESM，调用上游 `scripts/web.ps1` 的 `-NoServe` 路径，其内部 web-*.mjs 步骤均为 Node 可执行。
6. Android WebView 的 JSPI（`WebAssembly.Suspending`）下限在 RUNE-2 强制：当前桌面/无头 Chromium 冒烟不约束 WebView 版本，RUNE-2 的壳层负责探测并给出降级提示。

## 约束

- 不修改上游仓库本身；上游行为变化只能通过重新钉 commit、记录差异和更新 pin 完成。
- 不打印、不持久化 opencode serve 生成的密码；evidence JSON 必须脱敏。
- `@opencode/cli` 在 scripts/rune-web/package.json 中钉精确版本 2.4.3，不浮动。
- 构建与验证产物（`_scratch/`、node_modules、证据大文件）不进版本库。

## 后果

正向：内嵌包可重建、可审计、可在官方服务上端到端证明；上游升级是一次显式的 pin 变更而非漂移。

代价：每次上游升级需要重跑 Rust wasm 全量构建与冒烟验证；CI 上该 workflow 明显重于 APK 流水线，因此按路径过滤触发。
