package com.xiufeigo.opencodeshell.nativeapp

import android.annotation.SuppressLint
import android.app.Activity
import android.content.Intent
import android.content.res.Configuration
import android.graphics.Color
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.view.Gravity
import android.view.Window
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import android.window.OnBackInvokedCallback
import android.window.OnBackInvokedDispatcher
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
import java.util.Locale

/**
 * Lightweight in-app WebView browser fallback used when Chrome Custom Tabs is unavailable.
 */
class InAppBrowserActivity : Activity() {

    private var webView: WebView? = null
    private var rootView: LinearLayout? = null
    private var headerView: LinearLayout? = null
    private var closeBtnView: Button? = null
    private var openExtBtnView: Button? = null
    private var titleView: TextView? = null
    private var progressBar: ProgressBar? = null
    private var initialUrl: String = ""
    private var backCallback: OnBackInvokedCallback? = null

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        requestWindowFeature(Window.FEATURE_NO_TITLE)

        val targetUrl = intent?.getStringExtra(EXTRA_URL)?.trim().orEmpty()
        initialUrl = targetUrl
        val parsed = Uri.parse(targetUrl)
        val scheme = parsed.scheme?.lowercase()
        if (scheme != "http" && scheme != "https") {
            finish()
            return
        }

        val dark = isDarkMode()
        val bg = if (dark) Color.parseColor("#111113") else Color.parseColor("#FAFAFA")
        val fg = if (dark) Color.parseColor("#F5F5F7") else Color.parseColor("#111113")
        val barBg = if (dark) Color.parseColor("#1C1C1F") else Color.parseColor("#F0F0F2")

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(bg)
            fitsSystemWindows = true
        }
        rootView = root

        val header = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setBackgroundColor(barBg)
            setPadding(24, 16, 24, 16)
        }
        headerView = header

        val zh = isChinese()
        val closeBtn = Button(this).apply {
            text = if (zh) "关闭" else "Close"
            setTextColor(fg)
            setBackgroundColor(Color.TRANSPARENT)
            setOnClickListener { finish() }
        }
        closeBtnView = closeBtn

        val title = TextView(this).apply {
            this.text = parsed.host ?: targetUrl
            setTextColor(fg)
            textSize = 15f
            isSingleLine = true
            setPadding(16, 0, 16, 0)
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }
        titleView = title

        val openExtBtn = Button(this).apply {
            text = if (zh) "浏览器" else "Browser"
            setTextColor(fg)
            setBackgroundColor(Color.TRANSPARENT)
            setOnClickListener {
                val live = webView?.url?.takeIf { it.startsWith("http://") || it.startsWith("https://") }
                    ?: initialUrl
                runCatching { startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(live))) }
            }
        }
        openExtBtnView = openExtBtn

        header.addView(closeBtn)
        header.addView(title)
        header.addView(openExtBtn)
        root.addView(header)

        val progress = ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal).apply {
            max = 100
        }
        progressBar = progress
        root.addView(
            progress,
            LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 6),
        )

        val wv = WebView(this).apply {
            settings.javaScriptEnabled = true
            settings.domStorageEnabled = true
            settings.allowFileAccess = false
            settings.allowContentAccess = false
            webViewClient = object : WebViewClient() {
                override fun shouldOverrideUrlLoading(
                    view: WebView?,
                    request: WebResourceRequest?,
                ): Boolean {
                    val u = request?.url ?: return true
                    val s = u.scheme?.lowercase()
                    return s != "http" && s != "https"
                }

                override fun onPageFinished(view: WebView?, url: String?) {
                    super.onPageFinished(view, url)
                    titleView?.text = view?.title?.takeIf { it.isNotBlank() } ?: url.orEmpty()
                }
            }
            webChromeClient = object : WebChromeClient() {
                override fun onProgressChanged(view: WebView?, newProgress: Int) {
                    progressBar?.progress = newProgress
                    progressBar?.visibility =
                        if (newProgress >= 100) android.view.View.GONE else android.view.View.VISIBLE
                }
            }
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                0,
                1f,
            )
        }
        webView = wv
        root.addView(wv)
        setContentView(root)
        SystemBars.apply(window, dark)
        if (Build.VERSION.SDK_INT >= 33) {
            val cb = OnBackInvokedCallback {
                val wv = webView
                if (wv != null && wv.canGoBack()) {
                    wv.goBack()
                } else {
                    finish()
                }
            }
            backCallback = cb
            onBackInvokedDispatcher.registerOnBackInvokedCallback(
                OnBackInvokedDispatcher.PRIORITY_DEFAULT,
                cb,
            )
        }
        wv.loadUrl(targetUrl)
    }

    private fun isChinese(): Boolean {
        val lang = if (Build.VERSION.SDK_INT >= 24) {
            resources.configuration.locales[0].language
        } else {
            Locale.getDefault().language
        }
        return lang.equals("zh", ignoreCase = true)
    }

    private fun isDarkMode(): Boolean =
        (resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        val dark = (newConfig.uiMode and Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES
        val bg = if (dark) Color.parseColor("#111113") else Color.parseColor("#FAFAFA")
        val fg = if (dark) Color.parseColor("#F5F5F7") else Color.parseColor("#111113")
        val barBg = if (dark) Color.parseColor("#1C1C1F") else Color.parseColor("#F0F0F2")
        rootView?.setBackgroundColor(bg)
        headerView?.setBackgroundColor(barBg)
        closeBtnView?.setTextColor(fg)
        titleView?.setTextColor(fg)
        openExtBtnView?.setTextColor(fg)
        SystemBars.apply(window, dark)
    }

    @Suppress("DEPRECATION")
    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        val wv = webView
        if (wv != null && wv.canGoBack()) {
            wv.goBack()
        } else {
            super.onBackPressed()
        }
    }

    override fun onDestroy() {
        if (Build.VERSION.SDK_INT >= 33) {
            backCallback?.let {
                onBackInvokedDispatcher.unregisterOnBackInvokedCallback(it)
            }
            backCallback = null
        }
        webView?.destroy()
        webView = null
        super.onDestroy()
    }

    companion object {
        const val EXTRA_URL = "browser_url"
    }
}
