package com.zhchmmx.idutmaterial.web

import android.annotation.SuppressLint
import android.app.DownloadManager
import android.app.Dialog
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.content.pm.ActivityInfo
import android.content.res.Configuration
import android.graphics.Color
import android.net.Uri
import android.os.Bundle
import android.os.Environment
import android.os.Message
import android.view.Gravity
import android.view.MenuItem
import android.view.View
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.DownloadListener
import android.webkit.JavascriptInterface
import android.webkit.URLUtil
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.OnBackPressedCallback
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsControllerCompat
import com.google.android.material.appbar.MaterialToolbar
import com.journeyapps.barcodescanner.ScanContract
import com.journeyapps.barcodescanner.ScanOptions
import com.google.android.material.button.MaterialButton
import com.zhchmmx.idutmaterial.R
import com.zhchmmx.idutmaterial.data.AuthManager
import com.zhchmmx.idutmaterial.data.LoginBus
import org.json.JSONObject

class WebActivity : ComponentActivity() {

    companion object {
        const val EXTRA_URL = "extra_url"
        const val EXTRA_TITLE = "extra_title"
        const val EXTRA_DESKTOP = "extra_desktop"
        const val EXTRA_WEISHAO = "extra_weishao"

        private const val MENU_REFRESH = 1
        private const val MENU_DESKTOP = 2
        private const val MENU_ROTATE = 3
        private const val MENU_FIT = 4
        private const val MENU_BROWSER = 5

        /**
         * 官方 i大工 在 WebView 默认 UA 后追加的标记（InnerBrowser.initWebView）。
         * 玉兰卡 H5 会检查这个标记，否则弹出“请使用微信客户端或i大工客户端进入”。
         */
        const val WEISHAO_UA_SUFFIX = " weishao(3.3.12.75026)"

        private const val DESKTOP_UA =
            "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 " +
                "(KHTML, like Gecko) Chrome/122.0.0.0 Safari/537.36"

        /**
         * 微信 H5 支付中间页会校验请求来源。这个值必须和学校在微信商户平台
         * 配置的 H5 支付域名一致；玉兰卡充值页面的域名就是 card.m.dlut.edu.cn。
         */
        private const val WECHAT_PAY_REFERER = "https://card.m.dlut.edu.cn/"
    }

    private lateinit var webView: WebView
    private lateinit var progressBar: ProgressBar
    private lateinit var toolbar: MaterialToolbar
    private lateinit var errorView: LinearLayout
    private lateinit var errorText: TextView

    private var desktopMode = false
    private var weishaoMode = false
    private var fitToScreen = true
    private var landscape = false
    private var jxglFallbackDone = false
    private var fileCallback: ValueCallback<Array<Uri>>? = null
    private var popupDialog: Dialog? = null
    private var pendingScanCommandId: String? = null
    private var pendingScanWebView: WebView? = null

