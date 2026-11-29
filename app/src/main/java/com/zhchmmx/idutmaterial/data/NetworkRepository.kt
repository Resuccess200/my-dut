package com.zhchmmx.idutmaterial.data

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.Inet4Address
import java.net.URL
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * 校园网自助状态。
 *
 * Dr.COM 的 chkstatus 接口会返回当前 IP 的上网账号状态：
 * flow 是本月已用字节数，fee 是剩余网费（单位 1/10000 元）。
 * 该接口只读取状态，不涉及登录、充值或断网操作。
 */
object NetworkRepository {

    const val TOTAL_BYTES = 150L * 1024 * 1024 * 1024
    private const val API = "http://172.20.30.1/drcom/chkstatus?callback="
    private const val PREFS = "network_status_cache"
    private const val KEY_CACHE = "status"
    private const val MAX_SANE_BYTES = 10L * 1024 * 1024 * 1024 * 1024

    data class Status(
        val usedBytes: Long,
        val feeUnits: Int?,
        val ip: String?,
        val onlineSeconds: Long?,
        val updatedAt: Long,
        val source: String = "direct"
    ) {
        val remainingBytes: Long get() = (TOTAL_BYTES - usedBytes).coerceAtLeast(0L)
        val feeYuan: String?
            get() = feeUnits?.let { String.format(Locale.CHINA, "%.2f", it / 10000.0) }
    }

    sealed interface Result {
        data class Ok(val status: Status) : Result
        data class Error(val message: String) : Result
    }

    fun cached(context: Context): Status? {
        val raw = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getString(KEY_CACHE, null) ?: return null
        return runCatching {
            val json = JSONObject(raw)
            Status(
                usedBytes = json.getLong("used"),
                feeUnits = if (json.has("fee") && !json.isNull("fee")) json.getInt("fee") else null,
                ip = json.optString("ip").takeIf { it.isNotBlank() },
                onlineSeconds = if (json.has("online") && !json.isNull("online")) {
                    json.getLong("online")
                } else null,
                updatedAt = json.getLong("updated"),
                source = json.optString("source", "cache").ifBlank { "cache" }
            )
        }.getOrNull()
    }

    /**
     * 直连接口只有在“当前设备确实在校园网链路”时才可信。
     * 失败会先重试两次；如果返回的 IP 和当前 Wi-Fi 的 IPv4 对不上，直接判失败，
     * 交给网页兜底，避免把别人的账号状态显示成自己的。
     */
    fun load(context: Context? = null): Result {
        if (context != null && !isCampusLikeNetwork(context)) {
            return Result.Error("请稍后重试")
        }
        var last: Result = Result.Error("请稍后重试")
        repeat(2) { attempt ->
            last = loadOnce(context)
            if (last is Result.Ok) return last
            if (attempt == 0) runCatching { Thread.sleep(380L) }
        }
        return last
    }

    private fun loadOnce(context: Context?): Result {
        return try {
            val url = URL(API + "&_t=" + System.currentTimeMillis())
            val connection = (url.openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = 6_000
                readTimeout = 6_000
                useCaches = false
                setRequestProperty("User-Agent", "MyDUT/Android")
                setRequestProperty("Cache-Control", "no-cache")
                setRequestProperty("Pragma", "no-cache")
            }
            val code = connection.responseCode
            val text = if (code in 200..299) {
                connection.inputStream.bufferedReader().use { it.readText() }
            } else {
                connection.errorStream?.bufferedReader()?.use { it.readText() }.orEmpty()
            }
            connection.disconnect()
            if (code !in 200..299) return Result.Error("请稍后重试")

            val start = text.indexOf('{')
            val end = text.lastIndexOf('}')
            if (start < 0 || end <= start) return Result.Error("请稍后重试")
            val json = JSONObject(text.substring(start, end + 1))
            if (json.optInt("result", 0) != 1) return Result.Error("请稍后重试")

            val used = json.optLong("flow", -1L)
            if (used < 0L || used > MAX_SANE_BYTES) return Result.Error("请稍后重试")
            val fee = json.optInt("fee", -1).takeIf { it >= 0 }
            if (fee != null && fee > 10_000_000) return Result.Error("请稍后重试")
            val ip = json.optString("v4ip").takeIf { it.isNotBlank() }
                ?: json.optString("v46ip").takeIf { it.isNotBlank() }
            if (context != null && ip != null) {
                val local = localIpv4(context)
                if (local != null && ip != local) return Result.Error("请稍后重试")
            }
            Result.Ok(
                Status(
                    usedBytes = used,
                    feeUnits = fee,
                    ip = ip,
                    onlineSeconds = json.optLong("oltime", -1L).takeIf { it >= 0L },
                    updatedAt = System.currentTimeMillis(),
                    source = "direct"
                )
            )
        } catch (_: Exception) {
            Result.Error("请稍后重试")
        }
    }

