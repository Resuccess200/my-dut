package com.zhchmmx.idut.platform

import android.annotation.SuppressLint
import android.app.Activity
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.FrameLayout
import com.zhchmmx.idutmaterial.compat.WebHost
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import java.lang.ref.WeakReference
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.security.KeyFactory
import java.security.spec.X509EncodedKeySpec
import javax.crypto.Cipher
import kotlin.coroutines.resume
import android.util.Base64 as AndroidBase64

actual object DeviceInfo {
    actual val osVersion: String get() = Build.VERSION.RELEASE.orEmpty()
    actual val model: String get() = Build.MODEL.orEmpty()
}

/** Application / 当前 Activity 引用，供隐藏 WebView 与存储使用。 */
@SuppressLint("StaticFieldLeak")
object AndroidContextHolder {
    lateinit var appContext: android.content.Context
    private var activityRef: WeakReference<Activity>? = null

    fun setActivity(activity: Activity?) {
        activityRef = activity?.let { WeakReference(it) }
    }

    fun activity(): Activity? = activityRef?.get()

    /** 只在「当前记着的就是它」时才清掉，避免后开页面把前面的引用误删。 */
    fun clearActivity(activity: Activity) {
        if (activityRef?.get() === activity) activityRef = null
    }
}

actual object CookieBridge {

    private fun manager(): CookieManager = CookieManager.getInstance()
    private val mainHandler = Handler(Looper.getMainLooper())

    /**
     * WebView 的 CookieManager 全部要求「当前线程有 Looper」，也就是说只能在主线程调用。
     * 数据层在后台线程跑网络，所有 Cookie 操作统一在这里切主线程：
     * 写操作 post 过去（fire-and-forget），读操作阻塞等主线程回填（带超时兜底）。
     */
    private fun onMain(block: () -> Unit) {
        if (Looper.myLooper() == Looper.getMainLooper()) {
            runCatching(block)
        } else {
            mainHandler.post { runCatching(block) }
        }
    }

    private fun onMainSync(timeoutMs: Long = 3000L, block: () -> String?): String? {
        if (Looper.myLooper() == Looper.getMainLooper()) return runCatching(block).getOrNull()
        var result: String? = null
        val latch = CountDownLatch(1)
        mainHandler.post {
            result = runCatching(block).getOrNull()
            latch.countDown()
        }
        latch.await(timeoutMs, TimeUnit.MILLISECONDS)
        return result
    }

    actual fun setAcceptCookie() = onMain { manager().setAcceptCookie(true) }

    actual fun setCookie(url: String, value: String) = onMain { manager().setCookie(url, value) }

    actual fun getCookie(url: String): String? = onMainSync { manager().getCookie(url) }

    actual fun flushAsync() = onMain { manager().flush() }

    actual suspend fun flush() = withContext(Dispatchers.Main) {
        runCatching { manager().flush() }
        Unit
    }

    actual suspend fun clearAll() = withContext(Dispatchers.Main) {
        suspendCancellableCoroutine { cont ->
            runCatching {
                manager().removeAllCookies {
                    runCatching { manager().flush() }
                    if (cont.isActive) cont.resume(Unit)
                }
            }.onFailure {
                if (cont.isActive) cont.resume(Unit)
            }
        }
    }

    actual suspend fun syncFromPlatform() {
        // Android 直接读 CookieManager，无需镜像同步。
    }

    actual fun resetSystemCookieStore() {
        // Android 只有一套 CookieManager，没有需要单独清的旁路存储。
    }

    actual suspend fun prepareRequest(url: String) {
        // OkHttp 没有内置 CookieJar，Cookie 头就是调用方拼的那一份，无需预置。
    }
}

