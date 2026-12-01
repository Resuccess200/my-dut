package com.zhchmmx.idutmaterial.data

import android.content.Context
import android.webkit.CookieManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.time.LocalTime

data class CampusRunSnapshot(
    val isRunning: Boolean,
    val statusLabel: String,
    val period: String?,
    val distanceMeters: Int,
    val goalMeters: Int,
    val countdownSeconds: Int?,
    val timeText: String?,
    val updatedAt: Long,
    /** 记录已经结束且达到目标；UI 用绿色对勾表示。 */
    val isCompleted: Boolean = false,
    /** 记录结束但未达到目标时用于区分“未通过”。 */
    val success: Boolean? = null,
    /** 今天是否还有校园跑任务。早操/晚操块消失后为 false。 */
    val hasTask: Boolean = true,
    /** 教务/体育接口返回的本学期已完成次数；未返回时为 null。 */
    val completedCount: Int? = null,
    /** 本学期总次数目标，平台没有返回时默认 30。 */
    val targetCount: Int = 30
)

class SportsSessionMissingException : Exception("需要登录体育平台")
/**
 * [strong] 为 true 表示平台明确说了 token 无效（abnormal: TIMEOUT / 401 / 403）；
 * 为 false 只是一次没拿到 JSON（例如 base 猜错回了 HTML），不能据此断定 token 过期。
 */
class SportsAuthExpiredException(val strong: Boolean = true) : Exception("体育平台登录已过期")
class SportsNetworkException : Exception("体育平台暂时不可用")
class SportsServerException : Exception("体育平台返回异常")

object SportsRepository {

    private const val RULE_PATH = "extExercise/findExeRule"
    private const val DETAIL_PATH = "extExercise/findExtExercise"
    private const val DEFAULT_GOAL_METERS = 3000
    private const val DEFAULT_TARGET_COUNT = 30

    private val TOTAL_COUNT_KEYS = listOf(
        "totalCount", "total_count", "totalNum", "total_num",
        "totalTimes", "total_times", "runTotal", "run_total",
        "requireCount", "require_count", "needCount", "need_count",
        "termCount", "term_count", "allCount", "all_count",
        "targetCount", "target_count", "total"
    )
    private val COMPLETED_COUNT_KEYS = listOf(
        "finishCount", "finish_count", "finishedCount", "finished_count",
        "completedCount", "completed_count", "successCount", "success_count",
        "doneCount", "done_count", "finishNum", "finish_num",
        "completeCount", "complete_count"
    )

    /** 校园跑的时段：中午 12 点前算早操，之后算晚操。 */
    fun currentPeriodLabel(): String =
        if (LocalTime.now().hour < 12) "早操" else "晚操"

    suspend fun load(context: Context): CampusRunSnapshot = withContext(Dispatchers.IO) {
        val session = SportsSessionStore.get(context) ?: throw SportsSessionMissingException()
        var lastError: Exception? = null
        val userIds = candidateUserIds(context, session.userId)
        for (base in candidateBases(session.apiBase)) {
            for (userId in userIds) {
                try {
                    val attempt = session.copy(apiBase = base, userId = userId)
                    val snapshot = loadAt(attempt)
                    // 用真正成功的 base / userId 回写，下一次不用再猜。
                    SportsSessionStore.save(context, session.token, userId, base)
                    return@withContext snapshot
                } catch (e: Exception) {
                    lastError = e
                }
            }
        }
        throw lastError ?: SportsServerException()
    }

