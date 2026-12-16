package dev.rune

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class NavigationBarVisualTest {

    @Test
    fun gesturalModeAlignsPanelBottomOnPixelTablet() {
        val inset = NavigationBarVisual.insetPx(
            navBottomPx = 64,
            tappableBottomPx = 0,
            density = 2.0f,
            navigationMode = NavigationBarMode.GESTURAL,
        )
        assertEquals(20, inset)
    }

    @Test
    fun gesturalModeAlignsPanelBottomOnXiaomiPad() {
        val inset = NavigationBarVisual.insetPx(
            navBottomPx = 35,
            tappableBottomPx = 0,
            density = 2.2f,
            navigationMode = NavigationBarMode.GESTURAL,
        )
        assertEquals(4, inset)
        assertTrue(inset < 35)
    }

    @Test
    fun threeButtonAndTwoButtonPreserveFullNavBar() {
        assertEquals(
            64,
            NavigationBarVisual.insetPx(64, 64, 2.0f, NavigationBarMode.THREE_BUTTON),
        )
        assertEquals(
            64,
            NavigationBarVisual.insetPx(64, 0, 2.0f, NavigationBarMode.THREE_BUTTON),
        )
        assertEquals(
            64,
            NavigationBarVisual.insetPx(64, 0, 2.0f, NavigationBarMode.TWO_BUTTON),
        )
        assertEquals(
            64,
            NavigationBarVisual.insetPx(64, 64, 2.0f, NavigationBarMode.UNKNOWN),
        )
    }

    @Test
    fun gesturalModeIgnoresTransientTappableInsetAndClampsNarrowBars() {
        assertEquals(
            20,
            NavigationBarVisual.insetPx(64, 64, 2.0f, NavigationBarMode.GESTURAL),
        )
        assertEquals(
            0,
            NavigationBarVisual.insetPx(8, 0, 2.0f, NavigationBarMode.GESTURAL),
        )
        assertEquals(0, NavigationBarVisual.insetPx(0, 0, 2.0f, NavigationBarMode.GESTURAL))
        assertEquals(0, NavigationBarVisual.insetPx(-5, 0, 2.0f, NavigationBarMode.GESTURAL))
    }

    @Test
    fun gesturalEvidenceAndOccludingImeWorkAsExpected() {
        assertTrue(NavigationBarVisual.isGesturalEvidence(35, 0))
        assertFalse(NavigationBarVisual.isGesturalEvidence(35, 35))
        assertFalse(NavigationBarVisual.isGesturalEvidence(0, 0))

        assertEquals(0, NavigationBarVisual.occludingImePx(35, 35))
        assertEquals(0, NavigationBarVisual.occludingImePx(20, 35))
        assertEquals(780, NavigationBarVisual.occludingImePx(780, 35))
    }
}
