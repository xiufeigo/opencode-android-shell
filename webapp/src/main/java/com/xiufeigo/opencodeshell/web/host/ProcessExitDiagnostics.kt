package com.xiufeigo.opencodeshell.web.host

import android.app.ActivityManager
import android.app.ApplicationExitInfo
import android.content.Context
import android.os.Build
import android.os.SystemClock
import android.util.Log
import java.io.File
import java.io.InputStream
import java.io.InputStreamReader

/**
 * 把系统对"上一次进程怎么死的"的记录读出来，并替宿主自己看到的事件留一份小日志。
 *
 * 为什么需要它：用户说的"闪退"可能是进程自己崩（Java 层，或原生库，例如 GPU 驱动）、
 * 卡死被判 ANR、或在前台被系统因内存不足结束 —— 三种的处理完全不同，而平板不接电脑就拿不到
 * logcat。Android 11 起系统自己就记着这些（[ApplicationExitInfo]，原生崩溃还带 tombstone），
 * 这里只负责读出来，交给 [ExitReport] 讲成人话。读不到（更老的系统、厂商没留）一律当没有，
 * 诊断本身绝不能成为新的崩溃来源。
 */
object ProcessExitDiagnostics {
    private const val TAG = "OcWebHost/Exit"
    private const val INCIDENT_FILE = "oc-incidents.log"
    private const val INCIDENT_FILE_MAX_BYTES = 48 * 1024L
    private const val INCIDENT_DETAIL_MAX_CHARS = 4_000
    private const val INCIDENT_LINE_MAX_CHARS = 400

    private val throttle = IncidentThrottle()

    /**
     * 系统记下的最近几次进程死亡（API 30 起才有；读不到就是空）。包含本包的全部进程：
     * WebView 的渲染进程（`<包名>:sandboxed_process…`）死掉时应用进程往往还活着，只有这里看得见。
     */
    fun recent(context: Context, max: Int = 16): List<ExitRecord> {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return emptyList()
        val manager = context.getSystemService(ActivityManager::class.java) ?: return emptyList()
        val infos = runCatching { manager.getHistoricalProcessExitReasons(context.packageName, 0, max) }
            .onFailure { Log.w(TAG, "exit history unreadable", it) }
            .getOrNull()
            .orEmpty()
        return infos.mapNotNull(::record)
    }

    /** 日志的末尾几行：渲染进程消失、页面异常、未捕获异常，按发生顺序。 */
    fun incidents(context: Context, maxLines: Int = 40): List<String> =
        runCatching {
            File(context.filesDir, INCIDENT_FILE).useLines { lines ->
                lines.filter { it.isNotBlank() }.toList().takeLast(maxLines)
            }
        }.onFailure { Log.w(TAG, "incidents unreadable", it) }.getOrDefault(emptyList())

    /**
     * 记一条宿主自己看到的事件。每次都要过 [IncidentThrottle]：页面异常可能每帧一条，
     * 不拦会把文件冲成同一条刷屏，还会在主线程上反复重写文件。
     */
    fun recordIncident(context: Context, kind: String, detail: String) {
        if (!throttle.admit(SystemClock.elapsedRealtime(), detail)) return
        runCatching {
            val file = File(context.filesDir, INCIDENT_FILE)
            if (file.length() > INCIDENT_FILE_MAX_BYTES) {
                file.writeText(file.readText(Charsets.UTF_8).takeLast((INCIDENT_FILE_MAX_BYTES / 3).toInt()), Charsets.UTF_8)
            }
            val body = detail.replace('\r', '\n').lines().joinToString("\n") { "    " + it.take(INCIDENT_LINE_MAX_CHARS) }
            file.appendText("${ExitReport.time(System.currentTimeMillis())} $kind\n$body\n".take(INCIDENT_DETAIL_MAX_CHARS), Charsets.UTF_8)
        }.onFailure { Log.w(TAG, "incident not recorded: $kind", it) }
    }

    /** 未捕获的异常先留一份现场，再交回系统默认处理 —— 该崩还是崩，只是下次启动时说得清。 */
    fun logUncaughtExceptions(context: Context) {
        val previous = Thread.getDefaultUncaughtExceptionHandler() ?: return
        Thread.setDefaultUncaughtExceptionHandler { thread, error ->
            runCatching { recordIncident(context, "java-crash thread=${thread.name}", Log.getStackTraceString(error)) }
            previous.uncaughtException(thread, error)
        }
    }

    private fun record(info: ApplicationExitInfo): ExitRecord? = runCatching {
        ExitRecord(
            reason = info.reason,
            status = info.status,
            description = info.description?.take(600),
            importance = info.importance,
            diedAtMs = info.timestamp,
            pssKb = info.pss,
            rssKb = info.rss,
            trace = traceStart(info.traceInputStream),
            processName = info.processName.orEmpty(),
        )
    }.onFailure { Log.w(TAG, "exit record unreadable", it) }.getOrNull()

    /** 只读现场的开头：tombstone 的调用栈在最前面，后面的内存映射用不上。 */
    private fun traceStart(stream: InputStream?): String? {
        if (stream == null) return null
        return stream.use { input ->
            val buffer = CharArray(ExitReport.TRACE_MAX_CHARS * 2)
            var filled = 0
            InputStreamReader(input, Charsets.UTF_8).use { reader ->
                while (filled < buffer.size) {
                    val read = reader.read(buffer, filled, buffer.size - filled)
                    if (read < 0) break
                    filled += read
                }
            }
            ExitReport.trimTrace(String(buffer, 0, filled))
        }
    }
}

/**
 * 事件日志的节流阀：一个窗口内最多放行 [maxPerWindow] 条，内容与上一条相同且相隔不到
 * [repeatMs] 的也不放行。纯时间算术，不碰 Android，边界可以直接在 JVM 上测。
 */
class IncidentThrottle(
    private val windowMs: Long = 5_000L,
    private val maxPerWindow: Int = 30,
    private val repeatMs: Long = 2_000L,
) {
    private var windowStartMs: Long = -1L
    private var admitted = 0
    private var lastDetail: String? = null
    private var lastAtMs: Long = -1L

    @Synchronized
    fun admit(nowMs: Long, detail: String): Boolean {
        if (windowStartMs < 0L || nowMs - windowStartMs >= windowMs) {
            windowStartMs = nowMs
            admitted = 0
        }
        if (admitted >= maxPerWindow) return false
        if (detail == lastDetail && lastAtMs >= 0L && nowMs - lastAtMs < repeatMs) return false
        admitted += 1
        lastDetail = detail
        lastAtMs = nowMs
        return true
    }
}
