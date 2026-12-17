package com.xiufeigo.opencodeshell.web.host

object PowerPolicy {
    /** `WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON`. Stable since API 1. */
    const val FLAG_KEEP_SCREEN_ON_BIT: Int = 0x00000080

    fun shouldKeepScreenOn(foreground: Boolean, screenInteractive: Boolean): Boolean =
        foreground && screenInteractive

    fun mustClearKeepScreenOn(foreground: Boolean, screenInteractive: Boolean): Boolean =
        !shouldKeepScreenOn(foreground, screenInteractive)
}
