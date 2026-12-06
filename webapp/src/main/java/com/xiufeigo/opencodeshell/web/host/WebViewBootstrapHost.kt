package com.xiufeigo.opencodeshell.web.host

import android.webkit.WebSettings
import android.webkit.WebView
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature

/**
 * WebView bootstrap policy: settings plus document-start script installation.
 *
 * The Activity owns instance assembly and lifecycle. This module owns the static
 * WebView configuration contract and the ordering-sensitive script bundle that
 * must be registered before page scripts execute.
 */
class WebViewBootstrapHost(
    private val legacyChannel: () -> LegacyBridgeChannel,
    private val assetHost: String,
    private val onFirstContent: (kind: String?, atMs: Long?) -> Unit,
) {
    fun configureSettings(settings: WebSettings) = with(settings) {
        javaScriptEnabled = true
        domStorageEnabled = true
        useWideViewPort = false
        loadWithOverviewMode = false
        setSupportZoom(false)
        builtInZoomControls = false
        displayZoomControls = false
        mediaPlaybackRequiresUserGesture = false
        // 混合内容仅走兼容模式：页面与 API 通常同源于后端 http 地址，但保留
        // https 后端 + http 子资源的边界场景可用性。
        mixedContentMode = WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE
        // 资产只走 assetLoader，不开放 file:// / content:// 通用读权限。
        allowFileAccess = false
        allowContentAccess = false
        cacheMode = WebSettings.LOAD_DEFAULT
        userAgentString = "$userAgentString OpenCodeWebHost/0.1 (W1-skeleton)"
    }

    fun installDocumentStartScripts(webView: WebView) {
        if (!WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT)) return
        installRunePresentSignal(webView)
        installDiagnosticRetry(webView)
    }

    /**
     * The bundled rune page dispatches `runepresent` on `document` once its first frame is on
     * screen. Forwarding it disarms [StartupRecoveryHost]'s first-content watchdog; the listener
     * object the page sees can carry nothing else.
     */
    private fun installRunePresentSignal(webView: WebView) {
        if (!WebViewFeature.isFeatureSupported(WebViewFeature.WEB_MESSAGE_LISTENER)) return
        val origins = setOf(LocalUiOriginServer.origin())
        WebViewCompat.addWebMessageListener(webView, RUNE_PRESENT_LISTENER, origins) { _, message, _, isMainFrame, _ ->
            if (isMainFrame) onFirstContent(RUNE_PRESENT_EVENT, message.data?.toLongOrNull())
        }
        WebViewCompat.addDocumentStartJavaScript(webView, RUNE_PRESENT_SCRIPT, origins)
    }

    /** The diagnostic page's retry button: its capability is limited to `retry`. */
    private fun installDiagnosticRetry(webView: WebView) {
        val origins = setOf("https://$assetHost")
        WebViewCompat.addDocumentStartJavaScript(webView, legacyChannel().script(origins, diagnostic = true), origins)
    }

    internal companion object {
        const val RUNE_PRESENT_EVENT = "runepresent"
        const val RUNE_PRESENT_LISTENER = "__ocRunePresent"
        val RUNE_PRESENT_SCRIPT = """
            (() => {
              if (window !== window.top) return;
              document.addEventListener("$RUNE_PRESENT_EVENT", () => {
                window.$RUNE_PRESENT_LISTENER?.postMessage(String(Math.round(performance.now())));
              }, { once: true });
            })();
        """.trimIndent()
    }
}
