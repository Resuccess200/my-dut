package com.zhchmmx.idutmaterial.data

import android.content.Context
import android.os.Build
import android.webkit.CookieManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

/**
 * “全部服务”页专用：只做原版服务端列表的镜像。
 *
 * 和 ModuleCatalog / SchoolAppRepository 没有联动：
 * - 拉到的条目原样保留，不去重、不排序、不合并；
 * - 单独缓存，单独失败提示；
 * - 点击统一交给 WebActivity，不查本地原生模块。
 *
 * 接口和参数沿用官方 iDUT 的 whistlenew：
 * m=app&a=opening&offset=...&limit=...&list_type=opening
 */
data class OfficialAppEntry(
    val appId: String,
    val name: String,
    val type: String,
    val url: String,
    val openWith: String?,
    val icon: String?,
    val category: String?,
    val description: String
)

sealed interface OfficialAppResult {
    data class Ok(
        val entries: List<OfficialAppEntry>,
        val fromCache: Boolean,
        val savedAt: Long
    ) : OfficialAppResult

    data class Failure(
        val message: String,
        val needLogin: Boolean = false
    ) : OfficialAppResult
}

object OfficialAppRepository {

    private const val BASE_URL = "https://service.m.dlut.edu.cn/whistlenew/index.php"
    private const val CACHE_FILE = "official_all_services_v2.json"
    private const val PAGE_SIZE = 45
    private const val MAX_PAGES = 10

    /**
     * 原版服务大厅默认按“人气 / 全部分类”打开，请求里会带
     * type=popularity&category=all；如果服务端配置变了，再退回无筛选请求。
     * 这几个请求都是官方列表，只是筛选条件不同，不在客户端做排序或去重。
     */
    private data class QueryVariant(
        val listType: String,
        val filters: String
    )

    private val QUERY_VARIANTS = listOf(
        QueryVariant(listType = "opening", filters = "&type=popularity&category=all"),
        QueryVariant(listType = "opening", filters = "&type=time&category=all"),
        QueryVariant(listType = "opening", filters = ""),
        QueryVariant(listType = "all", filters = "&type=popularity&category=all")
    )

    private data class Cache(
        val entries: List<OfficialAppEntry>,
        val savedAt: Long
    )

    private data class Page(
        val entries: List<OfficialAppEntry>,
        val total: Int
    )

    private class NeedLoginException : Exception()

    private class VariantFailedException : Exception()

    suspend fun load(context: Context, force: Boolean = false): OfficialAppResult =
        withContext(Dispatchers.IO) {
            if (!force) {
                readCache(context)?.let {
                    return@withContext OfficialAppResult.Ok(
                        entries = it.entries,
                        fromCache = true,
                        savedAt = it.savedAt
                    )
                }
            }

            val verify = AuthManager.verify(context)?.takeIf { it.isNotBlank() }
            val skey = AuthManager.skey(context)?.takeIf { it.isNotBlank() }
            val webCookie = webCookie()
            if (verify == null && skey == null && webCookie.isBlank()) {
                return@withContext OfficialAppResult.Failure(
                    message = "请先登录，再查看学校下发的原版服务列表。",
                    needLogin = true
                )
            }

            val entries = mutableListOf<OfficialAppEntry>()
            var offset = 0
            var total = -1
            var pageCount = 0
            var selectedVariant: QueryVariant? = null
            var lastPageSignature: String? = null

            while (pageCount < MAX_PAGES) {
                val page = try {
                    if (selectedVariant == null) {
                        var firstPage: Page? = null
                        for (variant in QUERY_VARIANTS) {
                            val candidate = try {
                                fetchPage(context, verify, offset, variant)
                            } catch (_: VariantFailedException) {
                                continue
                            }
                            if (candidate.entries.isNotEmpty()) {
                                selectedVariant = variant
                                firstPage = candidate
                                break
                            }
                        }
                        firstPage ?: return@withContext OfficialAppResult.Failure(
                            message = "服务端没有接受原版列表请求，请稍后重试或重新登录。",
                            needLogin = false
                        )
                    } else {
                        fetchPage(context, verify, offset, selectedVariant!!)
                    }
                } catch (_: NeedLoginException) {
                    return@withContext OfficialAppResult.Failure(
                        message = "当前登录态拿不到原版服务列表，请退出后使用账号密码重新登录。",
                        needLogin = true
                    )
                } catch (_: Exception) {
                    return@withContext OfficialAppResult.Failure(
                        message = "服务列表暂时拉取不到，请检查网络后重试。",
                        needLogin = false
                    )
                }

                val signature = page.entries.take(3).joinToString("|") {
                    "${it.appId}:${it.name}:${it.url}"
                }
                if (signature == lastPageSignature) break
                lastPageSignature = signature
                entries.addAll(page.entries)
                if (page.total > 0) total = page.total
                if (page.entries.isEmpty()) break
                if (page.total > 0 && offset + page.entries.size >= page.total) break
                if (page.entries.size < PAGE_SIZE) break
                offset += PAGE_SIZE
                pageCount += 1
            }

            if (entries.isEmpty()) {
                return@withContext OfficialAppResult.Failure(
                    message = "学校服务端这次没有返回服务列表，请稍后重试。",
                    needLogin = false
                )
            }

            val savedAt = System.currentTimeMillis()
            saveCache(context, entries, savedAt)
            OfficialAppResult.Ok(
                entries = entries,
                fromCache = false,
                savedAt = savedAt
            )
        }

