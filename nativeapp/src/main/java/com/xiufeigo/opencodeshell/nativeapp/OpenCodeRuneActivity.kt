package com.xiufeigo.opencodeshell.nativeapp

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Process
import android.os.SystemClock
import android.system.Os
import android.util.Log
import android.view.WindowManager
import android.webkit.MimeTypeMap
import androidx.browser.customtabs.CustomTabColorSchemeParams
import androidx.browser.customtabs.CustomTabsIntent
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import dev.rune.RuneActivity
import org.json.JSONObject
import java.io.File
import java.util.concurrent.FutureTask

/**
 * Primary single-process native Rune entry Activity for OpenCode in remote-only mode.
 *
 * Bridges all Android host capabilities via JNI: notifications + alert sounds, voice dictation,
 * plugin audio capture / TTS / clip playback, Chrome Custom Tabs / in-app browser links, FileProvider
 * binary & Office previews, deep links, shared text, encrypted plugin secrets, screen-awake locks,
 * multi-server management, and sign-out round-trips to [PairingActivity] (`:pairing` process).
 */
class OpenCodeRuneActivity : RuneActivity() {

    private var activeServerUrl: String? = null
    private var launchPrepared = false
    private var hostCallbackRegistered = false
    private var bootStartMs = 0L
    private val notificationHostDelegate = lazy(LazyThreadSafetyMode.SYNCHRONIZED) {
        NativeNotificationHost(this)
    }
    private val notificationHost: NativeNotificationHost by notificationHostDelegate

    private val audioHostDelegate = lazy(LazyThreadSafetyMode.SYNCHRONIZED) {
        NativeAudioHost(
            context = this,
            requestMicPermission = {
                ActivityCompat.requestPermissions(
                    this,
                    arrayOf(Manifest.permission.RECORD_AUDIO),
                    REQUEST_CODE_MICROPHONE,
                )
            },
            onDictationEvent = { kind, payload ->
                if (hostCallbackRegistered) {
                    nativeOnDictationEvent(kind, payload)
                }
            },
            onAudioPcm = { sessionId, samples ->
                if (hostCallbackRegistered) {
                    nativeOnAudioPcm(sessionId, samples)
                }
            },
            onAudioEnded = { sessionId ->
                if (hostCallbackRegistered) {
                    nativeOnAudioCaptureEnded(sessionId)
                }
            },
        )
    }
    private val audioHost: NativeAudioHost by audioHostDelegate

    override fun shouldInitializeRune(): Boolean = launchPrepared

    override fun onCreate(savedInstanceState: Bundle?) {
        bootStartMs = SystemClock.elapsedRealtime()
        launchPrepared = prepareLaunch(intent)
        super.onCreate(savedInstanceState)
        if (!launchPrepared) {
            val next = Intent(this, PairingActivity::class.java).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
                putExtra(PairingActivity.EXTRA_FORCE_PAIRING, true)
            }
            startActivity(next)
            finish()
            return
        }

        val bootStart = bootStartMs
        runeView.onFirstFrame = {
            Log.i(BOOT_TAG, "firstFrame totalMs=${SystemClock.elapsedRealtime() - bootStart}")
        }
        SystemBars.apply(window, isDarkMode())

