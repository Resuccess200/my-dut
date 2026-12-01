package com.zhchmmx.idutmaterial.data

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject

/**
 * 玉兰卡「虚拟卡」（出示二维码消费）。
 *
 * 和官方 i大工 的原生页面（MyCardActivity）走同一套接口：
 *   1. GET m=QRCode&a=generateTimeLimitedStr&ver_type=myCard
 *      返回 data.url（二维码内容）和 data.eStr；
 *   2. 二维码被食堂机具扫走后，轮询 m=user&a=getSchoolCardResult&qr_id=<url 最后一段>
 *      拿到支付结果（result / description）。
 *
 * 二维码是学校服务端按时间生成的，本地无法离线构造，因此必须带 verify。
 */
object VirtualCardRepository {

    /**
     * 虚拟卡入口总开关。食堂机具目前不认这个二维码，先下线入口；
     * 代码保留，要恢复时改回 true 即可。二维码仍可在玉兰卡网页版里出示。
     */
    const val FEATURE_ENABLED = false

    /** 官方二维码有效期约 5 分钟，刷新一次即可。 */
    const val QR_VALID_SECONDS = 300

    data class Card(val url: String, val extra: String?)

    data class PayResult(val ok: Boolean, val title: String, val description: String?)

    sealed interface Result {
        data class Ok(val card: Card) : Result
        data class NeedLogin(val message: String) : Result
        data class Error(val message: String) : Result
    }

    suspend fun generate(context: Context): Result = withContext(Dispatchers.IO) {
        val params = WhistleHttp.commonParams(context)
        params["m"] = "QRCode"
        params["a"] = "generateTimeLimitedStr"
        params["ver_type"] = "myCard"
        val response = WhistleHttp.call(context, WhistleHttp.BASE, params)
        if (response.code == -1) {
            return@withContext Result.Error("网络请求失败，请稍后重试")
        }
        val json = try {
            JSONObject(response.body)
        } catch (_: Exception) {
            return@withContext Result.Error("服务器返回异常（HTTP ${response.code}）")
        }
        val errcode = json.optInt("errcode", -1)
        if (errcode != 0) {
            val message = json.optString("errmsg").ifBlank { "生成虚拟卡失败（$errcode）" }
            return@withContext if (errcode == 10000 || errcode == 10001 || errcode == 401) {
                Result.NeedLogin("虚拟卡需要有效的登录状态，请用学号密码重新登录一次")
            } else {
                Result.Error(message)
            }
        }
        val data = json.optJSONObject("data")
            ?: return@withContext Result.Error("没有拿到二维码数据")
        val url = data.optString("url")
        if (url.isBlank()) {
            return@withContext Result.Error("二维码内容为空，请稍后重试")
        }
        Result.Ok(Card(url = url, extra = data.optString("eStr").ifBlank { null }))
    }

    /** 轮询支付结果；没有结果时返回 null。 */
    suspend fun poll(context: Context, card: Card): PayResult? = withContext(Dispatchers.IO) {
        val qrId = card.url.substringAfterLast('/').takeIf { it.isNotBlank() } ?: return@withContext null
        val params = WhistleHttp.commonParams(context)
        params["m"] = "user"
        params["a"] = "getSchoolCardResult"
        params["qr_id"] = qrId
        val response = WhistleHttp.call(context, WhistleHttp.BASE, params)
        if (response.code !in 200..299) return@withContext null
        val json = try {
            JSONObject(response.body)
        } catch (_: Exception) {
            return@withContext null
        }
        if (json.optInt("errcode", -1) != 0) return@withContext null
        val data = json.optJSONObject("data") ?: return@withContext null
        val title = data.optString("result").ifBlank { "支付成功" }
        val description = data.optString("description").ifBlank { null }
        PayResult(ok = true, title = title, description = description)
    }
}