    private fun fetchPage(
        context: Context,
        verify: String?,
        offset: Int,
        variant: QueryVariant
    ): Page {
        val query = "m=app&a=opening&offset=$offset&limit=$PAGE_SIZE" +
            "&list_type=${variant.listType}${variant.filters}"
        val extra = buildString {
            if (!verify.isNullOrBlank()) {
                append("verify=").append(enc(verify))
                append('&')
            }
            append("school=dlut")
            append("&device_type=android")
            append("&platform=android")
            append("&uid=0")
            append("&app_version=3.3.12")
            // 官方 aid 是登录返回的 user_id，不是 Android ID。
            AuthManager.userId(context)?.takeIf { it.isNotBlank() }?.let {
                append("&aid=").append(enc(it))
            }
            append("&city_id=10")
            append("&identity=").append(
                enc(AuthManager.identity(context).orEmpty().ifBlank { "student" })
            )
            append("&stu_identity=")
            AuthManager.studentNumber(context)?.takeIf { it.isNotBlank() }?.let {
                append("&student_number=").append(enc(it))
            }
        }
        val url = "$BASE_URL?$query&$extra"
        val skey = AuthManager.skey(context).orEmpty()
        // 账号登录时只用 skey，避免 CookieManager 里残留的网页登录 Cookie
        // 覆盖掉同一域名下的 whistlekey；没有 skey 时才退回网页 Cookie。
        val cookieHeader = if (skey.isNotBlank()) "whistlekey=$skey" else webCookie()
        val connection = (URL(url).openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = 8_000
            readTimeout = 10_000
            useCaches = false
            setRequestProperty("Accept", "application/json")
            setRequestProperty("User-Agent", "Android/${Build.VERSION.RELEASE}")
            if (cookieHeader.isNotBlank()) {
                setRequestProperty("Cookie", cookieHeader)
            }
            if (skey.isNotBlank()) {
                setRequestProperty("trideskey", skey)
            }
            WhistleSigner.apply(this, url.substringAfter('?'))
        }

        try {
            val code = connection.responseCode
            if (code == 401 || code == 403) throw NeedLoginException()
            if (code !in 200..299) throw IllegalStateException()

            val text = connection.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
            val root = JSONObject(text)
            WhistleSigner.updateServerTime(root)
            val errcode = root.optInt("errcode", 0)
            val errmsg = root.optString("errmsg").orEmpty()
            if (errcode != 0) {
                if (errcode in 10000..10001 || errmsg.contains("verify", ignoreCase = true)) {
                    throw NeedLoginException()
                }
                throw VariantFailedException()
            }
            if (root.has("ret") && root.optInt("ret", 0) != 0) throw VariantFailedException()

            val data = root.optJSONObject("data") ?: root
            val array = data.optJSONArray("list_data")
                ?: data.optJSONArray("list")
                ?: data.optJSONArray("apps")
                ?: JSONArray()
            val total = data.optInt("total", -1)
            val entries = (0 until array.length()).mapNotNull { index ->
                val item = array.optJSONObject(index) ?: return@mapNotNull null
                val name = item.optString("app_name")
                    .ifBlank { item.optString("name") }
                    .trim()
                if (name.isBlank()) return@mapNotNull null
                // 官方 url 为空时，部分条目把地址放在 card_url。
                val target = item.optString("url")
                    .ifBlank { item.optString("card_url") }
                    .trim()
                OfficialAppEntry(
                    appId = item.optString("app_id").trim(),
                    name = name,
                    type = item.optString("type").trim(),
                    url = target,
                    openWith = item.optString("open_with").takeIf { it.isNotBlank() },
                    icon = normalizeIcon(item.optString("icon")),
                    category = item.optString("category").takeIf { it.isNotBlank() },
                    description = item.optString("describe").trim()
                )
            }
            return Page(entries = entries, total = total)
        } finally {
            connection.disconnect()
        }
    }