    private suspend fun loadAt(session: SportsSession): CampusRunSnapshot {
        val cookie = cookieHeader(session)

        val rule = post(
            session = session,
            path = RULE_PATH,
            params = mapOf("userId" to session.userId),
            cookie = cookie
        )
        if (rule.optString("status") != "PASS") throw SportsServerException()

        val isRun = rule.optString("isRun", "0") == "1" ||
            rule.optBoolean("isRun", false)
        val amId = rule.optString("amId").takeIf { it.isNotBlank() && it != "null" }
        val pmId = rule.optString("pmId").takeIf { it.isNotBlank() && it != "null" }
        val hasAnyTask = isRun || amId != null || pmId != null ||
            rule.optBoolean("hasRun", false) || rule.optBoolean("hasTask", false)

        // 关键：跑完后平台会把 isRun 变回 0，但 amId/pmId 仍可能指向刚刚结束的记录。
        // 旧实现一看到 isRun=0 就直接返回“未起跑”，所以 3000 米/合格状态全丢了。
        // 这里只要还有任务 id 或 isRun=1，就去拉详情；详情失败也不影响 rule 的兜底状态。
        val detail = if (isRun || amId != null || pmId != null) {
            runCatching {
                post(
                    session = session,
                    path = DETAIL_PATH,
                    params = buildMap {
                        put("userId", session.userId)
                        amId?.let { put("amId", it) }
                        pmId?.let { put("pmId", it) }
                    },
                    cookie = cookie
                )
            }.getOrNull()?.takeIf { it.optString("status") == "PASS" }
        } else {
            null
        }

        val amDel = detail?.optJSONObject("amDel") ?: rule.optJSONObject("amDel")
        val pmDel = detail?.optJSONObject("pmDel") ?: rule.optJSONObject("pmDel")
        val active = pickActive(amDel, pmDel)
        val activeStatus = active?.optInt("exercise_run_status", -1) ?: -1
        val countdown = firstPositiveDuration(
            active,
            "running_countdown_time",
            "countdown",
            "countdown_time"
        )

        // 只认详情里的有效倒计时：真正起跑后平台会下发 running_countdown_time；
        // 没起跑、或上一次残留的 exercise_run_status=1 记录，倒计时为空/0，不能显示“已起跑”。
        // isRun 只作为任务存在性兜底，不再单独决定运行状态。
        val running = countdown != null && activeStatus != 2
        val activeIsCurrentRecord = active != null && activeStatus != 1
        val rawDistance = if (running || activeIsCurrentRecord) {
            (firstNumber(
                active,
                "distance",
                "run_distance",
                "runDistance",
                "already_distance"
            ) ?: 0).coerceAtLeast(0)
        } else {
            0
        }
        val rawGoal = firstPositiveInt(active, "require_distance", "requireDistance", "goal")
            ?: firstPositiveInt(rule, "require_distance", "requireDistance", "goal")
            ?: DEFAULT_GOAL_METERS
        val successFlag = active?.optInt("issuccess", -1) ?: -1
        val success = when {
            successFlag >= 0 -> successFlag != 0
            activeStatus == 2 -> rawDistance >= rawGoal
            else -> null
        }
        val completed = activeStatus == 2 && success != false
        val hasTask = when {
            active != null && (running || activeStatus != 1) -> true
            isRun || amId != null || pmId != null -> true
            else -> hasAnyTask
        }

        val goal = rawGoal
        val distance = rawDistance
        val ruleDistance = firstNumber(rule, "distance", "run_distance", "runDistance") ?: 0
        val displayDistance = if (running || activeStatus == 2) {
            if (distance > 0) distance else ruleDistance.coerceAtLeast(0)
        } else {
            0
        }

        val label = when {
            running -> "已起跑"
            completed && success == true -> "已跑完"
            activeStatus == 2 && success == false -> "已结束 · 未通过"
            activeStatus == 2 -> "已跑完"
            activeStatus == 0 -> "未起跑"
            active != null -> "未起跑"
            !hasTask -> "今日无任务"
            else -> "未起跑"
        }

        val counts = readCounts(rule, detail)
        val target = counts.first ?: DEFAULT_TARGET_COUNT
        val completedCount = counts.second?.coerceIn(0, target)

        return CampusRunSnapshot(
            isRunning = running,
            statusLabel = label,
            period = currentPeriodLabel(),
            distanceMeters = if (completed && displayDistance <= 0) goal else displayDistance,
            goalMeters = goal,
            countdownSeconds = countdown,
            timeText = if (running || activeStatus != 1) {
                active?.optString("exercise_run_time_show")
                    ?.takeIf { it.isNotBlank() }
                    ?: active?.optString("time")?.takeIf { it.isNotBlank() }
            } else {
                null
            },
            updatedAt = System.currentTimeMillis(),
            isCompleted = completed,
            success = success,
            hasTask = hasTask,
            completedCount = completedCount,
            targetCount = target
        )
    }

