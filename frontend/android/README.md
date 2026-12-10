# 官方源码构建

`upstream.json` 是当前 Android UI 唯一版本来源：官方仓库、提交 SHA、UI 版本、Bun 版本。旧 `app/` 资产链（`frontend/OPENCODE_APP_VERSION`、`frontend/patches/`）已随旧模块删除。

升级基线只取官方**正式 release tag**，不使用 `dev` 分支。原因是该仓库 `dev` 频繁 rebase，同一改动会以多个提交重复出现，提交标题无法当作变更清单（`--first-parent` 三天内可达上千个提交），既不能作为 diff 基线也不能作为发版依据。`upstream.json` 的 `commit` 必须是某个正式 tag 的提交；历史上 2.0.26 → 2.2.6 每一轮都是如此，且不追求每个 tag 都跟（允许跳过中间版本）。核对上游增量时若临时参考 `dev`，只用于观察趋势，不写入 `upstream.json`、不据此改补丁。

`build.mjs` 创建独立 sparse checkout，每次构建固定工作区及 Desktop 图标目录范围，校验版本，应用可审核的源码补丁，冻结安装官方 lockfile，再执行 app 和 GUI 扩展的生产源码类型检查与 Vite 构建。核对上游时临时加入其他包也不能污染下一次构建的 Tailwind 扫描。类型检查排除上游测试和 Storybook 示例，它们依赖未纳入 Android 构建的测试工作区。Windows 会把 Git 的文本 symlink 还原为目标字节。

只需要运行：

```sh
node frontend/android/build.mjs
```

Bun 版本以 `upstream.json` 的 `bun` 字段为准；`BUN_BINARY` 可指定二进制路径。Terminal 独立执行 `frontend/terminal` 的 `npm ci && npm test && npm run build`。最终 APK 通过 `:webapp:assembleRelease` 构建。

源码补丁涉及：官方入口的平台提供者和路由恢复；服务器设置的导航状态及持续添加入口；终端模块入口改用本仓库自带引擎；共享 ResizeHandle 的触屏生命周期和点击范围；应用菜单的 Android 平台动作；官方中文词典的缺口填充。业务 API、会话状态、PTY、文件、设置和主题继续由官方实现负责。

`ui.patch` 保留 Android 返回和菜单接线、触屏面板拖动、上下文页全历史以及图片预览缩放。竖排与 inbox 侧栏使用官方的标签列表、导航和收起行为，不再替换为项目树。Android 菜单保留在官方侧栏头部；收起后可展开侧栏访问。

上下文页（`gui-plugins/src/context/tab.tsx`）打开时加载完整会话历史，加载中显示提示，失败时保留最近消息并提供重试。右侧面板仍保留窄屏拖拽范围和延后一帧挂载的适配。

提供商图标由 `provider-icons.ts` 统一解析：已知厂商的套餐、地区和 Console ID 复用对应品牌图标，未知 ID 沿用官方占位。`provider-icons-extra.svg` 固定补入腾讯、火山引擎和 LLM Gateway 图标；腾讯图形取自固定上游源码，其余图形取自 OpenCode 模型目录，不在构建时联网获取。构建会运行映射单测；`node scripts/verify-provider-icons.mjs` 验证打包界面中的实际图标。

终端触摸焦点规则：拖动只滚动，不抢焦点（不会因为滑一下历史就弹出键盘）；但拖动也不关闭已打开的键盘，手势结束时恢复它开始时已有的焦点，点击仍按原逻辑在释放时聚焦。`verify-android-terminal-release.mjs` 的 `drag-focus-separation` 与 `drag-keeps-focus` 两条检查分别钉住这两半；真实 APK 由 `verify-android-terminal-device.mjs` 的 `*-drag-does-not-open-ime` 在系统 IME 上复核（debug 包 debuggable ⇒ WebView 自带 `webview_devtools_remote_*` CDP 通道，无需改代码）。曾经在 pointerdown 无条件 `textarea.focus()` 的写法会同时破坏后半条，已改回按手势状态恢复。

中文文案：`i18n-zh.ts` / `i18n-zht.ts` 包装官方词典（`packages/app/src/runtime/i18n/zh-android.ts`、`zht-android.ts`），只补官方尚未翻译的 key，官方词条后展开、优先胜出。`scripts/extract-i18n.mjs` 只读官方源码，用来跟踪后续缺口。

