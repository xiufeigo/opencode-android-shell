package com.xiufeigo.opencodeshell.web.host

import android.app.ActivityManager
import android.app.ApplicationExitInfo
import com.xiufeigo.opencodeshell.web.testutil.TestSource
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant

/**
 * 退出诊断的判据与报告形态（纯 JVM）。
 *
 * 钉住的是"什么时候该问用户"：崩溃必须问，前台被系统结束（闪退的形态）要问，
 * 后台回收和用户自己关掉的不问 —— 问多了就是狼来了，真出问题时没人看。
 */
class ExitReportTest {

    private fun record(
        reason: Int,
        diedAtMs: Long = t2,
        importance: Int = ActivityManager.RunningAppProcessInfo.IMPORTANCE_FOREGROUND,
        description: String? = null,
        trace: String? = null,
        status: Int = 0,
        processName: String = "com.example.opencode",
    ) = ExitRecord(reason, status, description, importance, diedAtMs, 200_000L, 400_000L, trace, processName)

    @Test
    fun crashesAreReportedWhereverTheProcessWas() {
        assertTrue(ExitReport.isCrash(ApplicationExitInfo.REASON_CRASH))
        assertTrue(ExitReport.isCrash(ApplicationExitInfo.REASON_CRASH_NATIVE))
        assertTrue(ExitReport.isCrash(ApplicationExitInfo.REASON_ANR))
        assertTrue(ExitReport.isCrash(ApplicationExitInfo.REASON_INITIALIZATION_FAILURE))
        for (reason in listOf(ApplicationExitInfo.REASON_CRASH, ApplicationExitInfo.REASON_CRASH_NATIVE, ApplicationExitInfo.REASON_ANR)) {
            assertTrue("reason=$reason", ExitReport.isNoteworthy(record(reason, importance = 400)))
        }
    }

    @Test
    fun systemKillsCountOnlyWhileTheAppIsOnScreen() {
        assertFalse(ExitReport.isCrash(ApplicationExitInfo.REASON_SIGNALED))
        // 停在后台被回收：常态，不问。
        assertFalse(ExitReport.isNoteworthy(record(ApplicationExitInfo.REASON_SIGNALED, importance = 400)))
        assertFalse(ExitReport.isNoteworthy(record(ApplicationExitInfo.REASON_LOW_MEMORY, importance = 300)))
        // 正在屏幕上被结束：这就是用户说的"闪退"。
        assertTrue(ExitReport.isNoteworthy(record(ApplicationExitInfo.REASON_SIGNALED, importance = 100, status = 9)))
        assertTrue(ExitReport.isNoteworthy(record(ApplicationExitInfo.REASON_LOW_MEMORY, importance = 100)))
        assertTrue(ExitReport.isNoteworthy(record(ApplicationExitInfo.REASON_EXIT_SELF, importance = 100)))
        // 前台服务档（125）仍算在屏幕上；可见但非前台（200）不算。
        assertTrue(record(ApplicationExitInfo.REASON_SIGNALED, importance = 125).onScreen)
        assertFalse(record(ApplicationExitInfo.REASON_SIGNALED, importance = 200).onScreen)
    }

    @Test
    fun rendererDeathsCountWhileTheAppIsUsingThem() {
        val renderer = "com.example.opencode:sandboxed_process0"
        // 应用在前台时渲染进程被结束：页面整个重来，用户看得到。
        assertTrue(ExitReport.isNoteworthy(record(ApplicationExitInfo.REASON_SIGNALED, importance = 230, processName = renderer)))
        assertTrue(ExitReport.isNoteworthy(record(ApplicationExitInfo.REASON_LOW_MEMORY, importance = 125, processName = renderer)))
        // 应用退到后台后渲染进程被回收：常态，WebView 回到前台会自己重建。
        assertFalse(ExitReport.isNoteworthy(record(ApplicationExitInfo.REASON_SIGNALED, importance = 300, processName = renderer)))
        // 渲染进程自己崩了，不管应用当时在哪都要说。
        assertTrue(ExitReport.isNoteworthy(record(ApplicationExitInfo.REASON_CRASH_NATIVE, importance = 400, processName = renderer)))
        assertFalse(record(ApplicationExitInfo.REASON_SIGNALED, importance = 230).onScreen)
    }

    @Test
    fun deliberateEndsNeverPrompt() {
        for (reason in listOf(
            ApplicationExitInfo.REASON_USER_REQUESTED,
            ApplicationExitInfo.REASON_USER_STOPPED,
            ApplicationExitInfo.REASON_PACKAGE_UPDATED,
            ApplicationExitInfo.REASON_PACKAGE_STATE_CHANGE,
            ApplicationExitInfo.REASON_PERMISSION_CHANGE,
        )) {
            assertFalse("reason=$reason", ExitReport.isNoteworthy(record(reason, importance = 100)))
        }
        // 没有死亡时刻的记录不算数。
        assertFalse(ExitReport.isNoteworthy(record(ApplicationExitInfo.REASON_CRASH_NATIVE, diedAtMs = 0L)))
    }

