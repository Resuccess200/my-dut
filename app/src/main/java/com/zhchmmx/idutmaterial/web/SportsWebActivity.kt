package com.zhchmmx.idutmaterial.web

import android.annotation.SuppressLint
import android.content.Intent
import android.content.res.Configuration
import android.graphics.Color
import android.net.Uri
import android.util.Base64
import android.os.Bundle
import android.view.Gravity
import android.view.MenuItem
import android.view.View
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
import androidx.activity.ComponentActivity
import androidx.activity.OnBackPressedCallback
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.lifecycleScope
import com.google.android.material.appbar.MaterialToolbar
import com.zhchmmx.idutmaterial.R
import com.zhchmmx.idutmaterial.data.AuthManager
import com.zhchmmx.idutmaterial.data.Diagnosable
import com.zhchmmx.idutmaterial.data.Diagnostics
import com.zhchmmx.idutmaterial.data.SessionRefresher
import com.zhchmmx.idutmaterial.data.LoginBus
import com.zhchmmx.idutmaterial.data.SchoolAppEntry
import com.zhchmmx.idutmaterial.data.SchoolAppRepository
import com.zhchmmx.idutmaterial.data.SportsPlatform
import com.zhchmmx.idutmaterial.data.SportsSessionStore
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONObject
import org.json.JSONTokener

/**
 * 体育平台专用 WebView：
 * 1. 先尝试校内直连 http://202.118.65.138:8081；
 * 2. 直连失败时自动切到学校 WebVPN，先完成 WebVPN/CAS 登录，再进入平台；
 * 3. 登录模式会从平台 localStorage 读取 tokenMobile/userid 并保存，
 *    供原生校园跑模块轮询。
 */
class SportsWebActivity : ComponentActivity(), Diagnosable {

    override fun diagBlock(): String = buildString {
        appendLine("模式：${if (webVpnMode) "WebVPN" else "直连"}")
        appendLine("当前地址：${Diagnostics.safeUrl(webView.url)}}")
        appendLine("目标：${Diagnostics.safeUrl(officialUrl)}  type=${officialType ?: "无"}")
        appendLine("WebVPN ticket 长度：${
            CookieManager.getInstance().getCookie(SportsPlatform.WEBVPN_ORIGIN).orEmpty()
                .split(';').firstOrNull { it.trim().startsWith("wengine_vpn_ticket=") }
                ?.substringAfter('=')?.trim()?.length ?: 0
        }")
        appendLine("targetLoaded=$targetLoaded targetRequested=$targetRequested authAttempts=$webVpnAuthAttempts authFailed=$webVpnAuthFailed")
        append("状态文案：${statusText.text}")
    }

