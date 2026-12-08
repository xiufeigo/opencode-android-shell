package com.xiufeigo.opencodeshell.web.host

import android.app.ActivityManager
import android.app.ApplicationExitInfo
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/**
 * 上一次进程死亡的系统记录（API 30 起的 [ApplicationExitInfo]），以及把它讲给人听的那段文本。
 *
 * 纯数据 + 纯函数：读平台的是 [ProcessExitDiagnostics]，这里只决定"哪些死亡值得告诉用户"和
 * "报告长什么样"，所以 JVM 单测可以直接钉住。[ApplicationExitInfo] 的 `REASON_*` 与
 * [ActivityManager.RunningAppProcessInfo] 的 `IMPORTANCE_*` 都是编译期常量，
 * 引用它们不需要 Android 运行时。
 */
data class ExitRecord(
    val reason: Int,
    /** `ApplicationExitInfo.getStatus()`：被信号结束时是信号号，自行退出时是退出码，其余为 0。 */
    val status: Int,
    val description: String?,
    /** 死亡时的 `RunningAppProcessInfo.importance`：越小越靠前。 */
    val importance: Int,
    /** epoch 毫秒。 */
    val diedAtMs: Long,
    val pssKb: Long,
    val rssKb: Long,
    /** 系统留下的现场开头：原生崩溃的 tombstone，或 ANR 的线程栈。 */
    val trace: String?,
    /** 进程名：主进程就是包名，WebView 的渲染进程是 `<包名>:sandboxed_process…`。 */
    val processName: String = "",
) {
    /** WebView 的渲染进程：它没了，页面会整个重来。 */
    val renderer: Boolean
        get() = processName.contains(":sandboxed_process")

    /**
     * 死的时候用户正看着它，而不是停在后台被回收。主进程要在前台；渲染进程只要仍以
     * 可感知（perceptible）以上的优先级绑在前台应用上，应用回到屏幕上就要用它。
     */
    val onScreen: Boolean
        get() = if (renderer) {
            importance in 1..ActivityManager.RunningAppProcessInfo.IMPORTANCE_PERCEPTIBLE
        } else {
            importance in 1..ActivityManager.RunningAppProcessInfo.IMPORTANCE_FOREGROUND_SERVICE
        }
}

object ExitReport {
    /** 报告里现场最多留多少字：原生崩溃的调用栈在最前面，够用，也贴得进一段聊天消息。 */
    const val TRACE_MAX_CHARS = 6_000

    private const val EARLIER_MAX = 7
    private const val TRACE_LINE_MAX_CHARS = 300

    /** 用户或系统有意为之的结束，永远不值得追问。 */
    private val QUIET = setOf(
        ApplicationExitInfo.REASON_USER_REQUESTED,
        ApplicationExitInfo.REASON_USER_STOPPED,
        ApplicationExitInfo.REASON_PACKAGE_UPDATED,
        ApplicationExitInfo.REASON_PACKAGE_STATE_CHANGE,
        ApplicationExitInfo.REASON_PERMISSION_CHANGE,
    )

    /** 进程自己出的故障：无论当时在不在屏幕上都要说。 */
    private val CRASHES = setOf(
        ApplicationExitInfo.REASON_CRASH,
        ApplicationExitInfo.REASON_CRASH_NATIVE,
        ApplicationExitInfo.REASON_ANR,
        ApplicationExitInfo.REASON_INITIALIZATION_FAILURE,
    )

    /** 进程自己崩了（Java 或原生库），或卡死被系统判了 ANR。 */
    fun isCrash(reason: Int): Boolean = reason in CRASHES

    /**
     * 值得告诉用户的死亡。崩溃不看前后台；其余原因只看"死时在屏幕上"的那一种 ——
     * 那正是"闪退"的形态。后台被回收是常态，问一次只会让人以为应用出了问题。
     */
    fun isNoteworthy(record: ExitRecord): Boolean =
        record.diedAtMs > 0L && record.reason !in QUIET && (isCrash(record.reason) || record.onScreen)

    /** 最近一次值得说的死亡。 */
    fun pick(records: List<ExitRecord>): ExitRecord? =
        records.filter(::isNoteworthy).maxByOrNull { it.diedAtMs }

    /** 一句话，对话框标题下面用它。 */
    fun headline(record: ExitRecord): String {
        val where = if (record.onScreen) "正在屏幕上" else "不在屏幕上"
        return "上次运行于 ${time(record.diedAtMs)} ${label(record.reason)}，当时应用$where。"
    }

    /** 可直接粘贴发出的完整报告。 */
    fun text(
        picked: ExitRecord,
        earlier: List<ExitRecord>,
        incidents: List<String>,
        environment: String,
    ): String {
        val lines = mutableListOf<String>()
        lines += "OpenCode 退出诊断"
        lines += environment
        lines += ""
        lines += headline(picked)
        picked.description?.takeIf { it.isNotBlank() }?.let { lines += "系统描述：${it.trim()}" }
        lines += "进程 ${picked.processName}"
        lines += "记录 ${key(picked.reason)} status=${picked.status} importance=${picked.importance} · "
            "内存 pss=${mb(picked.pssKb)} rss=${mb(picked.rssKb)}"
        lines += ""
        lines += if (picked.trace.isNullOrBlank()) "（系统没有留下崩溃现场）" else picked.trace.trimEnd()
        lines += ""
        lines += "此前的退出记录（新 → 旧）："
        if (earlier.isEmpty()) lines += "（没有）"
        earlier.sortedByDescending { it.diedAtMs }.take(EARLIER_MAX).forEachIndexed { index, record ->
            lines += "${index + 1}. ${line(record)}"
        }
        lines += ""
        lines += "退出前的宿主事件（旧 → 新）："
        if (incidents.isEmpty()) lines += "（没有）" else lines += incidents
        return lines.joinToString("\n")
    }

