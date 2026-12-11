package com.xiufeigo.opencodeshell.web.host

import android.util.Log
import android.webkit.WebView
import androidx.appcompat.app.AppCompatActivity

/** WebView does not fire pagehide or pageshow when the Activity pauses, so the host dispatches them. */
class BackgroundLifecycleHost(
    activity: AppCompatActivity,
    private val webViewProvider: () -> WebView?,
    private val evaluateJs: (String) -> Unit,
    private val refreshInsets: () -> Unit,
    private val screenInteractive: () -> Boolean,
) {
    private val webView: WebView
        get() = webViewProvider() ?: error("WebView is not initialized")

    private fun webViewOrNull(): WebView? = webViewProvider()

    @Volatile
    private var foreground: Boolean = false

    // SAF is part of the current user flow, not an app-background transition. Keep this set from
    // launching the picker until the next onResume so pagehide cannot cancel Rune's file dialog.
    private var externalPicker = false

    private val keepScreenOn = KeepScreenOnHost(
        window = activity.window,
        runOnUiThread = activity::runOnUiThread,
        foregroundProvider = { isForeground() },
        screenInteractive = screenInteractive,
    )

    fun isForeground(): Boolean = foreground

    fun applyKeepScreenOnState() {
        keepScreenOn.applyState()
    }

    fun onExternalPickerLaunch() {
        externalPicker = true
    }

    fun onExternalPickerLaunchFailed() {
        externalPicker = false
    }

    fun onPause() {
        if (externalPicker) return
        foreground = false
        keepScreenOn.onBackground()
        dispatchPageLifecycleEvent("pagehide")
        if (webViewOrNull() != null) webView.onPause()
    }

    fun onResume() {
        if (externalPicker) {
            externalPicker = false
            return
        }
        foreground = true
        keepScreenOn.onForeground()
        if (webViewOrNull() != null) {
            webView.onResume()
            refreshInsets()
            dispatchPageLifecycleEvent("pageshow")
        }
    }

    private fun dispatchPageLifecycleEvent(name: String) {
        if (webViewOrNull() == null) return
        Log.i(TAG, "dispatch synthetic $name")
        evaluateJs("window.dispatchEvent(new PageTransitionEvent(\"$name\", { persisted: true }))")
    }

    fun onDestroy() {
        keepScreenOn.onDestroy()
    }

    private companion object {
        const val TAG = "OcWebHost"
    }
}