2.1.4 把官方 UI 从 2.1.2（`a517687f`）升到正式 tag v2.1.4（`68bc26b`）。2.1.3 把 Bun 升到 **1.4.4**（Brotli、TLS、HTTP/3、WebSocket 安全修复），代码块与差异改用 Pierre Highlights；2.1.4 在桌面/Web 会话里显示 MCP 征询表单。堆快照命令只在 Electron `ctx.desktop` 下注册，Android 不暴露。

2.1.4 的新界面文案上游仍没有中文：`session.elicitation.selectPlaceholder` 已由本仓库补齐。免费额度 UI 仍依赖服务端 ≥2.1.2 的 `provider.free-limit`；MCP 表单依赖服务端发出 `session.form` 请求。未读徽标仍依赖服务端 `time.viewed`。

当前 UI 与 Bun 基准以 `upstream.json` 为唯一权威来源。按官方 app 和 ui 词典比对，本仓库补齐了当前基准相对已有译文新增的 154 条简繁中文缺口。`build.mjs` 的稀疏检出工作区与 2.4.2 相同，没有新增必须纳入的工作区。过滤安装仍不会带上根目录的 `@types/mime-types`，而 `packages/util` 的文件类型查询在 GUI 类型检查里会用到它，因此构建在冻结安装之后补上这份根开发依赖。2.4.3 的 GUI 插件带了 `*.lab.tsx` 示例，它们引用未纳入稀疏检出的 Storybook mock，类型检查和既有的 `*.stories.tsx` 一样排除这些文件。

2.5.1 把官方 UI 从 2.4.6（`9f376361`）升到正式 tag v2.5.1（`d98c6c18`），中间的 v2.5.0 不单独钉扎。Bun 仍是 1.4.4。`upstream.patch` 除两处外原样套上：首页会话的 `searchRecords` 改成函数后，Android 仍把 `platform.desktop` 设成非 web，并继续同步位置；官方新增 `mcp-app` 内置插件后，`server-browser` 仍注册在列表末尾。`ui.patch` 以套完 `upstream.patch` 的树为基线重放，`convertEol` 仍只留在 `upstream.patch`。输入框仍关闭官方触屏操作栏：上游把触屏条改成跟随撰写焦点的 `touchBar`，Android 仍令 `touch()` 恒为 false，回车换行。标题栏竖排挂载点仍是返回元素的函数；应用菜单在标题栏可见时挂上，竖排时仍留在侧栏头部。提供商图标继续走 `resolveProviderIcon`。图片预览保留双指与双击缩放，未放大时左右方向键沿用上游的切图。手机继续把横向标签读成竖排，并在新导航实验开启时隐藏收件箱布局。终端仍改用本仓库的 `/oc-terminal.js`。拖动只滚动，不抢焦点，也不关闭已打开的键盘。手机转到桌面宽度再转回时，若侧栏区域仍开着，会重新打开手机上的终端浮层。官方内置浏览器面板只在 `platform === "desktop"` 时挂载。上下文页继续读取完整历史。桌面侧由官方带入模型收藏与速度、环境密钥、模型角色、MCP 应用和时间线媒体。按官方 app 和 ui 词典比对，本仓库补齐了这一版相对已有译文新增的 154 条简繁中文缺口。

2.4.6 把官方 UI 从 2.4.5（`891bb1ba`）升到正式 tag v2.4.6（`9f376361`）。`upstream.patch` 原样套上。`ui.patch` 以套完 `upstream.patch` 的树为基线重放，`convertEol` 仍只留在 `upstream.patch`。活动位置回归改成上游的 Center、Hidden、Left、Right 顺序，隐藏时仍核对输入行高度不变。标题栏的 `SidebarAction` 已抽到独立文件，竖排挂载点仍是返回元素的函数；应用菜单在标题栏可见时挂上，竖排时仍留在侧栏头部。提供商图标选择抽到 `providerIconID` 后继续走 `resolveProviderIcon`，模型厂商前缀仍优先。图片预览保留双指与双击缩放，未放大时左右方向键沿用上游的切图。手机继续把横向标签读成竖排，并在新导航实验开启时隐藏收件箱布局。输入框仍关闭官方触屏操作栏，回车换行。终端仍改用本仓库的 `/oc-terminal.js`。拖动只滚动，不抢焦点，也不关闭已打开的键盘。手机转到桌面宽度再转回时，若侧栏区域仍开着，会重新打开手机上的终端浮层。官方内置浏览器面板只在 `platform === "desktop"` 时挂载。上下文页继续读取完整历史。桌面侧由官方带入附件 `@` 提及、侧栏空状态启动器、Go 用量和自动化运行状态。

