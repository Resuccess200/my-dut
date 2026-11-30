package com.zhchmmx.idutmaterial.data

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONObject

/**
 * 教务登录态的按需续期。
 *
 * 官方 APK 不在后台保活，而是在打开教务网页前检查票据年龄：超过第一张票
 * `expires / 2` 就调 `m=user&a=checkCasService`，带上登录时返回的 `tgtinfo`
 * 和 `pword`（服务端令牌，不是密码）换一张新票。换票不需要学号密码。
 *
 * 这里复刻同样的行为：打开课表/考试/成绩前调 [ensure]，该换才换。
 */
object SessionRefresher {

    private val mutex = Mutex()

    /**
     * @param force 页面已经报 NeedLogin 时传 true，跳过年龄判断直接换票。
     * @return true 表示登录态可用（刚续过期或本来就新鲜），可以继续读数据。
     */
    suspend fun ensure(context: Context, force: Boolean = false): Boolean = mutex.withLock {
        withContext(Dispatchers.IO) {
            if (AuthManager.skey(context).isNullOrBlank()) return@withContext false
            AuthManager.injectSession(context)
            if (!force && !AuthManager.casRefreshDue(context)) return@withContext true
            if (refreshCas(context)) return@withContext true
            // 换票失败时，旧票可能还在服务端活着，最后试一次真实业务请求。
            Diagnostics.log(context, "换票失败，回退真实请求")
            ScheduleRepository.touchSession()
        }
    }

    /**
     * 按官方 e.p() 的规则续 skey：距上次拿到 skey 超过 expires_skey / 2 就调
     * `m=statistics&a=getSkeyInfo`。whistlekey Cookie 由 skey 写成，skey 一旦被服务端
     * 判过期，websso / lightapp 类服务都会跳登录页。失败时保留旧 skey。
     */
    suspend fun ensureSkey(context: Context) = withContext(Dispatchers.IO) {
        if (!AuthManager.skeyRefreshDue(context)) return@withContext
        val params = linkedMapOf("m" to "statistics", "a" to "getSkeyInfo")
        WhistleHttp.commonParams(context).forEach { (key, value) ->
            if (!params.containsKey(key)) params[key] = value
        }
        val response = WhistleHttp.call(context, WhistleHttp.BASE, params)
        val root = runCatching { JSONObject(response.body) }.getOrNull()
        val data = root?.optJSONObject("data")
        val skey = data?.optString("skey")?.trim().orEmpty()
        if (response.code !in 200..299 || root == null || root.optInt("ret", -1) != 0 || skey.isBlank()) {
            AuthManager.markSkeyStatus(
                context,
                "失败 http=${response.code} ret=${root?.optInt("ret", -1)} " +
                    "errcode=${root?.optInt("errcode", 0)}"
            )
            Diagnostics.log(context, "skey续期失败 ${AuthManager.skeyRefreshStatus(context)}")
            return@withContext
        }
        val expires = data?.optString("expires_skey")?.trim()?.toIntOrNull()
        AuthManager.updateSkey(context, skey, expires)
        AuthManager.markSkeyStatus(
            context,
            "成功 " + java.text.SimpleDateFormat("MM-dd HH:mm", java.util.Locale.CHINA)
                .format(java.util.Date()) + " 有效期${expires ?: "未知"}h"
        )
        Diagnostics.log(context, "skey续期成功 有效期${expires ?: "未知"}h")
    }

    /** 调官方 checkCasService 换一张新票。 */
    private fun refreshCas(context: Context): Boolean {
        val tgtJson = AuthManager.tgtJson(context) ?: return false
        val pword = AuthManager.pword(context) ?: return false
        val student = AuthManager.studentNumber(context) ?: return false

        val params = linkedMapOf(
            "m" to "user",
            "a" to "checkCasService",
            "tgtinfo" to tgtJson,
            "pword" to pword,
            "student_number" to student
        )
        // 官方 a3 会补 school / device_type / platform / uid / city_id / verify 等公共参数。
        WhistleHttp.commonParams(context).forEach { (key, value) ->
            if (!params.containsKey(key)) params[key] = value
        }

        val response = WhistleHttp.call(context, WhistleHttp.BASE, params)
        val root = runCatching { JSONObject(response.body) }.getOrNull()
        val data = root?.optJSONObject("data")
        // 官方 UserLoginResult.needReLogin(): data.code == 401
        val code = data?.optInt("code", 0) ?: 0
        val tgt = data?.optJSONArray("tgtinfo")
        if (response.code !in 200..299 || root == null || root.optInt("ret", -1) != 0 ||
            code == 401 || tgt == null || tgt.length() == 0
        ) {
            Diagnostics.log(
                context,
                "换票失败 http=${response.code} ret=${root?.optInt("ret", -1)} " +
                    "errcode=${root?.optInt("errcode", 0)} code=$code tgt=${tgt?.length() ?: -1}"
            )
            return false
        }
        val newPword = data.optString("pword").takeIf { it.isNotBlank() }
        AuthManager.updateCasSession(context, tgt.toString(), newPword)
        Diagnostics.log(context, "换票成功 ${tgt.length()} 张")
        return true
    }
}
