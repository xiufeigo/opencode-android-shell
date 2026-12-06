package com.xiufeigo.opencodeshell.web.host

import android.graphics.Color
import android.view.Window
import androidx.core.view.WindowInsetsControllerCompat

class SystemUiThemeHost(
    private val window: Window,
    private val insetsProvider: () -> InsetsHost?,
    private val systemDark: () -> Boolean,
) {
    fun applySystemBarTheme() {
        val dark = systemDark()
        val controller = WindowInsetsControllerCompat(window, window.decorView)
        controller.isAppearanceLightStatusBars = !dark
        controller.isAppearanceLightNavigationBars = !dark
        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.Q) {
            window.isNavigationBarContrastEnforced = false
            window.isStatusBarContrastEnforced = false
        }
        @Suppress("DEPRECATION")
        window.statusBarColor = Color.TRANSPARENT
        @Suppress("DEPRECATION")
        window.navigationBarColor = Color.TRANSPARENT
    }

    fun onConfigurationChanged() {
        insetsProvider()?.refresh()
        applySystemBarTheme()
    }
}
