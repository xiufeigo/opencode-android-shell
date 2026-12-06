package com.xiufeigo.opencodeshell.web

import com.xiufeigo.opencodeshell.web.testutil.TestSource
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * P5 绊线（tripwire）：**输入路径上不得有"每次按键都要重跑一遍"的同步重活**。
 *
 * ## 它钉住的是什么
 * P4 同机对照测出 web 壳输入延迟 **p50 35.70 / p90 82.55 ms**，原生 **29.02 / 37.26 ms**
 * （web 差 6.68 ms、p90 差 45 ms）。P5 归因后，宿主侧能改的只有一类东西：
 * **宿主在输入路径上做的同步工作**。这类东西有一个可复现的静态特征 ——
 * 每次输入都会重新执行的注册点。所以本绊线把它们**静态地钉死**：
 *
 * `WebHostActivity.kt` 不得在**输入/触摸/按键的分发入口**里调
 * `evaluateJavascript`（每次输入跨一次 JNI + 一次 V8 编译/执行）。
 *
 * ## 为什么用静态判据而不是设备判据
 * "有没有长任务"只能在真机/模拟器上测（见 `p5_attr_install.js` + `INPUT_PATH_P5.md` 的设备侧判据），
 * 而**能不能让上游每次按键多做一件事**是可以在 CI 里断言的。
 * 两者互补：静态绊线守住"我们不添乱"，设备判据守住"实际有没有长任务"。
 *
 * ## 反向验证（本绊线必须能变红）
 * [redKotlin] 是**故意写坏**的样本。如果扫描器对坏样本不报红，就说明这条绊线是
 * "永远绿"的假绊线 —— 所以 `scanner flags injected-bad-source` 这条断言就是反向验证。
 */
class InputPathHotspotTest {

    // ---------------------------------------------------------------- 扫描器

    /** 找出 Kotlin 里"输入分发入口函数体"中的 `evaluateJavascript` 调用。 */
    private fun inputDispatchJsHits(kt: String): List<String> {
        val entries = listOf(
            "onTouchEvent", "dispatchTouchEvent", "onGenericMotionEvent",
            "onKeyDown", "onKeyUp", "onKeyMultiple", "onTrackballEvent",
            "onGenericMotion",
        )
        val hits = mutableListOf<String>()
        for (e in entries) {
            // 取 `override fun <entry>( ... ) { ... }` 的函数体（按花括号配平）
            val start = Regex("""fun\s+$e\s*\(""").find(kt) ?: continue
            val open = kt.indexOf('{', start.range.first)
            if (open < 0) continue
            var depth = 0
            var i = open
            while (i < kt.length) {
                when (kt[i]) {
                    '{' -> depth++
                    '}' -> {
                        depth--
                        if (depth == 0) break
                    }
                }
                i++
            }
            val body = kt.substring(open, minOf(i, kt.length))
            if (body.contains("evaluateJavascript")) hits += "$e{ evaluateJavascript }"
        }
        return hits
    }

    // ------------------------------------------------- 1) 真实代码必须干净

    @Test
    fun `web host does not run javascript from input dispatch entrypoints`() {
        val kt = TestSource.read("src/main/java/com/xiufeigo/opencodeshell/web/WebHostActivity.kt")
        val hits = inputDispatchJsHits(kt)
        assertEquals(
            "输入/触摸/按键分发入口里出现了 evaluateJavascript：$hits —— " +
                "每次输入都要跨 JNI + 编译执行一段 JS，是纯同步开销。",
            emptyList<String>(),
            hits,
        )
    }

    @Test
    fun `input dispatch is not overridden at all in web host`() {
        val kt = TestSource.read("src/main/java/com/xiufeigo/opencodeshell/web/WebHostActivity.kt")
        val overrides = listOf("onTouchEvent", "dispatchTouchEvent", "onKeyDown")
            .filter { Regex("""override\s+fun\s+$it\s*\(""").containsMatchIn(kt) }
        assertEquals(
            "web 壳覆写了输入分发入口 $overrides —— 覆写本身就是热路径上的额外一层，"+
                "必须在本绊线里显式说明它做了什么。",
            emptyList<String>(),
            overrides,
        )
    }

    // ------------------------------------------------- 2) 反向验证：必须变红

    /** 故意写坏的宿主：在 `onTouchEvent` 里 evaluateJavascript。扫描器**必须**抓到。 */
    private val redKotlin = """
        override fun onTouchEvent(event: MotionEvent): Boolean {
            webView.evaluateJavascript("window.scrollTo(0,0)", null)
            return true
        }
        override fun onKeyDown(keyCode: Int, event: KeyEvent): Boolean {
            return super.onKeyDown(keyCode, event)
        }
    """.trimIndent()

    @Test
    fun `scanner flags injected-bad-source - js in touch dispatch`() {
        val hits = inputDispatchJsHits(redKotlin)
        assertTrue(
            "反向验证失败：扫描器没抓到 onTouchEvent 里的 evaluateJavascript ⇒ 绊线是假绿。",
            hits.any { it.contains("onTouchEvent") },
        )
    }
}
