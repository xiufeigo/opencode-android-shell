package com.xiufeigo.opencodeshell.nativeapp

import android.app.NotificationManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

/**
 * Handles inline notification action buttons (`once`, `always`, `reject`) inside `:rune` process
 * so permission replies work immediately without forcing the activity to the foreground.
 */
class NotificationActionReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        val noteId = intent.getStringExtra(EXTRA_ID).orEmpty()
        val decision = intent.getStringExtra(EXTRA_DECISION).orEmpty()
        val session = intent.getStringExtra(EXTRA_SESSION).orEmpty()
        val server = intent.getStringExtra(EXTRA_SERVER).orEmpty()
        val pluginId = intent.getStringExtra(EXTRA_PLUGIN_ID).orEmpty()
        val callbackId = intent.getStringExtra(EXTRA_CALLBACK_ID).orEmpty()

        if (noteId.isNotEmpty()) {
            val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
            nm?.cancel(noteId.hashCode())
        }

        val delivered = OpenCodeRuneActivity.dispatchNotificationFromReceiver(
            id = noteId,
            decision = decision,
            session = session,
            server = server,
            pluginId = pluginId,
            callbackId = callbackId,
        )
        if (!delivered) {
            val launch = Intent(context, OpenCodeRuneActivity::class.java).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
                putExtra(OpenCodeRuneActivity.EXTRA_NOTIF_ID, noteId)
                putExtra(OpenCodeRuneActivity.EXTRA_NOTIF_DECISION, decision)
                putExtra(OpenCodeRuneActivity.EXTRA_NOTIF_SESSION, session)
                putExtra(OpenCodeRuneActivity.EXTRA_NOTIF_SERVER, server)
                putExtra(OpenCodeRuneActivity.EXTRA_NOTIF_PLUGIN_ID, pluginId)
                putExtra(OpenCodeRuneActivity.EXTRA_NOTIF_CALLBACK_ID, callbackId)
            }
            context.startActivity(launch)
        }
    }

    companion object {
        const val EXTRA_ID = "notif_id"
        const val EXTRA_DECISION = "notif_decision"
        const val EXTRA_SESSION = "notif_session"
        const val EXTRA_SERVER = "notif_server"
        const val EXTRA_PLUGIN_ID = "notif_plugin_id"
        const val EXTRA_CALLBACK_ID = "notif_callback_id"
    }
}
