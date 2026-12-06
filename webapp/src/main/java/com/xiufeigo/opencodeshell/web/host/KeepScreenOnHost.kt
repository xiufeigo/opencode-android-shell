package com.xiufeigo.opencodeshell.web.host

import android.util.Log
import android.view.Window
import android.view.WindowManager

class KeepScreenOnHost(
    private val window: Window,
    private val runOnUiThread: (Runnable) -> Unit,
    private val foregroundProvider: () -> Boolean,
    private val screenInteractive: () -> Boolean,
) {
    fun applyState() {
        runOnUiThread(Runnable { reconcile() })
    }

    fun onBackground() {
        runOnUiThread(Runnable { window.clearFlags(PowerPolicy.FLAG_KEEP_SCREEN_ON_BIT) })
    }

    fun onForeground() {
        applyState()
    }

    fun onDestroy() {
        onBackground()
    }

    private fun reconcile() {
        val keep = PowerPolicy.shouldKeepScreenOn(foregroundProvider(), screenInteractive())
        if (keep) {
            window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        } else {
            window.clearFlags(PowerPolicy.FLAG_KEEP_SCREEN_ON_BIT)
        }
        Log.i(TAG, "keepScreenOn=$keep foreground=${foregroundProvider()} screenInteractive=${screenInteractive()}")
    }

    private companion object {
        const val TAG = "OcWebHost"
    }
}
