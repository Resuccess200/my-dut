package com.zhchmmx.idutmaterial.data

import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * GitHub Release 更新检查。
 *
 * 不在客户端内置 GitHub Token；公开仓库只需要读权限。
 * api.github.com 在部分网络下会被限流或直连失败，因此按顺序尝试镜像；
 * 镜像都失败时再用 releases.atom 兜底。
 */
data class UpdateInfo(
    val tagName: String,
    val version: String,
    val releaseNotes: String,
    val downloadUrl: String
)

sealed interface UpdateCheckResult {
    data class Available(val info: UpdateInfo) : UpdateCheckResult
    data class NoUpdate(val latestVersion: String?) : UpdateCheckResult
    data class Failure(val message: String) : UpdateCheckResult
}

object UpdateRepository {

    const val REPO = "zhchmmx/my-dut"
    private const val LATEST_API =
        "https://api.github.com/repos/$REPO/releases/latest"
    private const val LATEST_ASSET =
        "https://github.com/$REPO/releases/latest/download/MyDUT.apk"
    private const val RELEASES_ATOM =
        "https://github.com/$REPO/releases.atom"

    private val API_MIRRORS = listOf(
        "",
        "https://gh-proxy.com/",
        "https://gh-proxy.org/"
    )

    private val ATOM_MIRRORS = listOf(
        "https://gh-proxy.com/",
        "https://gh-proxy.org/",
        ""
    )

    private data class LatestRelease(
        val tagName: String,
        val version: String,
        val notes: String,
        val assetUrl: String
    )

    suspend fun check(currentVersion: String): UpdateCheckResult = withContext(Dispatchers.IO) {
        val latest = try {
            fetchLatest()
        } catch (_: Exception) {
            return@withContext UpdateCheckResult.Failure("检查更新失败，请检查网络后重试。")
        }

        if (latest == null) {
            return@withContext UpdateCheckResult.NoUpdate(null)
        }
        if (compareVersions(latest.version, currentVersion) <= 0) {
            return@withContext UpdateCheckResult.NoUpdate(latest.version)
        }
        UpdateCheckResult.Available(
            UpdateInfo(
                tagName = latest.tagName,
                version = latest.version,
                releaseNotes = latest.notes,
                downloadUrl = latest.assetUrl
            )
        )
    }

    private fun fetchLatest(): LatestRelease? {
        var lastError: Exception? = null
        API_MIRRORS.forEach { prefix ->
            try {
                val text = requestText(
                    url = prefix + LATEST_API,
                    accept = "application/vnd.github+json"
                ) ?: return@forEach
                val root = JSONObject(text)
                val tag = root.optString("tag_name").trim()
                if (tag.isBlank()) return@forEach
                val version = normalizeVersion(tag)
                if (version.isBlank()) return@forEach
                val notes = root.optString("body").trim()
                val assetUrl = root.optJSONArray("assets")
                    ?.let { assets ->
                        (0 until assets.length())
                            .mapNotNull { assets.optJSONObject(it) }
                            .firstOrNull { item ->
                                item.optString("name").endsWith(".apk", ignoreCase = true)
                            }
                            ?.optString("browser_download_url")
                            ?.trim()
                    }
                    ?.takeIf { it.startsWith("http") }
                    ?: LATEST_ASSET
                return LatestRelease(tag, version, notes, assetUrl)
            } catch (e: Exception) {
                lastError = e
            }
        }

        ATOM_MIRRORS.forEach { prefix ->
            try {
                val text = requestText(
                    url = prefix + RELEASES_ATOM,
                    accept = "application/atom+xml"
                ) ?: return@forEach
                val entry = Regex("<entry>(.*?)</entry>", RegexOption.DOT_MATCHES_ALL)
                    .find(text)?.groupValues?.get(1) ?: return@forEach
                val title = Regex("<title>(.*?)</title>", RegexOption.DOT_MATCHES_ALL)
                    .find(entry)?.groupValues?.get(1)?.trim().orEmpty()
                val version = normalizeVersion(title)
                if (version.isBlank()) return@forEach
                return LatestRelease(
                    tagName = title,
                    version = version,
                    notes = "新版本已发布。",
                    assetUrl = LATEST_ASSET
                )
            } catch (e: Exception) {
                lastError = e
            }
        }

        if (lastError != null) throw lastError!!
        return null
    }

    private fun requestText(url: String, accept: String): String? {
        var connection: HttpURLConnection? = null
        return try {
            connection = (URL(url).openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = 12_000
                readTimeout = 18_000
                useCaches = false
                instanceFollowRedirects = true
                setRequestProperty("Accept", accept)
                setRequestProperty("User-Agent", "MyDUT")
            }
            if (connection.responseCode !in 200..299) {
                null
            } else {
                connection.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
            }
        } finally {
            connection?.disconnect()
        }
    }

    fun normalizeVersion(raw: String): String {
        return raw.trim()
            .removePrefix("v")
            .removePrefix("V")
            .substringBefore('-')
            .substringBefore(' ')
            .trim()
    }

    fun compareVersions(a: String, b: String): Int {
        val left = versionParts(a)
        val right = versionParts(b)
        if (left.isEmpty() || right.isEmpty()) return 0
        val count = maxOf(left.size, right.size)
        for (index in 0 until count) {
            val l = left.getOrElse(index) { 0 }
            val r = right.getOrElse(index) { 0 }
            if (l != r) return l.compareTo(r)
        }
        return 0
    }

    private fun versionParts(raw: String): List<Int> {
        return normalizeVersion(raw)
            .split('.')
            .mapNotNull { it.toIntOrNull() }
    }

    val downloadMirrors = listOf(
        "https://gh-proxy.org/",
        "https://ghfast.top/",
        "https://gh-proxy.com/",
        "https://ghproxy.net/"
    )

    fun directFallbackUrl(url: String): String = url

    fun mirrorUrl(prefix: String, url: String): String = prefix + url
}
