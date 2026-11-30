package com.zhchmmx.idutmaterial.data

import android.content.Context
import android.webkit.CookieManager
import org.json.JSONArray

/**
 * 登录状态与登录态注入。
 *
 * i大工的原版逻辑（从 APK 反编译确认）不是"网页里登一次 CAS 就完事"，而是：
 *   1. 用学号 + 密码向 service.m.dlut.edu.cn 的 userLoginCas 接口换一个 skey；
 *   2. 把 skey 写成 .dlut.edu.cn 域下的 whistlekey Cookie；
 *   3. 接口同时返回每个业务域名的 CAS TGT Cookie（tgtinfo），官方逐个写进 CookieManager；
 *   4. 之后再打开 H5 应用 / 业务网页，就是已登录状态。
 *
 * 这里把同样的登录态落盘、并在每次打开网页前重新注入，避免 WebView 进程重启后丢 Cookie。
 */
object AuthManager {

    private const val PREFS = "idut_auth"
    private const val KEY_LOGGED = "logged_in"
    private const val KEY_SKEY = "skey"
    private const val KEY_NAME = "display_name"
    private const val KEY_STUDENT = "student_number"
    private const val KEY_TGT = "tgt_json"
    private const val KEY_TGT_AT = "tgt_saved_at"
    private const val KEY_PWORD = "pword"
    private const val KEY_VERIFY = "verify"
    private const val KEY_IDENTITY = "identity"
    private const val KEY_USER_ID = "user_id"
    private const val KEY_SKEY_AT = "skey_saved_at"
    private const val KEY_SKEY_EXPIRES = "skey_expires_hours"
    private const val KEY_SKEY_STATUS = "skey_refresh_status"

    /**
     * CASTGC 的 Path 通常是 /cas，只查 https://sso.dlut.edu.cn 根路径是拿不到的，
     * 必须按真实路径逐个探测——这正是上一版"登录了还显示未登录"的原因。
     */
    private val CAS_PROBE_URLS = listOf(
        "https://sso.dlut.edu.cn/cas/login",
        "https://sso.dlut.edu.cn/cas/",
        "https://sso.dlut.edu.cn/",
        "https://portal.dlut.edu.cn/tp/",
        "https://ehall.dlut.edu.cn/",
        "http://jxgl.dlut.edu.cn/student/"
    )

    private val WHISTLE_HOSTS = listOf(
        "service.m.dlut.edu.cn",
        "apps-xiaoyuan.m.dlut.edu.cn",
        "api.m.dlut.edu.cn",
        "card.m.dlut.edu.cn",
        "lightapp.m.dlut.edu.cn",
        "portal.dlut.edu.cn",
        "ehall.dlut.edu.cn",
        "jxgl.dlut.edu.cn",
        "ecard.dlut.edu.cn",
        "lib.dlut.edu.cn"
    )

    private fun prefs(context: Context) =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun isLoggedIn(context: Context): Boolean {
        if (prefs(context).getBoolean(KEY_LOGGED, false)) return true
        if (!prefs(context).getString(KEY_SKEY, null).isNullOrEmpty()) return true
        return hasCasCookie()
    }

    fun hasCasCookie(): Boolean {
        val manager = CookieManager.getInstance()
        return CAS_PROBE_URLS.any { url ->
            val cookie = manager.getCookie(url) ?: return@any false
            Regex("(^|;)\\s*(CASTGC|TGC)=").containsMatchIn(cookie)
        }
    }

    fun hasWhistleKey(): Boolean {
        val cookie = CookieManager.getInstance()
            .getCookie("https://service.m.dlut.edu.cn/") ?: return false
        return cookie.contains("whistlekey=")
    }

    fun markLoggedIn(context: Context) {
        prefs(context).edit().putBoolean(KEY_LOGGED, true).apply()
        LoginBus.refresh(context)
    }

    fun skey(context: Context): String? = prefs(context).getString(KEY_SKEY, null)

    fun skeySavedAt(context: Context): Long = prefs(context).getLong(KEY_SKEY_AT, 0L)

    /** 登录/续期响应里的 expires_skey，单位小时；缺失按官方默认 7 小时。 */
    fun skeyExpiresHours(context: Context): Int =
        prefs(context).getString(KEY_SKEY_EXPIRES, null)?.toIntOrNull()?.takeIf { it > 0 } ?: 7

    fun skeyRefreshStatus(context: Context): String =
        prefs(context).getString(KEY_SKEY_STATUS, null) ?: "尚未续期过"

