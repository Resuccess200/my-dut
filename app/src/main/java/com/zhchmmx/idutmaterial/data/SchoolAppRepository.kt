package com.zhchmmx.idutmaterial.data

import android.content.Context
import android.os.Build
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

/**
 * 官方 iDUT 的模块列表是服务端下发的，体育平台和智慧学工都不写死在 APK 里。
 * 这里直接复用官方 whistlenew 接口，按模块名找到服务端下发的 url/type。
 *
 * 官方请求会带 device_type、verify、school、student_number 等参数，
 * 其中 verify 来自账号登录；没有 verify 时由调用方决定如何提示。
 */
data class SchoolAppEntry(
    val name: String,
    val type: String,
    val url: String,
    val openWith: String?,
    val appId: String?
)

object SchoolAppRepository {

    private const val BASE_URL = "https://service.m.dlut.edu.cn/whistlenew/index.php"
    private const val PREFS_PREFIX = "official_app_"
    private const val SPORTS_CACHE = "sports_official_app"
    private const val KEY_NAME = "name"
    private const val KEY_TYPE = "type"
    private const val KEY_URL = "url"
    private const val KEY_OPEN_WITH = "open_with"
    private const val KEY_APP_ID = "app_id"

    private val SPORTS_KEYWORDS = listOf("体质", "体育", "健身", "校园跑", "运动")

    fun cached(context: Context, cacheKey: String = SPORTS_CACHE): SchoolAppEntry? {
        val prefs = context.getSharedPreferences(prefsName(cacheKey), Context.MODE_PRIVATE)
        val url = prefs.getString(KEY_URL, null)?.takeIf { it.startsWith("http") }
            ?: return null
        return SchoolAppEntry(
            name = prefs.getString(KEY_NAME, "").orEmpty(),
            type = prefs.getString(KEY_TYPE, "").orEmpty(),
            url = url,
            openWith = prefs.getString(KEY_OPEN_WITH, null),
            appId = prefs.getString(KEY_APP_ID, null)
        )
    }

    suspend fun resolve(
        context: Context,
        keywords: List<String> = SPORTS_KEYWORDS,
        cacheKey: String = SPORTS_CACHE,
        force: Boolean = false
    ): SchoolAppEntry? = withContext(Dispatchers.IO) {
        if (!force) cached(context, cacheKey)?.let { return@withContext it }
        val verify = AuthManager.verify(context)?.takeIf { it.isNotBlank() }
            ?: return@withContext null

        val queries = buildList {
            keywords.take(4).forEach { keyword ->
                add("m=app&a=search&name=${enc(keyword)}&list_type=opening")
            }
            keywords.take(2).forEach { keyword ->
                add("m=app&a=search&name=${enc(keyword)}&list_type=all")
            }
            add("m=app&a=opening&offset=0&limit=100&list_type=opening")
        }
        for (query in queries) {
            val entries = runCatching { fetch(context, query, verify) }.getOrNull().orEmpty()
            val hit = pick(entries, keywords) ?: continue
            save(context, hit, cacheKey)
            return@withContext hit
        }
        null
    }

    private fun fetch(context: Context, query: String, verify: String): List<SchoolAppEntry> {
        val skey = AuthManager.skey(context).orEmpty()
        val student = AuthManager.studentNumber(context).orEmpty()
        val extra = buildString {
            append("verify=").append(enc(verify))
            append("&school=dlut")
            append("&device_type=android")
            append("&platform=android")
            append("&uid=0")
            append("&app_version=3.3.12")
            // 官方 aid = WhistleApplication.d()，即登录返回的 my_info.user_id，
            // 不是 Android ID；用错会让服务端把模块列表当成另一个用户。
            val userId = AuthManager.userId(context).orEmpty()
            if (userId.isNotBlank()) append("&aid=").append(enc(userId))
            append("&city_id=10")
            append("&identity=").append(enc(AuthManager.identity(context).orEmpty().ifBlank { "student" }))
            append("&stu_identity=")
            if (student.isNotBlank()) append("&student_number=").append(enc(student))
        }
        val url = "$BASE_URL?$query&$extra"
        val connection = (URL(url).openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = 7_000
            readTimeout = 8_000
            useCaches = false
            setRequestProperty("Accept", "application/json")
            setRequestProperty("User-Agent", "Android/${Build.VERSION.RELEASE}")
            if (skey.isNotBlank()) {
                setRequestProperty("Cookie", "whistlekey=$skey")
                setRequestProperty("trideskey", skey)
            }
            // 官方 whistlenew 的所有请求都需要签名，模块列表也一样。
            WhistleSigner.apply(this, url.substringAfter('?'))
        }
        try {
            if (connection.responseCode !in 200..299) return emptyList()
            val text = connection.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
            val root = JSONObject(text)
            WhistleSigner.updateServerTime(root)
            if (root.has("ret") && root.optInt("ret", 0) != 0) return emptyList()
            if (root.has("errcode") && root.optInt("errcode", 0) != 0) return emptyList()
            val data = root.optJSONObject("data") ?: root
            val array = data.optJSONArray("list_data")
                ?: data.optJSONArray("list")
                ?: data.optJSONArray("apps")
                ?: JSONArray()
            return (0 until array.length()).mapNotNull { index ->
                val item = array.optJSONObject(index) ?: return@mapNotNull null
                val name = item.optString("app_name")
                    .ifBlank { item.optString("name") }
                    .trim()
                val target = item.optString("url")
                    .ifBlank { item.optString("card_url") }
                    .trim()
                if (name.isBlank() || !target.startsWith("http")) return@mapNotNull null
                SchoolAppEntry(
                    name = name,
                    type = item.optString("type").trim(),
                    url = target,
                    openWith = item.optString("open_with").takeIf { it.isNotBlank() },
                    appId = item.optString("app_id").takeIf { it.isNotBlank() }
                )
            }
        } finally {
            connection.disconnect()
        }
    }

    private fun pick(entries: List<SchoolAppEntry>, keywords: List<String>): SchoolAppEntry? {
        for (keyword in keywords) {
            entries.firstOrNull { it.name == keyword && it.url.startsWith("http") }
                ?.let { return it }
        }
        for (keyword in keywords) {
            entries.firstOrNull { it.name.contains(keyword) && it.url.startsWith("http") }
                ?.let { return it }
        }
        return null
    }

    private fun save(context: Context, app: SchoolAppEntry, cacheKey: String) {
        context.getSharedPreferences(prefsName(cacheKey), Context.MODE_PRIVATE).edit()
            .putString(KEY_NAME, app.name)
            .putString(KEY_TYPE, app.type)
            .putString(KEY_URL, app.url)
            .putString(KEY_OPEN_WITH, app.openWith)
            .putString(KEY_APP_ID, app.appId)
            .apply()
    }

    private fun prefsName(cacheKey: String): String {
        return if (cacheKey == SPORTS_CACHE) {
            SPORTS_CACHE
        } else {
            PREFS_PREFIX + cacheKey
        }
    }

    private fun enc(value: String): String = URLEncoder.encode(value, "UTF-8")
}