    private fun candidateBases(apiBase: String): List<String> {
        val normalized = apiBase.trimEnd('/') + "/"
        // 注意 /mobilenew/ 也包含 /mobile 前缀，不能再用 substringBefore("/mobile/")；
        // 否则会把根路径错误地算成 /mobilenew/，永远试不到接口真正所在的根路径。
        val root = when {
            normalized.contains("/mobilenew/") ->
                normalized.substringBefore("/mobilenew/").trimEnd('/') + "/"
            normalized.contains("/mobile/") ->
                normalized.substringBefore("/mobile/").trimEnd('/') + "/"
            else -> normalized
        }
        val mobile = root + "mobile/"
        // 平台现在用的是 /mobilenew/ 路由；旧版本用 /mobile/，根路径也试一次。
        val mobileNew = root + "mobilenew/"
        return listOf(normalized, root, mobile, mobileNew).distinct()
    }

    /**
     * 平台真实 userId 可能是站内数字 id，也可能直接使用学号；页面只给 token 时
     * 不能只押一个值。依次尝试已知候选，成功后再回写。
     */
    /**
     * 登录页抓到 token 后先问平台一次它能不能用。
     * 平台 localStorage 里可能残留上一次的旧 token，平台自己还没刷新时我们抢先抓走，
     * 原生请求就会报「登录已过期」。返回 true = 可用，false = 平台明确拒绝，null = 没问出结果。
     */
    suspend fun verify(
        context: Context,
        token: String,
        userId: String,
        apiBase: String
    ): Boolean? = withContext(Dispatchers.IO) {
        val session = SportsSession(token, userId, apiBase)
        val userIds = candidateUserIds(context, userId)
        var rejected = false
        for (base in candidateBases(apiBase)) {
            for (uid in userIds) {
                val attempt = session.copy(apiBase = base, userId = uid)
                try {
                    post(
                        attempt,
                        RULE_PATH,
                        mapOf("userId" to uid),
                        cookieHeader(attempt)
                    )
                    return@withContext true
                } catch (e: SportsAuthExpiredException) {
                    if (e.strong) rejected = true
                } catch (_: Exception) {
                    // 网络 / 服务端问题，换下一个候选继续问。
                }
            }
        }
        if (rejected) false else null
    }

    private fun candidateUserIds(context: Context, saved: String): List<String> {
        val values = listOf(
            saved,
            AuthManager.userId(context).orEmpty(),
            AuthManager.studentNumber(context).orEmpty(),
            ""
        )
        return values.map { it.trim() }.distinct()
    }

    private fun pickActive(amDel: JSONObject?, pmDel: JSONObject?): JSONObject? {
        val records = listOfNotNull(amDel, pmDel)
        if (records.isEmpty()) return null

        // 有有效倒计时的记录优先；没有倒计时的一律不当作正在跑。
        val running = records.filter {
            firstPositiveDuration(
                it,
                "running_countdown_time",
                "countdown",
                "countdown_time"
            ) != null
        }
        if (running.size > 1) {
            return running.maxByOrNull {
                (firstNumber(it, "distance") ?: 0) * 1000 +
                    (firstPositiveDuration(it, "running_countdown_time") ?: 0)
            }
        }
        running.firstOrNull()?.let { return it }

        // 已结束记录优先，其次未起跑；最后才是没有倒计时的残留进行中记录。
        return records.maxByOrNull {
            val status = it.optInt("exercise_run_status", -1)
            val statusRank = when (status) {
                2 -> 30
                0 -> 20
                1 -> 10
                else -> 0
            }
            val success = it.optInt("issuccess", 0)
            statusRank + success * 5 + (firstNumber(it, "distance") ?: 0)
        }
    }

    private fun firstNumber(json: JSONObject?, vararg keys: String): Int? {
        if (json == null) return null
        for (key in keys) {
            if (!json.has(key)) continue
            val raw = json.opt(key)
            val text = when (raw) {
                is Number -> raw.toString()
                is String -> raw
                else -> null
            } ?: continue
            number(text)?.let { return it }
        }
        return null
    }

