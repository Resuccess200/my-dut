package com.zhchmmx.idutmaterial.data

import com.zhchmmx.idutmaterial.compat.formatString
import com.zhchmmx.idutmaterial.compat.getSharedPreferences
import com.zhchmmx.idutmaterial.compat.URLDecoder

import com.zhchmmx.idutmaterial.compat.PlatformContext as Context
import com.zhchmmx.idutmaterial.compat.NetworkProbe
import com.zhchmmx.idut.json.JSONObject
import com.zhchmmx.idut.http.Http
import com.zhchmmx.idut.platform.CookieBridge
import com.zhchmmx.idut.util.nowMillis
import kotlinx.coroutines.delay
import kotlinx.datetime.Instant
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toLocalDateTime
import com.zhchmmx.idutmaterial.compat.SimpleDateFormat
import com.zhchmmx.idutmaterial.compat.Date
import com.zhchmmx.idutmaterial.compat.Locale
import com.zhchmmx.idutmaterial.web.PanjinLogin
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.math.roundToLong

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
    private const val PANJIN_BASE = "http://pjrz.dlut.edu.cn"
    const val PANJIN_OVERVIEW_API = "$PANJIN_BASE/sam/api/userself/package/overview"
    private const val PANJIN_FLOW_API = "$PANJIN_BASE/sam/api/userself/package/flow"
    private const val PANJIN_REFERER = "$PANJIN_BASE/sam-self/my-package"
    private const val PANJIN_TOKEN_COOKIE = "v3-admin-vite-token-key"
    private const val PREFS = "network_status_cache"
    private const val KEY_CACHE = "status"
    private const val MAX_SANE_BYTES = 10L * 1024 * 1024 * 1024 * 1024
    private val BYTE_PART_REGEX =
        Regex("""([0-9]+(?:,[0-9]{3})*(?:\.[0-9]+)?)\s*(TB|GB|MB|KB|G|M|K|B)(?![A-Za-z])""", RegexOption.IGNORE_CASE)

    data class Status(
        val usedBytes: Long,
        val feeUnits: Int?,
        val ip: String?,
        val onlineSeconds: Long?,
        val updatedAt: Long,
        val source: String = "direct",
        val totalBytes: Long = TOTAL_BYTES,
        val remainingBytesOverride: Long? = null,
        val packageName: String? = null,
        val periodDesc: String? = null,
        val remainingDays: String? = null,
        val feeOutYuan: String? = null,
        val campus: String = Campus.MAIN.id
    ) {
        val remainingBytes: Long
            get() = (remainingBytesOverride ?: (totalBytes - usedBytes)).coerceAtLeast(0L)
        val feeYuan: String?
            get() = feeUnits?.let { formatString(Locale.CHINA, "%.2f", it / 10000.0) }

        /** 盘锦的 currentFee 可能为负数（欠费），这里带上正负号显示。 */
        fun feeDisplayText(): String {
            val units = feeUnits ?: return "—"
            val formatted = formatString(Locale.CHINA, "%.2f", abs(units.toLong()) / 10000.0)
            return if (units < 0) "-¥$formatted" else "¥$formatted"
        }
    }

    sealed interface Result {
        data class Ok(val status: Status) : Result
        data class NeedLogin(val message: String) : Result
        data class Error(val message: String) : Result
    }

    fun cached(context: Context, expectedCampus: Campus = AppSettings.campus(context)): Status? {
        val raw = context.getSharedPreferences(PREFS, 0)
            .getString(cacheKey(expectedCampus), null) ?: return null
        return runCatching {
            val json = JSONObject(raw)
            val cachedCampus = json.optString("campus", expectedCampus.id).ifBlank { expectedCampus.id }
            if (cachedCampus != expectedCampus.id) return null
            Status(
                usedBytes = json.numberOrNull("used")?.toLong() ?: 0L,
                feeUnits = json.numberOrNull("fee")?.toInt(),
                ip = json.optString("ip").takeIf { it.isNotBlank() },
                onlineSeconds = json.numberOrNull("online")?.toLong(),
                updatedAt = json.numberOrNull("updated")?.toLong() ?: 0L,
                source = json.optString("source", "cache").ifBlank { "cache" },
                totalBytes = json.numberOrNull("total")?.toLong() ?: TOTAL_BYTES,
                remainingBytesOverride = json.numberOrNull("remainingOverride")?.toLong(),
                packageName = json.optString("packageName").takeIf { it.isNotBlank() },
                periodDesc = json.optString("periodDesc").takeIf { it.isNotBlank() },
                remainingDays = json.optString("remainingDays").takeIf { it.isNotBlank() },
                feeOutYuan = json.optString("feeOutYuan").takeIf { it.isNotBlank() },
                campus = cachedCampus
            )
        }.getOrNull()
    }

    /**
     * 缓存里的数字一律按「有就读、没有就是 null」处理。
     * 之前用 has() && !isNull() 再 getInt()，遇到 JSON null 会直接抛异常，
     * 整个缓存读不出来；getLong() 又会把 JSON null 悄悄读成 0，
     * 主校区的剩余流量因此被钉死成 0。
     */
    private fun JSONObject.numberOrNull(key: String): Number? = opt(key) as? Number

    private fun cacheKey(campus: Campus): String = "${KEY_CACHE}_${campus.id}"

    /**
     * 直连接口只有在“当前设备确实在校园网链路”时才可信。
     * 失败会先重试两次；如果返回的 IP 和当前 Wi-Fi 的 IPv4 对不上，直接判失败，
     * 交给网页兜底，避免把别人的账号状态显示成自己的。
     */
    suspend fun load(context: Context? = null): Result {
        if (context != null && !isCampusLikeNetwork(context)) {
            return Result.Error("请稍后重试")
        }
        var last: Result = Result.Error("请稍后重试")
        repeat(2) { attempt ->
            last = loadOnce(context)
            if (last is Result.Ok) return last
            if (attempt == 0) runCatching { delay(380L) }
        }
        return last
    }

    private suspend fun loadOnce(context: Context?): Result {
        return try {
            val r = Http.request(
                url = API + "&_t=" + nowMillis(),
                headers = mapOf(
                    "User-Agent" to "MyDUT/Android",
                    "Cache-Control" to "no-cache",
                    "Pragma" to "no-cache"
                )
            )
            val code = r.code
            val text = r.body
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
                    updatedAt = nowMillis(),
                    source = "direct"
                )
            )
        } catch (_: Exception) {
            Result.Error("请稍后重试")
        }
    }

    /**
     * 盘锦校区锐捷 SAM+ 自助中心状态。
     *
     * sam-self 的 POST 接口会做前端加密，而 GET /sam/api/userself/package/overview 与
     * /package/flow 直接返回明文 JSON（encrypted: "false"）。复用 WebView CookieStore 中
     * http://pjrz.dlut.edu.cn/ 的会话 Cookie；会话缺失、302 跳回登录页或业务码 401 时
     * 返回 [Result.NeedLogin]，交由上层走统一认证 SSO 自动登录。
     */
    suspend fun loadPanjin(context: Context): Result {
        // iOS 的 Cookie 存在 WKHTTPCookieStore，读之前先同步进内存镜像。
        runCatching { CookieBridge.syncFromPlatform() }
        val cookie = runCatching {
            CookieBridge.getCookie("$PANJIN_BASE/").orEmpty().trim()
        }.getOrDefault("")
        if (cookie.isBlank()) {
            return Result.NeedLogin("需要通过统一认证登录盘锦校园网")
        }
        val overview = when (val resp = panjinGetJson(context, PANJIN_OVERVIEW_API, cookie)) {
            is PanjinFetch.Ok -> resp.json
            is PanjinFetch.NeedLogin -> return Result.NeedLogin(resp.message)
            is PanjinFetch.Error -> {
                Diagnostics.log(context, "盘锦overview失败: ${resp.message}")
                return Result.Error(resp.message)
            }
        }
        val initial = parsePanjinOverview(overview, null)
        val needFlow = initial == null || (
            overview.optJSONObject("data")?.optJSONObject("usedInfo")?.optBoolean("hasFreeFlow", false) == true &&
                initial.totalBytes <= 0L
            )
        val flow = if (needFlow) {
            (panjinGetJson(context, PANJIN_FLOW_API, cookie) as? PanjinFetch.Ok)?.json
        } else null
        return parsePanjinOverview(overview, flow)
            ?.let { Result.Ok(it) }
            ?: Result.Error("盘锦校园网数据格式异常")
    }

    fun parsePanjinOverviewJson(overviewRaw: String, flowRaw: String? = null): Status? {
        val overview = runCatching { JSONObject(overviewRaw) }.getOrNull() ?: return null
        if (overview.optInt("code", -1) != 200) return null
        val flow = flowRaw?.let { raw ->
            runCatching { JSONObject(raw) }.getOrNull()?.takeIf { it.optInt("code", -1) == 200 }
        }
        return parsePanjinOverview(overview, flow)
    }

    private fun parsePanjinOverview(overview: JSONObject, flow: JSONObject?): Status? {
        val data = overview.optJSONObject("data") ?: return null
        val account = data.optJSONObject("accountInfo")
        val policy = data.optJSONObject("policyInfo")
        val period = data.optJSONObject("periodInfo")
        val usedInfo = data.optJSONObject("usedInfo")

        val feeYuan = account?.optString("currentFee")
            ?.replace(",", "")
            ?.trim()
            ?.takeIf { it.isNotEmpty() && !it.equals("null", ignoreCase = true) }
            ?.toDoubleOrNull()
            ?.takeIf { it in -100_000.0..100_000.0 }
        val feeUnits = feeYuan?.let { (it * 10000.0).roundToInt() }
        val feeOutYuan = account?.optString("feeOutTotal")
            ?.takeIf { it.isNotEmpty() && !it.equals("null", ignoreCase = true) }
            ?.toDoubleOrNull()
            ?.let { formatString(Locale.CHINA, "%.2f", it) }

        val flowPair = parseUsedTotalPair(usedInfo?.optString("usedFreeDesc"))
        val flowTabPair = parsePanjinFlowTab(flow)
        val hasFreeFlow = usedInfo?.optBoolean("hasFreeFlow", false) == true

        val usedBytes: Long
        val totalBytes: Long
        val remainingOverride: Long?
        when {
            flowPair != null -> {
                usedBytes = flowPair.first
                totalBytes = flowPair.second
                remainingOverride = flowTabPair?.second
            }

            flowTabPair != null -> {
                totalBytes = flowTabPair.first
                remainingOverride = flowTabPair.second
                usedBytes = (totalBytes - flowTabPair.second).coerceAtLeast(0L)
            }

            !hasFreeFlow -> {
                usedBytes = parseCompositeBytes(usedInfo?.optString("chargeDesc")) ?: 0L
                totalBytes = 0L
                remainingOverride = null
            }

            else -> return null
        }
        if (usedBytes < 0L || usedBytes > MAX_SANE_BYTES) return null

        val packageName = policy?.optString("packageName")
            ?.trim()
            ?.takeIf { it.isNotBlank() && !it.equals("null", ignoreCase = true) }
        val periodDesc = period?.optString("dateRangeDesc")
            ?.trim()
            ?.takeIf { it.isNotBlank() && !it.equals("null", ignoreCase = true) }
        val remainingDays = period?.optString("haveDays")
            ?.trim()
            ?.takeIf { it.isNotBlank() && !it.equals("null", ignoreCase = true) }

        return Status(
            usedBytes = usedBytes,
            feeUnits = feeUnits,
            ip = null,
            onlineSeconds = null,
            updatedAt = nowMillis(),
            source = "panjin",
            totalBytes = totalBytes,
            remainingBytesOverride = remainingOverride,
            packageName = packageName,
            periodDesc = periodDesc,
            remainingDays = remainingDays,
            feeOutYuan = feeOutYuan,
            campus = Campus.PANJIN.id
        )
    }

    private sealed interface PanjinFetch {
        data class Ok(val json: JSONObject) : PanjinFetch
        data class NeedLogin(val message: String) : PanjinFetch
        data class Error(val message: String) : PanjinFetch
    }

    private suspend fun panjinGetJson(context: Context, endpoint: String, cookie: String): PanjinFetch {
        val token = extractCookieValue(cookie, PANJIN_TOKEN_COOKIE)
        val headers = buildMap {
            put("User-Agent", PanjinLogin.DESKTOP_UA)
            put("Accept", "application/json, text/plain, */*")
            put("Accept-Language", "zh-CN,zh;q=0.9")
            put("Cache-Control", "no-cache")
            put("Pragma", "no-cache")
            put("Referer", PANJIN_REFERER)
            put("Cookie", cookie)
            if (!token.isNullOrBlank()) put("Authorization", "Bearer $token")
        }
        CookieBridge.prepareRequest(endpoint)
        val r = Http.request(url = endpoint, headers = headers)
        if (r.code == -1) return PanjinFetch.Error("无法连接盘锦自助中心，请检查网络后重试")
        if (r.code == 401 || r.code == 403) return PanjinFetch.NeedLogin("盘锦校园网登录已过期")
        if (r.code in 300..399) {
            val location = (r.headers["location"] ?: r.headers["Location"]).orEmpty()
            return if (location.contains("sam-sso", ignoreCase = true) ||
                location.contains("sso.dlut.edu.cn", ignoreCase = true) ||
                location.contains("login", ignoreCase = true) ||
                location.contains("logout", ignoreCase = true) ||
                location.contains("oauth", ignoreCase = true)
            ) {
                PanjinFetch.NeedLogin("盘锦校园网登录已过期")
            } else {
                PanjinFetch.Error("盘锦自助中心返回异常跳转")
            }
        }
        if (r.code !in 200..299) return PanjinFetch.Error("读取盘锦校园网失败（HTTP ${r.code}）")
        val trimmed = r.body.trim()
        if (!trimmed.startsWith("{")) return PanjinFetch.NeedLogin("盘锦校园网登录已过期")
        val json = runCatching { JSONObject(trimmed) }.getOrNull()
            ?: return PanjinFetch.Error("盘锦校园网数据格式异常")
        return when (val bizCode = json.optInt("code", -1)) {
            200 -> PanjinFetch.Ok(json)
            401 -> PanjinFetch.NeedLogin("盘锦校园网登录已过期")
            else -> PanjinFetch.Error(
                json.optString("message").takeIf { it.isNotBlank() }
                    ?: "读取盘锦校园网失败（状态码 $bizCode）"
            )
        }
    }

    private fun extractCookieValue(cookieHeader: String, name: String): String? {
        val raw = cookieHeader.split(';')
            .map { it.trim() }
            .firstOrNull { it.startsWith("$name=") }
            ?.substringAfter('=')
            ?.trim()
            ?.takeIf { it.isNotEmpty() }
            ?: return null
        return if ('%' in raw) {
            runCatching { URLDecoder.decode(raw.replace("+", "%2B"), "UTF-8") }.getOrDefault(raw)
        } else {
            raw
        }
    }

    /** 解析形如 "国内下行流量:12 GB 345.67 MB /150 GB 0.00 MB " 的已用/总流量。 */
    private fun parseUsedTotalPair(raw: String?): Pair<Long, Long>? {
        if (raw.isNullOrBlank()) return null
        var usedSum = 0L
        var totalSum = 0L
        var matched = 0
        for (segment in raw.split(';', '；', '\n')) {
            val slash = segment.indexOf('/')
            if (slash <= 0) continue
            val left = segment.substring(0, slash)
                .substringAfterLast(':')
                .substringAfterLast('：')
            val right = segment.substring(slash + 1)
            val used = parseCompositeBytes(left) ?: continue
            val total = parseCompositeBytes(right) ?: continue
            usedSum += used
            totalSum += total
            matched += 1
        }
        return if (matched > 0) usedSum to totalSum else null
    }

    /** 解析 GET /package/flow 的免费流量汇总，返回 totalBytes to leftBytes。 */
    private fun parsePanjinFlowTab(flow: JSONObject?): Pair<Long, Long>? {
        val items = flow?.optJSONObject("data")?.optJSONArray("availableFreeItems") ?: return null
        var totalSum = 0L
        var leftSum = 0L
        var matched = 0
        for (i in 0 until items.length()) {
            val charges = items.optJSONObject(i)?.optJSONArray("chargeItems") ?: continue
            for (j in 0 until charges.length()) {
                val entry = charges.optJSONObject(j) ?: continue
                val total = parseCompositeBytes(entry.optString("totalFreeValueDesc")) ?: continue
                val left = parseCompositeBytes(entry.optString("leftFreeValueDesc")) ?: continue
                totalSum += total
                leftSum += left
                matched += 1
            }
        }
        return if (matched > 0) totalSum to leftSum else null
    }

    /** 按二进制换算（1 GB = 1024 MB）累加复合流量文案，如 "137 GB 678.33 MB"。 */
    fun parseCompositeBytes(raw: String?): Long? {
        if (raw.isNullOrBlank()) return null
        var total = 0.0
        var count = 0
        for (match in BYTE_PART_REGEX.findAll(raw)) {
            val value = match.groupValues[1].replace(",", "").toDoubleOrNull() ?: continue
            val factor = when (match.groupValues[2].uppercase()) {
                "TB" -> 1024.0 * 1024.0 * 1024.0 * 1024.0
                "GB", "G" -> 1024.0 * 1024.0 * 1024.0
                "MB", "M" -> 1024.0 * 1024.0
                "KB", "K" -> 1024.0
                else -> 1.0
            }
            total += value * factor
            count += 1
        }
        return if (count > 0) total.roundToLong() else null
    }

    /**
     * Dr.COM 的 chkstatus 偶尔会在 result=1 的情况下返回 flow=0，
     * 页面轮询也可能在数据还没填好时读到 0。只要本月已经有过非零记录，
     * 就保留上一次有效值，避免页面在 0 和真实流量之间来回跳。
     */
    fun stabilize(context: Context, status: Status): Status {
        // 盘锦的数据直接来自自助中心，没有 Dr.COM 归零的问题。
        if (status.campus == Campus.PANJIN.id) return status
        if (status.usedBytes > 0L) return status
        val cached = cached(context, Campus.fromId(status.campus)) ?: return status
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
        val dt = Instant.fromEpochMilliseconds(timeMillis).toLocalDateTime(TimeZone.currentSystemDefault())
        return dt.year * 100 + (dt.monthNumber - 1)
    }

    fun cache(context: Context, status: Status) {
        val json = JSONObject().apply {
            put("used", status.usedBytes)
            status.feeUnits?.let { put("fee", it) }
            status.ip?.let { put("ip", it) }
            status.onlineSeconds?.let { put("online", it) }
            put("updated", status.updatedAt)
            put("source", status.source)
            put("total", status.totalBytes)
            status.remainingBytesOverride?.let { put("remainingOverride", it) }
            status.packageName?.let { put("packageName", it) }
            status.periodDesc?.let { put("periodDesc", it) }
            status.remainingDays?.let { put("remainingDays", it) }
            status.feeOutYuan?.let { put("feeOutYuan", it) }
            put("campus", status.campus)
        }
        context.getSharedPreferences(PREFS, 0)
            .edit()
            .putString(cacheKey(Campus.fromId(status.campus)), json.toString())
            .apply()
    }

    /** 清掉所有校区的缓存（含旧版本遗留的单键）。 */
    fun clearCache(context: Context) {
        val editor = context.getSharedPreferences(PREFS, 0).edit()
        Campus.entries.forEach { editor.remove(cacheKey(it)) }
        editor.remove(KEY_CACHE)
        editor.apply()
    }

    fun timeText(timeMillis: Long): String =
        SimpleDateFormat("M月d日 HH:mm", Locale.CHINA).format(Date(timeMillis))

    fun onlineText(seconds: Long?): String {
        if (seconds == null || seconds <= 0L) return "—"
        val hours = seconds / 3600
        val minutes = (seconds % 3600) / 60
        return if (hours > 0) "${hours}小时${minutes}分" else "${minutes}分钟"
    }

    private fun isCampusLikeNetwork(context: Context): Boolean = NetworkProbe.isCampusLike(context)

    private fun localIpv4(context: Context): String? = NetworkProbe.localIpv4(context)
}
