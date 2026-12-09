package com.xiufeigo.opencodeshell.web

import android.Manifest
import android.annotation.SuppressLint
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.res.Configuration
import android.os.Build
import android.os.Bundle
import android.os.PowerManager
import android.util.Log
import android.view.KeyEvent
import android.view.ViewGroup
import android.webkit.WebView
import android.widget.Toast
import androidx.activity.result.ActivityResultLauncher
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.webkit.WebViewFeature
import com.xiufeigo.opencodeshell.web.host.CameraPermissionHost
import com.xiufeigo.opencodeshell.web.host.FileChooserHost
import com.xiufeigo.opencodeshell.web.host.AndroidPlatformHost
import com.xiufeigo.opencodeshell.web.host.BackNavigationHost
import com.xiufeigo.opencodeshell.web.host.DebugEvalHost
import com.xiufeigo.opencodeshell.web.host.BackgroundLifecycleHost
import com.xiufeigo.opencodeshell.web.host.LegacyBridgeChannel
import com.xiufeigo.opencodeshell.web.host.HostWebChromeClient
import com.xiufeigo.opencodeshell.web.host.HostWebViewClient
import com.xiufeigo.opencodeshell.web.host.InsetsHost
import com.xiufeigo.opencodeshell.web.host.LocalUiOriginServer
import com.xiufeigo.opencodeshell.web.host.PerfMarks
import com.xiufeigo.opencodeshell.web.host.ProcessExitDiagnostics
import com.xiufeigo.opencodeshell.web.host.ProcessExitPrompt
import com.xiufeigo.opencodeshell.web.host.RenderProcessRecoveryHost
import com.xiufeigo.opencodeshell.web.host.RuneDiagnostic
import com.xiufeigo.opencodeshell.web.host.StartupNavigationHost
import com.xiufeigo.opencodeshell.web.host.StartupRecoveryHost
import com.xiufeigo.opencodeshell.web.host.SystemUiThemeHost
import com.xiufeigo.opencodeshell.web.host.SystemFontCatalog
import com.xiufeigo.opencodeshell.web.host.WebHostBridge
import com.xiufeigo.opencodeshell.web.host.WebHostBridgeHost
import com.xiufeigo.opencodeshell.web.host.WebViewBootstrapHost
import com.xiufeigo.opencodeshell.web.host.WebViewViewportFactory
import com.xiufeigo.opencodeshell.web.host.WebHostEscapePolicy
import com.xiufeigo.opencodeshell.web.host.WebOrigins
import com.xiufeigo.opencodeshell.web.host.WebViewPreflight

class WebHostActivity : AppCompatActivity(), WebHostBridgeHost {

    companion object {
        private const val TAG = "OcWebHost"
        const val ASSET_DOMAIN = "appassets.androidplatform.net"
        const val ASSET_PREFIX = "/assets/"

        /**
         * 诊断页 URL 基座（资产托管）。R1 起**不再**用它当首页，
         * 只在 G1 前置检查失败/主文档加载失败时呈现，用来区分
         * "页面全白"与"WebView 过旧"两类故障。
         */
        const val LEGACY_PLACEHOLDER_URL = "https://$ASSET_DOMAIN$ASSET_PREFIX/www/index.html"
        private const val STATE_URL = "oc_web_url"

        /**
         * BR1 验收用的**调试**注入通道：`--es oc_debug_eval "<js>"` 让宿主把一段 JS
         * 丢进当前页面（`evaluateJavascript`），结果打进 logcat 的调试通道。
         * 官方 UI 自己不会主动调 `postMessage`/`getSecret` 这些桥，没有这个
         * 通道就只能从 UI 点，测不到它们。
         *
         * 只在 `BuildConfig.DEBUG` 生效（release 构建直接忽略），且不写文件、不回显口令。
         */
        const val EXTRA_DEBUG_EVAL = "oc_debug_eval"
        /** 页面还没加载完时注入要等一下，否则 evaluateJavascript 落在 about:blank 上。 */

        /**
         * G1：诊断页 URL（就是 C1 留下的那套兜底页资产，只是多带 query 参数换文案）。
         * 阈值与超时的依据全在 [WebViewPreflight] 里。
         *
         * ⚠️ 这里**不能**读实例字段（`StartupRecoveryHost` 中的版本读数）—— companion object
         * 没有实例上下文。真实读数由实例侧的 [showDiagnostic] 传进来。
         */
        fun diagnosticUrl(
            reason: WebViewPreflight.Reason,
            major: Int?,
            versionName: String?,
            detail: String? = null,
        ): String = WebViewPreflight.diagnosticUrl(
            baseUrl = LEGACY_PLACEHOLDER_URL,
            reason = reason,
            major = major,
            versionName = versionName,
            detail = detail,
        )
    }

