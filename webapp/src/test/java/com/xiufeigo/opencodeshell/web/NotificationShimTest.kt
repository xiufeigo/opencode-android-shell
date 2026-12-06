package com.xiufeigo.opencodeshell.web

import com.xiufeigo.opencodeshell.web.testutil.TestSource
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * P9 · **通知权限状态闭环绊线**（源码文本断言）。
 *
 * ## 背景：P8 实测里"授权成功但一条通知都没有"的根因
 *
 * P8 实测确认：POST_NOTIFICATIONS 弹窗出现并被点"允许"、后台 blur 保活成功、
 * 后台日志里有 `round end succeeded` —— 但 `dumpsys notification` 里 0 条本包通知。
 *
 * 卡点收敛到我们自己注入的垫片 `assets/www/oc-host.js`：
 *
 *  1. `ShimNotification.permission` 是**硬编码的静态值** `"default"`，
 *     Android 侧授权之后**没有任何路径**把它更新成 `"granted"`；
 *  2. `requestPermission()` 只在被**调用**时才查宿主真值
 *     （`has === 1` ⇒ 返回 `"granted"`）。
 *
 * 于是：上游闸门若**先读 `Notification.permission` 属性**，
 * 只有读到 `"default"` 才去调 `requestPermission()` —— 就永远卡在 `"default"`。
 * 授权弹窗早就点过了，通知却永远不放行。
 *
 * （P8 探针里的 `oc is not defined` 是探针自身作用域看不到 IIFE 闭包的**观测假象**，
 *   不是垫片运行时错误，不要再沿这条线走。）
 *
 * ## 本文件钉的是"状态闭环"的宿主侧
 *
 * `POST_NOTIFICATIONS` launcher 回调经 `evaluateJavascript` 派发 `oc:notifyPerm` 事件。
 *
 * ## 反向验证
 *
 * 备份后回退对应 Kotlin（`git show bc87e72:...`），对应用例必然变红；恢复后全绿。
 * 原文见 `research/web/UX13_P9_NOTIFY_PERMISSION_FIX.md`。
 */
class NotificationShimTest {

    private val activitySrc: String
        get() = TestSource.read("src/main/java/com/xiufeigo/opencodeshell/web/WebHostActivity.kt")

    private val lifecycleSrc: String
        get() = TestSource.read("src/main/java/com/xiufeigo/opencodeshell/web/host/BackgroundLifecycleHost.kt")

    private val permissionSrc: String
        get() = TestSource.read("src/main/java/com/xiufeigo/opencodeshell/web/host/NotificationPermissionHost.kt")

    private val webviewClientSrc: String
        get() = TestSource.read("src/main/java/com/xiufeigo/opencodeshell/web/host/HostWebViewClient.kt")

    // ---- oc:notifyPerm 事件闭环（宿主侧派发） ------------------------------

    @Test
    fun hostDispatchesNotifyPermFromPermissionCallback() {
        val src = permissionSrc
        assertTrue(
            "NotificationPermissionHost 必须经 evaluateJs 派发 " +
                "`oc:notifyPerm`，否则页面侧静态 permission 永远收不到宿主真值",
            src.contains("new CustomEvent('oc:notifyPerm'"),
        )
        assertTrue(
            "派发必须落在 evaluateJs(...) 通道里（内部即 evaluateJavascript）",
            src.contains(
                "\"window.dispatchEvent(new CustomEvent('oc:notifyPerm',\" +",
            ),
        )
        assertTrue(
            "granted/denied 必须由回调的 granted 参数决定，不能写死",
            src.contains("{detail:'") &&
                src.contains("if (granted) \"granted\" else \"denied\""),
        )
    }

    @Test
    fun hostDispatchLivesInTheNotificationPermissionCallback() {
        val src = activitySrc
        val launcher = src.indexOf("ActivityResultContracts.RequestPermission(),")
        val callback = src.indexOf("notificationPermissionHost.onPermissionResult(granted)")
        assertTrue("未找到 POST_NOTIFICATIONS launcher 注册", launcher >= 0)
        assertTrue("launcher 回调未委托给权限宿主", callback >= 0)
        assertTrue(
            "launcher 回调必须把授权结果交给权限宿主",
            callback > launcher,
        )
        assertTrue(
            "权限宿主必须实际派发 oc:notifyPerm",
            permissionSrc.contains("new CustomEvent('oc:notifyPerm'"),
        )
    }

    // ---- P10 · 后台"未聚焦"页面状态（宿主侧切换） ------------------------

