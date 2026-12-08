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
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.os.Message
import android.os.Vibrator
import android.os.VibratorManager
import android.view.Gravity
import android.view.MenuItem
import android.view.View
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.DownloadListener
import android.webkit.JavascriptInterface
import android.webkit.URLUtil
import android.webkit.ValueCallback
import android.webkit.GeolocationPermissions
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
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsControllerCompat
import com.google.android.material.appbar.MaterialToolbar
import com.google.android.material.button.MaterialButton
import com.zhchmmx.idutmaterial.R
import com.zhchmmx.idutmaterial.VirtualCardActivity
import com.zhchmmx.idutmaterial.data.AuthManager
import com.zhchmmx.idutmaterial.data.Diagnosable
import com.zhchmmx.idutmaterial.data.Diagnostics
import com.zhchmmx.idutmaterial.data.SessionRefresher
import com.zhchmmx.idutmaterial.data.SportsPlatform
import com.zhchmmx.idutmaterial.data.LoginBus
import com.zhchmmx.idutmaterial.data.WhistleHttp
import org.json.JSONObject
import java.net.URLEncoder

class WebActivity : ComponentActivity(), Diagnosable {

    private var diagLastError = "无"
    private var diagExternal = "无"
    private var diagLoads = 0

    companion object {
        const val EXTRA_URL = "extra_url"
        const val EXTRA_TITLE = "extra_title"
        const val EXTRA_DESKTOP = "extra_desktop"
        const val EXTRA_WEISHAO = "extra_weishao"
        /** 先走 OAuth 建立会话，落地卡系统后再自动跳转的最终地址。 */
        const val EXTRA_THEN_URL = "extra_then_url"
        /** 在落地页里找真实入口链接用的关键字，如 openCardPayNew。 */
        const val EXTRA_THEN_MATCH = "extra_then_match"

        private const val MENU_REFRESH = 1
        private const val MENU_DESKTOP = 2
        private const val MENU_ROTATE = 3
        private const val MENU_FIT = 4
        private const val MENU_BROWSER = 5
        private const val MENU_WEBVPN = 6

        /**
         * 官方 i大工 在 WebView 默认 UA 后追加的标记（InnerBrowser.initWebView）。
         * 玉兰卡 H5 会检查这个标记，否则弹出“请使用微信客户端或i大工客户端进入”。
         */
        const val WEISHAO_UA_SUFFIX = " weishao(3.3.12.75026)"

        /** 对 H5 汇报的容器版本，和官方 i大工 一致。 */
        private const val CONTAINER_VERSION = "3.3.12"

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
    /** 用户选了「用 WebVPN 打开」但还没登录网关时，登录完成后要打开的地址。 */
    private var pendingWebVpnUrl: String? = null
    private var thenUrl: String? = null
    private var thenMatch: String? = null
    private var thenAttempts = 0
    private var thenNavigated = false
    private var fileCallback: ValueCallback<Array<Uri>>? = null
    private var popupDialog: Dialog? = null
    private var pendingScanCommandId: String? = null
    private var pendingScanWebView: WebView? = null
    private val geoPermission = WebGeoPermission(this)
    private var geoInjectCount = 0

    private val filePicker =
        registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
            val callback = fileCallback
            fileCallback = null
            callback?.onReceiveValue(
                WebChromeClient.FileChooserParams.parseResult(result.resultCode, result.data)
            )
        }

