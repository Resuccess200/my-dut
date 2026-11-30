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
        pword: String? = null
    ) {
        prefs(context).edit()
            .putString(KEY_SKEY, skey)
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
                    val path = item.optString("path").ifBlank { "/" }
                    val host = domain.removePrefix(".")
                    // 裸域 dlut.edu.cn 不一定能作为 Cookie URL，用 sso 主机承载上级域 Cookie
                    val cookieHost = if (host == "dlut.edu.cn") "sso.dlut.edu.cn" else host
                    manager.setCookie(
                        "https://$cookieHost/",
                        "$name=$value; Domain=$domain; Path=$path; Max-Age=1209600"
                    )
                }
            } catch (_: Exception) {
                // TGT Cookie 格式异常时忽略，CAS 仍可在网页里手动登录
            }
        }
        manager.flush()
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
