package com.xiufeigo.opencodeshell.web

import com.xiufeigo.opencodeshell.web.host.RuneBootstrapScript
import com.xiufeigo.opencodeshell.web.host.RuneDiagnostic
import com.xiufeigo.opencodeshell.web.testutil.TestSource
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RuneBootstrapTest {
    private val source = TestSource.read("frontend/rune-host/rune-bootstrap.js")

    @Test
    fun presentStageAndErrorParse() {
        assertEquals(
            RuneDiagnostic.Present(938),
            RuneDiagnostic.parse("""[{"kind":"present","atMs":938}]"""),
        )
        assertEquals(
            RuneDiagnostic.Stage("compiled", 685),
            RuneDiagnostic.parse("""[{"kind":"stage","name":"compiled","atMs":685}]"""),
        )
        assertEquals(
            RuneDiagnostic.Stage("pairing.presented", 120),
            RuneDiagnostic.parse("""[{"kind":"stage","name":"pairing.presented","atMs":120}]"""),
        )
        assertEquals(
            RuneDiagnostic.PageError("TypeError", "say \"hi\""),
            RuneDiagnostic.parse("""[{"kind":"error","name":"TypeError","message":"say \"hi\""}]"""),
        )
    }

    @Test
    fun unknownShapeIsDropped() {
        assertNull(RuneDiagnostic.parse("""[{"kind":"present","atMs":1,"extra":"x"}]"""))
        assertNull(RuneDiagnostic.parse("""[{"kind":"stage","name":"compiled","atMs":1,"value":"secret"}]"""))
        assertNull(RuneDiagnostic.parse("""[{"kind":"eval","name":"compiled","atMs":1}]"""))
        assertNull(RuneDiagnostic.parse("""[{"kind":"error","name":"Error","message":"${"m".repeat(201)}"}]"""))
        assertNull(RuneDiagnostic.parse("""[{"kind":"present","atMs":-1}]"""))
        assertNull(RuneDiagnostic.parse("""[{"kind":"stage","name":"has space","atMs":1}]"""))
        assertNull(RuneDiagnostic.parse(""))
        assertNull(RuneDiagnostic.parse("""[{"kind":"present"}]"""))
    }

    @Test
    fun documentStartSendsOnlyTheBoundedDiagnostic() {
        val script = RuneBootstrapScript.documentStart(source, "token-value", "http://127.0.0.1:4173")
        assertTrue(script.contains("document.addEventListener(\"runepresent\""))
        assertTrue(script.contains("document.addEventListener(\"runestage\""))
        assertTrue(script.contains("window.addEventListener(\"error\""))
        assertTrue(script.contains("window.addEventListener(\"unhandledrejection\""))
        assertTrue(script.contains("raw.invoke(token, \"runeDiagnostic\""))
        assertTrue(script.contains("\"token-value\""))
        assertTrue(script.contains("\"http://127.0.0.1:4173\""))
        assertFalse(script.contains("window.__ocAndroid ="))
        assertFalse(script.contains("__ocAndroid.onBack"))
        assertFalse(script.contains("setKeepScreenOn"))
        assertFalse(script.contains("postMessage"))
        assertFalse(source.contains("token-value"))
        assertFalse(source.contains("__ocAndroid"))
    }

    @Test
    fun channelAllowsOneDiagnosticAndDiagnosticRetry() {
        val channel = TestSource.read("src/main/java/com/xiufeigo/opencodeshell/web/host/LegacyBridgeChannel.kt")
        assertTrue(channel.contains("require(method == \"runeDiagnostic\")"))
        assertTrue(channel.contains("diagnosticMethods = setOf(\"retry\")"))
        assertTrue(channel.contains("The rune document does not receive a host facade"))
        assertFalse(channel.contains("\"setKeepScreenOn\""))
        assertFalse(channel.contains("\"postMessage\""))
        assertFalse(channel.contains("\"hasNotificationPermission\""))
    }
}
