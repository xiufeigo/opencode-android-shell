package com.xiufeigo.opencodeshell.web.host

import android.util.Log

class WebHostBridge(
    private val host: WebHostBridgeHost,
) {
    fun reportRune(diagnostic: RuneDiagnostic) {
        host.dispatchToUiThread { host.onRuneDiagnostic(diagnostic) }
    }

    fun retry() {
        Log.i(TAG, "diagnostic retry")
        host.dispatchToUiThread { host.retryFromDiagnosticPage() }
    }

    companion object {
        const val INJECT_NAME = "__ocAndroidNative"
        private const val TAG = "OcWebHost/Bridge"
    }
}
