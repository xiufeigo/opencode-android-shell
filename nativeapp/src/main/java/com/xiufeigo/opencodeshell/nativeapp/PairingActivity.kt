package com.xiufeigo.opencodeshell.nativeapp

import android.Manifest
import android.annotation.SuppressLint
import android.app.Activity
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.graphics.Color
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.util.Base64
import android.view.View
import android.view.ViewGroup
import android.view.Window
import android.view.WindowManager
import android.widget.FrameLayout
import android.webkit.JavascriptInterface
import android.webkit.PermissionRequest
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.window.OnBackInvokedCallback
import android.window.OnBackInvokedDispatcher
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.webkit.WebViewAssetLoader
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.Executors

/**
 * Entry Activity for `:nativeapp`: auto-routes saved/direct remote-server launches straight into
 * [OpenCodeRuneActivity] (`:rune` process) and otherwise hosts the local pairing page (`index.html`).
 */
class PairingActivity : Activity() {

    private var rootContainer: FrameLayout? = null
    private var webView: WebView? = null
    private var backCallback: OnBackInvokedCallback? = null
    private var pendingCameraPermissionRequest: PermissionRequest? = null
    private val httpExecutor = Executors.newCachedThreadPool()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        NativeServerStore.invalidateCache()

        if (handleIntentRouting(intent)) {
            return
        }

        requestWindowFeature(Window.FEATURE_NO_TITLE)
        configureEdgeToEdge()
        setContentView(createPairingWebView())
        SystemBars.apply(window, isDarkMode())
        actionBar?.hide()

