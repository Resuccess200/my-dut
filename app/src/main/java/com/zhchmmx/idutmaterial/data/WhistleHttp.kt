package com.zhchmmx.idutmaterial.data

import android.content.Context
import android.os.Build
import android.webkit.CookieManager
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

/**
 * whistlenew 接口的公共请求层。
 *
 * 官方 APK 的所有业务请求都会带上 6 个签名 Header（[WhistleSigner]）以及一组
 * 公共参数（b3.a）：school / device_type / platform / uid / city_id /
 * app_version / identity / verify 等。少任何一个都会被学校网关拒绝：
 *   - 缺 verify  -> 10000「verify no」
 *   - verify 错  -> 10001「verify failed」
 *   - 缺签名     -> 401「a is empty」
 * 这里把公共参数和请求逻辑收敛到一处，虚拟卡和网页桥（httpRequestData）共用。
 */
object WhistleHttp {

    const val BASE = "https://service.m.dlut.edu.cn/whistlenew/index.php"

    data class Response(val code: Int, val body: String)

    /** URL 编码：空格用 %20，和官方 URLEncodedUtils 的输出保持一致。 */
    fun encode(params: Map<String, String>): String =
        params.entries.joinToString("&") { (key, value) ->
            "$key=" + URLEncoder.encode(value, "UTF-8").replace("+", "%20")
        }

    fun commonParams(context: Context): LinkedHashMap<String, String> {
        val params = linkedMapOf(
            "school" to "dlut",
            "device_type" to "android",
            "platform" to "android",
            "uid" to (AuthManager.userId(context) ?: "0"),
            "city_id" to "10",
            "app_version" to "3.3.12",
            "equipment_type" to "phone",
            "os_version" to Build.VERSION.RELEASE.orEmpty(),
            "phone_type" to Build.MODEL.orEmpty(),
            "stu_identity" to ""
        )
        AuthManager.studentNumber(context)?.takeIf { it.isNotBlank() }
            ?.let { params["student_number"] = it }
        AuthManager.identity(context)?.takeIf { it.isNotBlank() }
            ?.let { params["identity"] = it }
        AuthManager.verify(context)?.takeIf { it.isNotBlank() }
            ?.let { params["verify"] = it }
        return params
    }

    /**
     * 发一个带学校签名的请求。
     *
     * @param url 完整地址；[params] 会拼成 query（POST 时放进表单）
     * @param rawParams 为 true 时不追加 [commonParams]，完全按调用方给的参数发
     */
    fun call(
        context: Context,
        url: String,
        params: Map<String, String>,
        method: String = "GET",
        headers: Map<String, String> = emptyMap()
    ): Response {
        val query = encode(params)
        val target = when {
            query.isBlank() -> url
            url.contains("?") -> "$url&$query"
            else -> "$url?$query"
        }
        val connection = try {
            (URL(if (method.equals("POST", true)) url else target).openConnection() as HttpURLConnection)
        } catch (e: Exception) {
            return Response(-1, e.message.orEmpty())
        }
        return try {
            connection.connectTimeout = 15_000
            connection.readTimeout = 20_000
            connection.instanceFollowRedirects = false
            connection.requestMethod = method.uppercase()
            connection.setRequestProperty("User-Agent", "Android/${Build.VERSION.RELEASE}")
            connection.setRequestProperty("Accept", "application/json, text/plain, */*")
            CookieManager.getInstance().getCookie(url)
                ?.takeIf { it.isNotBlank() }
                ?.let { connection.setRequestProperty("Cookie", it) }
            headers.forEach { (key, value) -> connection.setRequestProperty(key, value) }
            WhistleSigner.apply(connection, query)
            if (method.equals("POST", true)) {
                connection.doOutput = true
                connection.setRequestProperty(
                    "Content-Type",
                    "application/x-www-form-urlencoded; charset=UTF-8"
                )
                connection.outputStream.use { it.write(query.toByteArray(Charsets.UTF_8)) }
            }
            val code = connection.responseCode
            val stream = if (code in 200..299) connection.inputStream else connection.errorStream
            val body = stream?.bufferedReader()?.use { it.readText() }.orEmpty()
            WhistleSigner.updateServerTime(
                try {
                    org.json.JSONObject(body)
                } catch (_: Exception) {
                    null
                }
            )
            Response(code, body)
        } catch (e: Exception) {
            Response(-1, e.message.orEmpty())
        } finally {
            connection.disconnect()
        }
    }
}
