package com.xiufeigo.opencodeshell.web

import com.xiufeigo.opencodeshell.web.host.TerminalBackspacePolicy
import com.xiufeigo.opencodeshell.web.testutil.TestSource
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class TerminalBackspacePolicyTest {

    @Test
    fun `emits DEL events only when proxy text before cursor is empty`() {
        assertEquals(1, TerminalBackspacePolicy.syntheticDelCount(1, 0, ""))
        assertEquals(3, TerminalBackspacePolicy.syntheticDelCount(3, 0, ""))
        assertEquals(
            TerminalBackspacePolicy.MAX_SYNTHETIC_DEL_EVENTS,
            TerminalBackspacePolicy.syntheticDelCount(100, 0, ""),
        )
    }

    @Test
    fun `preserves normal deletion in populated fields and composing text`() {
        assertEquals(0, TerminalBackspacePolicy.syntheticDelCount(1, 0, "a"))
        assertEquals(0, TerminalBackspacePolicy.syntheticDelCount(1, 0, "拼"))
    }

    @Test
    fun `ignores detached connections zero counts and forward deletes`() {
        assertEquals(0, TerminalBackspacePolicy.syntheticDelCount(1, 0, null))
        assertEquals(0, TerminalBackspacePolicy.syntheticDelCount(0, 0, ""))
        assertEquals(0, TerminalBackspacePolicy.syntheticDelCount(-1, 0, ""))
        assertEquals(0, TerminalBackspacePolicy.syntheticDelCount(0, 1, ""))
        assertEquals(0, TerminalBackspacePolicy.syntheticDelCount(1, 1, ""))
    }

    @Test
    fun `viewport factory instantiates TerminalImeWebView`() {
        val factorySrc = TestSource.read(
            "src/main/java/com/xiufeigo/opencodeshell/web/host/WebViewViewportFactory.kt",
        )
        assertTrue(
            "WebViewViewportFactory must instantiate TerminalImeWebView",
            factorySrc.contains("TerminalImeWebView(context)"),
        )
    }
}
