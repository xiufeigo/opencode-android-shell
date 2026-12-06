package com.xiufeigo.opencodeshell.web

import com.xiufeigo.opencodeshell.web.host.RuneBootstrapScript
import com.xiufeigo.opencodeshell.web.testutil.TestSource
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class WebViewBootstrapHostTest {
    @Test
    fun documentStartForwardsRuneEventsWithoutALegacyFacade() {
        val source = TestSource.read("frontend/rune-host/rune-bootstrap.js")
        val script = RuneBootstrapScript.documentStart(source, "token", "http://127.0.0.1:4173")
        assertTrue(script.contains("document.addEventListener(\"runepresent\""))
        assertTrue(script.contains("raw.invoke(token, \"runeDiagnostic\""))
        assertFalse(script.contains("window.__ocAndroid ="))
        val host = TestSource.read("src/main/java/com/xiufeigo/opencodeshell/web/host/WebViewBootstrapHost.kt")
        for (legacy in listOf("oc-host.js", "oc-perf.js", "oc-preflight.js", "installFacade", "installPerfProbe")) {
            assertFalse("WebViewBootstrapHost still installs $legacy", host.contains(legacy))
        }
        assertTrue(host.contains("runeDocumentStart"))
    }
}