        activeInstance = this
        nativeSetHostCallback()
        hostCallbackRegistered = true
        nativeSetFocused(true)
        handleActionExtras(intent)
        window.decorView.post {
            if (!isDestroyed && !isFinishing) {
                requestNotificationPermissionIfNeeded()
            }
        }
        Log.i(BOOT_TAG, "onCreate doneMs=${SystemClock.elapsedRealtime() - bootStartMs}")
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        val newServersJson = intent.getStringExtra(EXTRA_SERVERS_JSON)?.trim()
        val switchSelected = intent.getBooleanExtra(EXTRA_SWITCH_SELECTED, false)
        if (!newServersJson.isNullOrEmpty() && hostCallbackRegistered) {
            nativeSyncServers(newServersJson, switchSelected)
        }
        handleActionExtras(intent)
    }

    private fun extractInboundDeepLink(launchIntent: Intent?): String? {
        if (launchIntent == null) return null
        val explicit = launchIntent.getStringExtra(EXTRA_DEEP_LINK)?.trim()
        if (!explicit.isNullOrEmpty()) return explicit
        if ((launchIntent.flags and Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY) != 0) return null
        if (launchIntent.action != Intent.ACTION_VIEW) return null
        val uri = launchIntent.data ?: return null
        val scheme = uri.scheme?.lowercase() ?: return null
        return if (scheme == "opencode" || scheme == "opencode-rune") uri.toString() else null
    }

    private fun extractInboundSharedText(launchIntent: Intent?): String? {
        if (launchIntent == null) return null
        val explicit = launchIntent.getStringExtra(EXTRA_SHARED_TEXT)?.trim()
        if (!explicit.isNullOrEmpty()) return explicit
        if ((launchIntent.flags and Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY) != 0) return null
        if (launchIntent.action != Intent.ACTION_SEND) return null
        return launchIntent.getStringExtra(Intent.EXTRA_TEXT)?.trim()?.takeIf { it.isNotEmpty() }
    }

    private fun handleActionExtras(launchIntent: Intent?) {
        if (!hostCallbackRegistered || launchIntent == null) return

        val deepLink = extractInboundDeepLink(launchIntent)
        if (!deepLink.isNullOrEmpty()) {
            launchIntent.removeExtra(EXTRA_DEEP_LINK)
            nativeOpenDeepLink(deepLink)
        }

        val sharedText = extractInboundSharedText(launchIntent)
        if (!sharedText.isNullOrEmpty()) {
            launchIntent.removeExtra(EXTRA_SHARED_TEXT)
            nativeDeliverSharedText(sharedText)
        }

        val notifSession = launchIntent.getStringExtra(EXTRA_NOTIF_SESSION).orEmpty()
        val notifCallback = launchIntent.getStringExtra(EXTRA_NOTIF_CALLBACK_ID).orEmpty()
        val notifId = launchIntent.getStringExtra(EXTRA_NOTIF_ID).orEmpty()
        val notifDecision = launchIntent.getStringExtra(EXTRA_NOTIF_DECISION).orEmpty()
        val notifServer = launchIntent.getStringExtra(EXTRA_NOTIF_SERVER).orEmpty()
        val notifPlugin = launchIntent.getStringExtra(EXTRA_NOTIF_PLUGIN_ID).orEmpty()
        if (notifSession.isNotEmpty() || notifCallback.isNotEmpty() || notifId.isNotEmpty()) {
            launchIntent.removeExtra(EXTRA_NOTIF_ID)
            launchIntent.removeExtra(EXTRA_NOTIF_DECISION)
            launchIntent.removeExtra(EXTRA_NOTIF_SESSION)
            launchIntent.removeExtra(EXTRA_NOTIF_SERVER)
            launchIntent.removeExtra(EXTRA_NOTIF_PLUGIN_ID)
            launchIntent.removeExtra(EXTRA_NOTIF_CALLBACK_ID)
            nativeOnNotificationAction(
                id = notifId,
                decision = notifDecision,
                session = notifSession,
                server = notifServer,
                pluginId = notifPlugin,
                callbackId = notifCallback,
            )
        }
    }

    private fun requestNotificationPermissionIfNeeded() {
        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            ActivityCompat.requestPermissions(
                this,
                arrayOf(Manifest.permission.POST_NOTIFICATIONS),
                REQUEST_CODE_NOTIFICATIONS,
            )
        }
    }

    override fun onResume() {
        super.onResume()
        if (hostCallbackRegistered) {
            nativeSetFocused(true)
        }
    }

    override fun onPause() {
        if (hostCallbackRegistered) {
            nativeSetFocused(false)
        }
        super.onPause()
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        val dark = (newConfig.uiMode and Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES
        SystemBars.apply(window, dark)
    }

    private fun isDarkMode(): Boolean =
        (resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES

    @Suppress("DEPRECATION")
    private fun prepareLaunch(launchIntent: Intent?): Boolean {
        val t0 = SystemClock.elapsedRealtime()
        Os.setenv("RUNE_DIRS_ROOT", filesDir.absolutePath, true)
        Os.setenv("TMPDIR", cacheDir.absolutePath, true)

        if (lastNonConfigurationInstance != null) {
            activeServerUrl = NativeServerProfile.normalizeServerUrl(launchIntent?.getStringExtra(EXTRA_SERVER_URL))
            return true
        }

        val deepLink = extractInboundDeepLink(launchIntent)
        val sharedText = extractInboundSharedText(launchIntent)
        val theme = launchIntent?.getStringExtra(EXTRA_THEME)?.trim()?.takeIf { it.isNotEmpty() }
        val zoom = launchIntent?.getStringExtra(EXTRA_ZOOM)?.trim()?.takeIf { it.isNotEmpty() }
        val directUrl = NativeServerProfile.normalizeServerUrl(launchIntent?.getStringExtra(EXTRA_SERVER_URL))

        val config: JSONObject
        if (directUrl != null) {
            activeServerUrl = directUrl
            val username = launchIntent?.getStringExtra(EXTRA_USERNAME)?.trim()
                ?.ifEmpty { NativeServerProfile.DEFAULT_USERNAME }
                ?: NativeServerProfile.DEFAULT_USERNAME
            val password = launchIntent?.getStringExtra(EXTRA_PASSWORD)?.trim().orEmpty()
            val serverName = launchIntent?.getStringExtra(EXTRA_SERVER_NAME)?.trim().orEmpty()
            val headersJson = launchIntent?.getStringExtra(EXTRA_HEADERS_JSON)?.trim().orEmpty()
            val suppliedServersJson = launchIntent?.getStringExtra(EXTRA_SERVERS_JSON)?.trim().orEmpty()

            val soStart = SystemClock.elapsedRealtime()
            val serversJson: String
            if (suppliedServersJson.isNotEmpty()) {
                System.loadLibrary(nativeLibraryName())
                serversJson = suppliedServersJson
            } else {
                // Direct ADB/smoke launch: persist encrypted profile in parallel with loading .so.
                val directProfile = NativeServerProfile(
                    url = directUrl,
                    username = username,
                    password = password,
                    displayName = serverName,
                    headers = NativeServerProfile.parseHeadersJson(headersJson),
                )
                val appCtx = applicationContext
                val saveTask = FutureTask {
                    NativeServerStore.save(appCtx, directProfile)
                    NativeServerStore.encodeAllForRust(appCtx, directProfile.url)
                }
                val thread = Thread(saveTask, "oc-keystore-save").apply { start() }
                System.loadLibrary(nativeLibraryName())
                serversJson = saveTask.get()
                thread.join()
            }
            val soAndStoreMs = SystemClock.elapsedRealtime() - soStart

            config = JSONObject().put("server", directUrl)
            if (username.isNotEmpty()) config.put(EXTRA_USERNAME, username)
            if (password.isNotEmpty()) config.put(EXTRA_PASSWORD, password)
            if (headersJson.isNotEmpty()) config.put("headers", headersJson)
            if (serversJson.isNotEmpty()) config.put(EXTRA_SERVERS_JSON, serversJson)
            Log.i(BOOT_TAG, "prepareLaunch mode=direct soAndStoreMs=$soAndStoreMs totalMs=${SystemClock.elapsedRealtime() - t0}")
        } else {
            val hint = NativeServerStore.peekAutoConnectHint(this)
            val hintMs = SystemClock.elapsedRealtime() - t0
            if (hint == NativeServerStore.AutoConnectHint.NEEDS_PAIRING) {
                Log.i(BOOT_TAG, "prepareLaunch mode=hint_pairing hintMs=$hintMs")
                return false
            }

            // Load Keystore secrets on a background thread in parallel with dlopen of libopencode_android.so.
            val appCtx = applicationContext
            var storeMs = 0L
            val loadTask = FutureTask {
                val storeStart = SystemClock.elapsedRealtime()
                val loaded = NativeServerStore.loadAutoConnectBundle(appCtx)
                storeMs = SystemClock.elapsedRealtime() - storeStart
                loaded
            }
            val storeThread = Thread(loadTask, "oc-keystore-load").apply { start() }

            val soStart = SystemClock.elapsedRealtime()
            System.loadLibrary(nativeLibraryName())
            val soMs = SystemClock.elapsedRealtime() - soStart

            val bundle = loadTask.get()
            storeThread.join()
            if (bundle == null) {
                Log.i(BOOT_TAG, "prepareLaunch mode=no_profile hint=$hint hintMs=$hintMs soMs=$soMs storeMs=$storeMs")
                return false
            }

            val profile = bundle.active
            activeServerUrl = profile.url
            config = JSONObject()
                .put("server", profile.url)
                .put(EXTRA_USERNAME, profile.username)
                .put(EXTRA_SERVERS_JSON, bundle.encodedServersJson)
            if (profile.password.isNotEmpty()) {
                config.put(EXTRA_PASSWORD, profile.password)
            }
            val headersJson = NativeServerProfile.encodeHeadersJson(profile.headers)
            if (headersJson.isNotEmpty()) {
                config.put("headers", headersJson)
            }
            Log.i(
                BOOT_TAG,
                "prepareLaunch mode=auto hint=$hint hintMs=$hintMs soMs=$soMs storeMs=$storeMs totalMs=${SystemClock.elapsedRealtime() - t0}",
            )
        }

        if (!theme.isNullOrEmpty()) config.put(EXTRA_THEME, theme)
        if (!zoom.isNullOrEmpty()) config.put(EXTRA_ZOOM, zoom)
        if (!deepLink.isNullOrEmpty()) config.put(EXTRA_DEEP_LINK, deepLink)
        if (!sharedText.isNullOrEmpty()) config.put(EXTRA_SHARED_TEXT, sharedText)

        if (!nativeSetLaunchConfig(config.toString())) return false
        launchIntent?.removeExtra(EXTRA_DEEP_LINK)
        launchIntent?.removeExtra(EXTRA_SHARED_TEXT)
        return true
    }

    // ======================== JNI callbacks invoked from Rust ========================

    fun onNativeSignOut() {
        runOnUiThread {
            redirectToPairing(clearPassword = true, reason = "signedOut")
        }
    }

    fun playNativeSound(id: String) {
        notificationHost.playSound(id)
    }

    fun postNativeNotification(
        id: String,
        title: String,
        body: String,
        channel: String,
        session: String,
        server: String,
        requestId: String,
        pluginId: String,
        callbackId: String,
    ) {
        notificationHost.post(
            id = id,
            title = title,
            body = body,
            channelKey = channel,
            session = session,
            server = server,
            requestId = requestId,
            pluginId = pluginId,
            callbackId = callbackId,
        )
    }

    fun cancelNativeNotification(id: String) {
        notificationHost.cancel(id)
    }

    fun startNativeDictation(): Boolean = audioHost.startDictation()

    fun stopNativeDictation() {
        audioHost.stopDictation()
    }

    fun cancelNativeDictation() {
        audioHost.cancelDictation()
    }

    fun listNativeAudioInputsJson(): String = audioHost.listAudioInputsJson()

    fun startNativeAudioCapture(
        sessionId: Long,
        deviceId: String,
        sampleRate: Int,
        channels: Int,
    ): String = audioHost.startAudioCapture(sessionId, deviceId, sampleRate, channels)

    fun stopNativeAudioCapture(sessionId: Long) {
        audioHost.stopAudioCapture(sessionId)
    }

    fun listNativeTtsVoicesJson(): String = audioHost.listTtsVoicesJson()

    fun speakNativeTts(text: String, voice: String, rate: Float): Boolean =
        audioHost.speakTts(text, voice, rate)

    fun stopNativeTts() {
        audioHost.stopTts()
    }

    fun playNativeAudioSource(target: String, volume: Float): Boolean =
        audioHost.playAudioSource(target, volume)

    fun stopNativeAudioSource() {
        audioHost.stopAudioSource()
    }

    fun openNativeExternalUrl(url: String): Boolean {
        val trimmed = url.trim()
        val uri = runCatching { Uri.parse(trimmed) }.getOrNull() ?: return false
        val scheme = uri.scheme?.lowercase() ?: return false
        if (scheme == "http" || scheme == "https") {
            val dark = isDarkMode()
            val schemeMode =
                if (dark) CustomTabsIntent.COLOR_SCHEME_DARK else CustomTabsIntent.COLOR_SCHEME_LIGHT
            val toolbarColor = if (dark) 0xFF141416.toInt() else 0xFFFAFAFA.toInt()
            val customTabsIntent = CustomTabsIntent.Builder()
                .setColorScheme(schemeMode)
                .setDefaultColorSchemeParams(
                    CustomTabColorSchemeParams.Builder().setToolbarColor(toolbarColor).build(),
                )
                .setShowTitle(true)
                .build()
            customTabsIntent.intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            val customOk = runCatching {
                customTabsIntent.launchUrl(this, uri)
                true
            }.getOrDefault(false)
            if (customOk) return true

            val inApp = Intent(this, InAppBrowserActivity::class.java).apply {
                putExtra(InAppBrowserActivity.EXTRA_URL, trimmed)
            }
            return runCatching {
                startActivity(inApp)
                true
            }.getOrDefault(false)
        }
        val viewIntent = Intent(Intent.ACTION_VIEW, uri).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        return runCatching {
            startActivity(viewIntent)
            true
        }.getOrDefault(false)
    }

    fun openNativeFilePreview(name: String, mime: String, bytes: ByteArray): Boolean {
        val safeName = File(name).name.ifBlank { "file.bin" }
        val sharedDir = File(cacheDir, "shared_files")
        if (!sharedDir.exists() && !sharedDir.mkdirs()) return false
        val outFile = File(sharedDir, "${System.currentTimeMillis()}_$safeName")
        return runCatching {
            outFile.writeBytes(bytes)
            val uri = FileProvider.getUriForFile(this, "${packageName}.fileprovider", outFile)
            val resolvedMime = mime.ifBlank {
                MimeTypeMap.getSingleton().getMimeTypeFromExtension(outFile.extension.lowercase())
                    ?: "application/octet-stream"
            }
            val intent = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(uri, resolvedMime)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            startActivity(Intent.createChooser(intent, safeName))
            true
        }.getOrDefault(false)
    }

    fun openNativeFilePath(path: String): Boolean {
        val file = File(path)
        if (!file.exists()) return false
        return runCatching {
            val target = if (file.isDirectory) {
                return false
            } else {
                val uri = try {
                    FileProvider.getUriForFile(this, "${packageName}.fileprovider", file)
                } catch (_: IllegalArgumentException) {
                    val sharedDir = File(cacheDir, "shared_files").apply { mkdirs() }
                    val copy = File(sharedDir, "${System.currentTimeMillis()}_${file.name}")
                    file.copyTo(copy, overwrite = true)
                    FileProvider.getUriForFile(this, "${packageName}.fileprovider", copy)
                }
                val ext = file.extension.lowercase()
                val mime = MimeTypeMap.getSingleton().getMimeTypeFromExtension(ext)
                    ?: "application/octet-stream"
                Intent(Intent.ACTION_VIEW).apply {
                    setDataAndType(uri, mime)
                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
                }
            }
            startActivity(target)
            true
        }.getOrDefault(false)
    }

    fun renderNativePdfPreview(bytes: ByteArray): ByteArray? =
        NativeDocPreview.renderPdfPages(this, bytes)

    fun extractNativeOfficeText(ext: String, bytes: ByteArray): String? =
        NativeDocPreview.extractOfficeText(ext, bytes)

    fun openNativeServerManager(editUrl: String) {
        runOnUiThread {
            val next = Intent(this, PairingActivity::class.java).apply {
                putExtra(PairingActivity.EXTRA_MANAGE_MODE, true)
                putExtra(PairingActivity.EXTRA_FORCE_PAIRING, true)
                if (editUrl.isNotBlank()) {
                    putExtra(PairingActivity.EXTRA_PREFILL_URL, editUrl)
                }
            }
            @Suppress("DEPRECATION")
            startActivityForResult(next, REQUEST_CODE_MANAGE_SERVERS)
        }
    }

    fun nativeHostSecretGet(service: String, key: String): String? =
        NativePluginSecretsStore.get(this, service, key)

    fun nativeHostSecretSet(service: String, key: String, value: String): Boolean =
        NativePluginSecretsStore.set(this, service, key, value)

    fun nativeHostSecretDelete(service: String, key: String): Boolean =
        NativePluginSecretsStore.delete(this, service, key)

    fun setNativeKeepScreenOn(on: Boolean) {
        runOnUiThread {
            if (on) {
                window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            } else {
                window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            }
        }
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        if (requestCode == REQUEST_CODE_MANAGE_SERVERS && resultCode == RESULT_OK && data != null) {
            NativeServerStore.invalidateCache()
            val serversJson = data.getStringExtra(EXTRA_SERVERS_JSON)?.trim()
            val switchSelected = data.getBooleanExtra(EXTRA_SWITCH_SELECTED, false)
            if (!serversJson.isNullOrEmpty() && hostCallbackRegistered) {
                nativeSyncServers(serversJson, switchSelected)
            }
            return
        }
        @Suppress("DEPRECATION")
        super.onActivityResult(requestCode, resultCode, data)
    }

    private fun redirectToPairing(clearPassword: Boolean, reason: String?) {
        if (clearPassword) {
            runCatching { NativeServerStore.clearPassword(this, activeServerUrl) }
        }
        val next = Intent(this, PairingActivity::class.java).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
            putExtra(PairingActivity.EXTRA_FORCE_PAIRING, true)
            putExtra(PairingActivity.EXTRA_CLEAR_PASSWORD, false)
            if (!activeServerUrl.isNullOrEmpty()) {
                putExtra(PairingActivity.EXTRA_PREFILL_URL, activeServerUrl)
            }
            if (!reason.isNullOrEmpty()) {
                putExtra(PairingActivity.EXTRA_REASON, reason)
            }
        }
        startActivity(next)
        finishAffinity()
        window.decorView.postDelayed({ Process.killProcess(Process.myPid()) }, 150L)
    }

    override fun onDestroy() {
        if (activeInstance === this) {
            activeInstance = null
        }
        if (audioHostDelegate.isInitialized()) {
            audioHost.release()
        }
        if (notificationHostDelegate.isInitialized()) {
            notificationHost.release()
        }
        if (hostCallbackRegistered) {
            nativeClearHostCallback()
            hostCallbackRegistered = false
        }
        super.onDestroy()
    }

    private external fun nativeSetLaunchConfig(config: String): Boolean
    private external fun nativeSetHostCallback()
    private external fun nativeClearHostCallback()
    private external fun nativeSetFocused(focused: Boolean)
    private external fun nativeOnNotificationAction(
        id: String,
        decision: String,
        session: String,
        server: String,
        pluginId: String,
        callbackId: String,
    )
    private external fun nativeOnDictationEvent(kind: String, payload: String)
    private external fun nativeOnAudioPcm(sessionId: Long, samples: ShortArray)
    private external fun nativeOnAudioCaptureEnded(sessionId: Long)
    private external fun nativeOpenDeepLink(url: String)
    private external fun nativeDeliverSharedText(text: String)
    private external fun nativeSyncServers(serversJson: String, switchSelected: Boolean)

    companion object {
        private const val BOOT_TAG = "OpenCodeBoot"
        private const val REQUEST_CODE_NOTIFICATIONS = 4201
        private const val REQUEST_CODE_MICROPHONE = 4202
        private const val REQUEST_CODE_MANAGE_SERVERS = 4203

        @Volatile
        private var activeInstance: OpenCodeRuneActivity? = null

        fun dispatchNotificationFromReceiver(
            id: String,
            decision: String,
            session: String,
            server: String,
            pluginId: String,
            callbackId: String,
        ): Boolean {
            val inst = activeInstance ?: return false
            if (!inst.hostCallbackRegistered) return false
            inst.nativeOnNotificationAction(id, decision, session, server, pluginId, callbackId)
            return true
        }

        const val EXTRA_SERVER_URL = "server_url"
        const val EXTRA_USERNAME = "username"
        const val EXTRA_PASSWORD = "password"
        const val EXTRA_SERVER_NAME = "server_name"
        const val EXTRA_HEADERS_JSON = "headers_json"
        const val EXTRA_SERVERS_JSON = "servers_json"
        const val EXTRA_SWITCH_SELECTED = "switch_selected"
        const val EXTRA_THEME = "theme"
        const val EXTRA_ZOOM = "zoom"
        const val EXTRA_DEEP_LINK = "deep_link"
        const val EXTRA_SHARED_TEXT = "shared_text"
        const val EXTRA_NOTIF_ID = "notif_id"
        const val EXTRA_NOTIF_DECISION = "notif_decision"
        const val EXTRA_NOTIF_SESSION = "notif_session"
        const val EXTRA_NOTIF_SERVER = "notif_server"
        const val EXTRA_NOTIF_PLUGIN_ID = "notif_plugin_id"
        const val EXTRA_NOTIF_CALLBACK_ID = "notif_callback_id"
    }
}
