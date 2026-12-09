package dev.rune

/**
 * Visual bottom inset calculation matching `main`'s `NavigationBarVisual`:
 * under gestural navigation, align the shell's bottom edge onto the top of the gesture pill
 * rather than reserving the entire invisible swipe-up region.
 */
object NavigationBarVisual {

    private const val HANDLE_HEIGHT_DP = 4
    private const val SHELL_BOTTOM_MARGIN_DP = 8

    fun insetPx(
        navBottomPx: Int,
        tappableBottomPx: Int,
        density: Float,
        navigationMode: Int = NavigationBarMode.UNKNOWN,
    ): Int {
        if (navBottomPx <= 0) return 0
        val threeButton = when (navigationMode) {
            NavigationBarMode.THREE_BUTTON, NavigationBarMode.TWO_BUTTON -> true
            NavigationBarMode.GESTURAL -> false
            else -> tappableBottomPx > 0
        }
        if (threeButton) return navBottomPx

        val handleTop = (navBottomPx + (HANDLE_HEIGHT_DP * density).toInt()) / 2
        val margin = (SHELL_BOTTOM_MARGIN_DP * density).toInt()
        return (handleTop - margin).coerceIn(0, navBottomPx)
    }

    fun isGesturalEvidence(navBottomPx: Int, tappableBottomPx: Int): Boolean =
        navBottomPx > 0 && tappableBottomPx <= 0

    fun occludingImePx(imeRawBottomPx: Int, navBottomPx: Int): Int =
        if (imeRawBottomPx > navBottomPx.coerceAtLeast(0)) imeRawBottomPx else 0
}
