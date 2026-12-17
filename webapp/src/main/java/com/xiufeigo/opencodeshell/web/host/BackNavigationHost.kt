package com.xiufeigo.opencodeshell.web.host

import android.util.Log
import android.webkit.WebView
import androidx.activity.OnBackPressedCallback
import androidx.appcompat.app.AppCompatActivity

class BackNavigationHost(
    private val activity: AppCompatActivity,
    private val webViewProvider: () -> WebView,
) {
    fun install() {
        activity.onBackPressedDispatcher.addCallback(activity, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                val webView = webViewProvider()
                when (BackNavigation.step(webView.canGoBack())) {
                    BackNavigation.Step.HISTORY -> {
                        Log.i(TAG, "back: webview history")
                        webView.goBack()
                    }
                    BackNavigation.Step.SYSTEM -> {
                        Log.i(TAG, "back: history root")
                        isEnabled = false
                        try {
                            activity.onBackPressedDispatcher.onBackPressed()
                        } finally {
                            isEnabled = true
                        }
                    }
                }
            }
        })
    }

    private companion object {
        const val TAG = "OcWebHost"
    }
}
