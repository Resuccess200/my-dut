package com.zhchmmx.idut.platform

import com.zhchmmx.idut.util.nowMillis
import com.zhchmmx.idutmaterial.compat.PlatformLock
import com.zhchmmx.idutmaterial.compat.WebHost
import com.zhchmmx.idutmaterial.compat.rootViewController
import com.zhchmmx.idut.util.urlHost
import kotlinx.cinterop.CPointerVarOf
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.IntVar
import kotlinx.cinterop.alloc
import kotlinx.cinterop.value
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.ptr
import kotlinx.cinterop.reinterpret
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import platform.Foundation.CFBridgingRelease
import platform.Foundation.CFBridgingRetain
import platform.CoreFoundation.CFDictionaryAddValue
import platform.CoreFoundation.CFDictionaryCreateMutable
import platform.CoreFoundation.CFErrorCopyDescription
import platform.CoreFoundation.CFErrorRefVar
import platform.CoreFoundation.CFNumberCreate
import platform.CoreFoundation.CFRelease
import platform.CoreFoundation.kCFAllocatorDefault
import platform.CoreFoundation.kCFNumberIntType
import platform.CoreGraphics.CGRectMake
import platform.Foundation.NSData
import platform.Foundation.NSDate
import platform.Foundation.NSHTTPCookie
import platform.Foundation.NSHTTPCookieStorage
import platform.Foundation.NSURL
import platform.Foundation.NSURLRequest
import platform.Foundation.timeIntervalSince1970
import platform.Security.SecKeyCreateEncryptedData
import platform.Security.SecKeyCreateWithData
import platform.Security.kSecAttrKeyClass
import platform.Security.kSecAttrKeyClassPublic
import platform.Security.kSecAttrKeySizeInBits
import platform.Security.kSecAttrKeyType
import platform.Security.kSecAttrKeyTypeRSA
import platform.Security.kSecKeyAlgorithmRSAEncryptionPKCS1
import platform.UIKit.UIDevice
import platform.darwin.dispatch_async
import platform.darwin.dispatch_get_main_queue
import platform.posix.pthread_main_np
import platform.WebKit.WKWebView
import platform.WebKit.WKWebViewConfiguration
import platform.WebKit.WKWebsiteDataStore
import kotlin.coroutines.resume
import kotlin.io.encoding.Base64
import kotlin.io.encoding.ExperimentalEncodingApi

actual object DeviceInfo {
    actual val osVersion: String get() = UIDevice.currentDevice.systemVersion
    actual val model: String get() = UIDevice.currentDevice.model
}

/**
 * iOS Cookie 桥：写入 WKHTTPCookieStore（异步），同时维护内存镜像供
 * HTTP 层同步读取；网页里登录产生的 Cookie 通过 syncFromPlatform 拉回镜像。
 */