    @Test
    fun pickReturnsTheNewestNoteworthyDeath() {
        val older = record(ApplicationExitInfo.REASON_CRASH, diedAtMs = t1)
        val newer = record(ApplicationExitInfo.REASON_CRASH_NATIVE, diedAtMs = t2)
        val latestButQuiet = record(ApplicationExitInfo.REASON_USER_STOPPED, diedAtMs = t3)
        val background = record(ApplicationExitInfo.REASON_SIGNALED, diedAtMs = t3, importance = 400)
        assertSame(newer, ExitReport.pick(listOf(older, latestButQuiet, newer, background)))
        assertNull(ExitReport.pick(listOf(latestButQuiet, background)))
        assertNull(ExitReport.pick(emptyList()))
    }

    @Test
    fun headlineNamesWhatHappenedAndWhen() {
        val headline = ExitReport.headline(record(ApplicationExitInfo.REASON_CRASH_NATIVE))
        assertTrue(headline, headline.contains("原生库崩溃"))
        assertTrue(headline, headline.contains("正在屏幕上"))
        assertTrue(headline, headline.contains("2026-12-08"))
        assertTrue(
            ExitReport.headline(record(ApplicationExitInfo.REASON_LOW_MEMORY, importance = 300)),
            ExitReport.headline(record(ApplicationExitInfo.REASON_LOW_MEMORY, importance = 300)).contains("不在屏幕上"),
        )
        assertEquals("REASON_CRASH_NATIVE", ExitReport.key(ApplicationExitInfo.REASON_CRASH_NATIVE))
    }

    @Test
    fun textCarriesTheTraceTheEarlierDeathsAndTheHostEvents() {
        val picked = record(
            ApplicationExitInfo.REASON_CRASH_NATIVE,
            diedAtMs = t2,
            status = 11,
            description = "signal 11 (SIGSEGV)",
            trace = "*** *** ***\nbacktrace:\n  #00 pc 0001  /system/lib64/libGLESv2.so",
        )
        val text = ExitReport.text(
            picked = picked,
            earlier = listOf(record(ApplicationExitInfo.REASON_SIGNALED, diedAtMs = t1, importance = 100, status = 9)),
            incidents = listOf("2026-12-08 23:31:00 render-gone", "    didCrash=true"),
            environment = "OpenCode 0.0.0-dev-561+45.g3ce880f4 (56145) · WebView 141.0.7390.122 · Android 14 (API 34)",
        )
        assertTrue(text, text.startsWith("OpenCode 退出诊断\nOpenCode 0.0.0-dev-561+45.g3ce880f4 (56145)"))
        assertTrue(text, text.contains("系统描述：signal 11 (SIGSEGV)"))
        assertTrue(text, text.contains("status=11"))
        assertTrue(text, text.contains("进程 com.example.opencode"))
        assertTrue(text, text.contains("#00 pc 0001  /system/lib64/libGLESv2.so"))
        assertTrue(text, text.contains("1. 2026-12-08") && text.contains("REASON_SIGNALED status=9 importance=100"))
        assertTrue(text, text.endsWith("退出前的宿主事件（旧 → 新）：\n2026-12-08 23:31:00 render-gone\n    didCrash=true"))
    }

    @Test
    fun missingPiecesAreStatedNotEmpty() {
        val text = ExitReport.text(record(ApplicationExitInfo.REASON_ANR), emptyList(), emptyList(), "env")
        assertTrue(text, text.contains("（系统没有留下崩溃现场）"))
        assertTrue(text, text.contains("此前的退出记录（新 → 旧）：\n（没有）"))
        assertTrue(text, text.contains("退出前的宿主事件（旧 → 新）：\n（没有）"))
        assertNull(ExitReport.trimTrace("  \r\n "))
    }

    @Test
    fun traceKeepsItsHeadAndShortensLongLines() {
        val longLine = "map " + "a".repeat(1_000)
        val trace = ExitReport.trimTrace("first\r\n" + longLine + "\r\n" + "last", maxChars = 100)!!
        assertTrue(trace, trace.startsWith("first\nmap "))
        assertTrue(trace, trace.length <= 100 + "\n…（现场已截断）".length)
        assertTrue(trace, trace.endsWith("…（现场已截断）"))
        assertFalse(trace, trace.contains("last"))
        val capped = ExitReport.trimTrace(longLine)!!
        assertTrue(capped, capped.endsWith("…") && !capped.contains("…（现场已截断）"))
    }

