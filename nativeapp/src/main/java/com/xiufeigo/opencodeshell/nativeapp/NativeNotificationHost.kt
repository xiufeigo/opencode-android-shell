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
    private var channelsReady = false

    private fun ensureChannelsOnce() {
        if (channelsReady) return
        synchronized(this) {
            if (channelsReady) return
            ensureChannels()
            channelsReady = true
        }
    }

    private fun ensureChannels() {
        if (Build.VERSION.SDK_INT < 26) return
        val nm = notificationManager ?: return
        val specs = listOf(
            Triple("opencode_agent", "Agent replies", NotificationManager.IMPORTANCE_DEFAULT),
            Triple("opencode_permissions", "Permission requests", NotificationManager.IMPORTANCE_HIGH),
            Triple("opencode_questions", "Questions & prompts", NotificationManager.IMPORTANCE_HIGH),
            Triple("opencode_errors", "Run errors", NotificationManager.IMPORTANCE_HIGH),
            Triple("opencode_plugins", "Plugin notifications", NotificationManager.IMPORTANCE_DEFAULT),
        )
        for ((id, name, importance) in specs) {
            if (nm.getNotificationChannel(id) == null) {
                nm.createNotificationChannel(NotificationChannel(id, name, importance))
            }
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
    ) {
        val nm = notificationManager ?: return
        ensureChannelsOnce()
        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            return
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
            .setSmallIcon(android.R.drawable.stat_notify_chat)
            .setContentTitle(title.ifEmpty { "OpenCode" })
            .setContentText(body)
            .setStyle(Notification.BigTextStyle().bigText(body))
            .setAutoCancel(true)
            .setContentIntent(tapPending)

        if (channelKey == "permissions" && requestId.isNotEmpty()) {
            val actions = listOf(
                "once" to "Allow once",
                "always" to "Always",
                "reject" to "Reject",
            )
            for ((index, pair) in actions.withIndex()) {
                val (decision, label) = pair
                val actionIntent = Intent(context, NotificationActionReceiver::class.java).apply {
                    putExtra(NotificationActionReceiver.EXTRA_ID, id)
                    putExtra(NotificationActionReceiver.EXTRA_DECISION, decision)
                    putExtra(NotificationActionReceiver.EXTRA_SESSION, session)
                    putExtra(NotificationActionReceiver.EXTRA_SERVER, server)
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