    private val filePicker =
        registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
            val callback = fileCallback
            fileCallback = null
            callback?.onReceiveValue(
                WebChromeClient.FileChooserParams.parseResult(result.resultCode, result.data)
            )
        }

    private val scanLauncher =
        registerForActivityResult(ScanContract()) { result ->
            val commandId = pendingScanCommandId
            val target = pendingScanWebView
            pendingScanCommandId = null
            pendingScanWebView = null
            if (commandId.isNullOrBlank() || target == null) return@registerForActivityResult
            val contents = result.contents
            if (!contents.isNullOrBlank()) {
                val payload = JSONObject()
                    .put("resultStr", Uri.encode(contents))
                    // 原版扫码结果用的是 type=raw，并带 errMsg；
                    // 玉兰卡 H5 的回调会按原版字段判断。
                    .put("type", "raw")
                    .put("scanType", "qrCode")
                    .put("errMsg", "scanQRCode:ok")
                    .toString()
                dispatchWhistleCallback(target, commandId, "__onCommandSuccessCallback", payload)
            } else {
                dispatchWhistleCallback(
                    target,
                    commandId,
                    "__onCommandCancelCallback",
                    JSONObject().put("errMsg", "scanQRCode:cancel").toString()
                )
            }
        }

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val startUrl = intent.getStringExtra(EXTRA_URL) ?: return finish()
        val titleText = intent.getStringExtra(EXTRA_TITLE) ?: "网页"
        desktopMode = intent.getBooleanExtra(EXTRA_DESKTOP, false)
        weishaoMode = intent.getBooleanExtra(EXTRA_WEISHAO, false)
        fitToScreen = !desktopMode

        val surface = themeColor(com.google.android.material.R.attr.colorSurface)
        window.statusBarColor = surface
        window.navigationBarColor = surface
        WindowInsetsControllerCompat(window, window.decorView).apply {
            val night = (resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) ==
                Configuration.UI_MODE_NIGHT_YES
            isAppearanceLightStatusBars = !night
            isAppearanceLightNavigationBars = !night
        }
        WindowCompat.setDecorFitsSystemWindows(window, true)

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(surface)
        }

        toolbar = MaterialToolbar(this).apply {
            title = titleText
            setNavigationIcon(R.drawable.ic_arrow_back)
            navigationIcon?.setTint(themeColor(com.google.android.material.R.attr.colorOnSurface))
            navigationContentDescription = "返回"
            setNavigationOnClickListener { finish() }
            setOnMenuItemClickListener { item -> onMenuItemClicked(item) }
        }
        toolbar.menu.add(0, MENU_REFRESH, 0, "刷新").apply {
            setShowAsAction(MenuItem.SHOW_AS_ACTION_NEVER)
        }
        toolbar.menu.add(
            0, MENU_DESKTOP, 0, if (desktopMode) "手机版" else "桌面版"
        ).apply {
            setShowAsAction(MenuItem.SHOW_AS_ACTION_NEVER)
        }
        toolbar.menu.add(0, MENU_ROTATE, 0, "横屏").apply {
            setShowAsAction(MenuItem.SHOW_AS_ACTION_NEVER)
        }
        toolbar.menu.add(
            0, MENU_FIT, 0, if (fitToScreen) "原始大小" else "适应屏幕"
        ).apply {
            setShowAsAction(MenuItem.SHOW_AS_ACTION_NEVER)
        }
        toolbar.menu.add(0, MENU_BROWSER, 0, "在浏览器打开").apply {
            setShowAsAction(MenuItem.SHOW_AS_ACTION_NEVER)
        }

        progressBar = ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal).apply {
            max = 100
            progress = 0
            visibility = View.VISIBLE
        }

        webView = WebView(this).apply {
            setBackgroundColor(surface)
        }

        root.addView(
            toolbar,
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(56))
        )
        root.addView(
            progressBar,
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(3))
        )
        root.addView(
            webView,
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f)
        )

        createErrorView(surface)

        val container = FrameLayout(this).apply {
            addView(root, ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
            addView(errorView, ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
        }
        setContentView(container)

        AuthManager.injectSession(this)
        configureWebView(startUrl)
        setupBackHandling()

        if (desktopMode) {
            Toast.makeText(this, "这是电脑版页面，建议点右上角横屏后双指放大", Toast.LENGTH_LONG).show()
        }
    }

    private fun createErrorView(surface: Int) {
        errorText = TextView(this).apply {
            setTextColor(themeColor(com.google.android.material.R.attr.colorOnSurface))
            textSize = 14f
            gravity = Gravity.CENTER
        }
        val retry = MaterialButton(this).apply {
            text = "重试"
            setOnClickListener {
                hideError()
                webView.reload()
            }
        }
        val browser = MaterialButton(this).apply {
            text = "用浏览器打开"
            setOnClickListener {
                webView.url?.let { openExternally(Uri.parse(it)) }
            }
        }
        errorView = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            visibility = View.GONE
            setBackgroundColor(surface)
            setPadding(dp(32), dp(32), dp(32), dp(32))
            addView(
                errorText,
                LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
                )
            )
            addView(
                retry,
                LinearLayout.LayoutParams(dp(160), ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                    topMargin = dp(20)
                    gravity = Gravity.CENTER_HORIZONTAL
                }
            )
            addView(
                browser,
                LinearLayout.LayoutParams(dp(160), ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                    topMargin = dp(8)
                    gravity = Gravity.CENTER_HORIZONTAL
                }
            )
        }
    }

    private fun showError(message: String) {
        progressBar.visibility = View.GONE
        errorText.text = message
        errorView.visibility = View.VISIBLE
    }

    private fun hideError() {
        errorView.visibility = View.GONE
    }

    private fun configureWebView(startUrl: String) {
        // 电脑版页面默认按 100% 显示（可横向拖动），手机版页面默认缩放到屏幕宽度
        fitToScreen = !desktopMode
        val cookieManager = CookieManager.getInstance()
        cookieManager.setAcceptCookie(true)
        cookieManager.setAcceptThirdPartyCookies(webView, true)

        with(webView.settings) {
            javaScriptEnabled = true
            domStorageEnabled = true
            databaseEnabled = true
            javaScriptCanOpenWindowsAutomatically = true
            setSupportMultipleWindows(true)
            loadWithOverviewMode = fitToScreen
            useWideViewPort = true
            setSupportZoom(true)
            builtInZoomControls = true
            displayZoomControls = false
            textZoom = 100
            mixedContentMode = WebSettings.MIXED_CONTENT_ALWAYS_ALLOW
            cacheMode = WebSettings.LOAD_DEFAULT
            userAgentString = if (desktopMode) DESKTOP_UA else mobileUserAgent()
        }

        webView.webViewClient = object : WebViewClient() {
            override fun shouldOverrideUrlLoading(
                view: WebView,
                request: WebResourceRequest
            ): Boolean {
                if (keepWeChatPaymentInside(view, request)) return true
                return handleUrl(request.url)
            }

            override fun onPageStarted(view: WebView, url: String?, favicon: android.graphics.Bitmap?) {
                if (url != null && url.contains("ticket=ST-")) {
                    // CAS 认证成功、下发 service ticket：说明这一次登录已经过了
                    AuthManager.markLoggedIn(this@WebActivity)
                }
                if (url != null && url != "about:blank") {
                    hideError()
                }
            }

            override fun onPageFinished(view: WebView, url: String) {
                progressBar.visibility = View.GONE
                CookieManager.getInstance().flush()
                LoginBus.refresh(this@WebActivity)
            }

            override fun onReceivedError(
                view: WebView,
                request: WebResourceRequest,
                error: WebResourceError
            ) {
                if (!request.isForMainFrame) return
                showError("网页打不开，请检查网络后重试。")
            }

            override fun onReceivedHttpError(
                view: WebView,
                request: WebResourceRequest,
                response: WebResourceResponse
            ) {
                if (!request.isForMainFrame) return
                val code = response.statusCode
                if (code == 404 && request.url.host?.contains("jxgl") == true && !jxglFallbackDone) {
                    // 教务系统的深链接版本可能变化，404 时退回系统首页，避免白屏
                    jxglFallbackDone = true
                    view.loadUrl("http://jxgl.dlut.edu.cn/student/")
                    return
                }
                if (code >= 500) {
                    showError("学校服务器暂时不可用，请稍后重试。")
                }
            }
        }

        webView.webChromeClient = object : WebChromeClient() {
            override fun onProgressChanged(view: WebView, newProgress: Int) {
                progressBar.progress = newProgress
                progressBar.visibility = if (newProgress >= 100) View.GONE else View.VISIBLE
            }

            override fun onReceivedTitle(view: WebView, title: String?) {
                if (!title.isNullOrBlank()) toolbar.title = title
            }

            override fun onCreateWindow(
                view: WebView?,
                isDialog: Boolean,
                isUserGesture: Boolean,
                resultMsg: Message?
            ): Boolean {
                return createPopupWindow(resultMsg)
            }

            override fun onCloseWindow(window: WebView?) {
                popupDialog?.dismiss()
                popupDialog = null
            }

            override fun onShowFileChooser(
                webView: WebView?,
                callback: ValueCallback<Array<Uri>>?,
                fileChooserParams: FileChooserParams?
            ): Boolean {
                fileCallback?.onReceiveValue(null)
                fileCallback = null
                if (fileChooserParams == null || callback == null) return false
                return try {
                    fileCallback = callback
                    filePicker.launch(fileChooserParams.createIntent())
                    true
                } catch (e: ActivityNotFoundException) {
                    fileCallback = null
                    false
                }
            }
        }

        webView.setDownloadListener(DownloadListener { url, userAgent, contentDisposition, mimeType, _ ->
            startDownload(url, userAgent, contentDisposition, mimeType)
        })

        attachWhistleBridge(webView)
        webView.loadUrl(startUrl)
    }

    /**
     * 学校 H5 通过 whistle.js 调用原生能力；玉兰卡首页的“扫一扫”走的就是
     * JSNativeProxy.issueCommand(scanQRCode, ...)。官方 APK 自己注入这个桥，
     * 我们这里补齐扫码，其余未实现的能力明确返回失败，避免页面空白等待。
     */
    private fun attachWhistleBridge(target: WebView) {
        val bridge = WhistleBridge(target)
        // 官方 InnerBrowser 注册的是 __nativeWhistleProxy；whistle.js 还会读取
        // window.JSNativeProxy。两个名字都挂上，避免页面初始化时找不到桥。
        target.addJavascriptInterface(bridge, "__nativeWhistleProxy")
        target.addJavascriptInterface(bridge, "JSNativeProxy")
    }

    private inner class WhistleBridge(private val target: WebView) {
        @JavascriptInterface
        fun issueCommand(commandId: String?, apiName: String?, paras: String?) {
            if (commandId.isNullOrBlank() || apiName.isNullOrBlank()) return
            when (apiName) {
                "scanQRCode" -> launchScan(commandId, target)
                "getVersion" -> {
                    val payload = JSONObject().put("version", "3.3.12").toString()
                    dispatchWhistleCallback(target, commandId, "__onCommandSuccessCallback", payload)
                }
                else -> {
                    val payload = JSONObject()
                        .put("message", "当前版本暂不支持这个网页能力")
                        .toString()
                    dispatchWhistleCallback(target, commandId, "__onCommandFailCallback", payload)
                }
            }
        }

        @JavascriptInterface
        fun configApp(config: String?): Boolean {
            // 官方 BrowserProxy.configApp 返回 true；whistle.js 的 __onReady
            // 会拿这个返回值判断容器是否可用，返回 void 会让页面走 onError。
            return true
        }

        @JavascriptInterface
        fun debugOut(message: String?) {
            // 不把网页调试信息写进用户界面。
        }
    }

    private fun launchScan(commandId: String, target: WebView) {
        runOnUiThread {
            if (isFinishing || isDestroyed) {
                dispatchWhistleCallback(
                    target,
                    commandId,
                    "__onCommandFailCallback",
                    JSONObject().put("message", "当前页面已关闭").toString()
                )
                return@runOnUiThread
            }
            pendingScanCommandId?.let { old ->
                dispatchWhistleCallback(
                    target,
                    old,
                    "__onCommandFailCallback",
                    JSONObject().put("message", "已有扫码任务").toString()
                )
            }
            pendingScanCommandId = commandId
            pendingScanWebView = target
            val options = ScanOptions().apply {
                setDesiredBarcodeFormats(ScanOptions.ALL_CODE_TYPES)
                setPrompt("请将二维码或条形码放入取景框内")
                setBeepEnabled(false)
                setOrientationLocked(false)
                setBarcodeImageEnabled(false)
                setCaptureActivity(PortraitCaptureActivity::class.java)
            }
            try {
                scanLauncher.launch(options)
            } catch (_: Exception) {
                pendingScanCommandId = null
                pendingScanWebView = null
                dispatchWhistleCallback(
                    target,
                    commandId,
                    "__onCommandFailCallback",
                    JSONObject().put("message", "相机暂时打不开").toString()
                )
            }
        }
    }

    private fun dispatchWhistleCallback(
        target: WebView,
        commandId: String,
        method: String,
        payload: String
    ) {
        target.post {
            val script = "if(window.Whistle&&Whistle.$method){" +
                "Whistle.$method(${JSONObject.quote(commandId)},${JSONObject.quote(payload)});" +
                "}"
            target.evaluateJavascript(script, null)
        }
    }

    /**
     * 教务、选课这类系统大量使用 window.open。上一版把多窗口关掉了，
     * 点击“我的课表”“选课”没有任何反应，这也是“应用不能用”的一个直接原因。
     */
    private fun createPopupWindow(resultMsg: Message?): Boolean {
        val popupWebView = WebView(this)
        with(popupWebView.settings) {
            javaScriptEnabled = true
            domStorageEnabled = true
            javaScriptCanOpenWindowsAutomatically = true
            setSupportMultipleWindows(true)
            loadWithOverviewMode = true
            useWideViewPort = true
            setSupportZoom(true)
            builtInZoomControls = true
            displayZoomControls = false
            mixedContentMode = WebSettings.MIXED_CONTENT_ALWAYS_ALLOW
            userAgentString = if (desktopMode) DESKTOP_UA else mobileUserAgent()
        }
        CookieManager.getInstance().setAcceptThirdPartyCookies(popupWebView, true)

        val dialog = Dialog(this)
        dialog.setContentView(popupWebView)

        attachWhistleBridge(popupWebView)
        popupWebView.webViewClient = object : WebViewClient() {
            override fun shouldOverrideUrlLoading(
                view: WebView,
                request: WebResourceRequest
            ): Boolean {
                if (keepWeChatPaymentInside(view, request)) return true
                val url = request.url
                if (url.scheme == "http" || url.scheme == "https") return false
                return handleUrl(url)
            }
        }
        popupWebView.webChromeClient = object : WebChromeClient() {
            override fun onCloseWindow(window: WebView?) {
                dialog.dismiss()
            }
        }

        dialog.setOnDismissListener {
            try {
                popupWebView.loadUrl("about:blank")
                popupWebView.destroy()
            } catch (_: Exception) {
            }
            popupDialog = null
        }

        (resultMsg?.obj as? WebView.WebViewTransport)?.webView = popupWebView
        resultMsg?.sendToTarget()

        popupDialog = dialog
        dialog.show()
        dialog.window?.setLayout(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.MATCH_PARENT
        )
        return true
    }

    private fun mobileUserAgent(): String {
        val raw = WebSettings.getDefaultUserAgent(this).trim()
        if (weishaoMode) {
            // 和官方 i大工 一样保留 WebView 默认 UA，再追加 weishao 标记。
            return raw + WEISHAO_UA_SUFFIX
        }
        return raw
            .replace("; wv", "")
            .replace(Regex(" Version/\\d+\\.\\d+"), "")
            .trim()
    }

    private fun handleUrl(uri: Uri): Boolean {
        return when (uri.scheme?.lowercase()) {
            "http", "https" -> {
                val host = uri.host ?: ""
                if (host.endsWith("dlut.edu.cn") || isWeChatPaymentHost(host)) {
                    false
                } else {
                    openExternally(uri)
                    true
                }
            }

            "intent" -> {
                try {
                    val intent = Intent.parseUri(uri.toString(), Intent.URI_INTENT_SCHEME)
                    startActivity(intent)
                } catch (e: Exception) {
                    Toast.makeText(this, "没有可打开该链接的应用", Toast.LENGTH_SHORT).show()
                }
                true
            }

            "tel", "mailto", "sms", "alipays", "weixin", "mqq" -> {
                try {
                    startActivity(Intent(Intent.ACTION_VIEW, uri))
                } catch (e: Exception) {
                    Toast.makeText(this, "没有可打开该链接的应用", Toast.LENGTH_SHORT).show()
                }
                true
            }

            else -> false
        }
    }

    /**
     * 微信 H5 支付的中间页必须留在当前 WebView 里，否则交给系统浏览器后
     * 请求没有玉兰卡页面的 Referer，微信会直接报“商家参数设置有误”。
     * 官方 iDUT 也是把 http/https 支付页留在内置浏览器，只有 weixin:// 才交给微信。
     */
    private fun keepWeChatPaymentInside(view: WebView, request: WebResourceRequest): Boolean {
        val host = request.url.host?.lowercase() ?: return false
        if (!request.isForMainFrame || !isWeChatPaymentHost(host)) return false
        if (!request.method.equals("GET", ignoreCase = true)) return false
        view.loadUrl(
            request.url.toString(),
            mapOf("Referer" to WECHAT_PAY_REFERER)
        )
        return true
    }

    private fun isWeChatPaymentHost(host: String): Boolean {
        val lower = host.lowercase()
        return lower == "wx.tenpay.com" ||
            lower == "pay.weixin.qq.com" ||
            lower.endsWith(".tenpay.com")
    }

    private fun openExternally(uri: Uri) {
        try {
            startActivity(Intent(Intent.ACTION_VIEW, uri))
        } catch (e: ActivityNotFoundException) {
            Toast.makeText(this, "没有可打开该链接的浏览器", Toast.LENGTH_SHORT).show()
        }
    }

    private fun startDownload(
        url: String,
        userAgent: String?,
        contentDisposition: String?,
        mimeType: String?
    ) {
        try {
            val request = DownloadManager.Request(Uri.parse(url)).apply {
                setMimeType(mimeType)
                addRequestHeader("User-Agent", userAgent)
                CookieManager.getInstance().getCookie(url)?.let {
                    addRequestHeader("Cookie", it)
                }
                val fileName = URLUtil.guessFileName(url, contentDisposition, mimeType)
                setTitle(fileName)
                setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED)
                setDestinationInExternalPublicDir(Environment.DIRECTORY_DOWNLOADS, fileName)
            }
            (getSystemService(Context.DOWNLOAD_SERVICE) as DownloadManager).enqueue(request)
            Toast.makeText(this, "已开始下载", Toast.LENGTH_SHORT).show()
        } catch (e: Exception) {
            Toast.makeText(this, "下载失败：${e.message}", Toast.LENGTH_SHORT).show()
        }
    }

    private fun onMenuItemClicked(item: MenuItem): Boolean {
        return when (item.itemId) {
            MENU_REFRESH -> {
                hideError()
                webView.reload()
                true
            }

            MENU_DESKTOP -> {
                desktopMode = !desktopMode
                item.title = if (desktopMode) "手机版" else "桌面版"
                webView.settings.userAgentString =
                    if (desktopMode) DESKTOP_UA else mobileUserAgent()
                webView.reload()
                true
            }

            MENU_ROTATE -> {
                landscape = !landscape
                item.title = if (landscape) "竖屏" else "横屏"
                requestedOrientation = if (landscape) {
                    ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE
                } else {
                    ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
                }
                true
            }

            MENU_FIT -> {
                fitToScreen = !fitToScreen
                item.title = if (fitToScreen) "原始大小" else "适应屏幕"
                webView.settings.loadWithOverviewMode = fitToScreen
                webView.reload()
                true
            }

            MENU_BROWSER -> {
                webView.url?.let { openExternally(Uri.parse(it)) }
                true
            }

            else -> false
        }
    }

    private fun setupBackHandling() {
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                if (webView.canGoBack()) {
                    webView.goBack()
                } else {
                    isEnabled = false
                    onBackPressedDispatcher.onBackPressed()
                }
            }
        })
    }

    override fun onPause() {
        super.onPause()
        CookieManager.getInstance().flush()
        webView.onPause()
    }

    override fun onResume() {
        super.onResume()
        webView.onResume()
        LoginBus.refresh(this)
    }

    override fun onDestroy() {
        popupDialog?.dismiss()
        try {
            webView.stopLoading()
            webView.destroy()
        } catch (_: Exception) {
        }
        super.onDestroy()
    }

    private fun dp(value: Int): Int =
        (value * resources.displayMetrics.density).toInt()

    private fun themeColor(attrRes: Int): Int {
        val typed = obtainStyledAttributes(intArrayOf(attrRes))
        val color = typed.getColor(0, Color.WHITE)
        typed.recycle()
        return color
    }
}
