package com.zhchmmx.idutmaterial.data

import android.content.Context

data class SportsSession(
    val token: String,
    val userId: String,
    val apiBase: String
)

/**
 * 体育平台登录态。token/userid 来自平台自己的 localStorage，
 * apiBase 记录登录时实际使用的入口（校内直连或 WebVPN），
 * 原生接口只在这个入口下请求。
 */
object SportsSessionStore {

    private const val PREFS = "sports_session"
    private const val KEY_TOKEN = "token"
    private const val KEY_USER_ID = "user_id"
    private const val KEY_API_BASE = "api_base"
    private const val KEY_MONITORING = "monitoring"

    private fun prefs(context: Context) =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun get(context: Context): SportsSession? {
        val token = prefs(context).getString(KEY_TOKEN, null)?.takeIf { it.isNotBlank() }
            ?: return null
        // userId 不是所有平台页面都会暴露；先保存 token，原生接口能拿到用户信息时再补。
        val userId = prefs(context).getString(KEY_USER_ID, null).orEmpty()
        val apiBase = prefs(context).getString(KEY_API_BASE, null)?.takeIf { it.isNotBlank() }
            ?: return null
        return SportsSession(token, userId, apiBase.trimEnd('/') + "/")
    }

    fun save(context: Context, token: String, userId: String, apiBase: String) {
        if (token.isBlank() || apiBase.isBlank()) return
        prefs(context).edit()
            .putString(KEY_TOKEN, token)
            .putString(KEY_USER_ID, userId)
            .putString(KEY_API_BASE, apiBase.trimEnd('/') + "/")
            .apply()
    }

    fun clear(context: Context) {
        prefs(context).edit()
            .remove(KEY_TOKEN)
            .remove(KEY_USER_ID)
            .remove(KEY_API_BASE)
            .apply()
    }

    fun isMonitoring(context: Context): Boolean =
        prefs(context).getBoolean(KEY_MONITORING, false)

    fun setMonitoring(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean(KEY_MONITORING, enabled).apply()
    }
}
