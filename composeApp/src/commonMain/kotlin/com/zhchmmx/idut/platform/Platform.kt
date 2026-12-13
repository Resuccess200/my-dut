package com.zhchmmx.idut.platform

import com.zhchmmx.idutmaterial.compat.WebHost

/** 设备信息：whistle 公共参数里的 os_version / phone_type。 */
expect object DeviceInfo {
    val osVersion: String
    val model: String
}

/**
 * WebView Cookie 桥。
 *
 * Android 直接读写 android.webkit.CookieManager；iOS 写 WKHTTPCookieStore
 * （异步落盘），同时维护一份内存镜像供 HTTP 层同步读取。
 */
expect object CookieBridge {
    fun setAcceptCookie()
    fun setCookie(url: String, value: String)
    fun getCookie(url: String): String?
    /** Android=CookieManager.flush()；iOS=等待所有异步写入完成。 */
    suspend fun flush()
    /** 非挂起的 flush（原版 CookieManager.flush() 无回调版本用）。 */
    fun flushAsync()
    suspend fun clearAll()
    /** iOS：把 WKHTTPCookieStore 里的 Cookie（如网页登录得到的 CASTGC）同步进内存镜像。 */
    suspend fun syncFromPlatform()
    /** iOS：清掉 NSURLSession 那套遗留 Cookie；Android 无对应物，空实现。 */
    fun resetSystemCookieStore()

    /**
     * 发请求前，把当前会话 Cookie 预置到平台自己的 HTTP Cookie 栈。
     *
     * iOS 的 NSURLSession 只认 NSHTTPCookieStorage，手工拼的 Cookie 头不一定生效；
     * Android 的 OkHttp 没有 CookieJar，手工头就是全部，所以是空实现。
     */
    suspend fun prepareRequest(url: String)
}

/** RSA/ECB/PKCS1Padding 加密（登录密码），公钥内置在各平台实现里。 */
expect object RsaCipher {
    fun encryptPkcs1(data: ByteArray): ByteArray
}

/**
 * 移出屏幕的隐藏 WebView：加载教务页面并注入 JS 抽取成绩/考试数据。
 * Android=android.webkit.WebView，iOS=WKWebView。
 */
expect class HiddenWebEngine {
    suspend fun load(url: String)
    /** 返回 JS 表达式的求值结果（字符串）；两端语义已归一化。 */
    suspend fun evalJs(script: String): String?
    suspend fun currentUrl(): String?
    suspend fun destroy()
}

expect suspend fun createHiddenWebEngine(host: WebHost?, userAgent: String): HiddenWebEngine