2.4.5 把官方 UI 从 2.4.4（`5b84793f`）升到正式 tag v2.4.5（`891bb1ba`）。`upstream.patch` 原样套上。`ui.patch` 以套完 `upstream.patch` 的树为基线重放，`convertEol` 仍只留在 `upstream.patch`。侧栏宽度改用上游持久化的 `tabsSidebar`，手机浮层仍按视口宽度计算。标题栏保留新的导航播报，应用菜单在标题栏可见时挂上，竖排时仍留在侧栏头部。提供商图标继续走 `resolveProviderIcon`。主页搜索范围改用上游的 `homeSearch()`。手机继续把横向标签读成竖排，并在新导航实验开启时隐藏收件箱布局。输入框仍关闭官方触屏操作栏，回车换行。终端仍改用本仓库的 `/oc-terminal.js`。手机转到桌面宽度再转回时，若侧栏区域仍开着，会重新打开手机上的终端浮层；终端开关在手机上同时收起这个浮层。桌面侧的问题界面和自动化「立即运行」由官方实现带入。

2.4.4 把官方 UI 从 2.4.3（`4e517ca4`）升到正式 tag v2.4.4（`5b84793f`）。`upstream.patch` 除 ResizeHandle 样式外原样套上：上游去掉了拖动手柄的悬停药丸，触屏 `touch-action` 和加宽命中区保留。`ui.patch` 以套完 `upstream.patch` 的树为基线重放，`convertEol` 仍只留在 `upstream.patch`。标题栏跟上弹出设置窗口：应用菜单在标题栏可见时挂上，竖排时仍留在侧栏头部。手机继续把横向标签读成竖排，并在新导航实验开启时隐藏收件箱布局。标签分组继续用本仓库的维度，服务器计数改为上游的可见服务器。输入框仍关闭官方触屏操作栏，回车换行。终端仍改用本仓库的 `/oc-terminal.js`。手机转到桌面宽度再转回时，若侧栏区域仍开着，会重新打开手机上的终端浮层；终端开关在手机上同时收起这个浮层。

2.4.3 把官方 UI 从 2.4.2（`fc31a485`）升到正式 tag v2.4.3（`4e517ca4`）。`upstream.patch` 除平台类型外原样套上：上游在 `runDesktopMenuAction` 前加入了平滑滚动和退出后继续运行的开关，Android 仍在其后声明 `androidMenuActionEnabled`。`ui.patch` 在纯净 v2.4.3 上重放。收件箱已经自行导入 `ServerConnection`，补丁只补上多服务器标签。标题栏结构变了：竖排内容在手机上仍然送进侧栏，应用菜单在标题栏可见时挂上，并受 `hideVerticalTitlebar()` 约束；竖排时仍留在侧栏头部。时间线尾部仍按本仓库的 56px 活动区计算，并加上上游的 `tailExtra`。终端仍改用本仓库的 `/oc-terminal.js`。`entry.tsx` 继续不注册 service worker。官方内置浏览器面板只在 `platform === "desktop"` 时挂载。自定义服务端浏览器面板仍注册在官方 GUI 插件列表中，供已经安装的旧插件使用，不作为新安装的默认插件。手机把保存的横向标签读成竖排，应用菜单位于导航侧栏；返回校验会先打开这个侧栏。

2.4.2 把官方 UI 从 2.4.1（`6f051405`）升到正式 tag v2.4.2（`fc31a485`）。`upstream.patch` 可以原样套上。`ui.patch` 在标题栏跟上上游：竖排标签下横条菜单受 `hideVerticalTitlebar()` 约束，Linux 把应用菜单放进侧栏头部；Android 在标题栏可见时挂上菜单，竖排时仍留在侧栏头部。时间线尾部仍按本仓库的 56px 活动区计算，并加上上游的 `tailExtra`。终端仍改用本仓库的 `/oc-terminal.js`。`entry.tsx` 继续不注册 service worker。官方内置浏览器面板只在 `platform === "desktop"` 时挂载。自定义服务端浏览器面板仍注册在官方 GUI 插件列表中，供已经安装的旧插件使用，不作为新安装的默认插件。