    private fun firstPositiveInt(json: JSONObject?, vararg keys: String): Int? =
        firstNumber(json, *keys)?.takeIf { it > 0 }

    /**
     * 倒计时可能是秒数（600），也可能是 HH:mm:ss / mm:ss。
     * 只有大于 0 才代表当前真的在跑；没有这个字段就按未起跑处理。
     */
    private fun firstPositiveDuration(json: JSONObject?, vararg keys: String): Int? {
        if (json == null) return null
        for (key in keys) {
            if (!json.has(key)) continue
            val raw = json.opt(key)
            val seconds = when (raw) {
                is Number -> raw.toInt()
                is String -> parseDuration(raw)
                else -> null
            }
            if (seconds != null && seconds > 0) return seconds
        }
        return null
    }

    private fun parseDuration(raw: String): Int? {
        val text = raw.trim()
        if (text.isBlank()) return null
        if (text.contains(":")) {
            val parts = text.split(":").mapNotNull { it.toIntOrNull() }
            return when (parts.size) {
                2 -> parts[0] * 60 + parts[1]
                3 -> parts[0] * 3600 + parts[1] * 60 + parts[2]
                else -> null
            }
        }
        return number(text)
    }

    /**
     * 官方前端实际读取的是：
     *   extExercise.completion_progress.term_completion
     *   extExercise.completion_progress.term_require
     * 旧实现只扫描 rule 顶层，所以这两个字段一直读不到，页面只能显示“共 30 次”。
     * 这里优先按官方结构取，找不到再退回旧的候选字段解析。
     */
    private fun readCounts(rule: JSONObject, detail: JSONObject?): Pair<Int?, Int?> {
        val progress = findCompletionProgress(rule) ?: findCompletionProgress(detail)
        if (progress != null) {
            val termRequire = progress.optInt("term_require", -1)
            val termCompletion = progress.optInt("term_completion", -1)
            if (termRequire > 0) {
                return termRequire to termCompletion.takeIf { it >= 0 }
            }
            val amRequire = progress.optInt("term_am_require", 0)
            val pmRequire = progress.optInt("term_pm_require", 0)
            val splitRequire = amRequire + pmRequire
            if (splitRequire > 0) {
                val splitCompletion = progress.optInt("term_am_completion", 0) +
                    progress.optInt("term_pm_completion", 0)
                return splitRequire to splitCompletion.takeIf { it >= 0 }
            }
            if (termCompletion >= 0) return null to termCompletion
        }

        val roots = listOfNotNull(rule, detail)
        val target = roots.firstNotNullOfOrNull { json ->
            firstPositiveInt(json, *TOTAL_COUNT_KEYS.toTypedArray())
        }?.takeIf { it in 1..100 }
        val completed = roots.firstNotNullOfOrNull { json ->
            firstNumber(json, *COMPLETED_COUNT_KEYS.toTypedArray())
        }?.takeIf { it >= 0 }
        if (completed != null) return target to completed
        return target to deepNumberByKeys(roots, COMPLETED_COUNT_KEYS)
    }

    private fun findCompletionProgress(root: JSONObject?): JSONObject? {
        if (root == null) return null
        root.optJSONObject("completion_progress")?.let { return it }
        root.optJSONObject("extExercise")?.optJSONObject("completion_progress")?.let { return it }
        root.optJSONObject("data")?.optJSONObject("extExercise")
            ?.optJSONObject("completion_progress")?.let { return it }
        root.optJSONObject("result")?.optJSONObject("extExercise")
            ?.optJSONObject("completion_progress")?.let { return it }
        return null
    }

    private fun deepNumberByKeys(
        roots: List<JSONObject>,
        keys: List<String>
    ): Int? {
        fun scan(obj: JSONObject, depth: Int): Int? {
            if (depth > 4) return null
            firstNumber(obj, *keys.toTypedArray())?.let { return it }
            val iterator = obj.keys()
            while (iterator.hasNext()) {
                val value = obj.opt(iterator.next())
                if (value is JSONObject) scan(value, depth + 1)?.let { return it }
            }
            return null
        }
        roots.forEach { scan(it, 0)?.let { return it } }
        return null
    }

