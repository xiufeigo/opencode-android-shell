package com.xiufeigo.opencodeshell.web.host

object BackNavigation {
    enum class Step { HISTORY, SYSTEM }

    fun step(canGoBack: Boolean): Step = if (canGoBack) Step.HISTORY else Step.SYSTEM
}