2.4.1 把官方 UI 从 2.3.2（`c0ad18b`）升到正式 tag v2.4.1（`6f051405`），中间的 v2.4.0 不单独钉扎。两份补丁在纯净 v2.4.1 上重放：`entry.tsx` 继续不注册 service worker，路径改用上游的 `BASE_URL`；平台类型保留上游新增的 `onSystemResume`；时间线尾部仍按本仓库的 56px 活动区计算，并加上上游的 `tailExtra`；应用菜单接到上游标签分组后的标题栏和侧栏头部；上下文页继续读取完整历史，不再恢复上游已删除的系统提示区块。终端仍改用本仓库的 `/oc-terminal.js`。官方内置浏览器面板只在 `platform === "desktop"` 时挂载。自定义服务端浏览器面板仍注册在官方 GUI 插件列表中，供已经安装的旧插件使用，不作为新安装的默认插件。

2.3.2 把官方 UI 从 2.3.0（`a6b15d3`）升到正式 tag v2.3.2（`c0ad18b`）。`upstream.patch` 可以原样套上。`ui.patch` 在五处跟上上游：提供商图标继续走 `resolveProviderIcon`；时间线活动行保留上游新增的 `inRow`；系统字体加载留在设置模型里（上游已去掉 `newIcons`）；上下文页词典同时保留上游的 `usage.toggle` 和本仓库的完整历史文案。终端仍改用本仓库的 `/oc-terminal.js`。自定义服务端浏览器面板仍注册在官方 GUI 插件列表中，供已经安装的旧插件使用，不作为新安装的默认插件。

2.2.0 把官方 UI 从 2.1.4（`68bc26b`）升到正式 tag v2.2.0（`1097e266`）。上游结构变化有三处，本仓库逐一跟进：

- `packages/gui-extensions` 更名为 `packages/gui-plugins`，`build.mjs` / `sources.mjs` / 两份补丁里的路径同步改名。
- GUI SDK 从 `packages/gui-extensions/src/sdk/` 迁到 `packages/plugin/src/gui/`，包名从 `@opencode/gui-extensions/sdk` 变为 `@opencode/plugin/gui`；旧 `sdk/core.ts` 里 `"web" | "desktop"` 的平台联合类型改到 `packages/plugin/src/gui/core.ts`，在这里补上 `"android"`。旧的 `builtins.typecheck.ts` 上游已删除，2.2.0 的 `compose()` 不再对“渲染条目必须有主进程提供者”做类型断言，所以浏览器扩展的 typecheck 移除逻辑不再需要复刻。
- 上游 2.2.0 的 `packages/app/src/runtime/polyfills.ts` 不再依赖 core-js，改成内联 polyfill。旧补丁靠 `core-js/stable/url/parse` 补 `URL.parse`（旧 Android WebView 缺失），2.2.0 的 lockfile 已无 core-js，因此改为在本仓库内联实现 `URL.parse`，`polyfills.test.ts` 保留官方的 Map.groupBy / Promise 用例并合并本仓库的 URL.parse 与配对链接用例。

官方 2.2.0 的 Shell 自带竖排标签、侧栏收起、peek 动画和折叠后的悬浮开关。项目沿用这些官方实现，不再维护独立项目树。

`build.mjs` 的工作区列表新增 `patchmark`：2.2.0 把 `packages/session-ui` 依赖的补丁渲染包拆成独立工作区，稀疏检出缺它时 bun 无法解析工作区图。


2.2.6 把官方 UI 从 2.2.5（`9bbb8ce`）升到正式 tag v2.2.6（`dc2ffcf`）。旧补丁无法直接 `git apply`，本仓库在纯净 v2.2.6 上重做等价的 Android 改动后重新导出两份补丁：

- `packages/app/src/servers/connect/camera.ts` 上游已删除，相机可用性判断改到 `packages/app/src/servers/connect/controller.ts` 的 `cameraSupport()`：Android 放行（只屏蔽 `desktop`）。
- `packages/app/src/session/helpers.ts` 的 `createSizing` 改由上游的 sizing 状态机实现，重复按下已被上游忽略，本仓库不再重复打补丁。
- `packages/app/src/session/screen.tsx` 的 `sideMounted` 延迟挂载改由上游的 `content-visibility` 方案承担。
- `packages/ui/src/components/resize-handle.tsx` 上游已原生使用 Pointer Events，`touch-action: none` 与 24px 触屏命中区保留在本仓库补丁的 CSS 里；旧的 `resize-pointer.mjs` 适配层随之删除。
- `packages/ui/src/components/image-preview.tsx` 上游改为 zoom 状态机，本仓库把双指捏合与双击缩放重写到新接口上（`zoomAt` / `follow` / `ease`）。
- `packages/app/src/entry.tsx` 跟随上游改用 `import.meta.env.VITE_OPENCODE_VERSION`，`PlatformProvider` 改用 Android 平台实现。
- `frontend/android/back.ts` 的设置搜索返回判断跟随上游改为 `canReturn()` + `back()`。

