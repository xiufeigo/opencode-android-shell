package com.xiufeigo.opencodeshell.web.host

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PowerPolicyTest {
    @Test
    fun foregroundAndInteractiveScreenKeepsTheDisplayOn() {
        assertTrue(PowerPolicy.shouldKeepScreenOn(foreground = true, screenInteractive = true))
        assertFalse(PowerPolicy.mustClearKeepScreenOn(foreground = true, screenInteractive = true))
    }

    @Test
    fun backgroundClearsTheFlagEvenIfTheScreenIsOn() {
        assertFalse(PowerPolicy.shouldKeepScreenOn(foreground = false, screenInteractive = true))
        assertTrue(PowerPolicy.mustClearKeepScreenOn(foreground = false, screenInteractive = true))
    }

    @Test
    fun screenOffClearsTheFlagEvenInTheForeground() {
        assertFalse(PowerPolicy.shouldKeepScreenOn(foreground = true, screenInteractive = false))
        assertTrue(PowerPolicy.mustClearKeepScreenOn(foreground = true, screenInteractive = false))
    }

    @Test
    fun backgroundAndScreenOffClearsTheFlag() {
        assertFalse(PowerPolicy.shouldKeepScreenOn(foreground = false, screenInteractive = false))
    }

    @Test
    fun flagConstantMatchesTheFrameworkValue() {
        assertEquals(0x00000080, PowerPolicy.FLAG_KEEP_SCREEN_ON_BIT)
    }
}
