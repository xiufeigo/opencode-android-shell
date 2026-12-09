package dev.rune

import android.content.Context
import android.provider.Settings

/**
 * Reads the active Android navigation bar interaction mode (`0` = 3-button,
 * `1` = 2-button, `2` = gestural) without waiting for `tappableElement` insets to settle.
 */
object NavigationBarMode {
    const val UNKNOWN = -1
    const val THREE_BUTTON = 0
    const val TWO_BUTTON = 1
    const val GESTURAL = 2

    private const val SECURE_NAVIGATION_MODE = "navigation_mode"

    fun read(context: Context): Int {
        val fromSettings = runCatching {
            Settings.Secure.getInt(context.contentResolver, SECURE_NAVIGATION_MODE, UNKNOWN)
        }.getOrDefault(UNKNOWN)
        if (fromSettings in THREE_BUTTON..GESTURAL) return fromSettings

        val id = context.resources.getIdentifier("config_navBarInteractionMode", "integer", "android")
        if (id != 0) {
            val fromRes = runCatching { context.resources.getInteger(id) }.getOrDefault(UNKNOWN)
            if (fromRes in THREE_BUTTON..GESTURAL) return fromRes
        }
        return UNKNOWN
    }
}