    companion object {
        const val EXTRA_MODE = "extra_mode"
        const val EXTRA_PATH = "extra_path"
        const val EXTRA_TITLE = "extra_title"

        const val MODE_VIEW = "view"
        const val MODE_LOGIN = "login"

        private const val MENU_REFRESH = 1
        private const val MENU_PLATFORM = 2

        /**
         * 平台登录后不一定会把 token 放在我们猜的 localStorage 键里。
         * 这里在页面里挂一层 XHR/fetch 记录器，直接记下平台自己请求带的
         * Authorization / tokenMobile，以及请求体里的 userId。
         */
        private const val AUTH_PATCH_SCRIPT = """
            (function() {
              try {
                if (window.__iscpAuth && window.__iscpAuth.installed) return;
                var cap = window.__iscpAuth || {};
                cap.installed = true;
                cap.token = cap.token || '';
                cap.userId = cap.userId || '';
                cap.urls = cap.urls || [];
                window.__iscpAuth = cap;
                function rememberToken(value) {
                  if (!value) return;
                  var text = String(value).trim();
                  if (text.length >= 8) cap.token = text;
                }
                function rememberUserId(value) {
                  if (!value) return;
                  var text = String(value).trim();
                  if (text.length >= 1) cap.userId = text;
                }
                function rememberBody(body) {
                  if (!body) return;
                  var text = '';
                  try { text = String(body); } catch (e) {}
                  if (!text) return;
                  var m = text.match(/"user\s*id"\s*:\s*"([^"]+)"/i) ||
                          text.match(/user\s*id=([^&]+)/i) ||
                          text.match(/userId=([^&]+)/i);
                  if (m) rememberUserId(decodeURIComponent(m[1]));
                }
                function scanResponse(obj, depth) {
                  if (!obj || depth > 3) return;
                  if (typeof obj !== 'object') return;
                  for (var k in obj) {
                    var v = obj[k];
                    if (typeof v === 'string') {
                      var nk = String(k).toLowerCase();
                      if (nk.indexOf('token') >= 0 && !/(expire|time|type|url|name)/i.test(nk) &&
                          v.trim().length >= 8) rememberToken(v);
                      if (nk.indexOf('userid') >= 0 || nk.indexOf('user_id') >= 0 ||
                          nk.indexOf('uid') >= 0) rememberUserId(v);
                    } else if (v && typeof v === 'object') {
                      scanResponse(v, depth + 1);
                    }
                  }
                }
                function rememberJson(text) {
                  if (!text) return;
                  try {
                    var obj = JSON.parse(String(text));
                    scanResponse(obj, 0);
                  } catch (e0) {}
                }
                function rememberHeaders(headers) {
                  if (!headers) return;
                  try {
                    if (typeof headers.forEach === 'function' && !Array.isArray(headers)) {
                      headers.forEach(function(value, key) {
                        if (/authorization|token/i.test(String(key))) rememberToken(value);
                      });
                    } else {
                      for (var k in headers) {
                        if (/authorization|token/i.test(k)) rememberToken(headers[k]);
                      }
                    }
                  } catch (e1) {}
                }
                var open = XMLHttpRequest.prototype.open;
                XMLHttpRequest.prototype.open = function(method, url) {
                  try {
                    this.__iscpUrl = String(url || '');
                    if (this.__iscpUrl) cap.urls.push(this.__iscpUrl.substring(0, 200));
                  } catch (e2) {}
                  return open.apply(this, arguments);
                };
                var setHeader = XMLHttpRequest.prototype.setRequestHeader;
                XMLHttpRequest.prototype.setRequestHeader = function(key, value) {
                  try {
                    if (/authorization|token/i.test(String(key))) rememberToken(value);
                  } catch (e3) {}
                  return setHeader.apply(this, arguments);
                };
                var send = XMLHttpRequest.prototype.send;
                XMLHttpRequest.prototype.send = function(body) {
                  try {
                    rememberBody(body);
                    this.addEventListener('load', function() {
                      try { rememberJson(this.responseText); } catch (e7) {}
                    });
                  } catch (e4) {}
                  return send.apply(this, arguments);
                };
                var originalFetch = window.fetch;
                if (originalFetch) {
                  window.fetch = function(input, init) {
                    try {
                      var url = typeof input === 'string' ? input : (input && input.url);
                      if (url) cap.urls.push(String(url).substring(0, 200));
                      if (init) {
                        rememberHeaders(init.headers);
                        rememberBody(init.body);
                      }
                    } catch (e5) {}
                    var result = originalFetch.apply(this, arguments);
                    try {
                      result.then(function(response) {
                        try {
                          response.clone().text().then(rememberJson);
                        } catch (e8) {}
                        return response;
                      });
                    } catch (e9) {}
                    return result;
                  };
                }
              } catch (e6) {}
            })();
        """

        private const val SESSION_SCRIPT = """
            (function() {
              function dump(store) {
                var out = {};
                try {
                  for (var i = 0; i < store.length; i++) {
                    var k = store.key(i);
                    out[k] = store.getItem(k);
                  }
                } catch (e) {}
                return out;
              }
              function merge(target, src) {
                for (var k in src) {
                  if (target[k] == null) target[k] = src[k];
                }
              }
              function norm(k) {
                return String(k || '').toLowerCase().replace(/[^a-z0-9]/g, '');
              }
              var local = {};
              var session = {};
              var frameLocal = {};
              try { local = dump(localStorage); } catch (e) {}
              try { session = dump(sessionStorage); } catch (e) {}
              try {
                for (var fi = 0; fi < window.frames.length; fi++) {
                  try {
                    var fl = dump(window.frames[fi].localStorage);
                    for (var fk in fl) {
                      if (frameLocal[fk] == null) frameLocal[fk] = fl[fk];
                    }
                  } catch (e2) {}
                }
              } catch (e3) {}
              var merged = {};
              merge(merged, frameLocal);
              merge(merged, session);
              merge(merged, local);

              function pickString(obj, names, minLength) {
                var best = '';
                for (var k in obj) {
                  var value = obj[k];
                  if (typeof value !== 'string') continue;
                  var nk = norm(k);
                  for (var i = 0; i < names.length; i++) {
                    if (nk === names[i] || nk.indexOf(names[i]) >= 0) {
                      var v = value.trim();
                      if (v.length >= minLength && v.toLowerCase() !== 'null' &&
                          v.toLowerCase() !== 'undefined') {
                        if (nk === names[i]) return v;
                        if (!best) best = v;
                      }
                    }
                  }
                }
                return best;
              }

              function scanObject(obj, names, minLength, depth) {
                if (!obj || depth > 3) return '';
                if (typeof obj === 'string') {
                  var text = obj.trim();
                  if ((text.indexOf('{') === 0) || (text.indexOf('[') === 0)) {
                    try { return scanObject(JSON.parse(text), names, minLength, depth + 1); } catch (e) {}
                  }
                  return '';
                }
                if (typeof obj !== 'object') return '';
                var direct = pickString(obj, names, minLength);
                if (direct) return direct;
                for (var k in obj) {
                  var v = obj[k];
                  if (typeof v === 'string' && (v.indexOf('{') === 0 || v.indexOf('[') === 0)) {
                    try {
                      var nested = scanObject(JSON.parse(v), names, minLength, depth + 1);
                      if (nested) return nested;
                    } catch (e) {}
                  } else if (v && typeof v === 'object') {
                    var nested2 = scanObject(v, names, minLength, depth + 1);
                    if (nested2) return nested2;
                  }
                }
                return '';
              }

              var tokenNames = [
                'tokenmobile', 'token', 'accesstoken', 'authorization',
                'authtoken', 'satoken', 'iscptoken', 'xtoken'
              ];
              var userNames = [
                'userid', 'userid', 'uid', 'studentnumber', 'studentid',
                'studentcode', 'useraccount'
              ];
              var native = {};
              try { native = window.__iscpAuth || {}; } catch (e4) {}
              var token = pickString(merged, tokenNames, 8);
              if (!token) token = scanObject(merged, tokenNames, 8, 0);
              if (!token) token = pickString(native, ['token', 'authorization', 'tokenmobile'], 8);
              var userId = pickString(merged, userNames, 1);
              if (!userId) userId = scanObject(merged, userNames, 1, 0);
              if (!userId) userId = pickString(native, ['userid', 'user_id', 'uid'], 1);

              function cookieValue(names) {
                var result = '';
                try {
                  var parts = (document.cookie || '').split(';');
                  for (var i = 0; i < parts.length; i++) {
                    var part = parts[i].trim();
                    var eq = part.indexOf('=');
                    if (eq < 0) continue;
                    var key = norm(part.substring(0, eq));
                    for (var j = 0; j < names.length; j++) {
                      if (key === names[j] || key.indexOf(names[j]) >= 0) {
                        var value = decodeURIComponent(part.substring(eq + 1));
                        if (value && value.length >= 1) result = value;
                      }
                    }
                  }
                } catch (e5) {}
                return result;
              }
              if (!token) token = cookieValue(tokenNames);
              if (!userId) userId = cookieValue(userNames);

              var path = '';
              try { path = location.pathname || ''; } catch (e6) {}
              var marker = path.indexOf('/mobilenew');
              var prefix = '/mobilenew/';
              if (marker >= 0) {
                prefix = path.substring(0, marker) + '/mobilenew/';
              } else {
                marker = path.indexOf('/mobile');
                if (marker >= 0) {
                  prefix = path.substring(0, marker) + '/mobile/';
                } else {
                  prefix = '/mobile/';
                }
              }
              var apiBase = '';
              try { apiBase = location.origin + prefix; } catch (e7) {}
              var localKeys = [];
              try { localKeys = Object.keys(local).slice(0, 40); } catch (e8) {}
              var sessionKeys = [];
              try { sessionKeys = Object.keys(session).slice(0, 40); } catch (e9) {}
              return JSON.stringify({
                token: token,
                userId: userId,
                apiBase: apiBase,
                localKeys: localKeys,
                sessionKeys: sessionKeys,
                hasNativeToken: !!(native && (native.token || native.authorization)),
                url: String(location.href || '')
              });
            })();
        """
    }