    @Test
    fun hostTogglesBackgroundStateInPauseAndResume() {
        val src = lifecycleSrc
        assertTrue(
            "BackgroundLifecycleHost.kt 必须在 onPause 里把页面置为后台：`__ocSetBackground(true)`",
            src.contains("__ocSetBackground(true)"),
        )
        assertTrue(
            "BackgroundLifecycleHost.kt 必须在 onResume 里把页面置为前台：`__ocSetBackground(false)`",
            src.contains("__ocSetBackground(false)"),
        )
        val pauseAt = src.indexOf("fun onPause()")
        val resumeAt = src.indexOf("fun onResume()")
        val bgTrue = src.indexOf("__ocSetBackground(true)")
        val bgFalse = src.indexOf("__ocSetBackground(false)")
        assertTrue("未找到 onPause", pauseAt >= 0)
        assertTrue("未找到 onResume", resumeAt >= 0)
        assertTrue(
            "`__ocSetBackground(true)` 必须写在 onPause 里（切后台 ⇒ hidden/未聚焦）",
            bgTrue > pauseAt && bgTrue < resumeAt,
        )
        assertTrue(
            "`__ocSetBackground(false)` 必须写在 onResume 里（回前台 ⇒ visible/聚焦）",
            bgFalse > resumeAt,
        )
        // 两处都必须走 evaluateJs 通道：它内部是 evaluateJavascript + isInitialized 判空 + runCatching。
        val bgTrueCall = "evaluateJs(\"window.__ocSetBackground && window.__ocSetBackground(true)\")"
        val bgFalseCall = "evaluateJs(\"window.__ocSetBackground && window.__ocSetBackground(false)\")"
        assertTrue(
            "onPause 必须整句经 evaluateJs(...) 派发（内部 = evaluateJavascript + 判空 + runCatching），" +
                "不能裸调 webView.evaluateJavascript",
            src.contains(bgTrueCall),
        )
        assertTrue(
            "onResume 必须整句经 evaluateJs(...) 派发（内部 = evaluateJavascript + 判空 + runCatching），" +
                "不能裸调 webView.evaluateJavascript",
            src.contains(bgFalseCall),
        )
        // 两类调用各只应出现一次：多处派发 = 未来有人复制粘贴出新入口，语义会失控。
        // （只数**完整调用语句**，注释里提到这个名字不算。）
        assertTrue(
            "`evaluateJs(\"...__ocSetBackground(true)\")` 的调用点必须恰好 1 处",
            Regex(Regex.escape(bgTrueCall)).findAll(src).count() == 1,
        )
        assertTrue(
            "`evaluateJs(\"...__ocSetBackground(false)\")` 的调用点必须恰好 1 处",
            Regex(Regex.escape(bgFalseCall)).findAll(src).count() == 1,
        )
    }

    // ---- P11 · 页面重载后按宿主真值重推权限 ---------------------------------

    /**
     * P10 §4.5 遗留：点通知把 Activity 拉起 ⇒ **页面重载** ⇒ `oc-host.js` 垫片重装，
     * 静态 `Notification.permission` 回落 `"default"`。而上游闸门是**先读属性**、
     * 读到 `!== "granted"` 就直接 `return`（闸门自身**不会**去调 `requestPermission`，
     * 那个 await 分支只在"曾经申请过"的内部状态下走）⇒ 重载后通知静默失效，
     * 直到下一次宿主主动推送。
     *
     * 修法：宿主在**每次页面加载完成**时按当前真值重推一次 `oc:notifyPerm`
     * （复用 P9 的事件通道，页面侧监听器一行未改）。
     */
    @Test
    fun hostRepushesNotifyPermOnEveryPageLoad() {
        val permission = permissionSrc

        // (1) 重推函数存在，且走 evaluateJs 通道派发同一个事件。
        assertTrue(
            "NotificationPermissionHost.kt 必须提供按宿主真值重推权限的入口 `pushNotificationPermission()`",
            permission.contains("fun pushNotificationPermission()"),
        )
        val pushAt = permission.indexOf("fun pushNotificationPermission()")
        assertTrue("未找到重推函数定义", pushAt >= 0)
        val pushBody = permission.substring(pushAt, minOf(pushAt + 700, permission.length))
        assertTrue(
            "重推必须复用 P9 的 `oc:notifyPerm` 事件名（页面侧监听器已按此名注册）",
            permission.contains("new CustomEvent('oc:notifyPerm'"),
        )
        assertTrue(
            "重推必须经 evaluateJs(...) 通道派发（内部 = evaluateJavascript + 判空 + runCatching）",
            permission.contains("evaluateJs("),
        )

        // (2) 真值必须来自宿主 compat checker，不能写死字符串。
        val stateAt = permission.indexOf("private fun notificationPermissionState()")
        assertTrue("未找到权限真值读取函数", stateAt >= 0)
        val stateBody = permission.substring(stateAt, permission.indexOf("fun pushNotificationPermission", stateAt))
        assertTrue(
            "权限真值必须读宿主 compat checker（ContextCompat.checkSelfPermission）",
            stateBody.contains("ContextCompat.checkSelfPermission("),
        )
        assertTrue(
            "权限真值必须查 POST_NOTIFICATIONS",
            stateBody.contains("Manifest.permission.POST_NOTIFICATIONS"),
        )
        assertTrue(
            "必须保留 pre-33 分支（API 33 之前没有运行时通知权限，视为 granted）",
            stateBody.contains("Build.VERSION_CODES.TIRAMISU"),
        )

        // (3) 🔴 核心：调用点必须落在页面就绪路径（onPageFinished → onWebViewPageReady）里。
        val src = activitySrc
        val client = webviewClientSrc
        assertTrue("未找到 onPageFinished（页面就绪回调）", client.contains("override fun onPageFinished(view: WebView, url: String)"))
        assertTrue("页面就绪事件必须转发给组合根", client.contains("onPageReady(view, url)"))
        val readyAt = src.indexOf("private fun onWebViewPageReady")
        assertTrue("未找到组合根页面就绪处理", readyAt >= 0)
        val pageReadyBody = src.substring(readyAt, minOf(readyAt + 900, src.length))
        assertTrue(
            "页面就绪处理必须调用通知权限重推 —— " +
                "P10 实测：重载后静态 permission 回落 \"default\"，闸门读到非 granted 直接 return，" +
                "不重推则通知静默失效",
            pageReadyBody.contains("pushNotificationPermission()"),
        )

        // (4) 只应有这一个调用点：多处派发 = 语义失控的入口。
        val callSites = Regex("""(?<!fun )pushNotificationPermission\(\)""").findAll(src).count()
        assertTrue(
            "`pushNotificationPermission()` 的调用点必须恰好 1 处（页面就绪路径），实际 $callSites 处",
            callSites == 1,
        )
    }
}