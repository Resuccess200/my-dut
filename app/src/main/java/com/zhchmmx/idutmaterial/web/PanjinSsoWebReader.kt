package com.zhchmmx.idutmaterial.web

import android.annotation.SuppressLint
import android.app.Activity
import android.content.Context
import android.graphics.Color
import android.view.Gravity
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.FrameLayout
import com.zhchmmx.idutmaterial.data.AuthManager
import com.zhchmmx.idutmaterial.data.Diagnostics
import com.zhchmmx.idutmaterial.data.ModuleCatalog
import com.zhchmmx.idutmaterial.data.NetworkRepository
import com.zhchmmx.idutmaterial.data.SessionRefresher
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONObject
import org.json.JSONTokener

/**
 * 盘锦校区锐捷 SAM+ 自助中心的静默统一认证登录器。
 *
 * `http://pjrz.dlut.edu.cn/sam-self/` 未登录时会跳到 `/sam-sso/login`。
 * 勾选用户协议并点击底部的「其他登录方式（adapter.svg）」后，会带着服务端动态签发的
 * `delegatedclientid` 跳转至 `https://sso.dlut.edu.cn/cas/login`。
 * 配合 [SessionRefresher.ensure] 与 [AuthManager.injectSession] 注入的 CAS TGT Cookie，
 * 整个过程无需用户输入盘锦独立密码或图形验证码；登录完成后回落到 `/sam-self/`，
 * 再读取明文 GET 接口 `package/overview`。
 */