    private val scanLauncher =
        registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
            val commandId = pendingScanCommandId
            val target = pendingScanWebView
            pendingScanCommandId = null
            pendingScanWebView = null
            if (commandId.isNullOrBlank() || target == null) return@registerForActivityResult
            val contents = if (result.resultCode == RESULT_OK) {
                result.data?.getStringExtra(ScanActivity.EXTRA_RESULT)
            } else {
                null
            }
            if (!contents.isNullOrBlank()) {
                // 官方 ScanQRCodeCommand 对扫码结果的处理：先把换行、制表符和反斜杠
                // 手动转义，再整体做一次 URLEncoder.encode。H5 收到后按原样解一次，
                // 这里的顺序不能换成 Uri.encode，否则带换行/特殊字符的码会解析失败。
                val escaped = contents
                    .replace("\n", "\\n")
                    .replace("\r", "\\r")
                    .replace("\t", "\\t")
                    .replace("\\", "%5c")
                val payload = JSONObject()
                    .put("resultStr", URLEncoder.encode(escaped, "UTF-8"))
                    // 原版扫码结果用的是 type=raw，并带 errMsg；
                    // 玉兰卡 H5 的回调会按原版字段判断。
                    .put("type", "raw")
                    .put("scanType", "qrCode")
                    .put("errMsg", "scanQRCode:ok")
                    .toString()
                // 原生侧先给一次明确反馈：系统自带的扫码页只有“滴”一声，
                // 玉兰卡这种入口很容易让人以为没扫上。
                notifyScanSucceeded()
                dispatchWhistleCallback(target, commandId, "__onCommandSuccessCallback", payload)
                // 官方扫码枪模式走的是 __onScanCallback，部分 H5 只监听这个回调，
                // 多调一次不影响正常页面（未定义时会被 JSON 里的判断挡掉）。
                target.post {
                    target.evaluateJavascript(
                        "if(window.Whistle&&Whistle.__onScanCallback){Whistle.__onScanCallback(${JSONObject.quote(payload)});}",
                        null
                    )
                }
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
        thenUrl = intent.getStringExtra(EXTRA_THEN_URL)?.takeIf { it.isNotBlank() }
        thenMatch = intent.getStringExtra(EXTRA_THEN_MATCH)?.takeIf { it.isNotBlank() }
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
        toolbar.menu.add(0, MENU_WEBVPN, 0, "将此网页用 WebVPN 打开").apply {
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

        setupBackHandling()
        // 官方 InnerBrowser.loadPage：等 CAS 换票和 skey 续期都回来再加载首屏，
        // 避免 WebView 拿着已被换掉的旧票去 CAS。最多等 3 秒，网络慢也不卡页面。
        lifecycleScope.launch {
            withTimeoutOrNull(3_000) {
                runCatching { SessionRefresher.ensure(this@WebActivity) }
                runCatching { SessionRefresher.ensureSkey(this@WebActivity) }
            }
            AuthManager.injectSession(this@WebActivity)
            configureWebView(startUrl)
        }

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

        if (MapGeoScope.appliesTo(startUrl)) {
            webView.addJavascriptInterface(
                MapGeoBridge(
                    activity = this,
                    ensurePermission = { callback -> geoPermission.ensure(callback) },
                    evaluate = { script -> webView.post { webView.evaluateJavascript(script, null) } }
                ),
                "IdutGeo"
            )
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
                    diagLoads += 1
                    hideError()
                }
                if (MapGeoScope.appliesTo(url)) {
                    geoInjectCount = 1
                    view.evaluateJavascript(MapGeoScope.SCRIPT, null)
                }
            }

            override fun onPageFinished(view: WebView, url: String) {
                progressBar.visibility = View.GONE
                CookieManager.getInstance().flush()
                LoginBus.refresh(this@WebActivity)
                // 官方 InnerBrowser 在每个页面加载完成后都会通知 whistle.js：
                //   Whistle.__onReady();
                // 玉兰卡 H5 的命令回调和页面初始化都挂在这个 ready 之后，
                // 不调用的话页面能发起 issueCommand，但回调回来时找不到处理函数，
                // 表现就是“扫上了却没有任何反应”。
                markWhistleReady(view)
                if (MapGeoScope.appliesTo(url)) {
                    view.evaluateJavascript(MapGeoScope.SCRIPT, null)
                }
                // WebVPN 登录完成：从 CAS 回到网关自己的页面（不再是登录页）时，
                // 打开用户之前选择「用 WebVPN 打开」的目标地址。
                val pending = pendingWebVpnUrl
                if (pending != null &&
                    url.startsWith(SportsPlatform.WEBVPN_ORIGIN) &&
                    !url.contains("webvpn.dlut.edu.cn/login") &&
                    !url.contains("/cas/login") &&
                    !url.contains("sso.dlut.edu.cn")
                ) {
                    pendingWebVpnUrl = null
                    view.loadUrl(pending)
                }
                maybeJumpToCardTarget(view, url)
            }

            override fun onReceivedError(
                view: WebView,
                request: WebResourceRequest,
                error: WebResourceError
            ) {
                if (!request.isForMainFrame) return
                diagLastError = "网络错误 ${error.errorCode} ${Diagnostics.safeUrl(request.url.toString())}"
                Diagnostics.log(this@WebActivity, "网页打不开 ${error.errorCode} ${request.url.host}")
                showError("网页打不开，请检查网络后重试。")
            }

            override fun onReceivedHttpError(
                view: WebView,
                request: WebResourceRequest,
                response: WebResourceResponse
            ) {
                if (!request.isForMainFrame) return
                val code = response.statusCode
                diagLastError = "HTTP $code ${Diagnostics.safeUrl(request.url.toString())}"
                Diagnostics.log(this@WebActivity, "HTTP $code ${request.url.host}${request.url.path}")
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
                // 页面开始解析时再补一次，避免 onPageStarted 那次被新文档吞掉。
                if (newProgress in 1..99 && geoInjectCount in 1..2 && MapGeoScope.appliesTo(view.url)) {
                    geoInjectCount += 1
                    view.evaluateJavascript(MapGeoScope.SCRIPT, null)
                }
            }

            override fun onReceivedTitle(view: WebView, title: String?) {
                if (!title.isNullOrBlank()) toolbar.title = title
            }

            override fun onGeolocationPermissionsShowPrompt(
                origin: String?,
                callback: GeolocationPermissions.Callback?
            ) {
                geoPermission.request(origin, callback)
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

        private val supportedApis = setOf(
            "scanQRCode",
            "checkJsApi",
            "notifyUser",
            "httpRequestData",
            "startNativePage",
            "getVersion",
            "getNetworkType",
            "getDeviceId",
            "setOrientation",
            "closeWindow"
        )

        @JavascriptInterface
        fun issueCommand(commandId: String?, apiName: String?, paras: String?) {
            if (commandId.isNullOrBlank() || apiName.isNullOrBlank()) return
            val params = try {
                JSONObject(paras.orEmpty().ifBlank { "{}" })
            } catch (_: Exception) {
                JSONObject()
            }
            when (apiName) {
                "scanQRCode" -> launchScan(commandId, target)

                "getVersion" -> success(
                    commandId,
                    JSONObject()
                        // 官方 GetVersionCommand 的字段名是 whistle_version，
                        // 玉兰卡 H5 会按这个字段判断容器版本。
                        .put("whistle_version", CONTAINER_VERSION)
                        .put("version", CONTAINER_VERSION)
                )

                "checkJsApi" -> {
                    val result = JSONObject()
                    val names = mutableListOf<String>()
                    val list = params.optJSONArray("jsApiList")
                    if (list != null) {
                        for (i in 0 until list.length()) {
                            names.add(list.optString(i))
                        }
                    } else {
                        // 兼容 "scanQRCode,notifyUser" 这种逗号分隔写法。
                        params.optString("jsApiList")
                            .split(',')
                            .map { it.trim() }
                            .filter { it.isNotBlank() }
                            .forEach { names.add(it) }
                    }
                    names.forEach { name -> result.put(name, name in supportedApis) }
                    success(commandId, JSONObject().put("checkResult", result))
                }

                "notifyUser" -> {
                    val toast = params.optString("toast")
                    if (toast.isNotBlank()) {
                        runOnUiThread {
                            Toast.makeText(this@WebActivity, toast, Toast.LENGTH_SHORT).show()
                        }
                    }
                    if (params.optBoolean("vibrate", false)) vibrate(40)
                    success(commandId, JSONObject())
                }

                "httpRequestData" -> handleHttpRequest(commandId, params)

                "startNativePage" -> {
                    val pageName = params.optString("pageName")
                    val activity = params.optString("activity")
                    val wantsCard = pageName == "schoolCard" ||
                        activity.contains("MyCardActivity", ignoreCase = true)
                    if (wantsCard) {
                        runOnUiThread {
                            startActivity(
                                Intent(this@WebActivity, VirtualCardActivity::class.java)
                            )
                        }
                        success(commandId, JSONObject())
                    } else {
                        fail(commandId, "当前版本暂不支持打开这个原生页面")
                    }
                }

                "closeWindow" -> {
                    runOnUiThread {
                        val dialog = popupDialog
                        if (dialog != null && dialog.isShowing) {
                            dialog.dismiss()
                            popupDialog = null
                        } else if (!isFinishing) {
                            finish()
                        }
                    }
                    success(commandId, JSONObject())
                }

                "getNetworkType" -> success(
                    commandId,
                    JSONObject().put("networkType", currentNetworkType())
                )

                "getDeviceId" -> {
                    val id = try {
                        android.provider.Settings.Secure.getString(
                            contentResolver,
                            android.provider.Settings.Secure.ANDROID_ID
                        ).orEmpty()
                    } catch (_: Exception) {
                        ""
                    }
                    success(
                        commandId,
                        JSONObject().put("deviceId", id).put("whistleId", id)
                    )
                }

                "setOrientation" -> {
                    val orientation = when (params.optInt("toOrientation", 0)) {
                        1 -> ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
                        2 -> ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE
                        3 -> ActivityInfo.SCREEN_ORIENTATION_REVERSE_LANDSCAPE
                        4 -> ActivityInfo.SCREEN_ORIENTATION_SENSOR
                        else -> ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
                    }
                    runOnUiThread { requestedOrientation = orientation }
                    success(commandId, JSONObject())
                }

                else -> fail(commandId, "当前版本暂不支持这个网页能力")
            }
        }

        private fun success(commandId: String, payload: JSONObject) {
            dispatchWhistleCallback(
                target,
                commandId,
                "__onCommandSuccessCallback",
                payload.toString()
            )
        }

        private fun fail(commandId: String, message: String) {
            dispatchWhistleCallback(
                target,
                commandId,
                "__onCommandFailCallback",
                JSONObject().put("message", message).toString()
            )
        }

        /**
         * 学校 H5 需要带官方签名调 whistlenew 接口时走这里。
         * 回调里的 responseData 和官方 HttpRequestDataCommand 一样做了两次
         * URLEncoder（内层把 + 换成 %20），H5 侧会 decode 两次。
         */
        private fun handleHttpRequest(commandId: String, params: JSONObject) {
            val requestUrl = params.optString("requestUrl")
            if (requestUrl.isBlank()) {
                fail(commandId, "requestUrl not found")
                return
            }
            val method = if (params.optString("methodName").equals("POST", true)) "POST" else "GET"
            val requestParams = linkedMapOf<String, String>()
            params.optJSONObject("requestParams")?.let { obj ->
                obj.keys().forEach { key ->
                    requestParams[key] = obj.optString(key)
                }
            }
            val headers = mutableMapOf<String, String>()
            params.optJSONObject("headers")?.let { obj ->
                obj.keys().forEach { key ->
                    headers[key] = obj.optString(key)
                }
            }
            Thread {
                val response = WhistleHttp.call(
                    this@WebActivity,
                    requestUrl,
                    requestParams,
                    method = method,
                    headers = headers
                )
                if (response.code !in 200..299) {
                    fail(commandId, "HTTP ${response.code}")
                    return@Thread
                }
                val encoded = try {
                    val once = URLEncoder.encode(response.body, "UTF-8").replace("+", "%20")
                    URLEncoder.encode(once, "UTF-8")
                } catch (_: Exception) {
                    ""
                }
                success(commandId, JSONObject().put("responseData", encoded))
            }.start()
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
            // 取景页用 CameraX + ML Kit：屏幕上的码、带反光的码、偏小的码，
            // 命中率比 ZXing 那套暴力解码高得多。
            try {
                scanLauncher.launch(Intent(this@WebActivity, ScanActivity::class.java))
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
            try {
                val script = "if(window.Whistle&&Whistle.$method){" +
                    "Whistle.$method(${JSONObject.quote(commandId)},${JSONObject.quote(payload)});" +
                    "}"
                target.evaluateJavascript(script, null)
            } catch (_: Exception) {
                // 页面已经关闭时忽略，避免回调把 App 带崩。
            }
        }
    }

    /** 通知 whistle.js：原生容器已经就绪。和官方 InnerBrowser.onPageFinished 一致。 */
    private fun markWhistleReady(view: WebView) {
        view.post {
            try {
                view.evaluateJavascript(
                    "if(window.Whistle&&Whistle.__onReady){Whistle.__onReady();}",
                    null
                )
            } catch (_: Exception) {
                // 页面已销毁时忽略。
            }
        }
    }

    /** 扫码成功时给一个不依赖网页实现的反馈，避免“扫上了却什么都没发生”。 */
    private fun notifyScanSucceeded() {
        try {
            Toast.makeText(this, "扫描成功", Toast.LENGTH_SHORT).show()
        } catch (_: Exception) {
            // 页面可能正在退出，Toast 失败不影响回调。
        }
        vibrate(60)
    }

    private fun vibrate(millis: Long) {
        try {
            val vibrator = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                (getSystemService(Context.VIBRATOR_SERVICE) as? VibratorManager)?.defaultVibrator
            } else {
                @Suppress("DEPRECATION")
                getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
            }
            vibrator?.vibrate(millis)
        } catch (_: Exception) {
            // 没有马达或权限被限制时忽略。
        }
    }

    private fun currentNetworkType(): String {
        return try {
            val manager = getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
            val capabilities = manager.getNetworkCapabilities(manager.activeNetwork)
                ?: return "none"
            when {
                capabilities.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) -> "wifi"
                capabilities.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) -> "4G"
                capabilities.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) -> "ethernet"
                else -> "unknown"
            }
        } catch (_: Exception) {
            "unknown"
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

            override fun onPageFinished(view: WebView, url: String) {
                markWhistleReady(view)
            }
        }
        popupWebView.webChromeClient = object : WebChromeClient() {
            override fun onGeolocationPermissionsShowPrompt(
                origin: String?,
                callback: GeolocationPermissions.Callback?
            ) {
                geoPermission.request(origin, callback)
            }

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
            // 官方 InnerBrowser：http / https / ftp 全部留在内置浏览器，
            // 否则 CAS 回跳到非学校域名时会带着票被丢到外部浏览器，外部没有登录态。
            "http", "https", "ftp" -> false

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

    override fun diagBlock(): String = buildString {
        appendLine("当前地址：${Diagnostics.safeUrl(webView.url)}")
        appendLine("起始地址：${Diagnostics.safeUrl(intent.getStringExtra(EXTRA_URL))}")
        appendLine("页面跳转次数：$diagLoads")
        appendLine("最近错误：$diagLastError")
        appendLine("外跳：$diagExternal")
        append("模式：${if (weishaoMode) "weishao" else "普通"}${if (desktopMode) " 桌面UA" else ""}")
    }

    private fun openExternally(uri: Uri) {
        diagExternal = "${uri.scheme}://${uri.host}"
        Diagnostics.log(this, "外跳 $diagExternal")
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

            MENU_WEBVPN -> {
                openViaWebVpn()
                true
            }

            else -> false
        }
    }

    /**
     * 把当前页面换成学校 WebVPN（网瑞达 wengine）地址重新打开，由用户自己决定。
     * 没有网关登录态时先去 CAS 登录，登录完成回到网关页后再打开目标地址。
     */
    private fun openViaWebVpn() {
        val current = webView.url
        if (current.isNullOrBlank() ||
            !(current.startsWith("http://") || current.startsWith("https://"))
        ) {
            Toast.makeText(this, "当前页面不支持 WebVPN", Toast.LENGTH_SHORT).show()
            return
        }
        if (SportsPlatform.isWebVpn(current)) {
            Toast.makeText(this, "当前已经在 WebVPN 中打开", Toast.LENGTH_SHORT).show()
            return
        }
        val wrapped = SportsPlatform.wrap(current)
        if (wrapped == current) {
            Toast.makeText(this, "这个地址无法转换成 WebVPN 地址", Toast.LENGTH_SHORT).show()
            return
        }
        hideError()
        val hasTicket = CookieManager.getInstance().getCookie(SportsPlatform.WEBVPN_ORIGIN)
            ?.split(';')
            ?.any {
                val cookie = it.trim()
                cookie.startsWith("wengine_vpn_ticket=") &&
                    cookie.length > "wengine_vpn_ticket=".length
            } == true
        if (hasTicket) {
            webView.loadUrl(wrapped)
        } else {
            pendingWebVpnUrl = wrapped
            Toast.makeText(this, "先登录校园网关，登录后自动打开", Toast.LENGTH_SHORT).show()
            webView.loadUrl(SportsPlatform.WEBVPN_LOGIN)
        }
    }

    /**
     * 玉兰卡充值 / 交易流水这类内页不接受裸访问：必须先经 OAuth 在卡系统建立会话。
     * 这里等 OAuth 落地到 card.m.dlut.edu.cn 的页面后，先在页面里找带真实参数的
     * 入口链接（id / openid 由服务端填好），找到就跳真实链接；找了几轮还没有，
     * 再退回调用方给的兜底地址。
     */
    private fun maybeJumpToCardTarget(view: WebView, url: String) {
        if (thenUrl == null || thenNavigated) return
        val host = Uri.parse(url).host ?: return
        if (host != "card.m.dlut.edu.cn" || url.contains("errorPage")) return
        pollCardTarget(view)
    }

    private fun pollCardTarget(view: WebView) {
        val target = thenUrl ?: return
        if (thenNavigated) return
        // 用户自己已经离开卡系统（比如去登录页了）就不再自动跳，避免把人拽回来。
        val currentHost = Uri.parse(webView.url.orEmpty()).host
        if (currentHost != null && currentHost != "card.m.dlut.edu.cn") {
            thenNavigated = true
            return
        }
        if (thenAttempts >= 8) {
            thenNavigated = true
            view.loadUrl(target)
            return
        }
        thenAttempts += 1
        val match = thenMatch.orEmpty()
        val script = """
            (function(){
              try {
                var a = document.querySelector('a[href*="$match"]');
                if (a && a.href) return a.href;
                var html = document.documentElement.innerHTML.replace(/&amp;/g, '&');
                var m = html.match(/[^"'\s<>]*$match[^"'\s<>]*/);
                if (m && m[0]) return new URL(m[0], location.href).href;
              } catch (e) {}
              return "";
            })();
        """.trimIndent()
        view.evaluateJavascript(script) { raw ->
            if (thenNavigated) return@evaluateJavascript
            val value = raw?.trim()?.trim('"').orEmpty()
            if (value.startsWith("http")) {
                thenNavigated = true
                webView.loadUrl(value)
            } else {
                view.postDelayed({ pollCardTarget(view) }, 700)
            }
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
