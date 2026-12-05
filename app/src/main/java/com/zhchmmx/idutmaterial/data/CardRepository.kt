package com.zhchmmx.idutmaterial.data

import android.content.Context
import android.webkit.CookieManager
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

/**
 * 玉兰卡余额读取。
 *
 * 优先走官方 lightapp 接口（HarmonyOS 版 i大工 的卡片/桌面组件也用这条）：
 *   GET https://lightapp.m.dlut.edu.cn/api/library/library/ecard?verify={verify}
 *   返回 data: [{ title, value }]，第一项的 value 就是余额。
 * 其中 verify 来自账号登录响应，网页 CAS 登录没有；没有 verify 时由 CardActivity
 * 启动隐藏 WebView，从官方玉兰卡 H5 的可见文本中同步余额，再交给 Material 卡片展示。
 *
 * 只读余额；充值、流水、挂失仍由官方玉兰卡 H5 处理。
 */
object CardRepository {

    private const val LIGHTAPP_URL =
        "https://lightapp.m.dlut.edu.cn/api/library/library/ecard"

    private const val CACHE = "card_balance_cache"
    private const val CACHE_BALANCE = "balance"

    private const val UA =
        "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 " +
            "(KHTML, like Gecko) Chrome/122.0.0.0 Mobile Safari/537.36"

    data class CardInfo(
        val balance: String,
        val lastTime: String?,
        val source: String
    )

    sealed class Result {
        data class Ok(val info: CardInfo) : Result()
        data class NeedLogin(val message: String) : Result()
        data class Error(
            val message: String,
            val debug: String,
            val needLogin: Boolean = false
        ) : Result()
    }

    fun cached(context: Context): CardInfo? {
        val balance = context.getSharedPreferences(CACHE, Context.MODE_PRIVATE)
            .getString(CACHE_BALANCE, null)
            ?.takeIf { it.isNotBlank() }
            ?: return null
        return CardInfo(balance = balance, lastTime = null, source = "上次同步")
    }

    fun load(context: Context): Result {
        val debug = StringBuilder()
        val verify = AuthManager.verify(context)

        // 有 verify 时走官方签名接口；没有 verify 时也先试一次仅带 whistlekey Cookie
        // 的请求，万一学校接口对已登录 Cookie 放行，就不需要再走网页兜底。
        val lightappUrl = if (verify.isNullOrBlank()) {
            debug.appendLine("本机没有 verify：先尝试仅带 whistlekey Cookie 的 lightapp 请求")
            LIGHTAPP_URL
        } else {
            "$LIGHTAPP_URL?verify=${URLEncoder.encode(verify, "UTF-8")}"
        }
        val response = request(lightappUrl, debug)
        if (response.code in 200..299) {
            parseLightapp(response.body)?.let {
                remember(context, it)
                return Result.Ok(it)
            }
            debug.appendLine("lightapp 返回了，但没有解析到余额")
            debug.appendLine(response.body.take(180))
        } else {
            debug.appendLine("lightapp HTTP ${response.code}")
        }

        if (verify.isNullOrBlank()) {
            return Result.NeedLogin(
                "当前是网页登录态，原生接口需要 verify。正在尝试从官方玉兰卡网页同步余额…"
            )
        }

        return Result.Error(
            message = "没有读到余额。可能是学校接口临时不可用，请稍后重试。",
            debug = debug.toString()
        )
    }

    fun cache(context: Context, balance: String) {
        if (balance.isBlank()) return
        context.getSharedPreferences(CACHE, Context.MODE_PRIVATE)
            .edit()
            .putString(CACHE_BALANCE, balance)
            .apply()
        com.zhchmmx.idutmaterial.widget.WidgetUpdater.updateCard(context)
    }

    private fun remember(context: Context, info: CardInfo) {
        cache(context, info.balance)
    }

    private fun parseLightapp(body: String): CardInfo? {
        val json = try {
            JSONObject(body)
        } catch (_: Exception) {
            return null
        }
        if (json.optInt("errcode", 0) != 0) return null

        val data = json.opt("data") ?: return null
        val items: List<JSONObject> = when (data) {
            is JSONArray -> (0 until data.length()).mapNotNull { data.optJSONObject(it) }
            is JSONObject -> listOf(data)
            else -> emptyList()
        }
        if (items.isEmpty()) return null

        val chosen = items.firstOrNull {
            it.optString("title").contains("余额") || it.optString("title").contains("玉兰")
        } ?: items.first()

        val balance = cleanMoney(chosen.optString("value"))
        if (balance.isBlank()) return null

        val lastTime = listOf("last_time", "lastTime", "update_time", "time")
            .map { chosen.optString(it) }
            .firstOrNull { it.isNotBlank() }

        return CardInfo(
            balance = balance,
            lastTime = lastTime,
            source = "玉兰卡接口"
        )
    }

    private fun cleanMoney(raw: String): String {
        val cleaned = raw
            .replace("\"", "")
            .replace("'", "")
            .replace("¥", "")
            .replace("￥", "")
            .replace("元", "")
            .replace(",", "")
            .trim()
        return Regex("""-?\d+(?:\.\d{1,2})?""").find(cleaned)?.value.orEmpty()
    }

    private data class Response(val code: Int, val body: String, val finalUrl: String)

    private fun request(url: String, debug: StringBuilder): Response {
        var current = url
        var lastCode = -1
        var lastBody = ""
        var lastUrl = url

        for (attempt in 0 until 6) {
            val connection = (URL(current).openConnection() as HttpURLConnection).apply {
                connectTimeout = 15_000
                readTimeout = 20_000
                instanceFollowRedirects = false
                requestMethod = "GET"
                setRequestProperty("User-Agent", UA)
                setRequestProperty("Accept", "application/json, text/html;q=0.9,*/*;q=0.8")
                setRequestProperty("Accept-Language", "zh-CN,zh;q=0.9")
                setRequestProperty("Referer", "https://card.m.dlut.edu.cn/")
                CookieManager.getInstance().getCookie(current)
                    ?.takeIf { it.isNotBlank() }
                    ?.let { setRequestProperty("Cookie", it) }
            }

            val code = try {
                connection.responseCode
            } catch (e: Exception) {
                connection.disconnect()
                debug.appendLine("请求失败 ${redact(current)}：${e.message.orEmpty().take(100)}")
                return Response(-1, "", current)
            }

            lastCode = code
            lastUrl = current
            debug.appendLine("GET ${redact(current)} -> $code")

            if (code in 300..399) {
                val location = connection.getHeaderField("Location")
                connection.disconnect()
                if (location.isNullOrBlank()) break
                current = try {
                    URL(URL(current), location).toString()
                } catch (_: Exception) {
                    break
                }
                continue
            }

            lastBody = try {
                val stream = if (code in 200..299) connection.inputStream else connection.errorStream
                stream?.bufferedReader()?.use { it.readText() }.orEmpty()
            } catch (e: Exception) {
                debug.appendLine("读取响应失败：${e.message.orEmpty().take(100)}")
                ""
            }
            connection.disconnect()
            break
        }

        return Response(lastCode, lastBody, lastUrl)
    }

    private fun redact(url: String): String =
        if (url.contains("verify=")) url.substringBefore("?") + "?verify=***" else url
}
