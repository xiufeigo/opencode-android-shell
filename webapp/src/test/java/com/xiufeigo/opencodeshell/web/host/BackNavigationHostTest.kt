package com.xiufeigo.opencodeshell.web.host

import com.xiufeigo.opencodeshell.web.testutil.TestSource
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BackNavigationHostTest {
    @Test
    fun historyWalksTheWebView() {
        assertEquals(BackNavigation.Step.HISTORY, BackNavigation.step(canGoBack = true))
    }

    @Test
    fun rootYieldsToAndroid() {
        assertEquals(BackNavigation.Step.SYSTEM, BackNavigation.step(canGoBack = false))
    }

    @Test
    fun hostCallsGoBackAndDoesNotAskThePage() {
        val host = TestSource.read("src/main/java/com/xiufeigo/opencodeshell/web/host/BackNavigationHost.kt")
            .let { stripComments(it) }
        assertTrue(host.contains("BackNavigation.step(webView.canGoBack())"))
        assertTrue(host.contains("webView.goBack()"))
        assertTrue(host.contains("onBackPressedDispatcher.onBackPressed()"))
        assertFalse(host.contains("__ocAndroid"))
        assertFalse(host.contains("evaluateJavascript"))
    }

    private fun stripComments(source: String): String {
        val withoutBlock = Regex("""/\*.*?\*/""", RegexOption.DOT_MATCHES_ALL).replace(source, "")
        return Regex("""^\s*//.*$""", RegexOption.MULTILINE).replace(withoutBlock, "")
    }
}
