package com.xiufeigo.opencodeshell.web

import com.xiufeigo.opencodeshell.web.testutil.TestSource
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * UX8 · **D1 回合常亮 + P6 后台断 SSE 的接线绊线**（源码文本断言）。
 *
 * ## 它钉住的是什么
 *
 * UX6 删回环代理后这条能力失效（UX6_OFFICIAL_ENTRY.md §1.2 如实记录）。
 * UX8 在**宿主侧**重新接线，**不许**靠重建代理：
 *
 * **后台断 SSE**：`WebHostActivity.onPause/onResume` 合成派发
 * pagehide/pageshow，驱动上游 client 自有的 pageLifecycle 机制
 * （上游 `packages/client/src/solid/connection.ts:219-240`：
 * pagehide → stop()（abort 事件流）；pageshow → start()（重连））。
 *
 * ## 为什么这些断言必须存在（对应踩过的坑）
 *
 * **后台断开必须是"主动"的**：断言 onPause 里存在 pagehide 派发
 * （上游机制不会自己触发 —— WebView 切后台不发 pagehide）。
 *
 * ## 反向验证
 *
 * 撤掉任一接线点（onPause 的 pagehide 派发、onResume 的 pageshow 派发），
 * 对应用例必须**真红**。已实跑确认（见 research/web/UX8_RESTORE_KEEPAWAKE_SSE.md）。
 */
class Ux8KeepAwakeSseTripwireTest {

    private fun bodyOf(source: String, signature: String): String {
        val start = source.indexOf(signature)
        assertTrue("源码里找不到 `$signature`", start >= 0)
        val next = source.indexOf("\n    override fun ", start + signature.length)
        val raw = if (next < 0) source.substring(start) else source.substring(start, next)
        // 剥掉行注释：注释里的字面量会被当成调用 ⇒ 假绿。
        return raw.lineSequence()
            .map { line -> val i = line.indexOf("//"); if (i >= 0) line.substring(0, i) else line }
            .joinToString("\n")
    }

    private val lifecycleSrc: String
        get() = TestSource.read("src/main/java/com/xiufeigo/opencodeshell/web/host/BackgroundLifecycleHost.kt")

    // ---- 后台断 SSE / 回前台重建（上游 pageLifecycle 的扳机） ---------------

    @Test
    fun onPauseDispatchesPagehide() {
        // 🔴 UX13-P7 更新：不变量从「**无条件**派 pagehide」收窄为
        // 「**空闲**后台派 pagehide」。
        //
        // 历史理由（别改回去）：UX8 的原意是"切后台就断 SSE 省电"，因为 WebView
        // 切后台不发 pagehide、扳机缺失。但 P6 实测证明这条无条件断流会把
        // **回合终态帧**掐死在断点上（HOME 后 ~2s 后端才发 succeeded），而上游
        // notify 闸门只挂终态帧 ⇒ 后台通知 100% 丢失、且 `POST_NOTIFICATIONS`
        // 首次申请形成自锁。
        //
        // 本用例因此只保留"空闲后台照样断流"这条 UX8 真正的不变量
        // （回归时它必须仍然为绿），回合分支的新不变量改由
        // `BackgroundRoundKeepaliveTest.roundActiveBackgroundDoesNotDispatchPagehide`
        // 钉住 —— 它额外断言了 pagehide 落在 `} else {` 之后，即回合进行中绝不派发。
        val body = bodyOf(lifecycleSrc, "fun onPause()")
        assertTrue(
            "空闲后台必须合成派发 pagehide（WebView 不发；上游 stop() 靠它触发）",
            body.contains("dispatchPageLifecycleEvent(\"pagehide\")"),
        )
    }

    @Test
    fun onResumeDispatchesPageshow() {
        // 🔴 UX13-P7 更新：同上，pageshow 现在是"空闲路径回前台"的对偶事件；
        // 保活路径回前台派 focus（那条路径从未断过流）。pageshow 本身不许消失。
        val body = bodyOf(lifecycleSrc, "fun onResume()")
        assertTrue(
            "onResume 必须合成派发 pageshow（上游 start() 靠它重建 SSE）",
            body.contains("dispatchPageLifecycleEvent(\"pageshow\")"),
        )
    }

    @Test
    fun dispatcherReallyBuildsWindowDispatchEvent() {
        val src = lifecycleSrc
        val idx = src.indexOf("private fun dispatchPageLifecycleEvent(")
        assertTrue("找不到 dispatchPageLifecycleEvent 实现", idx >= 0)
        val body = src.substring(idx, minOf(idx + 700, src.length))
        assertTrue(
            "派发必须是带 persisted: true 的 window.dispatchEvent(new PageTransitionEvent(...))",
            body.contains("window.dispatchEvent(new PageTransitionEvent(") &&
                body.contains("persisted: true"),
        )
    }

    @Test
    fun lifecycleDispatchIsHostSideOnly() {
        // 红线自检的一部分：pagehide/pageshow 合成事件是纯事件名，不得携带/注入凭据。
        val src = lifecycleSrc
        val idx = src.indexOf("private fun dispatchPageLifecycleEvent(")
        assertTrue("找不到 dispatchPageLifecycleEvent 实现", idx >= 0)
        val body = src.substring(idx, minOf(idx + 700, src.length))
        assertFalse(
            "生命周期事件派发不得触碰凭据（Authorization/password）",
            body.contains("Authorization") || body.contains("password"),
        )
    }
}