        if (Build.VERSION.SDK_INT >= 33) {
            val cb = OnBackInvokedCallback { handleBackPress() }
            backCallback = cb
            onBackInvokedDispatcher.registerOnBackInvokedCallback(
                OnBackInvokedDispatcher.PRIORITY_DEFAULT,
                cb,
            )
        }
    }

    override fun onNewIntent(intent: Intent?) {
        super.onNewIntent(intent)
        if (intent == null) return
        NativeServerStore.invalidateCache()
        setIntent(intent)
        if (!handleIntentRouting(intent)) {
            webView?.reload()
        }
    }

    override fun onPause() {
        webView?.evaluateJavascript("window.__ocStopScanner && window.__ocStopScanner()", null)
        pendingCameraPermissionRequest?.deny()
        pendingCameraPermissionRequest = null
        super.onPause()
    }

    override fun onStop() {
        webView?.evaluateJavascript("window.__ocStopScanner && window.__ocStopScanner()", null)
        super.onStop()
    }

    private fun isManageMode(): Boolean =
        intent?.getBooleanExtra(EXTRA_MANAGE_MODE, false) == true

    private fun extractInboundDeepLink(launchIntent: Intent?): String? {
        val explicit = launchIntent?.getStringExtra(OpenCodeRuneActivity.EXTRA_DEEP_LINK)?.trim()
        if (!explicit.isNullOrEmpty()) return explicit
        if (launchIntent?.action != Intent.ACTION_VIEW) return null
        val uri = launchIntent.data ?: return null
        val scheme = uri.scheme?.lowercase() ?: return null
        return if (scheme == "opencode" || scheme == "opencode-rune") uri.toString() else null
    }

    private fun extractInboundSharedText(launchIntent: Intent?): String? {
        val explicit = launchIntent?.getStringExtra(OpenCodeRuneActivity.EXTRA_SHARED_TEXT)?.trim()
        if (!explicit.isNullOrEmpty()) return explicit
        if (launchIntent?.action != Intent.ACTION_SEND) return null
        return launchIntent.getStringExtra(Intent.EXTRA_TEXT)?.trim()?.takeIf { it.isNotEmpty() }
    }

    private fun handleIntentRouting(launchIntent: Intent?): Boolean {
        val clearPassword = launchIntent?.getBooleanExtra(EXTRA_CLEAR_PASSWORD, false) == true
        if (clearPassword) {
            NativeServerStore.clearPassword(this)
        }
        return false
    }

    private fun finishManageResult(
        selectUrl: String?,
        switchSelected: Boolean,
        editedFromUrl: String? = null,
        editedToUrl: String? = null,
    ) {
        val allDeleted = NativeServerStore.loadAll(this@PairingActivity).isEmpty()
        val result = Intent().apply {
            putExtra(
                OpenCodeRuneActivity.EXTRA_SERVERS_JSON,
                NativeServerStore.encodeAllForRust(this@PairingActivity, selectUrl),
            )
            putExtra(OpenCodeRuneActivity.EXTRA_SWITCH_SELECTED, switchSelected)
            putExtra(EXTRA_ALL_DELETED, allDeleted)
            if (!editedFromUrl.isNullOrEmpty()) {
                putExtra(EXTRA_EDITED_FROM_URL, editedFromUrl)
            }
            if (!editedToUrl.isNullOrEmpty()) {
                putExtra(EXTRA_EDITED_TO_URL, editedToUrl)
            }
        }
        setResult(RESULT_OK, result)
        finish()
    }

    private fun launchNativeRune(
        profile: NativeServerProfile,
        theme: String? = null,
        zoom: String? = null,
        deepLink: String? = extractInboundDeepLink(intent),
        sharedText: String? = extractInboundSharedText(intent),
        sourceIntent: Intent? = intent,
    ) {
        val next = Intent(this, OpenCodeRuneActivity::class.java).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
            putExtra(OpenCodeRuneActivity.EXTRA_SERVER_URL, profile.url)
            putExtra(OpenCodeRuneActivity.EXTRA_USERNAME, profile.username)
            putExtra(OpenCodeRuneActivity.EXTRA_PASSWORD, profile.password)
            putExtra(OpenCodeRuneActivity.EXTRA_SERVER_NAME, profile.displayName)
            putExtra(
                OpenCodeRuneActivity.EXTRA_HEADERS_JSON,
                NativeServerProfile.encodeHeadersJson(profile.headers),
            )
            putExtra(
                OpenCodeRuneActivity.EXTRA_SERVERS_JSON,
                NativeServerStore.encodeAllForRust(this@PairingActivity, profile.url),
            )
            if (!theme.isNullOrEmpty()) putExtra(OpenCodeRuneActivity.EXTRA_THEME, theme)
            if (!zoom.isNullOrEmpty()) putExtra(OpenCodeRuneActivity.EXTRA_ZOOM, zoom)
            if (!deepLink.isNullOrEmpty()) putExtra(OpenCodeRuneActivity.EXTRA_DEEP_LINK, deepLink)
            if (!sharedText.isNullOrEmpty()) putExtra(OpenCodeRuneActivity.EXTRA_SHARED_TEXT, sharedText)
            sourceIntent?.let { src ->
                val notifSession = src.getStringExtra(OpenCodeRuneActivity.EXTRA_NOTIF_SESSION)
                val notifCallback = src.getStringExtra(OpenCodeRuneActivity.EXTRA_NOTIF_CALLBACK_ID)
                val notifId = src.getStringExtra(OpenCodeRuneActivity.EXTRA_NOTIF_ID)
                if (!notifSession.isNullOrEmpty() || !notifCallback.isNullOrEmpty() || !notifId.isNullOrEmpty()) {
                    putExtra(OpenCodeRuneActivity.EXTRA_NOTIF_ID, notifId.orEmpty())
                    putExtra(OpenCodeRuneActivity.EXTRA_NOTIF_DECISION, src.getStringExtra(OpenCodeRuneActivity.EXTRA_NOTIF_DECISION).orEmpty())
                    putExtra(OpenCodeRuneActivity.EXTRA_NOTIF_SESSION, notifSession.orEmpty())
                    putExtra(OpenCodeRuneActivity.EXTRA_NOTIF_SERVER, src.getStringExtra(OpenCodeRuneActivity.EXTRA_NOTIF_SERVER).orEmpty())
                    putExtra(OpenCodeRuneActivity.EXTRA_NOTIF_REQUEST_ID, src.getStringExtra(OpenCodeRuneActivity.EXTRA_NOTIF_REQUEST_ID).orEmpty())
                    putExtra(OpenCodeRuneActivity.EXTRA_NOTIF_PLUGIN_ID, src.getStringExtra(OpenCodeRuneActivity.EXTRA_NOTIF_PLUGIN_ID).orEmpty())
                    putExtra(OpenCodeRuneActivity.EXTRA_NOTIF_CALLBACK_ID, notifCallback.orEmpty())
                }
            }
        }
        startActivity(next)
        finish()
    }

    @Suppress("DEPRECATION")
    private fun configureEdgeToEdge() {
        window.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)
        if (Build.VERSION.SDK_INT >= 30) {
            window.setDecorFitsSystemWindows(false)
        } else {
            window.decorView.systemUiVisibility = (
                View.SYSTEM_UI_FLAG_LAYOUT_STABLE
                    or View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
                    or View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
                )
        }
        window.statusBarColor = Color.TRANSPARENT
        window.navigationBarColor = Color.TRANSPARENT
    }

    private fun isDarkMode(): Boolean =
        (resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES

    private fun surfaceBgColor(dark: Boolean): Int =
        if (dark) Color.parseColor("#080808") else Color.parseColor("#fafafa")

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        val dark = (newConfig.uiMode and Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES
        rootContainer?.setBackgroundColor(surfaceBgColor(dark))
        SystemBars.apply(window, dark)
    }

    @SuppressLint("SetJavaScriptEnabled")
    private fun createPairingWebView(): View {
        val assetLoader = WebViewAssetLoader.Builder()
            .setDomain(ASSET_DOMAIN)
            .addPathHandler("/assets/", WebViewAssetLoader.AssetsPathHandler(this))
            .build()

        val view = WebView(this)
        view.settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
            mediaPlaybackRequiresUserGesture = false
            allowFileAccess = false
            allowContentAccess = false
            mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
        }
        view.addJavascriptInterface(PairingJsBridge(), JS_BRIDGE_NAME)
        view.webViewClient = object : WebViewClient() {
            override fun shouldInterceptRequest(
                view: WebView?,
                request: WebResourceRequest?,
            ): WebResourceResponse? {
                val url = request?.url ?: return null
                return if (url.host == ASSET_DOMAIN) assetLoader.shouldInterceptRequest(url) else null
            }

            override fun shouldOverrideUrlLoading(view: WebView?, request: WebResourceRequest?): Boolean {
                val url = request?.url ?: return true
                return url.host != ASSET_DOMAIN
            }
        }
        view.webChromeClient = object : WebChromeClient() {
            override fun onPermissionRequest(request: PermissionRequest) {
                if (request.origin?.toString()?.startsWith(ASSET_ORIGIN) != true) {
                    request.deny()
                    return
                }
                val wantsVideo = PermissionRequest.RESOURCE_VIDEO_CAPTURE in request.resources
                if (!wantsVideo) {
                    request.deny()
                    return
                }
                if (ContextCompat.checkSelfPermission(this@PairingActivity, Manifest.permission.CAMERA) ==
                    PackageManager.PERMISSION_GRANTED
                ) {
                    request.grant(arrayOf(PermissionRequest.RESOURCE_VIDEO_CAPTURE))
                } else {
                    pendingCameraPermissionRequest?.deny()
                    pendingCameraPermissionRequest = request
                    ActivityCompat.requestPermissions(
                        this@PairingActivity,
                        arrayOf(Manifest.permission.CAMERA),
                        REQUEST_CODE_CAMERA,
                    )
                }
            }
        }
        webView = view
        val container = FrameLayout(this).apply {
            setBackgroundColor(surfaceBgColor(isDarkMode()))
            addView(
                view,
                FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.MATCH_PARENT,
                ),
            )
        }
        rootContainer = container
        ViewCompat.setOnApplyWindowInsetsListener(container) { v, windowInsets ->
            val insets = windowInsets.getInsets(
                WindowInsetsCompat.Type.systemBars()
                    or WindowInsetsCompat.Type.displayCutout()
                    or WindowInsetsCompat.Type.ime(),
            )
            v.setPadding(insets.left, insets.top, insets.right, insets.bottom)
            WindowInsetsCompat.CONSUMED
        }
        view.loadUrl(PAIRING_URL)
        return container
    }

    override fun onRequestPermissionsResult(
        requestCode: Int,
        permissions: Array<out String>,
        grantResults: IntArray,
    ) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == REQUEST_CODE_CAMERA) {
            val pending = pendingCameraPermissionRequest
            pendingCameraPermissionRequest = null
            if (grantResults.firstOrNull() == PackageManager.PERMISSION_GRANTED) {
                pending?.grant(arrayOf(PermissionRequest.RESOURCE_VIDEO_CAPTURE))
            } else {
                pending?.deny()
            }
        }
    }

    private fun handleBackPress() {
        val currentWebView = webView
        if (currentWebView == null) {
            if (isManageMode()) finishManageResult(null, switchSelected = false) else finish()
            return
        }
        currentWebView.evaluateJavascript("window.__ocHandleBack && window.__ocHandleBack()") { result ->
            if (result != "true") {
                if (isManageMode()) finishManageResult(null, switchSelected = false) else finish()
            }
        }
    }

    @Suppress("DEPRECATION")
    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        handleBackPress()
    }

    override fun onDestroy() {
        if (Build.VERSION.SDK_INT >= 33) {
            (backCallback as? OnBackInvokedCallback)?.let {
                onBackInvokedDispatcher.unregisterOnBackInvokedCallback(it)
            }
        }
        pendingCameraPermissionRequest?.deny()
        pendingCameraPermissionRequest = null
        webView?.destroy()
        webView = null
        httpExecutor.shutdownNow()
        super.onDestroy()
    }

    private inner class PairingJsBridge {
        @JavascriptInterface
        fun initialStateJson(): String {
            val explicitUrl = NativeServerProfile.normalizeServerUrl(
                intent?.getStringExtra(EXTRA_PREFILL_URL)?.trim(),
            )
            val all = NativeServerStore.loadAll(this@PairingActivity)
            val prefill = if (explicitUrl != null) {
                all.firstOrNull { it.url == explicitUrl } ?: NativeServerStore.loadPrefill(this@PairingActivity)
            } else {
                NativeServerStore.loadPrefill(this@PairingActivity)
            }
            val prefillUrl = explicitUrl ?: intent?.getStringExtra(EXTRA_PREFILL_URL)?.trim()
                ?.takeIf { it.isNotEmpty() }
                ?: prefill?.url
            val reason = intent?.getStringExtra(EXTRA_REASON)?.trim().orEmpty()
            val obj = JSONObject()
            if (!prefillUrl.isNullOrEmpty()) {
                obj.put("server", prefillUrl)
            }
            if (prefill != null && (explicitUrl == null || prefill.url == explicitUrl)) {
                obj.put("username", prefill.username)
                obj.put("name", prefill.displayName)
                obj.put("hasPassword", prefill.password.isNotEmpty())
                val headersArr = JSONArray()
                for (h in prefill.headers) {
                    headersArr.put(JSONObject().put("name", h.name).put("value", h.value))
                }
                obj.put("headers", headersArr)
                if (isManageMode() && explicitUrl != null && prefill.url == explicitUrl) {
                    obj.put("editMode", true)
                    obj.put("originalUrl", explicitUrl)
                }
            }
            if (reason.isNotEmpty()) {
                obj.put("reason", reason)
            }
            obj.put("manageMode", isManageMode())
            return obj.toString()
        }

        @JavascriptInterface
        fun savedServersJson(): String {
            val all = NativeServerStore.loadAll(this@PairingActivity)
            val activeUrl = NativeServerStore.loadActive(this@PairingActivity)?.url
            val arr = JSONArray()
            for (item in all) {
                val headersArr = JSONArray()
                for (h in item.headers) {
                    headersArr.put(JSONObject().put("name", h.name).put("value", h.value))
                }
                arr.put(
                    JSONObject()
                        .put("url", item.url)
                        .put("displayName", item.displayName)
                        .put("username", item.username)
                        .put("headers", headersArr)
                        .put("hasPassword", item.password.isNotEmpty())
                        .put("active", item.url == activeUrl),
                )
            }
            return arr.toString()
        }

        @JavascriptInterface
        fun selectSavedServer(url: String) {
            val profile = NativeServerStore.setActive(this@PairingActivity, url) ?: return
            val theme = intent?.getStringExtra(OpenCodeRuneActivity.EXTRA_THEME)?.trim()?.takeIf { it.isNotEmpty() }
            val zoom = intent?.getStringExtra(OpenCodeRuneActivity.EXTRA_ZOOM)?.trim()?.takeIf { it.isNotEmpty() }
            runOnUiThread {
                if (isManageMode()) {
                    finishManageResult(profile.url, switchSelected = true)
                } else {
                    launchNativeRune(profile, theme, zoom)
                }
            }
        }

        @JavascriptInterface
        fun deleteSavedServer(url: String): String {
            NativeServerStore.delete(this@PairingActivity, url)
            return savedServersJson()
        }

        @JavascriptInterface
        fun isManageMode(): Boolean = this@PairingActivity.isManageMode()

        @JavascriptInterface
        fun closeManager() {
            runOnUiThread {
                if (isManageMode()) {
                    finishManageResult(null, switchSelected = false)
                } else {
                    finish()
                }
            }
        }

        @JavascriptInterface
        fun readClipboard(): String {
            val cm = getSystemService(CLIPBOARD_SERVICE) as? ClipboardManager ?: return ""
            val clip = cm.primaryClip ?: return ""
            if (clip.itemCount <= 0) return ""
            return clip.getItemAt(0)?.coerceToText(this@PairingActivity)?.toString().orEmpty()
        }

        @JavascriptInterface
        fun copyText(text: String) {
            val cm = getSystemService(CLIPBOARD_SERVICE) as? ClipboardManager ?: return
            cm.setPrimaryClip(ClipData.newPlainText("OpenCode", text))
        }

        @JavascriptInterface
        fun httpGet(reqId: Int, rawUrl: String, headersJson: String) {
            httpExecutor.execute {
                val reply = performHttpGet(rawUrl, headersJson)
                val js = "window.__ocNativeHttpResult && window.__ocNativeHttpResult($reqId, $reply)"
                runOnUiThread {
                    webView?.evaluateJavascript(js, null)
                }
            }
        }

        @JavascriptInterface
        fun httpGetForEdit(
            reqId: Int,
            rawUrl: String,
            headersJson: String,
            fallbackSavedUrl: String,
            useSavedPassword: Boolean,
            username: String,
        ) {
            httpExecutor.execute {
                val mergedHeaders = try {
                    JSONObject(headersJson.ifBlank { "{}" })
                } catch (_: Exception) {
                    JSONObject()
                }
                if (useSavedPassword && fallbackSavedUrl.isNotBlank()) {
                    val existing = NativeServerStore.findByUrl(this@PairingActivity, fallbackSavedUrl)
                    val savedPassword = existing?.password.orEmpty()
                    if (savedPassword.isNotEmpty()) {
                        val user = username.trim().ifEmpty {
                            existing?.username?.ifEmpty { NativeServerProfile.DEFAULT_USERNAME }
                                ?: NativeServerProfile.DEFAULT_USERNAME
                        }
                        val token = Base64.encodeToString(
                            "$user:$savedPassword".toByteArray(Charsets.UTF_8),
                            Base64.NO_WRAP,
                        )
                        mergedHeaders.put("Authorization", "Basic $token")
                    }
                }
                val reply = performHttpGet(rawUrl, mergedHeaders.toString())
                val js = "window.__ocNativeHttpResult && window.__ocNativeHttpResult($reqId, $reply)"
                runOnUiThread {
                    webView?.evaluateJavascript(js, null)
                }
            }
        }

        @JavascriptInterface
        fun completePairing(payloadJson: String) {
            val profile = NativeServerProfile.parseProfileJson(payloadJson) ?: return
            val obj = runCatching { JSONObject(payloadJson) }.getOrNull()
            val originalUrl = obj?.optString("originalUrl", "")?.trim()?.takeIf { it.isNotEmpty() }
            val keepPassword = obj?.optBoolean("keepPassword", false) == true
            val isEdit = originalUrl != null
            val saved = NativeServerStore.saveOrReplace(
                context = this@PairingActivity,
                profile = profile,
                originalUrl = originalUrl,
                keepExistingPasswordIfBlank = isEdit && keepPassword,
                setActive = if (isEdit) !isManageMode() else true,
            )
            val theme = intent?.getStringExtra(OpenCodeRuneActivity.EXTRA_THEME)?.trim()?.takeIf { it.isNotEmpty() }
            val zoom = intent?.getStringExtra(OpenCodeRuneActivity.EXTRA_ZOOM)?.trim()?.takeIf { it.isNotEmpty() }
            runOnUiThread {
                if (isManageMode()) {
                    if (isEdit) {
                        finishManageResult(
                            selectUrl = null,
                            switchSelected = false,
                            editedFromUrl = originalUrl,
                            editedToUrl = saved.url,
                        )
                    } else {
                        finishManageResult(saved.url, switchSelected = true)
                    }
                } else {
                    launchNativeRune(saved, theme, zoom)
                }
            }
        }
    }

    private fun performHttpGet(rawUrl: String, headersJson: String): String {
        val res = JSONObject()
        try {
            val uri = Uri.parse(rawUrl)
            val scheme = uri.scheme?.lowercase()
            if (scheme != "http" && scheme != "https") {
                return res.put("ok", false).put("status", 0).put("error", "unsupported scheme").toString()
            }
            val conn = (URL(rawUrl).openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                instanceFollowRedirects = false
                connectTimeout = 10_000
                readTimeout = 15_000
                useCaches = false
            }
            val headerMap = try {
                JSONObject(headersJson.ifBlank { "{}" })
            } catch (_: Exception) {
                JSONObject()
            }
            val keys = headerMap.keys()
            while (keys.hasNext()) {
                val key = keys.next()
                val value = headerMap.optString(key, "")
                if (key.isNotEmpty() && !key.contains('\r') && !key.contains('\n') &&
                    !value.contains('\r') && !value.contains('\n')
                ) {
                    conn.setRequestProperty(key, value)
                }
            }
            val status = conn.responseCode
            val stream = if (status in 200..399) conn.inputStream else conn.errorStream
            val bodyBytes = stream?.use { input ->
                val buffer = ByteArray(64 * 1024)
                var total = 0
                val chunks = java.io.ByteArrayOutputStream()
                while (total < buffer.size) {
                    val read = input.read(buffer, 0, buffer.size - total)
                    if (read <= 0) break
                    chunks.write(buffer, 0, read)
                    total += read
                }
                chunks.toByteArray()
            } ?: ByteArray(0)
            val hasWwwAuth = !conn.getHeaderField("WWW-Authenticate").isNullOrEmpty()
            conn.disconnect()
            res.put("ok", status in 200..299)
            res.put("status", status)
            res.put("hasWwwAuth", hasWwwAuth)
            res.put("body", String(bodyBytes, Charsets.UTF_8))
        } catch (t: Throwable) {
            res.put("ok", false)
            res.put("status", 0)
            res.put("error", t.message ?: t.javaClass.simpleName)
            res.put("body", "")
        }
        return res.toString()
    }

    companion object {
        private const val ASSET_DOMAIN = "appassets.androidplatform.net"
        private const val ASSET_ORIGIN = "https://$ASSET_DOMAIN"
        private const val PAIRING_URL = "$ASSET_ORIGIN/assets/pairing/index.html"
        private const val JS_BRIDGE_NAME = "OpenCodeNativePairing"
        private const val REQUEST_CODE_CAMERA = 4102

        const val EXTRA_FORCE_PAIRING = "force_pairing"
        const val EXTRA_MANAGE_MODE = "manage_mode"
        const val EXTRA_CLEAR_PASSWORD = "clear_password"
        const val EXTRA_PREFILL_URL = "prefill_url"
        const val EXTRA_REASON = "reason"
        const val EXTRA_EDITED_FROM_URL = "edited_from_url"
        const val EXTRA_EDITED_TO_URL = "edited_to_url"
        const val EXTRA_ALL_DELETED = "all_deleted"
    }
}