    /**
     * 是否该向服务端换一个 skey。
     *
     * 官方 e.p()：距上次拿到 skey 超过 expires_skey / 2 就调 getSkeyInfo。
     * 老版本没记时间，按官方 SKeyInfo 为空的处理：需要换一次。
     */
    fun skeyRefreshDue(context: Context): Boolean {
        if (skey(context).isNullOrBlank()) return false
        val savedAt = skeySavedAt(context)
        if (savedAt <= 0L) return true
        val halfLife = skeyExpiresHours(context) * 3600_000L / 2
        return System.currentTimeMillis() - savedAt >= halfLife
    }

    /** getSkeyInfo 成功后写入新 skey，并立刻重铺 Cookie。 */
    fun updateSkey(context: Context, skey: String, expiresHours: Int?) {
        prefs(context).edit()
            .putString(KEY_SKEY, skey)
            .putLong(KEY_SKEY_AT, System.currentTimeMillis())
            .apply()
        if (expiresHours != null && expiresHours > 0) {
            prefs(context).edit().putString(KEY_SKEY_EXPIRES, expiresHours.toString()).apply()
        }
        injectSession(context)
    }

    fun markSkeyStatus(context: Context, status: String) {
        prefs(context).edit().putString(KEY_SKEY_STATUS, status).apply()
    }

    fun displayName(context: Context): String? =
        prefs(context).getString(KEY_NAME, null)?.takeIf { it.isNotBlank() }

    fun studentNumber(context: Context): String? =
        prefs(context).getString(KEY_STUDENT, null)?.takeIf { it.isNotBlank() }

    /**
     * 官方登录响应顶层的 verify 令牌。玉兰卡等 lightapp 接口用它做免登校验；
     * 网页 CAS 登录没有这个值，原生余额会退回到一卡通页面或网页版。
     */
    fun verify(context: Context): String? =
        prefs(context).getString(KEY_VERIFY, null)?.takeIf { it.isNotBlank() }

    /** 原始 tgtinfo JSON，checkCasService 换票时要原样带上。 */
    fun tgtJson(context: Context): String? =
        prefs(context).getString(KEY_TGT, null)?.takeIf { it.isNotBlank() }

    /** 官方登录/换票返回的 pword 令牌；不是密码，用于免密续 CAS 票据。 */
    fun pword(context: Context): String? =
        prefs(context).getString(KEY_PWORD, null)?.takeIf { it.isNotBlank() }

    fun tgtSavedAt(context: Context): Long = prefs(context).getLong(KEY_TGT_AT, 0L)

    fun identity(context: Context): String? =
        prefs(context).getString(KEY_IDENTITY, null)?.takeIf { it.isNotBlank() }

    /** 官方 b3.a 里的 aid 不是 Android ID，而是登录态 my_info.user_id。 */
    fun userId(context: Context): String? =
        prefs(context).getString(KEY_USER_ID, null)?.takeIf { it.isNotBlank() }

    fun saveWhistleSession(
        context: Context,
        skey: String,
        name: String?,
        studentNumber: String?,
        tgtJson: String?,
        verify: String? = null,
        identity: String? = null,
        userId: String? = null,
        pword: String? = null,
        skeyExpiresHours: Int? = null
    ) {
        prefs(context).edit()
            .putString(KEY_SKEY, skey)
            .putLong(KEY_SKEY_AT, System.currentTimeMillis())
            .putString(
                KEY_SKEY_EXPIRES,
                skeyExpiresHours?.takeIf { it > 0 }?.toString() ?: "7"
            )
            .putString(KEY_SKEY_STATUS, "登录时下发")
            .putString(KEY_NAME, name)
            .putString(KEY_STUDENT, studentNumber)
            .putString(KEY_TGT, tgtJson)
            .putString(KEY_PWORD, pword)
            .putLong(KEY_TGT_AT, if (tgtJson.isNullOrBlank()) 0L else System.currentTimeMillis())
            .putString(KEY_VERIFY, verify)
            .putString(KEY_IDENTITY, identity)
            .putString(KEY_USER_ID, userId)
            .putBoolean(KEY_LOGGED, true)
            .apply()
        injectSession(context)
        LoginBus.refresh(context)
    }

