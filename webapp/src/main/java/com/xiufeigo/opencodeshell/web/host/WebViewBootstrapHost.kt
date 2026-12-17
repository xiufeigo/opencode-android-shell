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
        mixedContentMode = WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE
        allowFileAccess = false
        allowContentAccess = false
        cacheMode = WebSettings.LOAD_DEFAULT
        userAgentString = "$userAgentString OpenCodeWebHost/0.1 (W1-skeleton)"
    }

    fun installDocumentStartScripts(webView: WebView, runeBootstrapSource: String) {
        if (!WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT)) return
        installRuneBootstrap(webView, runeBootstrapSource)
        installDiagnosticRetry(webView)
    }

    private fun installRuneBootstrap(webView: WebView, source: String) {
        val origin = LocalUiOriginServer.origin()
        val script = legacyChannel().runeDocumentStart(source, origin)
        WebViewCompat.addDocumentStartJavaScript(webView, script, setOf(origin))
    }

    private fun installDiagnosticRetry(webView: WebView) {
        val origins = setOf("https://$assetHost")
        WebViewCompat.addDocumentStartJavaScript(webView, legacyChannel().script(origins, diagnostic = true), origins)
    }
}
