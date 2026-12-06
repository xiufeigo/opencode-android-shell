package com.xiufeigo.opencodeshell.web

import com.xiufeigo.opencodeshell.web.testutil.TestSource
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class KeepScreenOnWiringTest {
    private val lifecycle = TestSource.read("src/main/java/com/xiufeigo/opencodeshell/web/host/BackgroundLifecycleHost.kt")
    private val power = TestSource.read("src/main/java/com/xiufeigo/opencodeshell/web/host/KeepScreenOnHost.kt")
    private val manifest = TestSource.read("src/main/AndroidManifest.xml")

    @Test
    fun pauseClearsAndResumeReapplies() {
        val pause = body(lifecycle, "fun onPause()")
        val resume = body(lifecycle, "fun onResume()")
        assertTrue(pause.contains("keepScreenOn.onBackground()"))
        assertTrue(resume.contains("keepScreenOn.onForeground()"))
    }

    @Test
    fun flagWriteUsesThePolicy() {
        assertTrue(power.contains("PowerPolicy.shouldKeepScreenOn(foregroundProvider(), screenInteractive())"))
        assertTrue(power.contains("window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)"))
        assertTrue(power.contains("window.clearFlags(PowerPolicy.FLAG_KEEP_SCREEN_ON_BIT)"))
        assertFalse(power.contains("RoundActivityTracker"))
        assertFalse(power.contains("keepScreenOnBackstop"))
        assertFalse(lifecycle.contains("RoundActivityTracker"))
    }

    @Test
    fun manifestHasNoNotificationPermission() {
        assertFalse(manifest.contains("POST_NOTIFICATIONS"))
    }

    private fun body(source: String, signature: String): String {
        val start = source.indexOf(signature)
        assertTrue(start >= 0)
        val next = source.indexOf("\n    fun ", start + signature.length)
        return if (next < 0) source.substring(start) else source.substring(start, next)
    }
}
