package com.xiufeigo.opencodeshell.web.host

interface WebHostBridgeHost {
    fun dispatchToUiThread(action: () -> Unit)
    fun onRuneDiagnostic(diagnostic: RuneDiagnostic)
    fun retryFromDiagnosticPage()
}