    /**
     * 把 whistlekey 和所有业务域名的 TGT Cookie 注入 WebView。
     * 每次打开 WebActivity 前都会调用一次，避免进程被杀后只剩 SharedPreferences。
     */
    fun injectSession(context: Context) {
        val manager = CookieManager.getInstance()
        manager.setAcceptCookie(true)

        skey(context)?.takeIf { it.isNotBlank() }?.let { key ->
            manager.setCookie(
                "https://dlut.edu.cn/",
                "whistlekey=$key; Domain=.dlut.edu.cn; Path=/; Max-Age=1209600"
            )
            // 再按域名逐个写一遍：有些 WebView 版本对上级域 Cookie 的处理不一致
            for (host in WHISTLE_HOSTS) {
                manager.setCookie("https://$host/", "whistlekey=$key; Max-Age=1209600")
            }
        }

        val tgt = prefs(context).getString(KEY_TGT, null)
        if (!tgt.isNullOrEmpty()) {
            try {
                val array = JSONArray(tgt)
                for (i in 0 until array.length()) {
                    val item = array.optJSONObject(i) ?: continue
                    val name = item.optString("name")
                    val value = item.optString("value")
                    if (name.isBlank() || value.isBlank()) continue
                    var domain = item.optString("domain")
                    if (domain.isBlank()) domain = ".dlut.edu.cn"
                    val host = domain.removePrefix(".")
                    // 裸域 dlut.edu.cn 不一定能作为 Cookie URL，用 sso 主机承载上级域 Cookie
                    val cookieHost = if (host == "dlut.edu.cn") "sso.dlut.edu.cn" else host
                    clearTgtCookie(manager, name, cookieHost, domain)
                    // 官方 InnerBrowser.synCookies：只写 name=value; Max-Age=expires/2，
                    // 不写 Path，半有效期后自动消失，不会有旧票残留。
                    var maxAge = 7200
                    item.optString("expires").trim().toLongOrNull()?.let { maxAge = (it / 2).toInt() }
                    val domainAttr = if (domain.startsWith(".")) "; Domain=$domain" else ""
                    manager.setCookie(
                        "https://$cookieHost/",
                        "$name=$value$domainAttr; Path=/; Max-Age=$maxAge"
                    )
                }
            } catch (_: Exception) {
                // TGT Cookie 格式异常时忽略，CAS 仍可在网页里手动登录
            }
        }
        manager.flush()
    }

    /**
     * 清掉同名旧票。Android WebView 对「同名、不同 Domain / Path」的 Cookie 不会覆盖，
     * 历史版本写过的 host-only、上级域、/cas 路径的旧票会和新的同时存在，
     * 一起发给 CAS 时服务端取到旧票就把人弹回登录页。
     */
    private fun clearTgtCookie(manager: CookieManager, name: String, host: String, domain: String) {
        val domains = listOf("", "Domain=.dlut.edu.cn", "Domain=dlut.edu.cn", "Domain=$domain")
            .distinct()
        for (attr in domains) {
            for (path in listOf("/", "/cas", "/cas/")) {
                manager.setCookie("https://$host/", "$name=;$attr; Path=$path; Max-Age=0")
            }
        }
        // 上级域变体也可能落在其它主机下，按官方 whistlekey 的那组主机再清一遍。
        for (other in WHISTLE_HOSTS) {
            if (other == host) continue
            for (attr in listOf("", "Domain=.dlut.edu.cn")) {
                manager.setCookie("https://$other/", "$name=;$attr; Path=/; Max-Age=0")
            }
        }
    }

    /**
     * 是否该向服务端换一张 CAS 票。
     *
     * 官方在打开教务网页前比较「距上次拿到 tgtinfo 的时间」和第一张票的
     * `expires / 2`：2 小时的票，超过 1 小时就换。这里照同样的规则。
     */
    fun casRefreshDue(context: Context): Boolean {
        val savedAt = tgtSavedAt(context)
        if (savedAt <= 0L) return true
        // 官方把 TGT Cookie 的 Max-Age 写成 expires/2，到期即消失；Cookie 没了就必须换票。
        if (!hasCasCookie()) return true
        val expires = try {
            val array = JSONArray(tgtJson(context).orEmpty())
            array.optJSONObject(0)?.optString("expires")?.toLongOrNull() ?: 28800L
        } catch (_: Exception) {
            28800L
        }
        val ageSeconds = (System.currentTimeMillis() - savedAt) / 1000L
        return ageSeconds > expires / 2
    }

    /** 换票成功后覆盖本地票据；pword 为空时保留旧令牌。 */
    fun updateCasSession(context: Context, tgtJson: String, pword: String?) {
        prefs(context).edit()
            .putString(KEY_TGT, tgtJson)
            .putLong(KEY_TGT_AT, System.currentTimeMillis())
            .apply()
        if (!pword.isNullOrBlank()) {
            prefs(context).edit().putString(KEY_PWORD, pword).apply()
        }
        injectSession(context)
    }

    fun clear(context: Context, onDone: () -> Unit) {
        prefs(context).edit().clear().apply()
        val manager = CookieManager.getInstance()
        manager.removeAllCookies {
            manager.flush()
            LoginBus.refresh(context)
            onDone()
        }
    }
}