actual object CookieBridge {

    private data class Mirrored(
        val name: String,
        val value: String,
        val domain: String,
        val hostOnly: Boolean,
        val path: String,
        val expiresAt: Long
    )

    private val mirror = mutableListOf<Mirrored>()
    private var pending = 0

    /**
     * mirror 和 pending 会被 Ktor 的后台线程（读 Cookie / 写 Cookie 回调）和主线程
     * （syncFromPlatform / clearAll）同时访问。裸 ArrayList 在迭代过程中被别处改写，
     * 迭代器的 modCount 校验会抛并发修改异常；Kotlin/Native 上后台队列没人接这个
     * 异常就直接 abort，表现为登录成功后、加载服务列表时随机闪退。
     */
    private val lock = PlatformLock()

    private inline fun <T> locked(block: () -> T): T {
        lock.lock()
        return try {
            block()
        } finally {
            lock.unlock()
        }
    }

    private fun store() = WKWebsiteDataStore.defaultDataStore().httpCookieStore

    /**
     * WKWebsiteDataStore 首次初始化必须在主线程。HTTP 层的 onSetCookies 回调
     * 来自 Ktor 的后台线程，直接碰 WebKit 会触发 WebKit 的 RELEASE_ASSERT，
     * 表现为启动后立刻 EXC_BREAKPOINT / SIGKILL（日志里是
     * WebKit::InitializeWebKit2 -> +[WKWebsiteDataStore defaultDataStore]）。
     */
    private fun runOnMain(block: () -> Unit) {
        if (pthread_main_np() != 0) {
            block()
        } else {
            dispatch_async(dispatch_get_main_queue()) { block() }
        }
    }

    actual fun setAcceptCookie() {
        // WKWebView 默认接受 Cookie。
    }

    actual fun setCookie(url: String, value: String) {
        updateMirror(url, value)
        val nsUrl = NSURL.URLWithString(url) ?: return
        val cookies = NSHTTPCookie.cookiesWithResponseHeaderFields(
            mapOf<Any?, Any?>("Set-Cookie" to value),
            nsUrl
        ).mapNotNull { it as? NSHTTPCookie }
        if (cookies.isEmpty()) return
        // 先把 pending 记上，再切主线程；否则从后台线程调用时，flush()
        // 会在主线程任务真正执行前看到 pending == 0，提前放行登录态注入。
        locked { pending += cookies.size }
        runOnMain {
            val target = store()
            for (cookie in cookies) {
                target.setCookie(cookie) { locked { pending -= 1 } }
            }
        }
    }

    /**
     * NSURLSession 有一套自己的 Cookie 存储（NSHTTPCookieStorage），和 WKWebView 的
     * 不是一回事，系统也不同步。它会把历次原生请求的 Set-Cookie 攒下来，发请求时
     * 自动附加，于是同一个会话名可能带着新旧两个值到达平台，被判成「登录已过期」。
     *
     * 每次拼 Cookie 头之前清空它，等于让 NSURLSession 不再参与 Cookie：只认我们
     * 从 WK 同步过来的那一份，行为和安卓的 OkHttp（没有 CookieJar）一致。
     */
    /** App 启动时清一次历史遗留的系统 Cookie，之后交给运行期自己维护。 */
    actual fun resetSystemCookieStore() = clearSystemCookieStore()

    private fun clearSystemCookieStore() {
        val shared = NSHTTPCookieStorage.sharedHTTPCookieStorage ?: return
        shared.cookies?.forEach { item ->
            (item as? NSHTTPCookie)?.let { shared.deleteCookie(it) }
        }
    }

    actual fun getCookie(url: String): String? {
        val host = urlHost(url)
        if (host.isBlank()) return null
        val path = url.substringAfter("://", url).substringAfter('/', "").let { "/$it" }
            .substringBefore('?')
        val now = nowMillis()
        // 在锁里取一份快照，字符串拼接放到锁外，避免长时间占着锁。
        val matched = locked {
            mirror.filter { c ->
                c.expiresAt > now && matchesDomain(host, c) && path.startsWith(c.path)
            }
        }
        if (matched.isEmpty()) return null
        // 同名 Cookie 只能发一个：WK 里同一个名字可能按不同 path 各存一份
        // （/、/mobilenew/ ...），全拼进请求头等于把新旧两个会话一起递给平台，
        // 平台挑到旧的就判「登录已过期」。取路径最具体的那一份。
        val best = LinkedHashMap<String, Mirrored>()
        for (cookie in matched) {
            val prev = best[cookie.name]
            if (prev == null || cookie.path.length >= prev.path.length) {
                best[cookie.name] = cookie
            }
        }
        return best.values.joinToString("; ") { "${it.name}=${it.value}" }
    }

    /**
     * 把镜像里的 Cookie 灌进 NSURLSession 的那套 Cookie 存储。
     *
     * Ktor 的 Darwin 引擎走 NSURLSession，而 NSURLSession 只认 NSHTTPCookieStorage：
     * 手工拼的 Cookie 头要么被忽略，要么和存储里的旧票叠成两份同名 Cookie，
     * 网关看到两份票会直接 302 回登录页。所以每次请求前，先用当前镜像
     * 重建这个域的 Cookie，让真正发出去的 Cookie 和网页里完全一致。
     */
    actual suspend fun prepareRequest(url: String) {
        val nsUrl = NSURL.URLWithString(url) ?: return
        val host = urlHost(url)
        if (host.isBlank()) return
        val path = url.substringAfter("://", url).substringAfter('/', "").let { "/$it" }
            .substringBefore('?')
        val secure = url.startsWith("https", ignoreCase = true)
        val now = nowMillis()
        val cookies = locked {
            mirror.filter { c ->
                c.expiresAt > now && matchesDomain(host, c) && path.startsWith(c.path)
            }
        }
        withContext(Dispatchers.Main) {
            val storage = NSHTTPCookieStorage.sharedHTTPCookieStorage ?: return@withContext
            // 先清掉这个域上所有旧票，避免同名新旧叠加。
            storage.cookies?.toList()?.forEach { item ->
                val cookie = item as? NSHTTPCookie ?: return@forEach
                val domain = cookie.domain.removePrefix(".")
                if (host == domain || host.endsWith(".$domain")) storage.deleteCookie(cookie)
            }
            for (item in cookies) {
                val header = buildString {
                    append(item.name).append('=').append(item.value)
                    append("; Path=").append(item.path.ifBlank { "/" })
                    if (!item.hostOnly) append("; Domain=").append(item.domain)
                    if (secure) append("; Secure")
                }
                val fields = mapOf<Any?, Any?>("Set-Cookie" to header)
                NSHTTPCookie.cookiesWithResponseHeaderFields(fields, nsUrl)
                    .mapNotNull { it as? NSHTTPCookie }
                    .forEach { storage.setCookie(it) }
            }
        }
    }

    private fun matchesDomain(host: String, cookie: Mirrored): Boolean {
        val domain = cookie.domain.removePrefix(".")
        return if (cookie.hostOnly) host == domain
        else host == domain || host.endsWith(".$domain")
    }

    private fun updateMirror(url: String, raw: String) {
        val parts = raw.split(';').map { it.trim() }
        val first = parts.firstOrNull() ?: return
        val eq = first.indexOf('=')
        if (eq <= 0) return
        val name = first.substring(0, eq).trim()
        val value = first.substring(eq + 1).trim()
        val attrs = parts.drop(1).mapNotNull {
            val i = it.indexOf('=')
            if (i > 0) it.substring(0, i).trim().lowercase() to it.substring(i + 1).trim() else null
        }.toMap()
        val host = urlHost(url)
        val domainAttr = attrs["domain"]
        val domain = domainAttr?.takeIf { it.isNotBlank() } ?: host
        val hostOnly = domainAttr.isNullOrBlank()
        val path = attrs["path"]?.takeIf { it.isNotBlank() } ?: "/"
        val maxAge = attrs["max-age"]?.toLongOrNull()

        // 解析在锁外做完，真正动 mirror 的部分整段加锁：
        // removeAll 本身就是「边迭代边删」，和 getCookie 的 filter 撞上必崩。
        locked {
            if (maxAge != null && maxAge <= 0) {
                val normalized = domain.removePrefix(".")
                mirror.removeAll { c ->
                    c.name == name &&
                        (c.domain.removePrefix(".") == normalized || c.domain == host) &&
                        c.path == path
                }
                return@locked
            }
            val expiresAt = nowMillis() + (maxAge ?: 1_209_600L) * 1000L
            mirror.removeAll { it.name == name && it.domain == domain && it.path == path }
            mirror.add(Mirrored(name, value, domain, hostOnly, path, expiresAt))
        }
    }

    actual fun flushAsync() {
        // iOS 的 Cookie 写入走 WKHTTPCookieStore 异步回调，无需显式 flush。
    }

    actual suspend fun flush() {
        // WKHTTPCookieStore 的写入是异步回调；给一个上限，避免 WebKit
        // 偶发不回调时把打开网页的协程永久卡住。
        val deadline = nowMillis() + 3_000L
        while (locked { pending } > 0 && nowMillis() < deadline) delay(20)
    }

    actual suspend fun clearAll() {
        withContext(Dispatchers.Main) {
            locked { mirror.clear() }
            val cookies = suspendCancellableCoroutine { cont ->
                store().getAllCookies { list ->
                    cont.resume(list.orEmpty())
                }
            }
            for (item in cookies) {
                val cookie = item as? NSHTTPCookie ?: continue
                locked { pending += 1 }
                store().deleteCookie(cookie) { locked { pending -= 1 } }
            }
            while (locked { pending } > 0) delay(20)
            clearSystemCookieStore()
        }
    }

    actual suspend fun syncFromPlatform() {
        withContext(Dispatchers.Main) {
            clearSystemCookieStore()
            val cookies = suspendCancellableCoroutine { cont ->
                store().getAllCookies { list ->
                    cont.resume(list.orEmpty())
                }
            }
            val now = nowMillis()
            val rebuilt = mutableListOf<Mirrored>()
            for (item in cookies) {
                val cookie = item as? NSHTTPCookie ?: continue
                val expiresAt = cookie.expiresDate?.let { (it.timeIntervalSince1970 * 1000).toLong() }
                    ?: (now + 1_209_600_000L)
                rebuilt.add(
                    Mirrored(
                        name = cookie.name,
                        value = cookie.value,
                        domain = cookie.domain,
                        hostOnly = !cookie.domain.startsWith("."),
                        path = cookie.path,
                        expiresAt = expiresAt
                    )
                )
            }
            locked {
                mirror.clear()
                mirror.addAll(rebuilt)
            }
        }
    }
}

