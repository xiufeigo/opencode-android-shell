package com.xiufeigo.opencodeshell.web.host

import com.xiufeigo.opencodeshell.web.testutil.TestSource
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * F18 绊线：手机专属缺陷在宿主侧的修法（读 `WebHostActivity.kt` + `InsetsHost.kt` +
 * `BackNavigationHost.kt`），撤回修法 ⇒ 必红。
 *
 * ### 原始读数出处（research/web/FIX_F18_PHONE.md §2 / research/web/E2E_PHONE_V13.md）
 * 改前实测（emulator-6410，`wm size 1080x2340` + `wm density 480` ⇒ 360dp 档，dpr=3）：
 * - `window.__ocAndroid.getInsets()` === **null**（页面从未收到任何 inset payload）
 * - `--oc-safe-top` 计算值 = **""**（空串）
 */
class PhoneFormDefectTest {

    private fun activity() = TestSource.read("src/main/java/com/xiufeigo/opencodeshell/web/WebHostActivity.kt")
    private fun insetsHost() = TestSource.read("src/main/java/com/xiufeigo/opencodeshell/web/host/InsetsHost.kt")

    /**
     * 去掉行注释与块注释后再断言。
     *
     * **为什么必须去注释**：F18 首轮反向验证真跑过一次，断言写成 `src.contains("#root")` /
     * `src.contains("\"Escape\"")` 时**撤回修法仍然绿** —— 因为这两个串在注释里也出现过，
     * 属于典型的「绊线假绿」。只对**可执行代码**断言，撤回才是真红。
     */
    private fun code(rel: String): String {
        var s = TestSource.read(rel)
        s = Regex("""/\*.*?\*/""", RegexOption.DOT_MATCHES_ALL).replace(s, "")
        s = Regex("""^\s*//.*$""", RegexOption.MULTILINE).replace(s, "")
        return s
    }

    @Test
    fun `系统返回由当前界面消费并在首页交还 Android 不回放关闭会话的历史`() {
        val src = code("src/main/java/com/xiufeigo/opencodeshell/web/WebHostActivity.kt")
        val host = code("src/main/java/com/xiufeigo/opencodeshell/web/host/BackNavigationHost.kt")
        assertTrue(host.contains("window.__ocAndroid.onBack"))
        assertTrue(host.contains("onBackPressedDispatcher.onBackPressed()"))
        assertTrue(host.contains("isEnabled = false"))
        assertFalse(src.contains("webView.goBack()") || host.contains("webView.goBack()"))
        assertFalse(src.contains("webView.canGoBack()") || host.contains("webView.canGoBack()"))
    }

    @Test
    fun `宿主在页面就绪后补发 insets`() {
        val src = activity()
        assertTrue(
            "撤回修法 ⇒ onPageFinished 不再补发 insets",
            src.contains("insets.replay()"),
        )
        val host = insetsHost()
        assertTrue("InsetsHost 必须提供不去重的 replay()", host.contains("fun replay()"))
    }
}