actual object RsaCipher {

    /** 与 APK 内硬编码的 RSA 公钥一致（X.509 SubjectPublicKeyInfo）。 */
    private const val RSA_PUBLIC_KEY =
        "MIGfMA0GCSqGSIb3DQEBAQUAA4GNADCBiQKBgQC56WdUBaNlw4hSWqmccMHk/1u1L4KGch60ewyB0TdLD80hNfuoP8ddXv" +
            "+Ql5de5fmMrlHoX9+fSlCsO7J0/fcDl2GjpgpgBT1wdEPBis4sGmAGzAJ+prIJxjXVmpJFl3ldzqzqA2LGGS/nASPZP" +
            "/z9zhKDv1Z2BFj62RjNSgXIkQIDAQAB"

    actual fun encryptPkcs1(data: ByteArray): ByteArray {
        val keyBytes = AndroidBase64.decode(RSA_PUBLIC_KEY, AndroidBase64.DEFAULT)
        val publicKey = KeyFactory.getInstance("RSA")
            .generatePublic(X509EncodedKeySpec(keyBytes))
        val cipher = Cipher.getInstance("RSA/ECB/PKCS1Padding")
        cipher.init(Cipher.ENCRYPT_MODE, publicKey)
        return cipher.doFinal(data)
    }
}

actual class HiddenWebEngine internal constructor(
    private val view: WebView,
    private val attachedTo: Activity?
) {
    actual suspend fun load(url: String) = withContext(Dispatchers.Main) {
        view.loadUrl(url)
    }

    actual suspend fun evalJs(script: String): String? = withContext(Dispatchers.Main) {
        suspendCancellableCoroutine { cont ->
            view.evaluateJavascript(script) { raw ->
                cont.resume(raw)
            }
        }
    }

    actual suspend fun currentUrl(): String? = withContext(Dispatchers.Main) { view.url }

    actual suspend fun destroy() = withContext(Dispatchers.Main) {
        view.stopLoading()
        (view.parent as? ViewGroup)?.removeView(view)
        view.destroy()
    }
}

@SuppressLint("SetJavaScriptEnabled")
actual suspend fun createHiddenWebEngine(host: WebHost?, userAgent: String): HiddenWebEngine =
    withContext(Dispatchers.Main) {
        // 隐藏 WebView 必须挂在「当前正在显示的 Activity」上，挂到已停止的页面上
        // 时 WebView 会被系统暂停渲染，页面永远加载不完，JS 也抽不到数据。
        val activity = (host as? Activity) ?: AndroidContextHolder.activity()
        val context = activity ?: AndroidContextHolder.appContext
        val view = WebView(context)
        CookieManager.getInstance().apply {
            setAcceptCookie(true)
            setAcceptThirdPartyCookies(view, true)
        }
        with(view.settings) {
            javaScriptEnabled = true
            domStorageEnabled = true
            databaseEnabled = true
            cacheMode = WebSettings.LOAD_DEFAULT
            userAgentString = userAgent
            mixedContentMode = WebSettings.MIXED_CONTENT_ALWAYS_ALLOW
            loadWithOverviewMode = true
            useWideViewPort = true
        }
        view.setBackgroundColor(android.graphics.Color.TRANSPARENT)
        view.alpha = 0.01f
        view.isClickable = false
        view.isFocusable = false

        // 必须显式给 WebViewClient：没有它时 WebView 会把每一次导航交给系统处理，
        // 未登录时页面 302 到 CAS，就会反复拉起系统浏览器。
        view.webViewClient = object : WebViewClient() {
            override fun shouldOverrideUrlLoading(
                view: WebView,
                request: WebResourceRequest
            ): Boolean {
                // http/https 留在本 WebView 里自己加载；其它 scheme 直接吞掉。
                val scheme = request.url.scheme?.lowercase()
                return scheme != "http" && scheme != "https" && scheme != "about"
            }
        }
        // window.open / target=_blank 一律在当前 WebView 消化，避免外部化。
        view.settings.javaScriptCanOpenWindowsAutomatically = false
        view.settings.setSupportMultipleWindows(false)
        view.webChromeClient = WebChromeClient()

        if (activity != null) {
            // 与原工程一致：移出屏幕但挂在 Activity 上，保证页面正常渲染与执行 JS。
            val density = activity.resources.displayMetrics.density
            val width = (360 * density).toInt()
            val height = (640 * density).toInt()
            val params = FrameLayout.LayoutParams(width, height).apply {
                gravity = Gravity.TOP or Gravity.START
                leftMargin = -width
            }
            activity.addContentView(view, params)
            view.translationX = -10000f
        }
        HiddenWebEngine(view, activity)
    }