actual object RsaCipher {

    /**
     * 与 Android 版同一把公钥的 PKCS#1 RSAPublicKey DER（去掉 X.509 SPKI 头）。
     * SecKeyCreateWithData 的 RSA 公钥要求裸 PKCS#1 格式。
     */
    private const val RSA_PUBLIC_KEY_PKCS1 =
        "MIGJAoGBALnpZ1QFo2XDiFJaqZxwweT/W7UvgoZyHrR7DIHRN0sPzSE1+6g/x11e/5CXl17l+YyuUehf359KUKw7snT99w" +
            "OXYaOmCmAFPXB0Q8GKziwaYAbMAn6msgnGNdWakkWXeV3OrOoDYsYZL+cBI9k//P3OEoO/VnYEWPrZGM1KBciRAgMBAAE="

    @OptIn(ExperimentalForeignApi::class, ExperimentalEncodingApi::class)
    actual fun encryptPkcs1(data: ByteArray): ByteArray {
        val keyBytes = Base64.decode(RSA_PUBLIC_KEY_PKCS1)
        val keyData = keyBytes.toNSData()
        val keyDataRef = CFBridgingRetain(keyData)
            ?: error("SecKeyCreateWithData failed: 无法桥接公钥数据")

        // 这里不能用 Kotlin Map 直接 CFBridgingRetain：它不是 NSDictionary，
        // SecKeyCreateWithData 拿到非字典对象就会直接返回 nil。
        val attributes = CFDictionaryCreateMutable(
            kCFAllocatorDefault,
            0,
            null,
            null
        ) ?: error("SecKeyCreateWithData failed: 无法创建 attributes")
        val keySize = memScoped {
            val size = alloc<IntVar>()
            size.value = 1024
            CFNumberCreate(kCFAllocatorDefault, kCFNumberIntType, size.ptr)
        }
        CFDictionaryAddValue(attributes, kSecAttrKeyType, kSecAttrKeyTypeRSA)
        CFDictionaryAddValue(attributes, kSecAttrKeyClass, kSecAttrKeyClassPublic)
        keySize?.let { CFDictionaryAddValue(attributes, kSecAttrKeySizeInBits, it) }

        val key = try {
            memScoped {
                val error = alloc<CFErrorRefVar>()
                val created = SecKeyCreateWithData(
                    keyDataRef.reinterpret(),
                    attributes,
                    error.ptr
                )
                if (created == null) {
                    val reason = error.value
                        ?.let { CFErrorCopyDescription(it) }
                        ?.let { CFBridgingRelease(it) as? String }
                        ?: "未知错误"
                    error("SecKeyCreateWithData failed: $reason")
                }
                created
            }
        } finally {
            CFRelease(keyDataRef)
            CFRelease(attributes)
            keySize?.let { CFRelease(it) }
        }

        val input = data.toNSData()
        val inputRef = CFBridgingRetain(input)
            ?: error("SecKeyCreateEncryptedData failed: 无法桥接明文")
        val encrypted = try {
            memScoped {
                val error = alloc<CFErrorRefVar>()
                val result = SecKeyCreateEncryptedData(
                    key,
                    kSecKeyAlgorithmRSAEncryptionPKCS1,
                    inputRef.reinterpret(),
                    error.ptr
                )
                if (result == null) {
                    val reason = error.value
                        ?.let { CFErrorCopyDescription(it) }
                        ?.let { CFBridgingRelease(it) as? String }
                        ?: "未知错误"
                    error("SecKeyCreateEncryptedData failed: $reason")
                }
                result
            }
        } finally {
            CFRelease(inputRef)
        }

        return (CFBridgingRelease(encrypted) as NSData).toByteArray()
    }
}

