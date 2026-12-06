package com.xiufeigo.opencodeshell.web

import com.xiufeigo.opencodeshell.web.host.WebViewBootstrapHost
import com.xiufeigo.opencodeshell.web.testutil.TestSource
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class WebViewBootstrapHostTest {

    private val script = WebViewBootstrapHost.RUNE_PRESENT_SCRIPT

    @Test
    fun documentStartScriptForwardsRunePresentToTheNativeListener() {
        assertTrue(script, script.contains("document.addEventListener(\"runepresent\""))
        assertTrue(script, script.contains("window.${WebViewBootstrapHost.RUNE_PRESENT_LISTENER}?.postMessage("))
    }

    @Test
    fun documentStartScriptCarriesNoLegacyFacade() {
        assertFalse(script, script.contains("__ocAndroid"))
        val source = TestSource.read("src/main/java/com/xiufeigo/opencodeshell/web/host/WebViewBootstrapHost.kt")
        for (legacy in listOf("oc-host.js", "oc-perf.js", "oc-preflight.js")) {
            assertFalse("WebViewBootstrapHost still installs $legacy", source.contains(legacy))
        }
    }
}