    private fun readCache(context: Context): Cache? {
        return runCatching {
            val file = File(context.filesDir, CACHE_FILE)
            if (!file.exists()) return null
            val root = JSONObject(file.readText(Charsets.UTF_8))
            val array = root.optJSONArray("entries") ?: return null
            val entries = (0 until array.length()).mapNotNull { index ->
                val item = array.optJSONObject(index) ?: return@mapNotNull null
                val name = item.optString("name").trim()
                if (name.isBlank()) return@mapNotNull null
                OfficialAppEntry(
                    appId = item.optString("app_id").trim(),
                    name = name,
                    type = item.optString("type").trim(),
                    url = item.optString("url").trim(),
                    openWith = item.optString("open_with").takeIf { it.isNotBlank() },
                    icon = normalizeIcon(item.optString("icon")),
                    category = item.optString("category").takeIf { it.isNotBlank() },
                    description = item.optString("describe").trim()
                )
            }
            if (entries.isEmpty()) return null
            Cache(entries = entries, savedAt = root.optLong("saved_at", 0L))
        }.getOrNull()
    }

    private fun saveCache(context: Context, entries: List<OfficialAppEntry>, savedAt: Long) {
        runCatching {
            val array = JSONArray()
            entries.forEach { entry ->
                array.put(
                    JSONObject()
                        .put("app_id", entry.appId)
                        .put("name", entry.name)
                        .put("type", entry.type)
                        .put("url", entry.url)
                        .put("open_with", entry.openWith)
                        .put("icon", entry.icon)
                        .put("category", entry.category)
                        .put("describe", entry.description)
                )
            }
            val root = JSONObject()
                .put("saved_at", savedAt)
                .put("entries", array)
            val target = File(context.filesDir, CACHE_FILE)
            val temp = File(context.filesDir, "$CACHE_FILE.tmp")
            temp.writeText(root.toString(), Charsets.UTF_8)
            if (target.exists()) target.delete()
            temp.renameTo(target)
        }
    }

    private fun normalizeIcon(raw: String): String? {
        val value = raw.trim()
        if (value.isBlank()) return null
        return when {
            value.startsWith("http://") || value.startsWith("https://") -> value
            value.startsWith("//") -> "https:$value"
            else -> "https://store.m.dlut.edu.cn/${value.trimStart('/')}"
        }
    }

    private fun webCookie(): String {
        return runCatching {
            CookieManager.getInstance().getCookie(BASE_URL).orEmpty()
        }.getOrDefault("")
    }

    private fun enc(value: String): String = URLEncoder.encode(value, "UTF-8")
}
