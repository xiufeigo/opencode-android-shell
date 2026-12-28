package com.xiufeigo.opencodeshell.nativeapp

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.MediaPlayer
import android.os.Build
import androidx.core.content.ContextCompat
import java.util.Locale

/**
 * Manages Android notification channels, actionable permission notifications, and bundled alert
 * WAV clip playback for `:rune`.
 */
class NativeNotificationHost(private val context: Context) {

    private val notificationManager =
        context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
    private val playerLock = Any()
    private var activePlayer: MediaPlayer? = null
    @Volatile
    private var lastChannelsLang: String? = null

    private fun ensureChannelsCurrent() {
        val lang = currentLanguage()
        if (lastChannelsLang == lang) return
        synchronized(this) {
            if (lastChannelsLang == lang) return
            ensureChannels(lang)
            lastChannelsLang = lang
        }
    }

    private fun currentLanguage(): String {
        val lang = if (Build.VERSION.SDK_INT >= 24) {
            context.resources.configuration.locales[0].language
        } else {
            Locale.getDefault().language
        }
        return lang.lowercase(Locale.ROOT)
    }

    private fun isChinese(): Boolean = currentLanguage() == "zh"

    private fun ensureChannels(lang: String) {
        if (Build.VERSION.SDK_INT < 26) return
        val nm = notificationManager ?: return
        val zh = lang == "zh"
        val specs = listOf(
            Triple("opencode_agent", if (zh) "助手回复" else "Agent replies", NotificationManager.IMPORTANCE_DEFAULT),
            Triple("opencode_permissions", if (zh) "权限请求" else "Permission requests", NotificationManager.IMPORTANCE_HIGH),
            Triple("opencode_questions", if (zh) "提问与提示" else "Questions & prompts", NotificationManager.IMPORTANCE_HIGH),
            Triple("opencode_errors", if (zh) "运行错误" else "Run errors", NotificationManager.IMPORTANCE_HIGH),
            Triple("opencode_plugins", if (zh) "插件通知" else "Plugin notifications", NotificationManager.IMPORTANCE_DEFAULT),
        )
        for ((id, name, importance) in specs) {
            // Re-creating an existing channel updates its localized display name without resetting user preferences.
            nm.createNotificationChannel(NotificationChannel(id, name, importance))
        }
    }

    fun post(
        id: String,
        title: String,
        body: String,
        channelKey: String,
        session: String,
        server: String,
        requestId: String,
        pluginId: String,
        callbackId: String,
    ): Boolean {
        val nm = notificationManager ?: return false
        ensureChannelsCurrent()
        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            return false
        }

        val channelId = when (channelKey) {
            "permissions" -> "opencode_permissions"
            "questions" -> "opencode_questions"
            "errors" -> "opencode_errors"
            "plugins" -> "opencode_plugins"
            else -> "opencode_agent"
        }

        val tagId = id.ifEmpty { "${title.hashCode()}:${System.currentTimeMillis()}" }.hashCode()
        val tapIntent = Intent(context, OpenCodeRuneActivity::class.java).apply {
            addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP)
            putExtra(OpenCodeRuneActivity.EXTRA_NOTIF_ID, id)
            putExtra(OpenCodeRuneActivity.EXTRA_NOTIF_DECISION, "")
            putExtra(OpenCodeRuneActivity.EXTRA_NOTIF_SESSION, session)
            putExtra(OpenCodeRuneActivity.EXTRA_NOTIF_SERVER, server)
            putExtra(OpenCodeRuneActivity.EXTRA_NOTIF_REQUEST_ID, requestId)
            putExtra(OpenCodeRuneActivity.EXTRA_NOTIF_PLUGIN_ID, pluginId)
            putExtra(OpenCodeRuneActivity.EXTRA_NOTIF_CALLBACK_ID, callbackId)
        }
        val tapPending = PendingIntent.getActivity(
            context,
            tagId,
            tapIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        val builder = if (Build.VERSION.SDK_INT >= 26) {
            Notification.Builder(context, channelId)
        } else {
            @Suppress("DEPRECATION")
            Notification.Builder(context)
        }
        builder
            .setSmallIcon(R.drawable.ic_stat_opencode)
            .setContentTitle(title.ifEmpty { "OpenCode" })
            .setContentText(body)
            .setStyle(Notification.BigTextStyle().bigText(body))
            .setAutoCancel(true)
            .setContentIntent(tapPending)

        if (channelKey == "permissions" && requestId.isNotEmpty()) {
            val zh = isChinese()
            val actions = listOf(
                "once" to if (zh) "允许一次" else "Allow once",
                "always" to if (zh) "始终允许" else "Always",
                "reject" to if (zh) "拒绝" else "Reject",
            )
            for ((index, pair) in actions.withIndex()) {
                val (decision, label) = pair
                val actionIntent = Intent(context, NotificationActionReceiver::class.java).apply {
                    putExtra(NotificationActionReceiver.EXTRA_ID, id)
                    putExtra(NotificationActionReceiver.EXTRA_DECISION, decision)
                    putExtra(NotificationActionReceiver.EXTRA_SESSION, session)
                    putExtra(NotificationActionReceiver.EXTRA_SERVER, server)
                    putExtra(NotificationActionReceiver.EXTRA_REQUEST_ID, requestId)
                    putExtra(NotificationActionReceiver.EXTRA_PLUGIN_ID, pluginId)
                    putExtra(NotificationActionReceiver.EXTRA_CALLBACK_ID, callbackId)
                }
                val actionPending = PendingIntent.getBroadcast(
                    context,
                    tagId * 31 + index + 1,
                    actionIntent,
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
                )
                @Suppress("DEPRECATION")
                builder.addAction(0, label, actionPending)
            }
        }

        nm.notify(tagId, builder.build())
        return true
    }

    fun cancel(id: String) {
        if (id.isEmpty()) return
        notificationManager?.cancel(id.hashCode())
    }

    fun playSound(id: String) {
        val clean = id.trim()
        if (clean.isEmpty() || clean.contains('/') || clean.contains('\\') || clean.contains("..")) {
            return
        }
        runCatching {
            val afd = context.assets.openFd("sounds/$clean.wav")
            val mp = MediaPlayer()
            mp.setDataSource(afd.fileDescriptor, afd.startOffset, afd.length)
            afd.close()
            mp.setOnCompletionListener { player ->
                synchronized(playerLock) {
                    if (activePlayer === player) {
                        activePlayer = null
                    }
                }
                runCatching { player.release() }
            }
            mp.setOnErrorListener { player, _, _ ->
                synchronized(playerLock) {
                    if (activePlayer === player) {
                        activePlayer = null
                    }
                }
                runCatching { player.release() }
                true
            }
            mp.prepare()
            synchronized(playerLock) {
                activePlayer?.let { prev ->
                    runCatching {
                        if (prev.isPlaying) prev.stop()
                        prev.release()
                    }
                }
                activePlayer = mp
            }
            mp.start()
        }
    }

    fun release() {
        synchronized(playerLock) {
            activePlayer?.let { prev ->
                runCatching {
                    if (prev.isPlaying) prev.stop()
                    prev.release()
                }
            }
            activePlayer = null
        }
    }
}