2.2.5 把官方 UI 从 2.2.1（`3ebcf9a`）升到正式 tag v2.2.5（`9bbb8ce`）。上游把终端整体搬到了服务端常驻 PTY，本仓库的终端接线随之改写：

- `packages/gui-plugins/src/terminal/model.ts` 不再 `import("ghostty-web")`，改从 `/oc-terminal.js` 载入本仓库自带的 xterm 引擎；`terminal.tsx` 保持 `convertEol: true`，让裸 `\n` 也回到行首。
- 旧的“旧实例快照交接”（`frontend/terminal/panel-lifecycle.mjs`）随本地快照一起消失：PTY 状态改由服务端持有，新实例用 `takeover` 直接接管，旧实例断开不会结束进程。该交接条与配套单测一并删除。
- `frontend/terminal/terminal.js` 的适配改为跟随官方的量测入口：官方 2.2.5 只调用 `FitAddon.proposeDimensions()`、不再调用 `fit()`（网格尺寸只认服务端下发的规范尺寸），因此本地布局（帧高、跟随贴底、横向滚动归零）改挂在 `proposeDimensions()` 上，`fit()` 只刷新布局、不再本地改网格。
- `session-model.test.ts` 按 2.2.5 的终端模型重写：同一目录下两个会话各自持有自己的终端、冷启动后仍能从服务端列回运行中的终端、关掉一个会话的终端不影响另一个会话、旧本地 `terminals` 存储被清除。该用例仍是 UI 构建的必跑检查。

2.0.15 将终端标签按会话分组持久化，复用官方工作目录存储，避免运行中的 PTY 归属被会话布局缓存裁剪。旧目录共享的标签由首次打开终端的会话一次性接收。`session-model.test.ts` 直接测试真实终端模型及持久化器，并加入 UI 构建的必跑检查。

2.0.16 接入 `frontend/remote-browser` 共享扩展和服务端插件的唯一 RPC 契约。浏览器运行在服务端，客户端使用现有 server.client 认证与事件，不恢复旧 IPC、gateway 或配对。`build.mjs --web` 使用同一固定源码和扩展生成 Web 分发；Android 明确要求原生平台桥，Web 明确使用标准浏览器平台，二者不做运行时静默降级。

2.0.17 用 `back.ts` 在官方 Shell 中注册 Android 返回处理，直接读取当前布局、设置层级与打开的标签。原生宿主不再使用 WebView 历史回退，页面未消费时交回 Android 默认返回；在首页离开 App，不复活已关闭的标签。`verify-android-back.mjs` 覆盖手机、平板，设置 `ANDROID_SERIAL` 后使用实际 APK 和系统返回键验证退出、重新进入。

2.0.18 将手机端 xterm 滚动条滑块视觉宽度缩为 8 CSS px，同时保留 14 CSS px 的布局与触摸命中区，避免高 DPR 设备上的滚动条过粗。

2.0.14 按用户要求移除内置 browser 扩展的 renderer 注册、平台桥、移动入口、配对和网关项目；官方类型检查同步移除该 composition 的浏览器断言，仍检查其余扩展的 IPC 依赖。旧构建缓存中的五个 Android 浏览器文件会清除，原生启动清除旧配对凭据。外部 URL 继续交给系统浏览器。

`platform.ts` 通过官方 Platform 接口调用 `rpc.mjs`，AndroidX WebMessageListener 仅接受本地 UI 主框架。原生失败拒绝 Promise，用户取消保存返回 false。系统平台方法不伪装成功。剪贴板图片读取预算为 `AndroidPlatformHost.MAX_CLIPBOARD_IMAGE_BYTES`，默认 20 MiB，超出返回错误。

平台身份明确为 `android`；原生宿主提供的能力按接口接入，不声明 Electron 的 windowID 或电脑目录选择。`menu.ts` 为官方应用菜单提供编辑、重载、缩放及原生全屏/窗口动作；不支持的桌面动作明确禁用。菜单保存输入框焦点和选区，异步剪贴板期间编辑内容变化则明确拒绝操作。`files.mjs` 使用 WebView 标准文件 input，由 Android SAF 回传 URI，再顺序读取 `File`；官方会话导入因此可用，取消不导入、读取和校验失败继续抛错。保持原存储 namespace，升级不迁移或重置真实服务器。