actual class HiddenWebEngine internal constructor(private val view: WKWebView) {

    actual suspend fun load(url: String) = withContext(Dispatchers.Main) {
        val nsUrl = NSURL.URLWithString(url) ?: return@withContext
        view.loadRequest(NSURLRequest.requestWithURL(nsUrl))
    }

    actual suspend fun evalJs(script: String): String? = withContext(Dispatchers.Main) {
        suspendCancellableCoroutine { cont ->
            view.evaluateJavaScript(script) { result, _ ->
                if (cont.isActive) cont.resume(result as? String)
            }
        }
    }

    actual suspend fun currentUrl(): String? = withContext(Dispatchers.Main) {
        view.URL?.absoluteString
    }

    actual suspend fun destroy() = withContext(Dispatchers.Main) {
        view.stopLoading()
        view.removeFromSuperview()
    }
}

@OptIn(ExperimentalForeignApi::class)
actual suspend fun createHiddenWebEngine(host: WebHost?, userAgent: String): HiddenWebEngine =
    withContext(Dispatchers.Main) {
        val configuration = WKWebViewConfiguration()
        configuration.websiteDataStore = WKWebsiteDataStore.defaultDataStore()
        val view = WKWebView(
            frame = CGRectMake(-10000.0, 0.0, 360.0, 640.0),
            configuration = configuration
        )
        view.customUserAgent = userAgent
        view.alpha = 0.01
        view.userInteractionEnabled = false
        // 挂到当前视图树但移出可视区，避免未 attached 的 WKWebView 在 iOS 上被节流导致 SPA 渲染/点击失效。
        rootViewController()?.view?.addSubview(view)
        HiddenWebEngine(view)
    }