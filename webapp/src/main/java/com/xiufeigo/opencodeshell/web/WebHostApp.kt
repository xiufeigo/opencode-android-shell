package com.xiufeigo.opencodeshell.web

import android.app.Application
import com.xiufeigo.opencodeshell.web.host.LocalUiOriginServer
import com.xiufeigo.opencodeshell.web.host.ProcessExitDiagnostics
import com.xiufeigo.opencodeshell.web.host.SecretStore

class WebHostApp : Application() {
    // A replacement Activity can start before the previous one's onDestroy.
    // The static origin belongs to the process, so overlapping Activities share it.
    val localUiServer: LocalUiOriginServer by lazy {
        LocalUiOriginServer(assets)
    }

    override fun onCreate() {
        super.onCreate()
        SecretStore.get(this)
        ProcessExitDiagnostics.logUncaughtExceptions(this)
    }
}
