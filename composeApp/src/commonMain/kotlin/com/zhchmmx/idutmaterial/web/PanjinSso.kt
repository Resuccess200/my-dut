package com.zhchmmx.idutmaterial.web

import com.zhchmmx.idut.json.JSONObject
import com.zhchmmx.idut.json.JSONTokener
import com.zhchmmx.idut.platform.CookieBridge
import com.zhchmmx.idut.platform.HiddenWebEngine
import com.zhchmmx.idut.platform.createHiddenWebEngine
import com.zhchmmx.idutmaterial.compat.WebHost
import com.zhchmmx.idutmaterial.compat.PlatformContext as Context
import com.zhchmmx.idutmaterial.compat.applicationContext
import com.zhchmmx.idutmaterial.data.AuthManager
import com.zhchmmx.idutmaterial.data.Diagnostics
import com.zhchmmx.idutmaterial.data.NetworkRepository
import com.zhchmmx.idutmaterial.data.ModuleCatalog
import com.zhchmmx.idutmaterial.data.SessionRefresher
import com.zhchmmx.idut.util.nowMillis
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout

/**
 * 盘锦校区锐捷 SAM+ 自助中心的静默统一认证登录。
 *
 * `http://pjrz.dlut.edu.cn/sam-self/` 未登录时会跳到 `/sam-sso/login`。
 * 勾选用户协议并点击底部的「其他登录方式（adapter.svg）」后，会带着服务端动态签发的
 * `delegatedclientid` 跳转至 `https://sso.dlut.edu.cn/cas/login`。
 * 配合 [SessionRefresher.ensure] 与 [AuthManager.injectSession] 注入的 CAS TGT Cookie，
 * 整个过程无需用户输入盘锦独立密码或图形验证码；登录完成后回落到 `/sam-self/`，
 * 再读取明文 GET 接口 `package/overview`。
 *
 * 离屏浏览器走跨平台的 [HiddenWebEngine]（Android=WebView，iOS=WKWebView），
 * 所以两端共用同一套判定逻辑。
 */
object PanjinLogin {

    const val DESKTOP_UA =
        "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 " +
            "(KHTML, like Gecko) Chrome/122.0.0.0 Safari/537.36"

    private const val MAX_ATTEMPTS = 36
    private const val INTERVAL_MS = 750L
    private const val MAX_ADAPTER_CLICKS = 3
    private const val ADAPTER_COOLDOWN_MS = 2_500L

