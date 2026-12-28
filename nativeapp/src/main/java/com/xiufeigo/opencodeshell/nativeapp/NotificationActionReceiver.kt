package com.xiufeigo.opencodeshell.nativeapp

import android.app.NotificationManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Base64
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URLEncoder
import java.net.URL

/**
 * Handles inline notification action buttons (`once`, `always`, `reject`) inside `:rune` process
 * so permission replies work immediately without forcing the activity to the foreground.
 * When the process/activity is not alive, replies directly over HTTP using `goAsync()` instead of
 * triggering a notification trampoline `startActivity()` (blocked on Android 12+).
 */
class NotificationActionReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        val noteId = intent.getStringExtra(EXTRA_ID).orEmpty()
        val decision = intent.getStringExtra(EXTRA_DECISION).orEmpty()
        val session = intent.getStringExtra(EXTRA_SESSION).orEmpty()
        val server = intent.getStringExtra(EXTRA_SERVER).orEmpty()
        val requestId = intent.getStringExtra(EXTRA_REQUEST_ID).orEmpty()
        val pluginId = intent.getStringExtra(EXTRA_PLUGIN_ID).orEmpty()
        val callbackId = intent.getStringExtra(EXTRA_CALLBACK_ID).orEmpty()

        val delivered = OpenCodeRuneActivity.dispatchNotificationFromReceiver(
            id = noteId,
            decision = decision,
            session = session,
            server = server,
            requestId = requestId,
            pluginId = pluginId,
            callbackId = callbackId,
        )
        if (delivered) {
            cancelNotification(context, noteId)
            return
        }

        if (decision.isEmpty() || session.isEmpty() || requestId.isEmpty() || server.isEmpty()) {
            return
        }

        val appContext = context.applicationContext
        val pending = goAsync()
        Thread({
            try {
                NativeServerStore.invalidateCache()
                val profile = NativeServerStore.findByUrl(appContext, server) ?: return@Thread
                if (postPermissionReply(profile, session, requestId, decision)) {
                    cancelNotification(appContext, noteId)
                }
            } finally {
                pending.finish()
            }
        }, "oc-notif-reply").start()
    }

    private fun cancelNotification(context: Context, noteId: String) {
        if (noteId.isEmpty()) return
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
        nm?.cancel(noteId.hashCode())
    }

    private fun postPermissionReply(
        profile: NativeServerProfile,
        session: String,
        requestId: String,
        decision: String,
    ): Boolean {
        val base = NativeServerProfile.normalizeServerUrl(profile.url) ?: return false
        val encSession = URLEncoder.encode(session, "UTF-8")
        val encRequest = URLEncoder.encode(requestId, "UTF-8")
        val endpoint = "$base/api/session/$encSession/permission/$encRequest/reply"
        val body = JSONObject().put("decision", decision).toString().toByteArray(Charsets.UTF_8)
        return runCatching {
            val conn = (URL(endpoint).openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                doOutput = true
                connectTimeout = 8_000
                readTimeout = 10_000
                useCaches = false
                setRequestProperty("Content-Type", "application/json")
            }
            if (profile.password.isNotEmpty()) {
                val user = profile.username.ifEmpty { NativeServerProfile.DEFAULT_USERNAME }
                val token = Base64.encodeToString(
                    "$user:${profile.password}".toByteArray(Charsets.UTF_8),
                    Base64.NO_WRAP,
                )
                conn.setRequestProperty("Authorization", "Basic $token")
            }
            for (h in NativeServerProfile.sanitizeHeaders(profile.headers)) {
                conn.setRequestProperty(h.name, h.value)
            }
            conn.outputStream.use { it.write(body) }
            val code = conn.responseCode
            conn.disconnect()
            code in 200..299
        }.getOrDefault(false)
    }

    companion object {
        const val EXTRA_ID = "notif_id"
        const val EXTRA_DECISION = "notif_decision"
        const val EXTRA_SESSION = "notif_session"
        const val EXTRA_SERVER = "notif_server"
        const val EXTRA_REQUEST_ID = "notif_request_id"
        const val EXTRA_PLUGIN_ID = "notif_plugin_id"
        const val EXTRA_CALLBACK_ID = "notif_callback_id"
    }
}