Android 字体选择器通过系统 `SystemFonts` 枚举通用字体，并额外读取 MIUI 当前 WebView 字体覆盖；过滤语言 fallback 和锁屏/主题资源，只显示可用于界面的字体。当前 MIUI 字体覆盖为 `MiSansVF.ttf` 时显示为 `MiSans`；同一 TTC 集合只显示一项并使用其第一面。字体按需加载，原生桥只返回不透明标识，WebView 拦截器只提供已枚举的系统字体，不开放任意文件路径。该系统 API 需要 Android 10 或更高版本，旧系统在设置页明确显示错误。`node scripts/verify-android-fonts.mjs` 验证三种字体角色、恢复默认和持久化；需安装 `plugins/server-browser` 的 Playwright 依赖及对应 Chromium。

多服务器时，旧根级服务器标签在路由解析层归入偏好设置，移除会抢写新增目标页的库存变化导航 effect。根级和嵌套页共用一个新增动作，移动顶部和宽屏侧栏均可持续添加；构建同时运行官方设置路由测试与新增回归用例。

触屏设备不具备悬停时，侧栏新增按钮常显。连接页使用的 `URL.parse` 在旧 Android WebView 中缺失，沿用上游 `runtime/polyfills.ts` 的 core-js 兼容入口，并在构建中验证原生 API 缺失的启动场景。

APK 内的 `ui/opencode-build.json` 记录来源；`/_assets/` 在磁盘映射为 `oa/`，避免 Android 资产合并过滤下划线目录。构建完全成功后才替换资产。CI 检查修改、删除和未跟踪的生成文件，避免漏提交新 chunk。

内置 UI 不注册官方 service worker：`upstream.patch` 在 `entry.tsx` 把注册条件改成 `!android`，Web 分发（`platform: web`）保持官方 PWA 行为。原因是 Android 的页面由本机 127.0.0.1 提供，workbox 预缓存没有收益；而 `skipWaiting: false` 会让**上一版 APK** 的 worker 在覆盖安装后继续接管导航，页面可能拿到旧 `index.html` 与已随旧包删除的 chunk（出现过整页 `ReferenceError` 白屏）。`oc-host.js` 在文档开始（早于页面脚本）反注册所有 worker、删除 Cache Storage，并在当前文档仍被旧 worker 接管时重载一次（`sessionStorage` 标记防循环）。`EmbeddedUiServiceWorkerTest` 钉住三件事与防止撤回，`platform: web` 的注册行必须保留。

底部导航让位按**可见的**小白条算，不再整条让出：手势导航下 `navigationBars` 上报的是整条上滑热区（Pixel Tablet 实测 64px = 32 CSS px），系统只在正中画 4dp 手柄。整条让出会让会话面板底边离手柄 23 CSS px，看着像悬空（用户 2026-11-10 报障）。`NavigationBarVisual` 优先用系统 `navigation_mode` 区分形态（首帧 `tappableElement` 常把整条导航带抄过来，会误判成 3 键）；读不到设置时才退回 `tappableElement`。3 键导航仍整条让出；手势导航让出「手柄上沿 − 面板 8px 外边距」。官方 `#root` 是 `h-dvh`。Pixel Tablet 实测更关键的是：把 WebView 直接放进 AppCompat `content` 时，系统栏会把父层 `padding` 冲掉，WebView 仍是整屏，Chromium 的 `env(safe-area-inset-bottom)` 按整条导航带报 32 CSS，官方 `<main>` 再垫一层，白底框悬空；点击之后 env 才被收掉。宿主改为自有 `viewportHost` 并给 WebView 写像素高度，同时把 `--safe-area-inset-bottom` / `--shell-safe-area-bottom` 钉成 0。官方 `session-composer-dock` 的 `pb-3` 与输入区/会话区缝隙不改。`NavigationBarVisualTest` 钉住两种形态、首帧假 3 键、dvh 覆盖、极端带宽、三种密度、宿主接线，以及不得覆盖官方 dock 内边距；并把 `NavigationBarVisual.kt` 声明成测试任务输入，避免 UP-TO-DATE 假绿。

升级上游时先更新 pin、审核源补丁及 SDK 合同，完成类型检查、Android 单测、构建、手机/平板回归后再发布。