    private lateinit var webView: WebView
    private lateinit var progressBar: ProgressBar
    private lateinit var statusText: TextView
    private lateinit var toolbar: MaterialToolbar

    private var loginMode = false
    private var path = SportsPlatform.PATH_PHYSIQUE
    private var webVpnMode = false
    private var targetRequested = false
    private var targetLoaded = false
    private var targetReloads = 0
    private var captureAttempts = 0
    private var finished = false
    private var officialApp: SchoolAppEntry? = null
    private var officialUrl: String? = null
    private var officialType: String? = null
    private var directWatchdog: Runnable? = null
    private var webVpnAuthAttempts = 0
    private var webVpnAuthFailed = false
    private var networkAuth: String? = null
    private var networkUserId: String? = null
    private var networkApiBase: String? = null
    private var lastStorageKeys: List<String> = emptyList()
    private var lastSessionKeys: List<String> = emptyList()

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        loginMode = intent.getStringExtra(EXTRA_MODE) == MODE_LOGIN
        path = intent.getStringExtra(EXTRA_PATH) ?: SportsPlatform.PATH_PHYSIQUE
        val title = intent.getStringExtra(EXTRA_TITLE)
            ?: if (loginMode) "登录体育平台" else "体质测评"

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
            this.title = title
            setNavigationIcon(R.drawable.ic_arrow_back)
            navigationIcon?.setTint(themeColor(com.google.android.material.R.attr.colorOnSurface))
            navigationContentDescription = "返回"
            setNavigationOnClickListener { finish() }
            setOnMenuItemClickListener { item -> onMenuItemClicked(item) }
        }
        toolbar.menu.add(0, MENU_REFRESH, 0, "刷新").apply {
            setShowAsAction(MenuItem.SHOW_AS_ACTION_NEVER)
        }
        toolbar.menu.add(0, MENU_PLATFORM, 0, "进入平台").apply {
            setShowAsAction(MenuItem.SHOW_AS_ACTION_NEVER)
        }

        progressBar = ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal).apply {
            max = 100
            progress = 0
            visibility = View.VISIBLE
        }

        statusText = TextView(this).apply {
            setTextColor(themeColor(com.google.android.material.R.attr.colorOnSurfaceVariant))
            textSize = 13f
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(16), dp(10), dp(16), dp(10))
            visibility = View.GONE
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
            statusText,
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        )
        root.addView(
            webView,
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f)
        )
        setContentView(root)

        AuthManager.injectSession(this)
        configureWebView()
        setupBackHandling()
        loadDirect()
        resolveOfficialApp()
    }

    /**
     * 先按官方服务端下发的模块配置找体育平台入口；找不到就继续用内置地址。
     * 这一步在外层异步执行，不阻塞 WebView 的首屏。
     */
    private fun resolveOfficialApp() {
        lifecycleScope.launch {
            SessionRefresher.ensureSkey(this@SportsWebActivity)
            val app = withTimeoutOrNull(25_000) {
                SchoolAppRepository.resolve(this@SportsWebActivity, force = true)
            } ?: return@launch
            if (finished) return@launch
            val changed = officialApp == null || officialUrl != app.url
            officialApp = app
            officialUrl = app.url
            officialType = app.type
            if (changed) {
                showStatus("正在打开体育平台…")
                targetLoaded = false
                targetRequested = false
            }
            if (SportsPlatform.isWebVpn(app.url)) {
                webVpnMode = true
                targetRequested = false
                targetLoaded = false
                loadTarget()
            } else {
                // 官方下发的如果是公网地址，就不能再套 WebVPN 隧道，否则会把
                // 一个本来能直连的地址包成网关不认识的 URL。
                if (!targetLoaded || changed) {
                    if (webVpnMode) loadTarget() else loadDirect()
                }
            }
        }
    }

    private fun configureWebView() {
        val cookieManager = CookieManager.getInstance()
        cookieManager.setAcceptCookie(true)
        cookieManager.setAcceptThirdPartyCookies(webView, true)

        with(webView.settings) {
            javaScriptEnabled = true
            domStorageEnabled = true
            databaseEnabled = true
            javaScriptCanOpenWindowsAutomatically = true
            setSupportMultipleWindows(false)
            loadWithOverviewMode = true
            useWideViewPort = true
            setSupportZoom(true)
            builtInZoomControls = true
            displayZoomControls = false
            mixedContentMode = WebSettings.MIXED_CONTENT_ALWAYS_ALLOW
            cacheMode = WebSettings.LOAD_DEFAULT
            userAgentString = WebSettings.getDefaultUserAgent(this@SportsWebActivity)
                .replace("; wv", "")
                .replace(Regex(" Version/\\d+\\.\\d+"), "")
                .trim() + " weishao(3.3.12.75026)"
        }

        webView.webViewClient = object : WebViewClient() {
            override fun shouldOverrideUrlLoading(
                view: WebView,
                request: WebResourceRequest
            ): Boolean {
                if (finished) return false
                val url = request.url.toString()
                // 平台前端把 BASE_URL 写死成内网地址，CAS 跳转和部分链接会直接指回内网。
                // WebVPN 模式下把这些主框架导航重新包一层，避免离开校园网后卡死在内网地址。
                if (webVpnMode &&
                    url.startsWith(SportsPlatform.DIRECT_ORIGIN) &&
                    request.method != "POST"
                ) {
                    view.loadUrl(SportsPlatform.wrap(url))
                    return true
                }
                return false
            }

            override fun shouldInterceptRequest(
                view: WebView,
                request: WebResourceRequest
            ): WebResourceResponse? {
                captureNetworkAuth(request)
                val url = request.url.toString()
                // 平台页面里的 mobile-server-config.js 会把 BASE_URL 指回
                // 202.118.65.138:8081，WebVPN 下所有 XHR 都会断掉。
                // 直接把这个文件换成 WebVPN 的根地址，页面内请求自然走隧道。
                if (webVpnMode && url.contains("mobile-server-config.js")) {
                    return WebResourceResponse(
                        "application/javascript",
                        "UTF-8",
                        webVpnConfigScript().byteInputStream(Charsets.UTF_8)
                    )
                }
                return null
            }

            override fun onPageStarted(view: WebView, url: String?, favicon: android.graphics.Bitmap?) {
                if (url != null && url.contains("ticket=ST-")) {
                    AuthManager.markLoggedIn(this@SportsWebActivity)
                }
                // 尽早挂上 XHR/fetch 记录器，平台后续的登录请求就会把真实 token 暴露出来。
                view.evaluateJavascript(AUTH_PATCH_SCRIPT, null)
            }

            override fun onPageFinished(view: WebView, url: String) {
                cancelDirectWatchdog()
                progressBar.visibility = View.GONE
                CookieManager.getInstance().flush()
                LoginBus.refresh(this@SportsWebActivity)
                if (finished || url == "about:blank") return
                // 有些页面加载完成后才初始化前端框架，再补挂一次。
                view.evaluateJavascript(AUTH_PATCH_SCRIPT, null)

                if (webVpnMode) {
                    handleWebVpnPage(view, url)
                } else {
                    handleDirectPage(view, url)
                }
            }

            override fun onReceivedError(
                view: WebView,
                request: WebResourceRequest,
                error: WebResourceError
            ) {
                if (!request.isForMainFrame) return
                if (!webVpnMode) {
                    switchToWebVpn()
                } else {
                    showStatus("网页打不开，请检查网络后重试。")
                }
            }

            override fun onReceivedHttpError(
                view: WebView,
                request: WebResourceRequest,
                response: WebResourceResponse
            ) {
                if (!request.isForMainFrame) return
                val code = response.statusCode
                if (code == 401 || code == 403) {
                    if (!webVpnMode) {
                        switchToWebVpn()
                    } else if (!webVpnAuthFailed) {
                        // 常见原因是 WebVPN 只拿到匿名 ticket，CAS 登录其实没有完成。
                        // 清掉网关 ticket，重新走一次登录，避免把 403 当成平台故障。
                        webVpnAuthFailed = true
                        webVpnAuthAttempts = 0
                        clearWebVpnTicket()
                        showStatus("需要重新登录校园网关，正在跳转…")
                        webView.postDelayed({
                            if (!finished) webView.loadUrl(SportsPlatform.WEBVPN_LOGIN)
                        }, 300)
                    } else {
                        showStatus("校园网关拒绝了体育平台访问，请检查网络后重试。")
                    }
                } else if (code == 404 || code >= 500) {
                    if (!webVpnMode) switchToWebVpn()
                    else showStatus("体育平台暂时不可用，请稍后重试。")
                }
            }

            @Deprecated("兼容部分 WebView 只回调旧接口")
            override fun onReceivedError(
                view: WebView,
                errorCode: Int,
                description: String?,
                failingUrl: String?
            ) {
                if (finished || webVpnMode) return
                if (failingUrl != null && failingUrl.startsWith(SportsPlatform.DIRECT_ORIGIN)) {
                    switchToWebVpn()
                }
            }
        }

        webView.webChromeClient = object : WebChromeClient() {
            override fun onProgressChanged(view: WebView, newProgress: Int) {
                progressBar.progress = newProgress
                progressBar.visibility = if (newProgress >= 100) View.GONE else View.VISIBLE
            }
        }
    }

    private fun webVpnConfigScript(): String {
        val base = SportsPlatform.wrap(SportsPlatform.DIRECT_ORIGIN + "/")
        val base2 = SportsPlatform.wrap(SportsPlatform.DIRECT_ORIGIN + "/serviceGui/")
        val ftp = SportsPlatform.wrap("http://202.118.65.138:8000/image")
        return """
            const serverConfig = {
              BASE_URL: "$base",
              BASE_URL2: "$base2",
              BASE_URL_FTP: "$ftp",
              BASE_URL_IMG: "$ftp",
              VER_CODE: true,
              MOCK: false,
              COLLEGE: "DLLG"
            };
        """.trimIndent()
    }

    private fun loadDirect() {
        webVpnMode = false
        val raw = officialUrl ?: SportsPlatform.directUrl(path)
        val url = SportsPlatform.officialUrl(raw, officialType, AuthManager.verify(this))
        if (SportsPlatform.isWebVpn(url)) {
            webVpnMode = true
            targetRequested = true
            targetLoaded = false
            captureAttempts = 0
            showStatus("正在打开体育平台…")
            webView.loadUrl(url)
            return
        }
        webVpnMode = false
        targetRequested = true
        targetLoaded = false
        captureAttempts = 0
        showStatus("正在打开体育平台…")
        webView.loadUrl(url)
        armDirectWatchdog()
    }

    /**
     * 校外直连内网 IP 时，WebView 有时会一直停在很低的进度而不报错。
     * 超过 5 秒还没有实质进展就直接走 WebVPN，避免页面永远卡住。
     */
    private fun armDirectWatchdog(delayMs: Long = 5_000, force: Boolean = false) {
        cancelDirectWatchdog()
        val runnable = Runnable {
            if (finished || webVpnMode || targetLoaded) return@Runnable
            if (!force && webView.progress >= 25) {
                armDirectWatchdog(15_000, true)
                return@Runnable
            }
            showStatus("校园网直连响应慢，正在切换校园网关…")
            switchToWebVpn()
        }
        directWatchdog = runnable
        webView.postDelayed(runnable, delayMs)
    }

    private fun cancelDirectWatchdog() {
        directWatchdog?.let { webView.removeCallbacks(it) }
        directWatchdog = null
    }

    private fun switchToWebVpn() {
        cancelDirectWatchdog()
        if (webVpnMode) {
            showStatus("网页打不开，请检查网络后重试。")
            return
        }
        showStatus("校园网直连不可用，正在切换校园网关…")
        webVpnAuthAttempts = 0
        webVpnAuthFailed = false
        webView.postDelayed({
            if (!finished) {
                webVpnMode = true
                targetRequested = false
                targetLoaded = false
                captureAttempts = 0
                webView.loadUrl(SportsPlatform.WEBVPN_LOGIN)
            }
        }, 400)
    }

    private fun loadTarget() {
        if (finished) return
        if (webVpnMode && !isWebVpnAuthenticated()) {
            targetRequested = true
            if (webVpnAuthAttempts < 3) {
                webVpnAuthAttempts += 1
                showStatus("正在等待校园登录…")
                webView.postDelayed({ if (!finished) loadTarget() }, 1_500)
                return
            }
            // 网关的匿名 ticket 在个别版本里也会变长，等三轮仍拿不到明确状态就先放行，
            // 失败后由 401/403 分支重新登录，避免一直卡在等待页。
            webVpnAuthAttempts += 1
        }
        webVpnAuthAttempts = 0
        targetRequested = true
        showStatus("正在进入体育平台…")
        val raw = officialUrl ?: SportsPlatform.directUrl(path)
        val url = SportsPlatform.officialUrl(raw, officialType, AuthManager.verify(this))
        val target = if (!webVpnMode || SportsPlatform.isWebVpn(url)) url
        else SportsPlatform.wrap(url)
        webView.loadUrl(target)
        if (!webVpnMode && !SportsPlatform.isWebVpn(target)) {
            armDirectWatchdog()
        } else {
            cancelDirectWatchdog()
        }
    }

    private fun handleDirectPage(view: WebView, url: String) {
        if (isLoginPage(url)) {
            showStatus("请在页面完成统一身份认证登录")
            return
        }

        if (isPlatformPage(url)) {
            targetLoaded = true
            showStatus("正在读取平台信息…")
            captureAttempts = 0
            captureOrWait()
        } else if (!targetRequested) {
            view.postDelayed({ if (!finished && !targetLoaded) loadTarget() }, 600)
        }
    }

    private fun handleWebVpnPage(view: WebView, url: String) {
        if (isLoginPage(url)) {
            showStatus("请先完成校园登录")
            scheduleTargetCheck(view, url)
            return
        }
        if (!url.startsWith(SportsPlatform.WEBVPN_ORIGIN)) return

        // 已经能抓到平台请求头里的 token 时，不再等 WebVPN ticket 长度判定；
        // 不少会话的 ticket 不满足旧的长度阈值，但平台页面和请求已经证明登录成功。
        if (isPlatformPage(url) &&
            (isWebVpnAuthenticated() || webVpnAuthAttempts >= 3 || !networkAuth.isNullOrBlank())
        ) {
            targetLoaded = true
            webVpnAuthFailed = false
            showStatus("正在读取平台信息…")
            captureAttempts = 0
            captureOrWait()
        } else if (!targetRequested) {
            showStatus("正在完成校园登录…")
            view.postDelayed({ if (!finished && !targetLoaded) loadTarget() }, 1_200)
        } else {
            scheduleTargetCheck(view, url)
        }
    }

    private fun scheduleTargetCheck(view: WebView, url: String) {
        if (targetLoaded || finished) return
        view.postDelayed({
            if (finished || targetLoaded) return@postDelayed
            val current = webView.url.orEmpty()
            val title = webView.title.orEmpty()
            if (isLoginPage(current)) {
                // 仍停在 WebVPN/CAS 登录页，等待用户完成登录。
            } else if (current.startsWith(SportsPlatform.WEBVPN_ORIGIN) &&
                (isWebVpnAuthenticated() || !networkAuth.isNullOrBlank())
            ) {
                if (isPlatformPage(current)) {
                    targetLoaded = true
                    captureOrWait()
                } else {
                    loadTarget()
                }
            } else if (current.startsWith(SportsPlatform.WEBVPN_ORIGIN) &&
                !isWebVpnAuthenticated()
            ) {
                showStatus("正在完成校园登录…")
                scheduleTargetCheck(view, current)
            }
        }, 1_500)
    }

    /**
     * WebVPN 未登录时也会先发一个 16 位匿名 ticket；真正登录成功后 ticket 会换成更长的会话值。
     * 不能只看“有没有 ticket”，否则会把匿名 ticket 当成已登录，直接去吃 401/403。
     */
    private fun isWebVpnAuthenticated(): Boolean {
        val cookie = CookieManager.getInstance().getCookie(SportsPlatform.WEBVPN_ORIGIN).orEmpty()
        val ticket = cookie.split(';')
            .map { it.trim() }
            .firstOrNull { it.startsWith("wengine_vpn_ticket=") }
            ?.substringAfter('=')
            ?.trim()
            .orEmpty()
        return ticket.length >= 24
    }

    private fun clearWebVpnTicket() {
        CookieManager.getInstance().setCookie(
            SportsPlatform.WEBVPN_ORIGIN,
            "wengine_vpn_ticket=; Path=/; Max-Age=0"
        )
        CookieManager.getInstance().flush()
    }

    private fun isPlatformPage(url: String): Boolean {
        val path = url.substringBefore('?').substringBefore('#')
        return path.contains("/mobilenew/") ||
            path.endsWith("/mobilenew") ||
            path.contains("/mobile/") ||
            path.endsWith("/mobile")
    }

    private fun isLoginPage(url: String): Boolean {
        return url.contains("/cas/login") ||
            url.contains("sso.dlut.edu.cn") ||
            url.contains("webvpn.dlut.edu.cn/login")
    }

    private fun captureOrWait() {
        if (finished) return
        if (captureAttempts >= 40) {
            showStatus(
                if (loginMode) "登录没有完成，请点右上角刷新后重试。"
                else "登录后会自动进入体质测评，请稍等。"
            )
            return
        }
        captureAttempts += 1

        webView.evaluateJavascript(SESSION_SCRIPT) { raw ->
            if (finished) return@evaluateJavascript
            val captured = parseSession(raw)
            val session = captured ?: fallbackSession()
            if (session != null) {
                SportsSessionStore.save(
                    this,
                    token = session.token,
                    userId = session.userId,
                    apiBase = session.apiBase
                )
                if (loginMode) {
                    setResult(RESULT_OK)
                    finish()
                    return@evaluateJavascript
                }
                showStatus("已连接体育平台")
                reloadForRouteIfNeeded()
            } else {
                showStatus(
                    if (loginMode) "等待平台登录完成…"
                    else "登录后会自动进入体质测评"
                )
                webView.postDelayed({ captureOrWait() }, 1_200)
            }
        }
    }

    private fun userIdFromToken(token: String): String? {
        if (token.isBlank()) return null
        return try {
            val raw = token.removePrefix("Bearer ").trim()
            val parts = raw.split('.')
            if (parts.size < 2) return null
            val payload = Base64.decode(
                parts[1],
                Base64.URL_SAFE or Base64.NO_PADDING or Base64.NO_WRAP
            )
            findUserId(JSONObject(String(payload, Charsets.UTF_8)), 0)
        } catch (_: Exception) {
            null
        }
    }

    private fun findUserId(obj: JSONObject, depth: Int): String? {
        if (depth > 3) return null
        val keys = listOf(
            "userId", "userid", "user_id", "uid", "sub",
            "studentNumber", "student_number", "studentId", "student_id",
            "account", "username"
        )
        for (key in keys) {
            val value = obj.optString(key).trim()
            if (value.isNotBlank() && value != "null") return value
        }
        val nestedKeys = listOf("userInfo", "user_info", "data", "user")
        for (key in nestedKeys) {
            val nested = obj.optJSONObject(key) ?: continue
            findUserId(nested, depth + 1)?.let { return it }
        }
        return null
    }

    private fun reloadForRouteIfNeeded() {
        if (loginMode || targetReloads >= 2) return
        val current = webView.url.orEmpty()
        // 平台已经落到 /mobilenew/ 路由时不要为了旧 /mobile hash 再加载一次；
        // 否则服务器会把 /mobile 重定向回 /mobilenew，形成重复刷新。
        if (current.contains("/mobilenew")) return
        val hash = path.substringAfter("#", "")
        if (hash.isBlank()) return
        if (current.contains("#$hash")) return
        targetReloads += 1
        loadTarget()
    }

    private fun parseSession(raw: String?): SessionCapture? {
        if (raw.isNullOrBlank()) return null
        return try {
            val value = JSONTokener(raw).nextValue()
            val text = value as? String ?: raw
            val json = JSONObject(text)
            lastStorageKeys = readKeys(json.optJSONArray("localKeys"))
            lastSessionKeys = readKeys(json.optJSONArray("sessionKeys"))
            val token = json.optString("token").trim().ifBlank { networkAuth.orEmpty().trim() }
            var userId = json.optString("userId").trim()
            if (userId.isBlank()) userId = networkUserId.orEmpty().trim()
            if (userId.isBlank()) userId = userIdFromToken(token).orEmpty()
            if (userId.isBlank()) userId = AuthManager.studentNumber(this).orEmpty()
            if (userId.isBlank()) userId = AuthManager.userId(this).orEmpty()
            val apiBase = networkApiBase?.takeIf { it.isNotBlank() }
                ?: json.optString("apiBase").trim().ifBlank { currentApiBase().orEmpty() }
            // token 是最关键的；userId 缺失时先保存，原生接口可以只靠 token/cookie 试一次。
            if (token.isBlank() || apiBase.isBlank()) null
            else SessionCapture(token, userId.orEmpty(), apiBase)
        } catch (_: Exception) {
            null
        }
    }

    private fun readKeys(array: org.json.JSONArray?): List<String> {
        if (array == null) return emptyList()
        return (0 until array.length())
            .mapNotNull { array.optString(it).takeIf { key -> key.isNotBlank() } }
            .take(40)
    }

    /**
     * localStorage / sessionStorage 里没有 token 时，用平台自己请求头里的
     * Authorization，或者 Cookie 里的 tokenMobile 兜底。
     */
    private fun fallbackSession(): SessionCapture? {
        val token = networkAuth?.trim()?.takeIf { it.length >= 8 }
            ?: cookieSession()?.first
            ?: return null
        var userId = networkUserId?.trim().orEmpty()
        if (userId.isBlank()) userId = cookieSession()?.second.orEmpty()
        if (userId.isBlank()) userId = userIdFromToken(token).orEmpty()
        if (userId.isBlank()) userId = AuthManager.studentNumber(this).orEmpty()
        if (userId.isBlank()) userId = AuthManager.userId(this).orEmpty()
        val apiBase = networkApiBase ?: currentApiBase() ?: return null
        return SessionCapture(token, userId.orEmpty(), apiBase)
    }

    private fun cookieSession(): Pair<String, String>? {
        val url = webView.url ?: return null
        val cookie = CookieManager.getInstance().getCookie(url).orEmpty()
        var token = ""
        var userId = ""
        for (part in cookie.split(';')) {
            val trimmed = part.trim()
            val eq = trimmed.indexOf('=')
            if (eq < 0) continue
            val key = trimmed.substring(0, eq).lowercase().replace(Regex("[^a-z0-9]"), "")
            val value = runCatching { Uri.decode(trimmed.substring(eq + 1)) }.getOrDefault("")
            if (value.isBlank()) continue
            if (key == "tokenmobile" || key == "token" || key == "accesstoken" ||
                key == "authorization" || key == "authtoken" || key == "satoken"
            ) {
                token = value
            }
            if (key == "userid" || key == "uid" || key == "studentnumber" ||
                key == "studentid" || key == "studentcode"
            ) {
                userId = value
            }
        }
        return if (token.isBlank() || userId.isBlank()) null else token to userId
    }

    private fun currentApiBase(): String? {
        val url = webView.url ?: return null
        return try {
            val uri = Uri.parse(url.substringBefore('#'))
            val path = uri.path ?: return null
            val newIndex = path.indexOf("/mobilenew")
            val oldIndex = path.indexOf("/mobile")
            val index = if (newIndex >= 0) newIndex else oldIndex
            if (index < 0) return null
            val marker = if (newIndex >= 0) "/mobilenew/" else "/mobile/"
            "${uri.scheme}://${uri.authority}${path.substring(0, index)}$marker"
        } catch (_: Exception) {
            null
        }
    }

    private fun captureNetworkAuth(request: WebResourceRequest) {
        val url = request.url.toString()
        val cleanUrl = url.substringBefore('#')
        val headers = request.requestHeaders ?: return
        val looksLikePlatform = cleanUrl.contains("/mobile") || cleanUrl.contains("/extExercise")
        if (looksLikePlatform || headers.keys.any { it.equals("tokenMobile", true) }) {
            val exerciseIndex = cleanUrl.indexOf("/extExercise")
            val mobileNewIndex = cleanUrl.indexOf("/mobilenew")
            val mobileIndex = cleanUrl.indexOf("/mobile")
            networkApiBase = when {
                // 页面实际用的是 mobilenew；先把它的真实 base 记下来。
                mobileNewIndex >= 0 -> cleanUrl.substring(0, mobileNewIndex) + "/mobilenew/"
                // 少数接口挂在根路径下。
                exerciseIndex >= 0 -> cleanUrl.substring(0, exerciseIndex) + "/"
                mobileIndex >= 0 -> cleanUrl.substring(0, mobileIndex) + "/mobile/"
                else -> networkApiBase
            }
            for ((key, value) in headers) {
                val name = key.lowercase()
                if (value.isBlank()) continue
                if (name == "authorization" || name == "tokenmobile" || name == "token") {
                    networkAuth = value.trim()
                }
                if (name == "cookie") {
                    val token = cookieValue(value, listOf("tokenmobile", "token", "accesstoken"))
                    val uid = cookieValue(value, listOf("userid", "uid", "studentid"))
                    if (token.isNotBlank()) networkAuth = token
                    if (uid.isNotBlank()) networkUserId = uid
                }
            }
            Uri.parse(url).getQueryParameter("userId")?.takeIf { it.isNotBlank() }?.let {
                networkUserId = it
            }
            Uri.parse(url).getQueryParameter("userid")?.takeIf { it.isNotBlank() }?.let {
                networkUserId = it
            }
        }
    }

    private fun cookieValue(cookie: String, names: List<String>): String {
        for (part in cookie.split(';')) {
            val trimmed = part.trim()
            val eq = trimmed.indexOf('=')
            if (eq < 0) continue
            val key = trimmed.substring(0, eq).lowercase().replace(Regex("[^a-z0-9]"), "")
            if (names.any { key == it }) {
                return runCatching { Uri.decode(trimmed.substring(eq + 1)) }.getOrDefault("")
            }
        }
        return ""
    }

    private fun onMenuItemClicked(item: MenuItem): Boolean {
        return when (item.itemId) {
            MENU_REFRESH -> {
                if (webVpnMode) {
                    webVpnAuthAttempts = 0
                    webVpnAuthFailed = false
                    if (targetRequested) loadTarget() else webView.loadUrl(SportsPlatform.WEBVPN_LOGIN)
                } else {
                    loadDirect()
                }
                true
            }

            MENU_PLATFORM -> {
                loadTarget()
                true
            }

            else -> false
        }
    }

    private fun showStatus(message: String) {
        if (statusText.text != message) Diagnostics.log(this, "体质测评：$message")
        statusText.text = message
        statusText.visibility = if (message.isBlank()) View.GONE else View.VISIBLE
        progressBar.visibility = View.GONE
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
        finished = true
        cancelDirectWatchdog()
        try {
            webView.stopLoading()
            webView.destroy()
        } catch (_: Exception) {
        }
        super.onDestroy()
    }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()

    private fun themeColor(attrRes: Int): Int {
        val typed = obtainStyledAttributes(intArrayOf(attrRes))
        val color = typed.getColor(0, Color.WHITE)
        typed.recycle()
        return color
    }

    private data class SessionCapture(
        val token: String,
        val userId: String,
        val apiBase: String
    )
}
