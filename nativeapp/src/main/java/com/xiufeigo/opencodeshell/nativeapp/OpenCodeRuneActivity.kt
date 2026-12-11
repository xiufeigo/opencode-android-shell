package com.xiufeigo.opencodeshell.nativeapp

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Process
import android.system.Os
import android.view.WindowManager
import android.webkit.MimeTypeMap
import androidx.browser.customtabs.CustomTabColorSchemeParams
import androidx.browser.customtabs.CustomTabsIntent
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import dev.rune.RuneActivity
import java.io.File

/**
 * Native Rune entry Activity for OpenCode (Rune) in remote-only mode (`:rune` process).
 *
 * Bridges all Android host capabilities via JNI: notifications + alert sounds, voice dictation,
 * plugin audio capture / TTS / clip playback, Chrome Custom Tabs / in-app browser links, FileProvider
 * binary & Office previews, deep links, shared text, encrypted plugin secrets, screen-awake locks,
 * multi-server management, and sign-out round-trips back to [PairingActivity].
 */
class OpenCodeRuneActivity : RuneActivity() {

    private var activeServerUrl: String? = null
    private var hostCallbackRegistered = false
    private lateinit var notificationHost: NativeNotificationHost
    private lateinit var audioHost: NativeAudioHost

    override fun onCreate(savedInstanceState: Bundle?) {
        val hasServer = configureProcessEnvironment(intent)
        super.onCreate(savedInstanceState)
        SystemBars.apply(window, isDarkMode())
        if (!hasServer) {
            redirectToPairing(clearPassword = false, reason = null)
            return
        }

        notificationHost = NativeNotificationHost(this)
        audioHost = NativeAudioHost(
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

        activeInstance = this
        nativeSetHostCallback()
        hostCallbackRegistered = true
        nativeSetFocused(true)
        requestNotificationPermissionIfNeeded()
        handleActionExtras(intent)
    }

    override fun onNewIntent(intent: Intent?) {
        super.onNewIntent(intent)
        if (intent == null) return
        setIntent(intent)
        val newServersJson = intent.getStringExtra(EXTRA_SERVERS_JSON)?.trim()
        val switchSelected = intent.getBooleanExtra(EXTRA_SWITCH_SELECTED, false)
        if (!newServersJson.isNullOrEmpty() && hostCallbackRegistered) {
            nativeSyncServers(newServersJson, switchSelected)
        }
        handleActionExtras(intent)
    }

    private fun handleActionExtras(launchIntent: Intent?) {
        if (!hostCallbackRegistered || launchIntent == null) return

        val deepLink = launchIntent.getStringExtra(EXTRA_DEEP_LINK)?.trim()
        if (!deepLink.isNullOrEmpty()) {
            launchIntent.removeExtra(EXTRA_DEEP_LINK)
            nativeOpenDeepLink(deepLink)
        }

        val sharedText = launchIntent.getStringExtra(EXTRA_SHARED_TEXT)?.trim()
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

    private fun configureProcessEnvironment(launchIntent: Intent?): Boolean {
        Os.setenv("RUNE_DIRS_ROOT", filesDir.absolutePath, true)
        Os.setenv("TMPDIR", cacheDir.absolutePath, true)

        val serverUrl = NativeServerProfile.normalizeServerUrl(launchIntent?.getStringExtra(EXTRA_SERVER_URL))
        activeServerUrl = serverUrl

        setOrClearEnv("OPENCODE_ANDROID_SERVER", serverUrl)
        setOrClearEnv("OPENCODE_ANDROID_USERNAME", launchIntent?.getStringExtra(EXTRA_USERNAME)?.trim())
        setOrClearEnv("OPENCODE_ANDROID_PASSWORD", launchIntent?.getStringExtra(EXTRA_PASSWORD)?.trim())
        setOrClearEnv("OPENCODE_ANDROID_SERVER_NAME", launchIntent?.getStringExtra(EXTRA_SERVER_NAME)?.trim())
        setOrClearEnv("OPENCODE_ANDROID_HEADERS", launchIntent?.getStringExtra(EXTRA_HEADERS_JSON)?.trim())
        setOrClearEnv("OPENCODE_ANDROID_SERVERS_JSON", launchIntent?.getStringExtra(EXTRA_SERVERS_JSON)?.trim())
        setOrClearEnv("OPENCODE_ANDROID_THEME", launchIntent?.getStringExtra(EXTRA_THEME)?.trim())
        setOrClearEnv("OPENCODE_ANDROID_ZOOM", launchIntent?.getStringExtra(EXTRA_ZOOM)?.trim())

        val initialDeepLink = launchIntent?.getStringExtra(EXTRA_DEEP_LINK)?.trim()
        if (!initialDeepLink.isNullOrEmpty()) {
            launchIntent.removeExtra(EXTRA_DEEP_LINK)
            setOrClearEnv("OPENCODE_ANDROID_DEEP_LINK", initialDeepLink)
        } else {
            Os.unsetenv("OPENCODE_ANDROID_DEEP_LINK")
        }

        val initialShared = launchIntent?.getStringExtra(EXTRA_SHARED_TEXT)?.trim()
        if (!initialShared.isNullOrEmpty()) {
            launchIntent.removeExtra(EXTRA_SHARED_TEXT)
            setOrClearEnv("OPENCODE_ANDROID_SHARED_TEXT", initialShared)
        } else {
            Os.unsetenv("OPENCODE_ANDROID_SHARED_TEXT")
        }

        return serverUrl != null
    }

    private fun setOrClearEnv(name: String, value: String?) {
        if (!value.isNullOrEmpty()) {
            Os.setenv(name, value, true)
        } else {
            Os.unsetenv(name)
        }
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
        val next = Intent(this, PairingActivity::class.java).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
            putExtra(PairingActivity.EXTRA_FORCE_PAIRING, true)
            putExtra(PairingActivity.EXTRA_CLEAR_PASSWORD, clearPassword)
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
        if (::audioHost.isInitialized) {
            audioHost.release()
        }
        if (::notificationHost.isInitialized) {
            notificationHost.release()
        }
        if (hostCallbackRegistered) {
            nativeClearHostCallback()
            hostCallbackRegistered = false
        }
        super.onDestroy()
    }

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