class PanjinSsoWebReader(
    private val activity: Activity,
    private val onResult: (Result) -> Unit
) {

    sealed interface Result {
        data class Authenticated(val overviewJson: String? = null) : Result
        data class NeedLogin(val message: String) : Result
        data class Error(val message: String) : Result
    }

    private var webView: WebView? = null
    private var pendingPoll: Runnable? = null
    private var attempts = 0
    private var adapterClickCount = 0
    private var lastAdapterClickAt = 0L
    private var noAdapterTicks = 0
    private var casLoginTicks = 0
    private var selfUnauthTicks = 0
    private var finished = false

    @SuppressLint("SetJavaScriptEnabled")
    fun start() {
        if (finished) return
        val view = WebView(activity)
        webView = view
        CookieManager.getInstance().apply {
            setAcceptCookie(true)
            setAcceptThirdPartyCookies(view, true)
        }
        AuthManager.injectSession(activity)
        CookieManager.getInstance().flush()

        with(view.settings) {
            javaScriptEnabled = true
            domStorageEnabled = true
            databaseEnabled = true
            cacheMode = WebSettings.LOAD_DEFAULT
            userAgentString = DESKTOP_UA
            mixedContentMode = WebSettings.MIXED_CONTENT_ALWAYS_ALLOW
            loadWithOverviewMode = true
            useWideViewPort = true
        }

        view.setBackgroundColor(Color.TRANSPARENT)
        view.alpha = 0.01f
        view.isClickable = false
        view.isFocusable = false
        view.webViewClient = object : WebViewClient() {
            override fun onPageFinished(view: WebView, url: String?) {
                if (finished) return
                casLoginTicks = 0
                selfUnauthTicks = 0
                schedulePoll(view, 500L)
            }

            override fun onReceivedError(
                view: WebView,
                request: WebResourceRequest,
                error: WebResourceError
            ) {
                if (request.isForMainFrame && !finished) {
                    Diagnostics.log(activity, "盘锦SSO加载失败: ${error.description}")
                    finish(Result.Error("无法连接盘锦自助中心，请检查网络后重试"))
                }
            }
        }

        val density = activity.resources.displayMetrics.density
        val width = (360 * density).toInt()
        val height = (640 * density).toInt()
        val params = FrameLayout.LayoutParams(width, height).apply {
            gravity = Gravity.TOP or Gravity.START
            leftMargin = -width
        }
        activity.addContentView(view, params)
        view.translationX = -10000f
        // 等待 CookieManager 将新注入的 CAS TGT 写入底层 CookieStore 再发起跳转。
        view.postDelayed({
            if (!finished && webView === view) {
                view.loadUrl(ModuleCatalog.PANJIN_NETWORK_SELF)
            }
        }, 300L)
    }

    private fun schedulePoll(view: WebView, delayMs: Long) {
        if (finished || view !== webView) return
        pendingPoll?.let { view.removeCallbacks(it) }
        val task = Runnable { poll(view) }
        pendingPoll = task
        view.postDelayed(task, delayMs)
    }

    private fun poll(view: WebView) {
        if (finished || view !== webView) return
        if (attempts >= MAX_ATTEMPTS) {
            finish(Result.Error("盘锦统一认证登录超时，请重试或打开网页版"))
            return
        }
        attempts += 1
        val canClickAdapter = adapterClickCount < MAX_ADAPTER_CLICKS &&
            System.currentTimeMillis() - lastAdapterClickAt >= ADAPTER_COOLDOWN_MS
        val script = SCRIPT.replace("__CAN_CLICK__", canClickAdapter.toString())
        view.evaluateJavascript(script) { raw ->
            if (finished || view !== webView) return@evaluateJavascript
            val payload = parseJson(raw)
            if (payload == null) {
                schedulePoll(view, INTERVAL_MS)
                return@evaluateJavascript
            }
            when (payload.optString("stage")) {
                "self_ok" -> {
                    CookieManager.getInstance().flush()
                    val overview = payload.optString("overview").takeIf { it.startsWith("{") }
                    finish(Result.Authenticated(overview))
                }

                "self_unauth" -> {
                    selfUnauthTicks += 1
                    if (selfUnauthTicks >= 4) {
                        selfUnauthTicks = 0
                        view.loadUrl(ModuleCatalog.PANJIN_NETWORK_SELF)
                        schedulePoll(view, 1_000L)
                    } else {
                        schedulePoll(view, INTERVAL_MS)
                    }
                }

                "sso_checked" -> {
                    // 给 Angular 一个变更检测周期，让勾选状态同步到表单后再触发 adapter 跳转。
                    schedulePoll(view, 250L)
                }

                "sso_clicked" -> {
                    adapterClickCount += 1
                    lastAdapterClickAt = System.currentTimeMillis()
                    noAdapterTicks = 0
                    Diagnostics.log(activity, "盘锦SSO已触发其他登录方式（第${adapterClickCount}次）")
                    schedulePoll(view, 900L)
                }

                "sso_waiting_adapter" -> {
                    if (payload.optBoolean("formReady")) {
                        noAdapterTicks += 1
                    }
                    val err = payload.optString("error").trim()
                    if (noAdapterTicks >= 8) {
                        Diagnostics.log(activity, "盘锦SSO未找到其他登录方式入口: $err")
                        finish(Result.NeedLogin(err.ifBlank { "未检测到统一认证入口，请打开网页版登录" }))
                    } else {
                        schedulePoll(view, INTERVAL_MS)
                    }
                }

                "sso_cooldown" -> {
                    val err = payload.optString("error").trim()
                    if (adapterClickCount >= MAX_ADAPTER_CLICKS &&
                        System.currentTimeMillis() - lastAdapterClickAt >= ADAPTER_COOLDOWN_MS
                    ) {
                        Diagnostics.log(activity, "盘锦SSO跳转未生效: $err")
                        finish(Result.NeedLogin(err.ifBlank { "统一认证未能自动跳转，请打开网页版登录" }))
                    } else {
                        schedulePoll(view, INTERVAL_MS)
                    }
                }

                "cas_login" -> {
                    // CAS 多跳期间登录页可能短暂停留，连续几拍仍看到密码框再判定票据失效。
                    casLoginTicks += 1
                    if (casLoginTicks >= 3) {
                        finish(Result.NeedLogin("统一身份认证会话已失效，请重新登录"))
                    } else {
                        schedulePoll(view, INTERVAL_MS)
                    }
                }

                else -> schedulePoll(view, INTERVAL_MS)
            }
        }
    }

    private fun parseJson(raw: String?): JSONObject? {
        if (raw.isNullOrBlank() || raw == "null") return null
        return runCatching {
            when (val value = JSONTokener(raw).nextValue()) {
                is String -> JSONObject(value)
                is JSONObject -> value
                else -> null
            }
        }.getOrNull()
    }

    private fun finish(result: Result) {
        if (finished) return
        finished = true
        onResult(result)
        destroy()
    }

    fun cancel() {
        finished = true
        destroy()
    }

    private fun destroy() {
        webView?.let { view ->
            pendingPoll?.let { view.removeCallbacks(it) }
            pendingPoll = null
            view.stopLoading()
            view.loadUrl("about:blank")
            (view.parent as? ViewGroup)?.removeView(view)
            view.destroy()
        }
        pendingPoll = null
        webView = null
    }

    companion object {
        private const val MAX_ATTEMPTS = 36
        private const val INTERVAL_MS = 750L
        private const val MAX_ADAPTER_CLICKS = 3
        private const val ADAPTER_COOLDOWN_MS = 2_500L
        private const val DESKTOP_UA =
            "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 " +
                "(KHTML, like Gecko) Chrome/122.0.0.0 Safari/537.36"

        /**
         * 优先直连读取盘锦明文 GET 接口；仅在会话缺失或失效时续期 CAS 票据，
         * 并通过离屏 WebView 自动触发「其他登录方式（adapter）」完成 SSO 登录。
         * 若首次触发仍停在 CAS 登录页，会强制换一次票再试一次。
         */
        suspend fun fetchWithSso(
            activity: Activity?,
            context: Context,
            webTimeoutMs: Long = 28_000L,
            onReaderChanged: (PanjinSsoWebReader?) -> Unit = {}
        ): NetworkRepository.Result {
            val appContext = context.applicationContext
            val direct = withContext(Dispatchers.IO) { NetworkRepository.loadPanjin(appContext) }
            if (direct !is NetworkRepository.Result.NeedLogin) return direct
            if (activity == null) return direct
            if (!AuthManager.isLoggedIn(appContext)) {
                return NetworkRepository.Result.NeedLogin("请先登录统一身份认证，再同步盘锦校园网")
            }

            withContext(Dispatchers.IO) { SessionRefresher.ensure(appContext) }
            var auth = runOnce(activity, webTimeoutMs, onReaderChanged)
            if (auth is Result.NeedLogin) {
                val renewed = withContext(Dispatchers.IO) {
                    SessionRefresher.ensure(appContext, force = true)
                }
                if (renewed) {
                    auth = runOnce(activity, webTimeoutMs, onReaderChanged)
                }
            }
            return when (auth) {
                is Result.Authenticated -> {
                    val refreshed = withContext(Dispatchers.IO) {
                        NetworkRepository.loadPanjin(appContext)
                    }
                    if (refreshed is NetworkRepository.Result.Ok) {
                        refreshed
                    } else {
                        auth.overviewJson
                            ?.let { NetworkRepository.parsePanjinOverviewJson(it) }
                            ?.let { NetworkRepository.Result.Ok(it) }
                            ?: refreshed
                    }
                }

                is Result.NeedLogin -> NetworkRepository.Result.NeedLogin(auth.message)
                is Result.Error -> NetworkRepository.Result.Error(auth.message)
            }
        }

        private suspend fun runOnce(
            activity: Activity,
            timeoutMs: Long,
            onReaderChanged: (PanjinSsoWebReader?) -> Unit
        ): Result = withContext(Dispatchers.Main.immediate) {
            if (activity.isFinishing || activity.isDestroyed) {
                return@withContext Result.Error("页面已关闭")
            }
            val deferred = CompletableDeferred<Result>()
            val reader = PanjinSsoWebReader(activity) { deferred.complete(it) }
            onReaderChanged(reader)
            try {
                reader.start()
                withTimeoutOrNull(timeoutMs) { deferred.await() }
                    ?: Result.Error("盘锦统一认证登录超时，请重试或打开网页版")
            } finally {
                reader.cancel()
                onReaderChanged(null)
            }
        }

        private val SCRIPT = """
            (function() {
              try {
                var host = (location.hostname || '').toLowerCase();
                var path = location.pathname || '';

                if (host === 'sso.dlut.edu.cn' && path.indexOf('/cas/login') === 0) {
                  var hasPwd = !!document.querySelector('input[type="password"]');
                  return JSON.stringify({ stage: hasPwd ? 'cas_login' : 'loading' });
                }

                if (host === 'pjrz.dlut.edu.cn' && path.indexOf('/sam-sso/login') === 0) {
                  var bodyText = document.body ? document.body.innerText : '';
                  var formReady = bodyText.indexOf('登录') >= 0 || !!document.querySelector('form');
                  var errEl = document.querySelector('.ant-message-notice-content, .ant-alert-message, .ant-form-item-explain-error');
                  var err = errEl ? (errEl.innerText || '').trim() : '';
                  var img = document.querySelector('img[src*="adapter.svg"], img[src*="/sam-sso-public/sso/"]');
                  var btn = img ? (img.closest('button, a') || img)
                    : document.querySelector('useless-authenticate-proxy-pool button');
                  if (!btn) {
                    return JSON.stringify({ stage: 'sso_waiting_adapter', formReady: formReady, error: err });
                  }
                  if (!__CAN_CLICK__) {
                    return JSON.stringify({ stage: 'sso_cooldown', error: err });
                  }
                  var cb = document.querySelector('input[type="checkbox"].ant-checkbox-input')
                    || document.querySelector('input[type="checkbox"]');
                  if (cb && !cb.checked) {
                    cb.click();
                    if (!cb.checked) {
                      var wrap = cb.closest('label, .ant-checkbox-wrapper, nz-checkbox');
                      if (wrap) wrap.click();
                    }
                    return JSON.stringify({ stage: 'sso_checked' });
                  }
                  btn.click();
                  return JSON.stringify({ stage: 'sso_clicked' });
                }

                if (host === 'pjrz.dlut.edu.cn' && path.indexOf('/sam-self') === 0) {
                  var st = window.__mydutSamState;
                  if (st && st.done) {
                    if (st.ok) {
                      return JSON.stringify({ stage: 'self_ok', overview: st.body || '' });
                    }
                    window.__mydutSamState = null;
                    return JSON.stringify({ stage: 'self_unauth' });
                  }
                  if (!st) {
                    var state = { done: false, ok: false, body: '' };
                    window.__mydutSamState = state;
                    var headers = { 'Accept': 'application/json, text/plain, */*' };
                    var m = (document.cookie || '').match(/(?:^|;\s*)v3-admin-vite-token-key=([^;]+)/);
                    if (m && m[1]) {
                      try { headers['Authorization'] = 'Bearer ' + decodeURIComponent(m[1]); }
                      catch (e) { headers['Authorization'] = 'Bearer ' + m[1]; }
                    }
                    fetch('/sam/api/userself/package/overview', {
                      method: 'GET',
                      credentials: 'include',
                      cache: 'no-store',
                      headers: headers
                    }).then(function(resp) {
                      return resp.text().then(function(txt) {
                        var parsed = JSON.parse(txt);
                        state.ok = resp.ok && parsed && parsed.code === 200;
                        state.body = state.ok ? txt : '';
                        state.done = true;
                      });
                    }).catch(function() {
                      state.ok = false;
                      state.done = true;
                    });
                  }
                  return JSON.stringify({ stage: 'loading' });
                }

                return JSON.stringify({ stage: 'loading' });
              } catch (e) {
                return JSON.stringify({ stage: 'loading' });
              }
            })();
        """.trimIndent()
    }
}