    /** 现场只留开头，行内过长的（寄存器、内存映射）截掉，报告才读得下去。 */
    fun trimTrace(raw: String?, maxChars: Int = TRACE_MAX_CHARS): String? {
        if (raw.isNullOrBlank()) return null
        val body = raw.replace("\r\n", "\n").replace('\r', '\n')
            .lines()
            .joinToString("\n") { if (it.length > TRACE_LINE_MAX_CHARS) it.take(TRACE_LINE_MAX_CHARS) + "…" else it }
        return if (body.length <= maxChars) body else body.take(maxChars) + "\n…（现场已截断）"
    }

    fun label(reason: Int): String = when (reason) {
        ApplicationExitInfo.REASON_CRASH -> "发生了 Java 层崩溃"
        ApplicationExitInfo.REASON_CRASH_NATIVE -> "发生了原生库崩溃"
        ApplicationExitInfo.REASON_ANR -> "卡死被系统判为无响应（ANR）"
        ApplicationExitInfo.REASON_INITIALIZATION_FAILURE -> "进程初始化失败"
        ApplicationExitInfo.REASON_LOW_MEMORY -> "被系统因内存不足结束"
        ApplicationExitInfo.REASON_SIGNALED -> "被系统信号结束"
        ApplicationExitInfo.REASON_EXIT_SELF -> "进程自行退出"
        ApplicationExitInfo.REASON_EXCESSIVE_RESOURCE_USAGE -> "被系统因资源占用过高结束"
        ApplicationExitInfo.REASON_DEPENDENCY_DIED -> "依赖的系统组件退出后被结束"
        ApplicationExitInfo.REASON_FREEZER -> "被系统冻结后结束"
        ApplicationExitInfo.REASON_USER_REQUESTED -> "被用户强制停止"
        ApplicationExitInfo.REASON_USER_STOPPED -> "被用户从最近任务移除"
        ApplicationExitInfo.REASON_PACKAGE_UPDATED -> "应用更新时被结束"
        ApplicationExitInfo.REASON_PACKAGE_STATE_CHANGE -> "应用状态变化时被结束"
        ApplicationExitInfo.REASON_PERMISSION_CHANGE -> "权限变化时被结束"
        else -> "以未知原因结束"
    }

    /** 平台常量名，方便对着 Android 文档查。 */
    fun key(reason: Int): String = when (reason) {
        ApplicationExitInfo.REASON_UNKNOWN -> "REASON_UNKNOWN"
        ApplicationExitInfo.REASON_EXIT_SELF -> "REASON_EXIT_SELF"
        ApplicationExitInfo.REASON_SIGNALED -> "REASON_SIGNALED"
        ApplicationExitInfo.REASON_LOW_MEMORY -> "REASON_LOW_MEMORY"
        ApplicationExitInfo.REASON_CRASH -> "REASON_CRASH"
        ApplicationExitInfo.REASON_CRASH_NATIVE -> "REASON_CRASH_NATIVE"
        ApplicationExitInfo.REASON_ANR -> "REASON_ANR"
        ApplicationExitInfo.REASON_INITIALIZATION_FAILURE -> "REASON_INITIALIZATION_FAILURE"
        ApplicationExitInfo.REASON_PERMISSION_CHANGE -> "REASON_PERMISSION_CHANGE"
        ApplicationExitInfo.REASON_EXCESSIVE_RESOURCE_USAGE -> "REASON_EXCESSIVE_RESOURCE_USAGE"
        ApplicationExitInfo.REASON_USER_REQUESTED -> "REASON_USER_REQUESTED"
        ApplicationExitInfo.REASON_USER_STOPPED -> "REASON_USER_STOPPED"
        ApplicationExitInfo.REASON_DEPENDENCY_DIED -> "REASON_DEPENDENCY_DIED"
        ApplicationExitInfo.REASON_OTHER -> "REASON_OTHER"
        ApplicationExitInfo.REASON_FREEZER -> "REASON_FREEZER"
        ApplicationExitInfo.REASON_PACKAGE_STATE_CHANGE -> "REASON_PACKAGE_STATE_CHANGE"
        ApplicationExitInfo.REASON_PACKAGE_UPDATED -> "REASON_PACKAGE_UPDATED"
        else -> "reason=$reason"
    }

    /** 本机时区，精确到秒，带时区偏移：用户拿它对上自己看到闪退的时刻。 */
    fun time(epochMs: Long): String =
        DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss Z").format(Instant.ofEpochMilli(epochMs).atZone(ZoneId.systemDefault()))

    private fun line(record: ExitRecord): String {
        val described = record.description?.takeIf { it.isNotBlank() }?.let { " ${it.trim()}" } ?: ""
        return "${time(record.diedAtMs)} ${label(record.reason)}（${key(record.reason)} status=${record.status} importance=${record.importance}）$described"
    }

    private fun mb(kb: Long): String = String.format(java.util.Locale.US, "%.0fMB", kb / 1024.0)
}