    private suspend fun cookieHeader(session: SportsSession): String =
        withContext(Dispatchers.Main.immediate) {
            val manager = CookieManager.getInstance()
            val own = manager.getCookie(session.apiBase).orEmpty()
            val root = if (session.apiBase.startsWith(SportsPlatform.WEBVPN_ORIGIN)) {
                manager.getCookie(SportsPlatform.WEBVPN_ORIGIN + "/").orEmpty()
            } else {
                ""
            }
            listOf(own, root)
                .filter { it.isNotBlank() }
                .distinct()
                .joinToString("; ")
        }

    private fun post(
        session: SportsSession,
        path: String,
        params: Map<String, String?>,
        cookie: String
    ): JSONObject {
        val payload = JSONObject().apply {
            params.forEach { (key, value) ->
                if (!value.isNullOrBlank()) put(key, value)
            }
            put("sign", SportsPlatform.sign(params))
        }

        val connection = try {
            (URL(session.apiBase + path).openConnection() as HttpURLConnection)
        } catch (e: Exception) {
            throw SportsNetworkException()
        }

        try {
            connection.requestMethod = "POST"
            connection.doOutput = true
            connection.connectTimeout = 10_000
            connection.readTimeout = 15_000
            connection.instanceFollowRedirects = false
            connection.useCaches = false
            val rawToken = session.token.trim().removePrefix("Bearer ").trim()
            connection.setRequestProperty("Content-Type", "application/json;charset=UTF-8")
            connection.setRequestProperty("Accept", "application/json, text/plain, */*")
            connection.setRequestProperty(
                "User-Agent",
                "Mozilla/5.0 (Linux; Android 14; Pixel 8) AppleWebKit/537.36 " +
                    "(KHTML, like Gecko) Chrome/131.0.0.0 Mobile Safari/537.36 weishao(3.3.12.75026)"
            )
            connection.setRequestProperty("X-Requested-With", "XMLHttpRequest")
            // Authorization 保留平台原始值（可能是 Bearer 前缀）；tokenMobile
            // 等其他头使用裸 token，避免出现 "Bearer Bearer" 或带前缀的 tokenMobile。
            connection.setRequestProperty("Authorization", session.token.trim())
            connection.setRequestProperty("tokenMobile", rawToken)
            connection.setRequestProperty("token", rawToken)
            connection.setRequestProperty("Origin", session.apiBase.trimEnd('/'))
            connection.setRequestProperty("Referer", session.apiBase)
            if (cookie.isNotBlank()) connection.setRequestProperty("Cookie", cookie)

            connection.outputStream.use { stream ->
                stream.write(payload.toString().toByteArray(Charsets.UTF_8))
            }

            val abnormal = connection.getHeaderField("abnormal")
            if (abnormal == "TIMEOUT") throw SportsAuthExpiredException()

            val code = connection.responseCode
            if (code in 300..399 || code == 401 || code == 403) {
                throw SportsAuthExpiredException()
            }
            if (code !in 200..299) throw SportsServerException()

            val text = (connection.inputStream ?: throw SportsServerException())
                .bufferedReader(Charsets.UTF_8)
                .use { it.readText() }
            if (text.trimStart().startsWith("<")) throw SportsAuthExpiredException(strong = false)
            return try {
                JSONObject(text)
            } catch (e: Exception) {
                throw SportsServerException()
            }
        } catch (e: SportsAuthExpiredException) {
            throw e
        } catch (e: SportsSessionMissingException) {
            throw e
        } catch (e: SportsServerException) {
            throw e
        } catch (e: IOException) {
            throw SportsNetworkException()
        } finally {
            connection.disconnect()
        }
    }

    private fun number(value: String?): Int? =
        Regex("-?\\d+(?:\\.\\d+)?")
            .find(value.orEmpty())
            ?.value
            ?.toDoubleOrNull()
            ?.toInt()
}
