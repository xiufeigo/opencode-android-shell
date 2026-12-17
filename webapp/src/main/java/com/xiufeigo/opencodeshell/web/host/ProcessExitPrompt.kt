package com.xiufeigo.opencodeshell.web.host

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.util.Log
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity

/**
 * 启动时把系统记下的上一次意外死亡告诉用户，并提供一份可粘贴的报告。
 *
 * 每次死亡只问一次（按死亡时刻记在偏好里），正常退出、被用户强制停止、停在后台被回收
 * 都不问（判据在 [ExitReport]）。用户点"复制诊断信息"后，报告就在剪贴板里，不需要接电脑。
 */
class ProcessExitPrompt(private val activity: AppCompatActivity) {
    fun showIfNeeded(environment: String) {
        val context = activity.applicationContext
        val records = ProcessExitDiagnostics.recent(context)
        val picked = ExitReport.pick(records) ?: return
        // 按死亡时刻逐个记，而不是"只记最后一次"：设备时钟被拨回去时，后来的死亡时刻可能更早。
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val told = prefs.getStringSet(KEY_TOLD_DEATHS, emptySet()).orEmpty()
        if (picked.diedAtMs.toString() in told) return
        prefs.edit()
            .putStringSet(KEY_TOLD_DEATHS, (told + picked.diedAtMs.toString()).sortedBy { it.toLongOrNull() ?: 0L }.takeLast(TOLD_KEEP).toSet())
            .apply()

        val report = ExitReport.text(
            picked = picked,
            earlier = records.filter { it !== picked },
            incidents = ProcessExitDiagnostics.incidents(context),
            environment = environment,
        )
        Log.w(TAG, "previous exit: ${ExitReport.headline(picked)}")
        AlertDialog.Builder(activity)
            .setTitle("OpenCode 上次意外退出")
            .setMessage(
                ExitReport.headline(picked) +
                    "\n\n这是 Android 记下的上次退出原因。如果那不是你主动关闭的，" +
                    "请点“复制诊断信息”，把结果发给开发者。",
            )
            .setPositiveButton("复制诊断信息") { _, _ -> copy(report) }
            .setNegativeButton("关闭", null)
            .show()
    }

    private fun copy(report: String) {
        val clipboard = activity.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        clipboard.setPrimaryClip(ClipData.newPlainText("OpenCode 退出诊断", report))
        Toast.makeText(activity, "诊断信息已复制，可以粘贴发送", Toast.LENGTH_SHORT).show()
    }

    private companion object {
        const val TAG = "OcWebHost/Exit"
        const val PREFS = "oc_exit_prompt"
        const val KEY_TOLD_DEATHS = "toldDeaths"
        const val TOLD_KEEP = 16
    }
}