    /**
     * 优先直连读取盘锦明文 GET 接口；仅在会话缺失或失效时续期 CAS 票据，
     * 再通过离屏页面自动触发「其他登录方式（adapter）」完成 SSO。
     * 若首次触发仍停在 CAS 登录页，会强制换一次票再试一次。
     */
    suspend fun fetch(
        context: Context,
        host: WebHost?,
        timeoutMs: Long = 28_000L
    ): NetworkRepository.Result {
        val appContext = context.applicationContext
        val direct = withContext(Dispatchers.Default) { NetworkRepository.loadPanjin(appContext) }
        if (direct !is NetworkRepository.Result.NeedLogin) return direct
        if (!AuthManager.isLoggedIn(appContext)) {
            return NetworkRepository.Result.NeedLogin("请先登录统一身份认证，再同步盘锦校园网")
        }

        withContext(Dispatchers.Default) { SessionRefresher.ensure(appContext) }
        var auth = runOnce(appContext, host, timeoutMs)
        if (auth is Outcome.NeedLogin) {
            val renewed = withContext(Dispatchers.Default) {
                SessionRefresher.ensure(appContext, force = true)
            }
            if (renewed) auth = runOnce(appContext, host, timeoutMs)
        }
        return when (auth) {
            is Outcome.Authenticated -> {
                val refreshed = withContext(Dispatchers.Default) {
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

            is Outcome.NeedLogin -> NetworkRepository.Result.NeedLogin(auth.message)
            is Outcome.Error -> NetworkRepository.Result.Error(auth.message)
        }
    }

    private sealed interface Outcome {
        data class Authenticated(val overviewJson: String?) : Outcome
        data class NeedLogin(val message: String) : Outcome
        data class Error(val message: String) : Outcome
    }

    private suspend fun runOnce(
        context: Context,
        host: WebHost?,
        timeoutMs: Long
    ): Outcome {
        AuthManager.injectSession(context)
        CookieBridge.flush()
        val engine = runCatching {
            createHiddenWebEngine(host, DESKTOP_UA)
        }.getOrElse { return Outcome.Error("无法创建离屏页面，请重试或打开网页版") }

        var attempts = 0
        var adapterClickCount = 0
        var lastAdapterClickAt = 0L
        var noAdapterTicks = 0
        var casLoginTicks = 0
        var selfUnauthTicks = 0

        suspend fun poll(view: HiddenWebEngine): Outcome? {
            if (attempts >= MAX_ATTEMPTS) {
                return Outcome.Error("盘锦统一认证登录超时，请重试或打开网页版")
            }
            attempts += 1
            val canClickAdapter = adapterClickCount < MAX_ADAPTER_CLICKS &&
                nowMillis() - lastAdapterClickAt >= ADAPTER_COOLDOWN_MS
            val raw = runCatching {
                view.evalJs(SCRIPT.replace("__CAN_CLICK__", canClickAdapter.toString()))
            }.getOrNull()
            val payload = parseJson(raw) ?: return null
            return when (payload.optString("stage")) {
                "self_ok" -> {
                    CookieBridge.flush()
                    runCatching { CookieBridge.syncFromPlatform() }
                    Outcome.Authenticated(payload.optString("overview").takeIf { it.startsWith("{") })
                }

                "self_unauth" -> {
                    selfUnauthTicks += 1
                    if (selfUnauthTicks >= 4) {
                        selfUnauthTicks = 0
                        runCatching { view.load(ModuleCatalog.PANJIN_NETWORK_SELF) }
                    }
                    null
                }

                "sso_clicked" -> {
                    adapterClickCount += 1
                    lastAdapterClickAt = nowMillis()
                    noAdapterTicks = 0
                    Diagnostics.log(context, "盘锦SSO已触发其他登录方式（第${adapterClickCount}次）")
                    null
                }

                "sso_waiting_adapter" -> {
                    if (payload.optBoolean("formReady")) noAdapterTicks += 1
                    if (noAdapterTicks >= 8) {
                        val err = payload.optString("error").trim()
                        Diagnostics.log(context, "盘锦SSO未找到其他登录方式入口: $err")
                        Outcome.NeedLogin(err.ifBlank { "未检测到统一认证入口，请打开网页版登录" })
                    } else {
                        null
                    }
                }

                "sso_cooldown" -> {
                    if (adapterClickCount >= MAX_ADAPTER_CLICKS &&
                        nowMillis() - lastAdapterClickAt >= ADAPTER_COOLDOWN_MS
                    ) {
                        val err = payload.optString("error").trim()
                        Diagnostics.log(context, "盘锦SSO跳转未生效: $err")
                        Outcome.NeedLogin(err.ifBlank { "统一认证未能自动跳转，请打开网页版登录" })
                    } else {
                        null
                    }
                }

                "cas_login" -> {
                    casLoginTicks += 1
                    if (casLoginTicks >= 3) {
                        Outcome.NeedLogin("统一身份认证会话已失效，请重新登录")
                    } else {
                        null
                    }
                }

                else -> null
            }
        }

        var outcome: Outcome? = null
        try {
            withTimeout(timeoutMs) {
                engine.load(ModuleCatalog.PANJIN_NETWORK_SELF)
                while (outcome == null) {
                    delay(INTERVAL_MS)
                    outcome = poll(engine)
                }
            }
        } catch (_: Exception) {
            if (outcome == null) outcome = Outcome.Error("盘锦统一认证登录超时，请重试或打开网页版")
        } finally {
            runCatching { engine.destroy() }
        }
        return outcome ?: Outcome.Error("盘锦统一认证登录超时，请重试或打开网页版")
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