    @Test
    fun throttleDropsFloodsAndImmediateRepeats() {
        val throttle = IncidentThrottle(windowMs = 5_000L, maxPerWindow = 3, repeatMs = 2_000L)
        assertTrue(throttle.admit(1_000L, "a"))
        assertFalse("同一条 2 秒内再来：刷屏", throttle.admit(1_500L, "a"))
        assertTrue(throttle.admit(1_600L, "b"))
        assertTrue(throttle.admit(2_000L, "a"))
        assertFalse("窗口内第 4 条：洪水", throttle.admit(2_500L, "c"))
        assertFalse("5_999 仍在被灌满的窗口里", throttle.admit(5_999L, "d"))
        assertTrue("新窗口重新计数", throttle.admit(6_001L, "d"))
        assertTrue("隔了足够久，同一条可以再记", throttle.admit(20_000L, "d"))
    }

    // ---- 接线绊线：读到了还要真的问出来、真的留痕 --------------------------

    private fun code(path: String): String {
        val raw = TestSource.read(path)
        val withoutBlock = Regex("""/\*.*?\*/""", RegexOption.DOT_MATCHES_ALL).replace(raw, "")
        return Regex("""^\s*//.*$""", RegexOption.MULTILINE).replace(withoutBlock, "")
    }

    @Test
    fun activityAsksOncePerDeathAfterTheWebViewIsSetUp() {
        val activity = code("src/main/java/com/xiufeigo/opencodeshell/web/WebHostActivity.kt")
        val onCreate = activity.substringAfter("override fun onCreate(").substringBefore("\n    /**")
        assertTrue(onCreate, onCreate.contains("reportPreviousExit()"))
        assertTrue(onCreate.indexOf("reportPreviousExit()") > onCreate.indexOf("setupWebViewAndLoad()"))
        assertTrue(activity, activity.contains("ProcessExitPrompt(this).showIfNeeded("))
        assertTrue(activity, activity.contains("startupRecovery.versionName"))
        // 诊断只许记失败，不许把启动带崩。
        val body = activity.substringAfter("private fun reportPreviousExit()")
        assertTrue(body, body.contains("runCatching") && body.contains(".onFailure { Log.w("))
    }

    @Test
    fun promptRemembersTheDeathBeforeShowing() {
        val prompt = code("src/main/java/com/xiufeigo/opencodeshell/web/host/ProcessExitPrompt.kt")
        val told = prompt.indexOf("putStringSet(KEY_TOLD_DEATHS")
        assertTrue(prompt, told > 0)
        assertTrue("每次死亡只问一次：先记后问", told < prompt.indexOf("AlertDialog.Builder(activity)"))
        // 逐个死亡时刻记，不依赖时钟先后。
        assertTrue(prompt, prompt.contains("if (picked.diedAtMs.toString() in told) return"))
        assertFalse(prompt, prompt.contains("KEY_TOLD_AT"))
        assertTrue(prompt, prompt.contains("ExitReport.pick(records) ?: return"))
    }

    @Test
    fun rendererDeathsAndPageErrorsReachTheIncidentLog() {
        val recovery = code("src/main/java/com/xiufeigo/opencodeshell/web/host/RenderProcessRecoveryHost.kt")
        val body = recovery.substringAfter("fun onRenderProcessGone(").substringBefore("\n    companion object")
        assertTrue(body, body.contains("recordIncident("))
        val activity = code("src/main/java/com/xiufeigo/opencodeshell/web/WebHostActivity.kt")
        assertTrue(activity, activity.contains("ProcessExitDiagnostics.recordIncident(applicationContext, kind, detail)"))
        assertTrue(activity, activity.contains("\"page-error\""))
        val app = code("src/main/java/com/xiufeigo/opencodeshell/web/WebHostApp.kt")
        assertTrue(app, app.contains("ProcessExitDiagnostics.logUncaughtExceptions(this)"))
        val diagnostics = code("src/main/java/com/xiufeigo/opencodeshell/web/host/ProcessExitDiagnostics.kt")
        // 崩溃处理只是留痕：仍要把异常交回系统默认处理，不许吞掉。
        assertTrue(diagnostics, diagnostics.contains("previous.uncaughtException(thread, error)"))
    }

    private val t1 = Instant.parse("2026-12-08T11:00:00Z").toEpochMilli()
    private val t2 = Instant.parse("2026-12-08T12:00:00Z").toEpochMilli()
    private val t3 = Instant.parse("2026-12-08T14:00:00Z").toEpochMilli()
}
