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

/**
 * 网页登录态没有 verify 时的余额兜底。
 *
 * 在 Activity 里挂一个移出屏幕的 WebView，加载官方玉兰卡 H5；
 * 页面用自己的 Cookie 完成登录后，轮询读取 body.innerText 中的
 * 「余额: ¥ 3.10」文本，交给原生 Material 卡片显示。
 *
 * 这样不依赖老一卡通 IP（校外/网络调整后经常连不上），也不用再向用户要密码。
 */
class CardBalanceWebReader(
    private val activity: Activity,
    private val onBalance: (String) -> Unit,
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
            // 玉兰卡 H5 会检查官方客户端 UA，否则会弹“请使用微信/i大工客户端”。
            userAgentString =
                WebSettings.getDefaultUserAgent(activity) + WebActivity.WEISHAO_UA_SUFFIX
            mixedContentMode = WebSettings.MIXED_CONTENT_ALWAYS_ALLOW
        }

        view.setBackgroundColor(Color.TRANSPARENT)
        view.alpha = 0.01f
        view.isClickable = false
        view.isFocusable = false
        view.webViewClient = object : WebViewClient() {
            override fun onPageFinished(view: WebView, url: String?) {
                if (!finished) view.postDelayed({ poll(view) }, 800)
            }

            override fun onReceivedError(
                view: WebView,
                request: WebResourceRequest,
                error: WebResourceError
            ) {
                if (request.isForMainFrame) {
                    fail("网页加载失败：${error.description}")
                }
            }
        }

        // 360×640dp 是正常手机 H5 的视口；移出屏幕，避免影响 Material 页面。
        val density = activity.resources.displayMetrics.density
        val width = (360 * density).toInt()
        val height = (640 * density).toInt()
        val params = FrameLayout.LayoutParams(width, height).apply {
            gravity = Gravity.TOP or Gravity.START
            leftMargin = -width
        }
        activity.addContentView(view, params)
        view.translationX = -10000f
        view.loadUrl(ModuleCatalog.ECARD_HOME)
    }

    private fun poll(view: WebView) {
        if (finished || view !== webView) return
        if (attempts >= MAX_ATTEMPTS) {
            fail("网页余额同步超时")
            return
        }
        attempts += 1
        view.evaluateJavascript(SCRIPT) { raw ->
            if (finished) return@evaluateJavascript
            val value = raw?.trim()?.trim('"')?.trim().orEmpty()
            if (value.matches(Regex("""-?\d+(\.\d{1,2})?"""))) {
                finish(value)
            } else {
                view.postDelayed({ poll(view) }, INTERVAL_MS)
            }
        }
    }

    private fun finish(balance: String) {
        if (finished) return
        finished = true
        onBalance(balance)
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
        private const val MAX_ATTEMPTS = 24
        private const val INTERVAL_MS = 700L

        private val SCRIPT = """
            (function() {
              try {
                var text = document.body ? document.body.innerText : '';
                for (var i = 0; i < window.frames.length; i++) {
                  try { text += '\n' + window.frames[i].document.body.innerText; } catch (e) {}
                }
                var m = text.match(/余额\s*(?:（元）)?\s*[：:]?\s*(?:[¥￥]\s*)?([0-9,]+(?:\.[0-9]{1,2})?)/);
                return m ? m[1].replace(/,/g, '') : '';
              } catch (e) {
                return '';
              }
            })();
        """.trimIndent()
    }
}