    /**
     * Dr.COM 的 chkstatus 偶尔会在 result=1 的情况下返回 flow=0，
     * 页面轮询也可能在数据还没填好时读到 0。只要本月已经有过非零记录，
     * 就保留上一次有效值，避免页面在 0 和真实流量之间来回跳。
     */
    fun stabilize(context: Context, status: Status): Status {
        if (status.usedBytes > 0L) return status
        val cached = cached(context) ?: return status
        if (cached.usedBytes <= 0L) return status
        if (monthKey(cached.updatedAt) != monthKey(status.updatedAt)) return status
        return status.copy(
            usedBytes = cached.usedBytes,
            updatedAt = cached.updatedAt,
            source = "cache",
            feeUnits = status.feeUnits ?: cached.feeUnits,
            ip = status.ip ?: cached.ip,
            onlineSeconds = status.onlineSeconds ?: cached.onlineSeconds
        )
    }

    private fun monthKey(timeMillis: Long): Int {
        val calendar = java.util.Calendar.getInstance()
        calendar.timeInMillis = timeMillis
        return calendar.get(java.util.Calendar.YEAR) * 100 +
            calendar.get(java.util.Calendar.MONTH)
    }

    fun cache(context: Context, status: Status) {
        val json = JSONObject().apply {
            put("used", status.usedBytes)
            if (status.feeUnits != null) put("fee", status.feeUnits) else put("fee", JSONObject.NULL)
            if (status.ip != null) put("ip", status.ip) else put("ip", "")
            if (status.onlineSeconds != null) put("online", status.onlineSeconds) else put("online", JSONObject.NULL)
            put("updated", status.updatedAt)
            put("source", status.source)
        }
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_CACHE, json.toString())
            .apply()
    }

    fun clearCache(context: Context) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .remove(KEY_CACHE)
            .apply()
    }

    fun timeText(timeMillis: Long): String =
        SimpleDateFormat("M月d日 HH:mm", Locale.CHINA).format(Date(timeMillis))

    fun onlineText(seconds: Long?): String {
        if (seconds == null || seconds <= 0L) return "—"
        val hours = seconds / 3600
        val minutes = (seconds % 3600) / 60
        return if (hours > 0) "${hours}小时${minutes}分" else "${minutes}分钟"
    }

    private fun isCampusLikeNetwork(context: Context): Boolean {
        val manager = context.getSystemService(ConnectivityManager::class.java) ?: return false
        val network = manager.activeNetwork ?: return false
        val caps = manager.getNetworkCapabilities(network) ?: return false
        return caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) ||
            caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET)
    }

    private fun localIpv4(context: Context): String? {
        val manager = context.getSystemService(ConnectivityManager::class.java) ?: return null
        val network = manager.activeNetwork ?: return null
        val link = manager.getLinkProperties(network) ?: return null
        return link.linkAddresses.firstOrNull { address ->
            address.address is Inet4Address && !address.address.isLoopbackAddress
        }?.address?.hostAddress
    }
}