    private lateinit var webView: WebView
    private lateinit var bridge: WebHostBridge
    private lateinit var fileChooser: FileChooserHost
    private lateinit var insets: InsetsHost
    private lateinit var localUiServer: LocalUiOriginServer
    private val systemFonts = SystemFontCatalog()

    private lateinit var platformHost: AndroidPlatformHost
    private lateinit var legacyChannel: LegacyBridgeChannel
    private val cameraPermissionHost: CameraPermissionHost = CameraPermissionHost(
        context = this,
        isTrustedOrigin = { origin -> isTrustedWebOrigin(origin) },
        requestCameraPermission = { cameraPermission.launch(Manifest.permission.CAMERA) },
    )
    private lateinit var systemUiTheme: SystemUiThemeHost
    private lateinit var backgroundLifecycle: BackgroundLifecycleHost

    private val renderProcessRecovery = RenderProcessRecoveryHost(
        webViewProvider = { if (::webView.isInitialized) webView else null },
        disposeWebView = { disposeWebView() },
        rebuildWebView = { setupWebViewAndLoad() },
        showCrashDiagnostic = { detail ->
            setupWebViewAndLoad(WebViewPreflight.Reason.RENDER_CRASH to detail)
        },
        recordIncident = { kind, detail ->
            ProcessExitDiagnostics.recordIncident(applicationContext, kind, detail)
        },
    )

    private val webViewBootstrap = WebViewBootstrapHost(
        legacyChannel = { legacyChannel },
        assetHost = ASSET_DOMAIN,
    )

