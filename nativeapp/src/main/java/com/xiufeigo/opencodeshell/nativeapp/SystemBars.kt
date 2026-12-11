package com.xiufeigo.opencodeshell.nativeapp

import android.os.Build
import android.view.View
import android.view.Window
import android.view.WindowInsetsController

/** Applies light/dark system status-bar and navigation-bar icon contrast across API 26+. */
internal object SystemBars {
    @Suppress("DEPRECATION")
    fun apply(window: Window, dark: Boolean) {
        if (Build.VERSION.SDK_INT >= 30) {
            val controller = window.insetsController ?: return
            val mask = WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS or
                WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS
            val appearance = if (dark) 0 else mask
            controller.setSystemBarsAppearance(appearance, mask)
        } else {
            val decor = window.decorView
            var flags = decor.systemUiVisibility
            flags = if (dark) {
                flags and
                    View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR.inv() and
                    View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR.inv()
            } else {
                flags or
                    View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR or
                    View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR
            }
            decor.systemUiVisibility = flags
        }
    }
}
