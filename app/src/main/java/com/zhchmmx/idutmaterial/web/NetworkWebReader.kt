package com.zhchmmx.idutmaterial.web

import android.annotation.SuppressLint
import android.app.Activity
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
import com.zhchmmx.idutmaterial.data.ModuleCatalog
import com.zhchmmx.idutmaterial.data.NetworkRepository
import org.json.JSONObject
import org.json.JSONTokener
import kotlin.math.roundToInt

/**
 * 流量/网费网页兜底读取。
 *
 * 部分网络下 Dr.COM 的 172.20.30.1 状态接口不可达，但官方「网络自助」网页
 * 仍可通过统一认证打开。这里用一个移出屏幕的 WebView 加载官方网页，
 * 轮询页面文字，抽取出「已用流量 / 剩余流量 / 网费余额」。
 */
class NetworkWebReader(
    private val activity: Activity,
    private val onResult: (NetworkRepository.Status) -> Unit,
    private val onFailure: (String) -> Unit
) {

    private var webView: WebView? = null
    private var attempts = 0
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

        with(view.settings) {
            javaScriptEnabled = true
            domStorageEnabled = true
            databaseEnabled = true
            cacheMode = WebSettings.LOAD_DEFAULT
            userAgentString =
                WebSettings.getDefaultUserAgent(activity) + WebActivity.WEISHAO_UA_SUFFIX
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
                if (!finished) view.postDelayed({ poll(view) }, 1000)
            }

            override fun onReceivedError(
                view: WebView,
                request: WebResourceRequest,
                error: WebResourceError
            ) {
                if (request.isForMainFrame) fail("网页加载失败")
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
        view.loadUrl(ModuleCatalog.NETWORK_SELF)
    }

    private fun poll(view: WebView) {
        if (finished || view !== webView) return
        if (attempts >= MAX_ATTEMPTS) {
            fail("网页数据读取超时")
            return
        }
        attempts += 1
        view.evaluateJavascript(SCRIPT) { raw ->
            if (finished) return@evaluateJavascript
            val payload = parse(raw)
            val status = payload?.let { buildStatus(it) }
            if (status != null) {
                finish(status)
            } else {
                view.postDelayed({ poll(view) }, INTERVAL_MS)
            }
        }
    }

    private fun parse(raw: String?): JSONObject? {
        if (raw.isNullOrBlank() || raw == "null") return null
        return runCatching {
            when (val value = JSONTokener(raw).nextValue()) {
                is String -> JSONObject(value)
                is JSONObject -> value
                else -> null
            }
        }.getOrNull()
    }

    private fun buildStatus(payload: JSONObject): NetworkRepository.Status? {
        val used = number(payload.optString("used"))
            ?.let { bytes(it, payload.optString("usedUnit")) }
        val remaining = number(payload.optString("remaining"))
            ?.let { bytes(it, payload.optString("remainingUnit")) }
        val usedBytes = used ?: remaining?.let {
            (NetworkRepository.TOTAL_BYTES - it).coerceAtLeast(0)
        } ?: return null
        if (usedBytes < 0L || usedBytes > NetworkRepository.TOTAL_BYTES * 10) return null
        val feeYuan = number(payload.optString("fee"))
        if (feeYuan != null && (feeYuan < 0.0 || feeYuan > 100_000.0)) return null
        return NetworkRepository.Status(
            usedBytes = usedBytes,
            feeUnits = feeYuan?.let { (it * 10000).roundToInt() },
            ip = null,
            onlineSeconds = null,
            updatedAt = System.currentTimeMillis(),
            source = "web"
        )
    }

    private fun number(value: String): Double? =
        value.replace(",", "").trim().toDoubleOrNull()

    private fun bytes(value: Double, unit: String): Long {
        val factor = when (unit.uppercase()) {
            "TB" -> 1024.0 * 1024.0 * 1024.0 * 1024.0
            "GB", "G" -> 1024.0 * 1024.0 * 1024.0
            "MB", "M" -> 1024.0 * 1024.0
            "KB", "K" -> 1024.0
            else -> 1.0
        }
        return (value * factor).toLong()
    }

    private fun finish(status: NetworkRepository.Status) {
        if (finished) return
        finished = true
        onResult(status)
        destroy()
    }

    private fun fail(message: String) {
        if (finished) return
        finished = true
        onFailure(message)
        destroy()
    }

    fun cancel() {
        finished = true
        destroy()
    }

    private fun destroy() {
        webView?.let { view ->
            view.stopLoading()
            view.loadUrl("about:blank")
            (view.parent as? ViewGroup)?.removeView(view)
            view.destroy()
        }
        webView = null
    }

    companion object {
        private const val MAX_ATTEMPTS = 65
        private const val INTERVAL_MS = 900L

        private val SCRIPT = """
            (function() {
              try {
                var text = document.body ? document.body.innerText : '';
                for (var i = 0; i < window.frames.length; i++) {
                  try { text += '\n' + window.frames[i].document.body.innerText; } catch (e) {}
                }
                text = text.replace(/\u00a0/g, ' ');
                function grab(re) {
                  var m = text.match(re);
                  return m ? m[1] : '';
                }
                var number = '[0-9]+(?:,[0-9]{3})*(?:\\.[0-9]+)?';
                // 按标签从具体到宽泛依次试。正则的 | 是按文本位置取最左匹配，
                // 页面上如果先出现“上月已用流量”，旧的写法会直接把上月那条当成已用流量。
                function grab(labels, withUnit) {
                  for (var i = 0; i < labels.length; i++) {
                    var tail = withUnit
                      ? '[^0-9]*(' + number + ')\\s*(TB|GB|G|MB|M|KB|K)'
                      : '[^0-9]*[¥￥]?\\s*(' + number + ')';
                    var m = text.match(new RegExp(labels[i] + tail, 'i'));
                    if (m) return m;
                  }
                  return null;
                }
                var genericUsed = '(?<!上月)(?<!上周)(?<!昨日)(?:已用流量|已使用流量|使用流量|已用)';
                var usedMatch = grab(['本月已用流量', '本月已用', '本月流量', '套餐内已用', genericUsed], true);
                var remainingMatch = grab(['本月剩余流量', '本月剩余', '套餐剩余', '(?<!上月)(?<!上周)剩余流量', '(?<!上月)(?<!上周)可用流量', '(?<!上月)(?<!上周)剩余'], true);
                var feeMatch = grab(['网费余额', '剩余网费', '账户余额', '余额'], false);
                function val(m, idx) { return m ? m[idx] : ''; }
                var used = val(usedMatch, 1).replace(/,/g, '');
                var usedUnit = val(usedMatch, 2);
                var remaining = val(remainingMatch, 1).replace(/,/g, '');
                var remainingUnit = val(remainingMatch, 2);
                var fee = val(feeMatch, 1).replace(/,/g, '');
                return JSON.stringify({
                  used: used.replace(/,/g, ''),
                  usedUnit: usedUnit,
                  remaining: remaining.replace(/,/g, ''),
                  remainingUnit: remainingUnit,
                  fee: fee.replace(/,/g, '')
                });
              } catch (e) {
                return '';
              }
            })();
        """.trimIndent()
    }
}
