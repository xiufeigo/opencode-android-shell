package com.xiufeigo.opencodeshell.nativeapp

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.net.ConnectivityManager
import android.net.Network
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Process
import android.os.SystemClock
import android.system.Os
import android.util.Base64
import android.util.Log
import android.view.WindowManager
import android.webkit.MimeTypeMap
import androidx.browser.customtabs.CustomTabColorSchemeParams
import androidx.browser.customtabs.CustomTabsIntent
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import dev.rune.RuneActivity
import dev.rune.RuneView
import org.json.JSONObject
import java.io.File
import java.security.KeyStore
import java.security.cert.X509Certificate
import java.util.TimeZone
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
    @Volatile
    private var hostCallbackRegistered = false
    private var bootStartMs = 0L
    private var wasPaused = false
    private var networkCallback: ConnectivityManager.NetworkCallback? = null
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
                extractInboundDeepLink(intent)?.let { putExtra(EXTRA_DEEP_LINK, it) }
                extractInboundSharedText(intent)?.let { putExtra(EXTRA_SHARED_TEXT, it) }
                val notifSession = intent?.getStringExtra(EXTRA_NOTIF_SESSION)
                val notifCallback = intent?.getStringExtra(EXTRA_NOTIF_CALLBACK_ID)
                val notifId = intent?.getStringExtra(EXTRA_NOTIF_ID)
                if (!notifSession.isNullOrEmpty() || !notifCallback.isNullOrEmpty() || !notifId.isNullOrEmpty()) {
                    putExtra(EXTRA_NOTIF_ID, notifId.orEmpty())
                    putExtra(EXTRA_NOTIF_DECISION, intent?.getStringExtra(EXTRA_NOTIF_DECISION).orEmpty())
                    putExtra(EXTRA_NOTIF_SESSION, notifSession.orEmpty())
                    putExtra(EXTRA_NOTIF_SERVER, intent?.getStringExtra(EXTRA_NOTIF_SERVER).orEmpty())
                    putExtra(EXTRA_NOTIF_REQUEST_ID, intent?.getStringExtra(EXTRA_NOTIF_REQUEST_ID).orEmpty())
                    putExtra(EXTRA_NOTIF_PLUGIN_ID, intent?.getStringExtra(EXTRA_NOTIF_PLUGIN_ID).orEmpty())
                    putExtra(EXTRA_NOTIF_CALLBACK_ID, notifCallback.orEmpty())
                }
            }
            startActivity(next)
            finish()
            return
        }

        val bootStart = bootStartMs
        runeView.onFirstFrame = {
            Log.i(BOOT_TAG, "firstFrame totalMs=${SystemClock.elapsedRealtime() - bootStart}")
        }

        activeInstance = this
        nativeSetHostCallback()
        hostCallbackRegistered = true
        nativeSetFocused(true)
        registerNetworkCallback()
        if (savedInstanceState == null) {
            handleActionExtras(intent)
        }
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
        NativeServerStore.invalidateCache()
        val newServersJson = intent.getStringExtra(EXTRA_SERVERS_JSON)?.trim()
        val switchSelected = intent.getBooleanExtra(EXTRA_SWITCH_SELECTED, false)
        val editedFromUrl = intent.getStringExtra(PairingActivity.EXTRA_EDITED_FROM_URL).orEmpty()
        val editedToUrl = intent.getStringExtra(PairingActivity.EXTRA_EDITED_TO_URL).orEmpty()
        if (!newServersJson.isNullOrEmpty() && hostCallbackRegistered) {
            nativeSyncServers(newServersJson, switchSelected, editedFromUrl, editedToUrl)
        }
        handleActionExtras(intent)
    }

    override fun dispatchViewIntent(intent: Intent?): Boolean {
        if (extractInboundDeepLink(intent) != null) {
            return false
        }
        return super.dispatchViewIntent(intent)
    }

    override fun dispatchShareIntent(intent: Intent?): Boolean {
        if (extractInboundSharedText(intent) != null) {
            return false
        }
        return super.dispatchShareIntent(intent)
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

    private fun stripConsumedDeepLink(launchIntent: Intent) {
        launchIntent.removeExtra(EXTRA_DEEP_LINK)
        if (launchIntent.action == Intent.ACTION_VIEW) {
            launchIntent.data = null
            launchIntent.action = null
        }
    }

    private fun stripConsumedSharedText(launchIntent: Intent) {
        launchIntent.removeExtra(EXTRA_SHARED_TEXT)
        if (launchIntent.action == Intent.ACTION_SEND) {
            launchIntent.removeExtra(Intent.EXTRA_TEXT)
            launchIntent.action = null
        }
    }

    private fun handleActionExtras(launchIntent: Intent?) {
        if (!hostCallbackRegistered || launchIntent == null) return

        val deepLink = extractInboundDeepLink(launchIntent)
        if (!deepLink.isNullOrEmpty()) {
            stripConsumedDeepLink(launchIntent)
            nativeOpenDeepLink(deepLink)
        }

        val sharedText = extractInboundSharedText(launchIntent)
        if (!sharedText.isNullOrEmpty()) {
            stripConsumedSharedText(launchIntent)
            nativeDeliverSharedText(sharedText)
        }

        val notifSession = launchIntent.getStringExtra(EXTRA_NOTIF_SESSION).orEmpty()
        val notifCallback = launchIntent.getStringExtra(EXTRA_NOTIF_CALLBACK_ID).orEmpty()
        val notifId = launchIntent.getStringExtra(EXTRA_NOTIF_ID).orEmpty()
        val notifDecision = launchIntent.getStringExtra(EXTRA_NOTIF_DECISION).orEmpty()
        val notifServer = launchIntent.getStringExtra(EXTRA_NOTIF_SERVER).orEmpty()
        val notifRequestId = launchIntent.getStringExtra(EXTRA_NOTIF_REQUEST_ID).orEmpty()
        val notifPlugin = launchIntent.getStringExtra(EXTRA_NOTIF_PLUGIN_ID).orEmpty()
        if (notifSession.isNotEmpty() || notifCallback.isNotEmpty() || notifId.isNotEmpty()) {
            launchIntent.removeExtra(EXTRA_NOTIF_ID)
            launchIntent.removeExtra(EXTRA_NOTIF_DECISION)
            launchIntent.removeExtra(EXTRA_NOTIF_SESSION)
            launchIntent.removeExtra(EXTRA_NOTIF_SERVER)
            launchIntent.removeExtra(EXTRA_NOTIF_REQUEST_ID)
            launchIntent.removeExtra(EXTRA_NOTIF_PLUGIN_ID)
            launchIntent.removeExtra(EXTRA_NOTIF_CALLBACK_ID)
            nativeOnNotificationAction(
                id = notifId,
                decision = notifDecision,
                session = notifSession,
                server = notifServer,
                requestId = notifRequestId,
                pluginId = notifPlugin,
                callbackId = notifCallback,
            )
        }
    }

    override fun onRequestPermissionsResult(
        requestCode: Int,
        permissions: Array<out String>,
        grantResults: IntArray,
    ) {
        if (requestCode == REQUEST_CODE_MICROPHONE) {
            val granted = grantResults.firstOrNull() == PackageManager.PERMISSION_GRANTED
            audioHost.onMicPermissionResult(granted)
            return
        }
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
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
            if (wasPaused) {
                wasPaused = false
                updateProxyEnv()
                nativeOnNetworkChanged()
            }
        }
    }

    override fun onPause() {
        wasPaused = true
        if (hostCallbackRegistered) {
            nativeSetFocused(false)
        }
        super.onPause()
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
    }

    private fun isEffectiveDarkMode(): Boolean {
        val scheme = runCatching { runeView.colorScheme }.getOrNull()
        return when (scheme) {
            RuneView.COLOR_SCHEME_DARK -> true
            RuneView.COLOR_SCHEME_LIGHT -> false
            else -> isDarkMode()
        }
    }

    private fun isDarkMode(): Boolean =
        (resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES

    private fun exportAndroidCaBundleIfNeeded() {
        val target = File(cacheDir, "android_ca_bundle.pem")
        val ok = runCatching {
            val ks = KeyStore.getInstance("AndroidCAStore")
            ks.load(null, null)
            val sb = StringBuilder(256 * 1024)
            val aliases = ks.aliases()
            while (aliases.hasMoreElements()) {
                val alias = aliases.nextElement()
                val cert = ks.getCertificate(alias) as? X509Certificate ?: continue
                val b64 = Base64.encodeToString(cert.encoded, Base64.DEFAULT)
                sb.append("-----BEGIN CERTIFICATE-----\n")
                sb.append(b64)
                if (!b64.endsWith("\n")) sb.append('\n')
                sb.append("-----END CERTIFICATE-----\n")
            }
            if (sb.isEmpty()) return@runCatching false
            val tmp = File(cacheDir, "android_ca_bundle.pem.tmp")
            tmp.writeText(sb.toString(), Charsets.US_ASCII)
            if (!tmp.renameTo(target)) {
                target.writeText(sb.toString(), Charsets.US_ASCII)
                tmp.delete()
            }
            true
        }.getOrDefault(false)
        if (ok && target.exists() && target.length() > 0L) {
            runCatching { Os.setenv("SSL_CERT_FILE", target.absolutePath, true) }
        }
    }

    private fun updateProxyEnv() {
        runCatching {
            val cm = getSystemService(ConnectivityManager::class.java)
            val info = cm?.defaultProxy
            val host = info?.host?.trim().takeIf { !it.isNullOrEmpty() }
                ?: System.getProperty("http.proxyHost")?.trim().takeIf { !it.isNullOrEmpty() }
            val port = if (info != null && info.port > 0) {
                info.port
            } else {
                System.getProperty("http.proxyPort")?.trim()?.toIntOrNull()?.takeIf { it > 0 } ?: 0
            }
            if (host != null && port > 0) {
                val proxyUrl = "http://$host:$port"
                Os.setenv("HTTP_PROXY", proxyUrl, true)
                Os.setenv("HTTPS_PROXY", proxyUrl, true)
                val exclusions = info?.exclusionList?.takeIf { it.isNotEmpty() }?.joinToString(",")
                    ?: System.getProperty("http.nonProxyHosts")?.replace('|', ',')
                if (!exclusions.isNullOrBlank()) {
                    Os.setenv("NO_PROXY", exclusions, true)
                } else {
                    Os.unsetenv("NO_PROXY")
                }
            } else {
                Os.unsetenv("HTTP_PROXY")
                Os.unsetenv("HTTPS_PROXY")
                Os.unsetenv("NO_PROXY")
            }
        }
    }

    private fun registerNetworkCallback() {
        if (networkCallback != null) return
        val cm = getSystemService(ConnectivityManager::class.java) ?: return
        val cb = object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) {
                updateProxyEnv()
                if (hostCallbackRegistered) {
                    nativeOnNetworkChanged()
                }
            }

            override fun onLost(network: Network) {
                updateProxyEnv()
                if (hostCallbackRegistered) {
                    nativeOnNetworkChanged()
                }
            }
        }
        runCatching {
            cm.registerDefaultNetworkCallback(cb)
            networkCallback = cb
        }
    }

    private fun unregisterNetworkCallback() {
        val cb = networkCallback ?: return
        networkCallback = null
        runCatching {
            val cm = getSystemService(ConnectivityManager::class.java)
            cm?.unregisterNetworkCallback(cb)
        }
    }

    private fun sweepSharedFiles(sharedDir: File) {
        runCatching {
            val files = sharedDir.listFiles()?.filter { it.isFile }?.sortedByDescending { it.lastModified() } ?: return
            val cutoff = System.currentTimeMillis() - 24L * 60L * 60L * 1000L
            for ((idx, f) in files.withIndex()) {
                if (idx >= 20 || f.lastModified() < cutoff) {
                    f.delete()
                }
            }
        }
    }

    @Suppress("DEPRECATION")
    private fun prepareLaunch(launchIntent: Intent?): Boolean {
        val t0 = SystemClock.elapsedRealtime()
        Os.setenv("RUNE_DIRS_ROOT", filesDir.absolutePath, true)
        Os.setenv("TMPDIR", cacheDir.absolutePath, true)
        Os.setenv("TZ", TimeZone.getDefault().id, true)
        exportAndroidCaBundleIfNeeded()
        updateProxyEnv()

        if (lastNonConfigurationInstance != null) {
            activeServerUrl = NativeServerProfile.normalizeServerUrl(launchIntent?.getStringExtra(EXTRA_SERVER_URL))
                ?: runCatching { NativeServerStore.loadActive(this)?.url }.getOrNull()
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

            val bundle = runCatching { loadTask.get() }.getOrElse { err ->
                Log.w(BOOT_TAG, "Keystore load failed; redirecting to pairing", err)
                null
            }
            runCatching { storeThread.join() }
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
        val installedVersion = runCatching {
            packageManager.getPackageInfo(packageName, 0).versionName?.trim()
        }.getOrNull().orEmpty()
        if (installedVersion.isNotEmpty()) {
            config.put("app_version", installedVersion)
        }

        if (!nativeSetLaunchConfig(config.toString())) return false
        if (launchIntent != null) {
            stripConsumedDeepLink(launchIntent)
            stripConsumedSharedText(launchIntent)
        }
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
    ): Boolean = notificationHost.post(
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
            val dark = isEffectiveDarkMode()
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
        sweepSharedFiles(sharedDir)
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
                    sweepSharedFiles(sharedDir)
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
            if (target.resolveActivity(packageManager) == null) return false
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

    fun deleteNativeSavedServer(url: String): String {
        NativeServerStore.delete(this, url)
        activeServerUrl = NativeServerStore.loadActive(this)?.url
        return NativeServerStore.encodeAllForRust(this)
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
            val allDeleted = data.getBooleanExtra(PairingActivity.EXTRA_ALL_DELETED, false)
            if (allDeleted) {
                activeServerUrl = null
                redirectToPairing(clearPassword = false, reason = null)
                return
            }
            val serversJson = data.getStringExtra(EXTRA_SERVERS_JSON)?.trim()
            val switchSelected = data.getBooleanExtra(EXTRA_SWITCH_SELECTED, false)
            val editedFromUrl = data.getStringExtra(PairingActivity.EXTRA_EDITED_FROM_URL).orEmpty()
            val editedToUrl = data.getStringExtra(PairingActivity.EXTRA_EDITED_TO_URL).orEmpty()
            activeServerUrl = NativeServerStore.loadActive(this)?.url
            if (!serversJson.isNullOrEmpty() && hostCallbackRegistered) {
                nativeSyncServers(serversJson, switchSelected, editedFromUrl, editedToUrl)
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
        unregisterNetworkCallback()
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
        requestId: String,
        pluginId: String,
        callbackId: String,
    )
    private external fun nativeOnNetworkChanged()
    private external fun nativeOnDictationEvent(kind: String, payload: String)
    private external fun nativeOnAudioPcm(sessionId: Long, samples: ShortArray)
    private external fun nativeOnAudioCaptureEnded(sessionId: Long)
    private external fun nativeOpenDeepLink(url: String)
    private external fun nativeDeliverSharedText(text: String)
    private external fun nativeSyncServers(
        serversJson: String,
        switchSelected: Boolean,
        editedFromUrl: String,
        editedToUrl: String,
    )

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
            requestId: String,
            pluginId: String,
            callbackId: String,
        ): Boolean {
            val inst = activeInstance ?: return false
            if (!inst.hostCallbackRegistered) return false
            inst.nativeOnNotificationAction(id, decision, session, server, requestId, pluginId, callbackId)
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
        const val EXTRA_NOTIF_REQUEST_ID = "notif_request_id"
        const val EXTRA_NOTIF_PLUGIN_ID = "notif_plugin_id"
        const val EXTRA_NOTIF_CALLBACK_ID = "notif_callback_id"
    }
}