    private val screenWatch = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            if (::backgroundLifecycle.isInitialized) backgroundLifecycle.applyKeepScreenOnState()
        }
    }
    private var screenWatchRegistered = false

    // ---- G1：WebView 版本前置检查 + 首屏看门狗 -----------------------------
    private val startupRecovery = StartupRecoveryHost(
        context = this,
        diagnosticBaseUrl = LEGACY_PLACEHOLDER_URL,
        webViewProvider = { if (::webView.isInitialized) webView else null },
    )

    private val startupNavigation = StartupNavigationHost(
        localUiServerProvider = { localUiServer },
        startupRecovery = startupRecovery,
        restoredUrlProvider = { restoredUrlOrNull },
        startupKindProvider = {
            if (intent?.action == Intent.ACTION_VIEW) "deepLink" else "launcher"
        },
        loadUrl = { url -> webView.loadUrl(url) },
    )

    /**
     * 诊断页「重试」按钮的落点：重走一遍启动链。
     *
     * 关键是**重新读一次 WebView 版本**再决定 —— 用户可能刚更新了
     * "Android System WebView"，这时重试就该真的进官方 UI 了。
     */
    override fun retryFromDiagnosticPage() {
        Log.i(TAG, "G1 retry: re-running preflight + launch")
        startupRecovery.readWebViewVersion()
        restoredUrlOrNull = null
        launch(bootUrl())
    }

    override fun onRuneDiagnostic(diagnostic: RuneDiagnostic) {
        when (diagnostic) {
            is RuneDiagnostic.Present -> startupRecovery.onFirstContent(RuneDiagnostic.PRESENT, diagnostic.atMs)
            is RuneDiagnostic.Stage -> {
                Log.i(TAG, "rune stage name=${diagnostic.name} atMs=${diagnostic.atMs}")
                if (diagnostic.name == "pairing.presented") startupRecovery.onFirstContent("pairing", diagnostic.atMs)
            }
            is RuneDiagnostic.PageError -> {
                Log.w(TAG, "rune page error name=${diagnostic.name}")
                ProcessExitDiagnostics.recordIncident(
                    applicationContext,
                    "page-error",
                    "${diagnostic.name}: ${diagnostic.message}",
                )
            }
        }
    }

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        PerfMarks.mark("A.onCreate.enter")
        super.onCreate(savedInstanceState)

        PerfMarks.mark("A.onCreate.superDone")

        systemUiTheme = SystemUiThemeHost(
            window = window,
            insetsProvider = { if (::insets.isInitialized) insets else null },
            systemDark = {
                (resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) ==
                    Configuration.UI_MODE_NIGHT_YES
            },
        )
        backgroundLifecycle = BackgroundLifecycleHost(
            activity = this,
            webViewProvider = { if (::webView.isInitialized) webView else null },
            evaluateJs = { js -> evaluateJs(js) },
            refreshInsets = { if (::insets.isInitialized) insets.refresh() },
            screenInteractive = { screenIsInteractive() },
        )
        watchScreen()

        bridge = WebHostBridge(host = this)
        fileChooser = FileChooserHost(this)
        PerfMarks.mark("B.helpersReady")

        // UX11：官方前端由 App 自带（assets/www/ui），本机 http 静态来源只服务 UI 资源。
        // 🔴 这个端点不碰凭据、不代理 API —— 认证与 API 调用全部由页面直连用户配置的服务器。
        localUiServer = (application as WebHostApp).localUiServer.also { it.start() }
        PerfMarks.mark("B2.localUiOrigin", "bound=${localUiServer.boundPort}")

        // UX6：冷启动 = 直接加载真实服务器地址（官方前端由后端自托管）。
        // 恢复态的旧 URL 直接沿用（origin 现在由本机静态 UI 服务稳定提供）。
        val restored = savedInstanceState?.getString(STATE_URL)
        restoredUrlOrNull = restored

        if (BuildConfig.DEBUG) {
            WebView.setWebContentsDebuggingEnabled(true)
        }
        setupWebViewAndLoad()

        BackNavigationHost(this) { webView }.install()
        consumeDebugEval(intent)
        reportPreviousExit()
        PerfMarks.mark("G.onCreate.exit")
    }

    /**
     * 上一次进程意外退出（闪退、ANR、前台被系统结束）还没告诉过用户时，启动后问一次。
     * 报告由 [ProcessExitPrompt] 呈现，判据在 [com.xiufeigo.opencodeshell.web.host.ExitReport]；
     * 这里只负责提供版本信息。诊断失败只记日志，不能挡住启动。
     */
    private fun reportPreviousExit() {
        runCatching {
            ProcessExitPrompt(this).showIfNeeded(
                "OpenCode ${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE}) · " +
                    "WebView ${startupRecovery.versionName ?: "未知"} · " +
                    "Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT}) · " +
                    "${Build.MANUFACTURER} ${Build.MODEL} · ${Build.FINGERPRINT}",
            )
        }.onFailure { Log.w(TAG, "exit prompt failed", it) }
    }

    /**
     * UX16-P2：**整个 WebView 初始化链**（建实例 → 配置 → 注入 → client → insets → 加载）。
     *
     * 纯搬运：与改前 `onCreate` 里的代码逐行相同，不改任何初始化语义。
     *
     * 为什么要抽出来：[onRenderProcessGone] 的崩溃自愈现在**不再** `reload()`，
     * 而是按平台口径**销毁旧实例 + 新建一个**（见该 override 的注释）。
     * 新实例必须走**完全相同**的初始化链 —— 否则 bridge 注入、doc-start 脚本、
     * WebViewClient、insets 至少会漏掉一环，页面会安静地半残（能显示但所有
     * 原生能力失效，比白屏更难查）。
     *
     * ⚠️ 这里**只**放「与 WebView 实例强绑定」的东西：
     * - `bridge` / `fileChooser` 是 Activity 级依赖，`localUiServer` 由进程统一持有。
     *   渲染重建时复用它们，所以它们不在本方法里。
     * - `BackNavigationHost.install()` 只在 [onCreate] 调一次：它注册的是
     *   `onBackPressedDispatcher` 回调（注册两次会多挂一个 callback），而回调体
     *   读的是 `webView` **字段**，重建后自动指向新实例。
     * - 焦点/IME 接线与视口容器由 `WebViewViewportFactory` 按实例重建，保证
     *   [onRenderProcessGone] 崩溃恢复后的新实例带同一套 native focus 配置。
     */
    @SuppressLint("SetJavaScriptEnabled")
    private fun setupWebViewAndLoad(diagnostic: Pair<WebViewPreflight.Reason, String>? = null) {
        val viewport = WebViewViewportFactory(this).create()
        webView = viewport.webView
        setContentView(viewport.root)
        PerfMarks.mark("C.webviewCreated+setContentView")

        webViewBootstrap.configureSettings(webView.settings)
        if (::legacyChannel.isInitialized) legacyChannel.close()
        legacyChannel = LegacyBridgeChannel(bridge)
        webView.addJavascriptInterface(legacyChannel, WebHostBridge.INJECT_NAME)
        if (::platformHost.isInitialized) platformHost.close()
        platformHost = AndroidPlatformHost(this, fileChooser, systemFonts)
        if (localUiServer.boundPort != null && WebViewFeature.isFeatureSupported(WebViewFeature.WEB_MESSAGE_LISTENER)) {
            platformHost.install(webView)
        }
        PerfMarks.mark("D.settingsConfigured")
        webViewBootstrap.installDocumentStartScripts(webView, runeBootstrapSource())
        PerfMarks.mark("E.facadeInstalled")
        // G1：版本读数必须在 [launch] 之前拿到 —— 前置检查要靠它决定加载官方 UI 还是诊断页。
        startupRecovery.readWebViewVersion()
        webView.webViewClient = HostWebViewClient(
            assetDomain = ASSET_DOMAIN,
            assetPrefix = ASSET_PREFIX,
            systemFonts = systemFonts,
            startupRecovery = startupRecovery,
            renderProcessRecovery = renderProcessRecovery,
            openExternalLink = { url -> openExternalLink(url) },
            onPageReady = { view, url -> onWebViewPageReady(view, url) },
        )
        webView.webChromeClient = HostWebChromeClient(
            fileChooser = fileChooser,
            cameraPermissionHost = cameraPermissionHost,
            onExternalPickerLaunch = backgroundLifecycle::onExternalPickerLaunch,
            onExternalPickerLaunchFailed = backgroundLifecycle::onExternalPickerLaunchFailed,
        )
        webView.setDownloadListener { url, _, _, _, _ -> openExternalLink(url) }

        // insets 绑在实例上（InsetsHost 持 WebView 引用），所以重建时必须重挂一个。
        insets = InsetsHost(window, webView) { systemUiTheme.applySystemBarTheme() }
        PerfMarks.mark("F.insetsReady")

        if (diagnostic == null) launch(bootUrl()) else startupRecovery.showDiagnostic(diagnostic.first, diagnostic.second)
    }

    /**
     * UX6 · 本次启动要加载的本地 UI origin。
     *
     * 页面来源固定为 `LocalUiOriginServer`；远端后端只由官方 UI 自己连接，
     * 宿主不再把后端地址当成 WebView 的页面 origin。
     */
    private fun bootUrl(): String =
        LocalUiOriginServer.origin()

    /**
     * UX6 启动链（代理已删，只剩一步直达）：
     *
     * ```
     *   bootUrl() ──▶ G1 前置检查 ──▶ StartupRecoveryHost.arm() ──▶ loadUrl(本地 UI origin)
     * ```
     *
     * 没有任何凭据检查：宿主不持有口令，"空口令 ⇒ 不许用"这条旧规则（F21）在新
     * 形态下由**结构**保障 —— 宿主侧根本不存在"以无认证方式使用后端"的代码路径；
     * 认证协商完全发生在官方 UI 与后端之间（官方连接页会自己提示口令错误）。
     */
    private fun launch(uiOrigin: String) {
        startupNavigation.launch(uiOrigin)
    }

    private var restoredUrlOrNull: String? = null

    /**
     * 首次启动的配置对话框、接入探测、错误页、未配置灰态 —— **全部删除**（UX6）。
     *
     * 理由（产品决策，已确认）：启动直接进官方 UI；服务器/口令只在官方
     * 「设置 → 服务器」里配置；官方自己未配置时呈现 ConnectServerScreen，
     * 官方自己探测健康、自己报告口令错误。宿主再造一套 = 双份真相。
     */

    /**
     * 物理 **ESC 透传给 WebView**，绝不能变成 Android Back。
     *
     * v2.0.25 真机（Android 平板 + 物理键盘）：终端里按 ESC 退不出 Vim 的插入模式，
     * 反而整页跳回首页。原因是部分 OEM 键盘把 ESC 报成 `KEYCODE_BACK`，而
     * `ComponentActivity.dispatchKeyEvent` 会把 `KEYCODE_BACK` 交给
     * `onBackPressedDispatcher`。
     */
    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        // 1) 真 ESC：交给 WebView，宿主不消费。
        if (WebHostEscapePolicy.isEscape(event.keyCode)) {
            return super.dispatchKeyEvent(event)
        }
        // 2) 物理键盘的 ESC 被报成了 BACK：还原成 ESC 再发给 WebView。
        val escaped = WebHostEscapePolicy.remappedBackToEscape(event)
        if (escaped != null) {
            if (BuildConfig.DEBUG) {
                Log.d(TAG, "key: BACK from keyboard -> remapped to ESCAPE")
            }
            return super.dispatchKeyEvent(escaped)
        }
        return super.dispatchKeyEvent(event)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        consumeDebugEval(intent)
    }

    // ---- BR1 验收用调试注入（仅 DEBUG 构建） ------------------------------
    private fun consumeDebugEval(intent: Intent?) {
        DebugEvalHost(
            debugEnabled = BuildConfig.DEBUG,
            extraName = EXTRA_DEBUG_EVAL,
            webViewProvider = { if (::webView.isInitialized) webView else null },
        ).consume(intent)
    }

    // ---- 杂项 ------------------------------------------------------------
    override fun dispatchToUiThread(action: () -> Unit) {
        runOnUiThread { action() }
    }

    private fun evaluateJs(js: String) {
        if (!::webView.isInitialized) return
        runCatching { webView.evaluateJavascript(js, null) }
            .onFailure { Log.w(TAG, "evaluateJavascript failed", it) }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        if (::webView.isInitialized) {
            outState.putString(STATE_URL, webView.url ?: bootUrl())
        }
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        systemUiTheme.onConfigurationChanged()
    }

    override fun onPause() {
        super.onPause()
        backgroundLifecycle.onPause()
    }

    override fun onResume() {
        super.onResume()
        backgroundLifecycle.onResume()
    }

    private fun disposeWebView() {
        cameraPermissionHost.denyPending()
        if (::legacyChannel.isInitialized) legacyChannel.close()
        if (::platformHost.isInitialized) platformHost.close()
        if (!::webView.isInitialized) return
        startupRecovery.cancel()
        webView.removeJavascriptInterface(WebHostBridge.INJECT_NAME)
        (webView.parent as? ViewGroup)?.removeView(webView)
        webView.destroy()
    }

    override fun onDestroy() {
        if (::fileChooser.isInitialized) fileChooser.close()
        if (screenWatchRegistered) {
            unregisterReceiver(screenWatch)
            screenWatchRegistered = false
        }
        if (::backgroundLifecycle.isInitialized) backgroundLifecycle.onDestroy()
        disposeWebView()
        super.onDestroy()
    }

    /** Page-ready effects owned by the composition root; the client boundary only forwards the event. */
    private fun onWebViewPageReady(view: WebView, url: String) {
        // 首屏 insets 补发：首次 publish 时页面还不存在，去重逻辑不会自动重发。
        if (::insets.isInitialized) {
            insets.replay()
            Log.i(TAG, "insets replayed after page finish: $url")
        }
        val dark = (view.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) ==
            Configuration.UI_MODE_NIGHT_YES
        if (dark) {
            Log.d(TAG, "page finished: $url")
        }
    }

    // ---- F3 / N-2: camera runtime permission for the pairing scanner -------

    private val cameraPermission: ActivityResultLauncher<String> = registerForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { granted ->
        cameraPermissionHost.onRuntimePermissionResult(granted)
    }

    private fun openExternalLink(url: String) {
        try {
            platformHost.openExternal(url)
        } catch (error: Exception) {
            Log.e(TAG, "Cannot open external link", error)
            Toast.makeText(this, "无法打开链接：${error.message}", Toast.LENGTH_LONG).show()
        }
    }

    /**
     * F3: 该 origin 是否是本宿主**自己**加载的页面。
     *
     * 仅信任成功绑定的 APK 静态服务器；后端网页与浏览器内的页面不能申请宿主相机。
     */
    private fun isTrustedWebOrigin(origin: String): Boolean {
        return localUiServer.boundPort != null && WebOrigins.sameOrigin(LocalUiOriginServer.origin(), origin)
    }

    private fun runeBootstrapSource(): String =
        assets.open("rune-bootstrap.js").bufferedReader().use { it.readText() }

    private fun screenIsInteractive(): Boolean {
        val power = getSystemService(PowerManager::class.java) ?: return true
        return power.isInteractive
    }

    private fun watchScreen() {
        val filter = IntentFilter(Intent.ACTION_SCREEN_OFF).apply {
            addAction(Intent.ACTION_SCREEN_ON)
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            registerReceiver(screenWatch, filter, RECEIVER_NOT_EXPORTED)
        } else {
            registerReceiver(screenWatch, filter)
        }
        screenWatchRegistered = true
    }

}
