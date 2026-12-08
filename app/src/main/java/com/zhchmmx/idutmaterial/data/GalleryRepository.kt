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

/**
 * 原版首页 banner（m=orginfo&a=getGallery）的镜像。
 *
 * 接口返回 data.carousel_gallery[]：id / title / pic_uri / url / status，
 * 原版客户端不按 status 过滤，有几张展示几张，这里保持一致。
 * 需要登录态（verify / whistlekey），拿不到就返回空列表，界面上不占位。
 */
data class GalleryBanner(
    val id: String,
    val title: String,
    val picUri: String,
    val url: String
)

object GalleryRepository {

    private const val CACHE_FILE = "gallery_banner_v1.json"

    suspend fun load(context: Context, force: Boolean = false): List<GalleryBanner> =
        withContext(Dispatchers.IO) {
            if (!force) {
                readCache(context)?.let { return@withContext it }
            }
            val verify = AuthManager.verify(context)?.takeIf { it.isNotBlank() }
            val skey = AuthManager.skey(context)?.takeIf { it.isNotBlank() }
            val webCookie = runCatching {
                CookieManager.getInstance().getCookie(WhistleHttp.BASE).orEmpty()
            }.getOrDefault("")
            if (verify == null && skey == null && webCookie.isBlank()) {
                return@withContext emptyList()
            }

            val banners = runCatching { fetch(context, skey, webCookie) }.getOrNull()
            if (banners.isNullOrEmpty()) {
                return@withContext readCache(context).orEmpty()
            }
            saveCache(context, banners)
            banners
        }

    private fun fetch(context: Context, skey: String?, webCookie: String): List<GalleryBanner> {
        // 签名对参数顺序敏感：公共参数在前，m/a 在后（实测反了会 401）。
        val params = WhistleHttp.commonParams(context)
        params["m"] = "orginfo"
        params["a"] = "getGallery"
        val url = "${WhistleHttp.BASE}?${WhistleHttp.encode(params)}"

        val cookieHeader = if (!skey.isNullOrBlank()) "whistlekey=$skey" else webCookie
        val connection = (URL(url).openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = 8_000
            readTimeout = 10_000
            useCaches = false
            setRequestProperty("Accept", "application/json")
            setRequestProperty("User-Agent", "Android/${Build.VERSION.RELEASE}")
            if (cookieHeader.isNotBlank()) setRequestProperty("Cookie", cookieHeader)
            if (!skey.isNullOrBlank()) setRequestProperty("trideskey", skey)
            WhistleSigner.apply(this, url.substringAfter('?'))
        }
        try {
            val code = connection.responseCode
            if (code !in 200..299) return emptyList()
            val text = connection.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
            val root = JSONObject(text)
            WhistleSigner.updateServerTime(root)
            if (root.optInt("errcode", 0) != 0) return emptyList()
            if (root.has("ret") && root.optInt("ret", 0) != 0) return emptyList()

            val data = root.optJSONObject("data") ?: return emptyList()
            val array = data.optJSONArray("carousel_gallery") ?: JSONArray()
            return (0 until array.length()).mapNotNull { index ->
                val item = array.optJSONObject(index) ?: return@mapNotNull null
                val pic = normalizePic(item.optString("pic_uri"))
                if (pic.isBlank()) return@mapNotNull null
                GalleryBanner(
                    id = item.optString("id").trim(),
                    title = item.optString("title").trim(),
                    picUri = pic,
                    url = item.optString("url").trim()
                )
            }
        } finally {
            connection.disconnect()
        }
    }

    private fun normalizePic(raw: String): String {
        val value = raw.trim()
        return when {
            value.isBlank() -> ""
            value.startsWith("http://") || value.startsWith("https://") -> value
            value.startsWith("//") -> "https:$value"
            else -> "https://store.m.dlut.edu.cn/${value.trimStart('/')}"
        }
    }

    private fun readCache(context: Context): List<GalleryBanner>? {
        return runCatching {
            val file = File(context.filesDir, CACHE_FILE)
            if (!file.exists()) return null
            val array = JSONObject(file.readText(Charsets.UTF_8)).optJSONArray("entries")
                ?: return null
            val entries = (0 until array.length()).mapNotNull { index ->
                val item = array.optJSONObject(index) ?: return@mapNotNull null
                val pic = item.optString("pic_uri").trim()
                if (pic.isBlank()) return@mapNotNull null
                GalleryBanner(
                    id = item.optString("id").trim(),
                    title = item.optString("title").trim(),
                    picUri = pic,
                    url = item.optString("url").trim()
                )
            }
            entries.ifEmpty { null }
        }.getOrNull()
    }

    private fun saveCache(context: Context, banners: List<GalleryBanner>) {
        runCatching {
            val array = JSONArray()
            banners.forEach { banner ->
                array.put(
                    JSONObject()
                        .put("id", banner.id)
                        .put("title", banner.title)
                        .put("pic_uri", banner.picUri)
                        .put("url", banner.url)
                )
            }
            val target = File(context.filesDir, CACHE_FILE)
            val temp = File(context.filesDir, "$CACHE_FILE.tmp")
            temp.writeText(JSONObject().put("entries", array).toString(), Charsets.UTF_8)
            if (target.exists()) target.delete()
            temp.renameTo(target)
        }
    }
}
