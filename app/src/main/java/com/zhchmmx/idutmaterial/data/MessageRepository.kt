package com.zhchmmx.idutmaterial.data

import android.content.Context
import android.os.Build
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLDecoder
import java.net.URLEncoder
import java.util.UUID

/**
 * 官方 iDUT 的“消息”由两套东西组成：
 *  - 应用消息 / 通知：原版通过 Getui、华为、OPPO、vivo、小米推送落到本地 SQLite；
 *  - 学校通知中心：原版同样依赖推送广播。
 *
 * 官方 APK 没有公开“收件箱分页列表”接口，只有 getMsgInfo / getMsgList 等端点。
 * 这里按官方 Whistle 的鉴权方式轮询这些端点，能拿到什么就展示什么；拿不到时
 * 保留本地缓存，避免消息页整页变空。收到的新消息会进入本地缓存并触发系统通知。
 */
data class CampusMessage(
    val id: String,
    val title: String,
    val content: String,
    val source: String,
    val timeMillis: Long,
    val isRead: Boolean,
    val type: String,
    val sendUid: String? = null,
    val outgoing: Boolean = false,
    val remoteId: String? = null
)

data class MessageFeed(
    val messages: List<CampusMessage>,
    val unreadCount: Int,
    val fromCache: Boolean = false,
    val error: String? = null,
    /** 每一步接口的原始结果，只在调试模式展示，用来查「消息页是空的」。 */
    val syncTrace: String? = null
)

class MessageAuthMissingException : Exception("需要先登录")
class MessageNetworkException : Exception("消息服务暂时不可用")

object MessageRepository {

    private const val BASE_URL = "https://service.m.dlut.edu.cn/whistlenew/index.php"
    private const val PREFS = "message_center_cache"
    private const val KEY_MESSAGES = "messages"
    private const val KEY_MESSAGES_ACCOUNT = "messages_account"
    private const val KEY_CLIENT_ID = "client_id"
    private const val KEY_CLIENT_REGISTERED = "client_registered"
    private const val KEY_CLIENT_ACCOUNT = "client_account"
    private const val KEY_INITIALIZED = "initialized"
    private const val KEY_LAST_TRACE = "last_trace"
    private const val KEY_FAILED_IDS = "failed_ids"
    private const val MAX_CACHE = 300

    suspend fun poll(context: Context, notifyNew: Boolean = true): MessageFeed =
        withContext(Dispatchers.IO) {
            val cached = loadCache(context)
            val trace = StringBuilder()
            val received = try {
                fetchAll(context, trace)
            } catch (e: MessageAuthMissingException) {
                trace.append("| 登录态缺失")
                return@withContext MessageFeed(
                    messages = cached,
                    unreadCount = cached.count { !it.isRead },
                    fromCache = cached.isNotEmpty(),
                    error = "登录后查看消息",
                    syncTrace = saveTrace(context, trace)
                )
            } catch (e: Exception) {
                trace.append("| 异常 ").append(e.javaClass.simpleName)
                return@withContext MessageFeed(
                    messages = cached,
                    unreadCount = cached.count { !it.isRead },
                    fromCache = cached.isNotEmpty(),
                    error = "暂时无法获取消息，请稍后重试",
                    syncTrace = saveTrace(context, trace)
                )
            }
            // reSendMsgInfo 是一次性的：拉过一次的消息服务器就不再排队了。
            // 所以收件箱 = 本地已有 + 这次新到的，绝不能用这次的结果整体覆盖本地，
            // 否则上一轮通知过的消息会在下一轮轮询时被清掉。
            val oldIds = cached.map { it.id }.toSet()
            val added = received.filter { it.id !in oldIds }
            val cachedById = cached.associateBy { it.id }
            // 服务端每次都会把消息重新下发成未读，已读状态只存在本地；
            // 合并时保留本地的已读，否则点过之后下一轮轮询红点又会回来。
            val receivedWithReadState = received.map { message ->
                if (cachedById[message.id]?.isRead == true) {
                    message.copy(isRead = true)
                } else {
                    message
                }
            }
            val inbox = (receivedWithReadState + cached.filter { it.id !in received.map { m -> m.id }.toSet() })
                .sortedByDescending { it.timeMillis }
                .take(MAX_CACHE)
            // 轮询过程中用户可能刚好点了已读，写缓存前再读一次最新状态，避免被这轮结果覆盖。
            val latestReadIds = loadCache(context).asSequence()
                .filter { it.isRead }
                .map { it.id }
                .toSet()
            val finalInbox = if (latestReadIds.isEmpty()) {
                inbox
            } else {
                inbox.map { message ->
                    if (message.id in latestReadIds) message.copy(isRead = true) else message
                }
            }
            trace.append(" => 新到 ").append(added.size).append(" 条，收件箱 ").append(finalInbox.size).append(" 条")

            val initialized = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .getBoolean(KEY_INITIALIZED, false)
            saveCache(context, finalInbox)
            if (notifyNew && initialized && AppSettings.isMessageNotifyEnabled(context)) {
                added.take(5).forEach { message ->
                    runCatching {
                        com.zhchmmx.idutmaterial.notification.MessageNotifications.notifyNew(
                            context, message
                        )
                    }
                }
            }
            if (!initialized) {
                context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
                    .putBoolean(KEY_INITIALIZED, true)
                    .apply()
            }
            MessageFeed(
                messages = finalInbox,
                unreadCount = finalInbox.count { !it.isRead },
                fromCache = false,
                syncTrace = saveTrace(context, trace)
            )
        }

        private fun saveTrace(context: Context, trace: StringBuilder): String {
            val text = trace.toString()
            context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
                .putString(KEY_LAST_TRACE, text)
                .apply()
            if (Diagnostics.enabled(context)) Diagnostics.log(context, "消息同步$text")
            return text
        }

    fun cached(context: Context): List<CampusMessage> = loadCache(context)

    /**
     * 消息列表接口有时只给标题/时间，正文要再用 msg_id 拉一次详情。
     * 打开详情时调用；拿到后顺手更新本地缓存，下次不用重复请求。
     */
    suspend fun fetchDetail(context: Context, message: CampusMessage): CampusMessage? =
        withContext(Dispatchers.IO) {
            val remoteId = message.remoteId
                ?: message.id.takeIf { it.isNotBlank() && !it.contains("_") }
                ?: return@withContext null
            val skey = AuthManager.skey(context).orEmpty()
            if (skey.isBlank()) throw MessageAuthMissingException()
            val detail = fetchMessage(context, skey, remoteId) ?: return@withContext null
            val current = loadCache(context)
            val currentRead = current.firstOrNull { it.id == message.id }?.isRead == true
            val merged = detail.copy(
                id = message.id,
                remoteId = remoteId,
                title = detail.title.ifBlank { message.title },
                source = detail.source.ifBlank { message.source },
                timeMillis = if (detail.timeMillis > 0L) detail.timeMillis else message.timeMillis,
                isRead = message.isRead || detail.isRead || currentRead
            )
            if (current.any { it.id == message.id }) {
                saveCache(
                    context,
                    current.map { if (it.id == message.id) merged else it }
                )
            }
            merged
        }

    fun clearCache(context: Context) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .remove(KEY_MESSAGES)
            .remove(KEY_MESSAGES_ACCOUNT)
            .remove(KEY_INITIALIZED)
            .apply()
    }

    /** 本地已读：服务端没有稳定的单条已读接口，先把本地缓存和红点消掉。 */
    fun markRead(context: Context, id: String): List<CampusMessage> {
        val current = loadCache(context)
        if (current.none { it.id == id && !it.isRead }) return current
        val updated = current.map { message ->
            if (message.id == id) message.copy(isRead = true) else message
        }
        saveCache(context, updated)
        return updated
    }

    fun markAllRead(context: Context): List<CampusMessage> {
        val current = loadCache(context)
        if (current.none { !it.isRead }) return current
        val updated = current.map { message ->
            if (message.isRead) message else message.copy(isRead = true)
        }
        saveCache(context, updated)
        return updated
    }

    /**
     * 只拉“收到的消息”。官方“我发出的通知”用的 getMsgList 不属于收件箱，
     * 之前把它当兜底混进来，结果每轮都用那一条把本地收件箱覆盖掉。
     */
    private fun fetchAll(context: Context, trace: StringBuilder? = null): List<CampusMessage> {
        val skey = AuthManager.skey(context).orEmpty()
        if (skey.isBlank()) throw MessageAuthMissingException()

        val clientId = ensureClientId(context, skey, trace)
        val pendingIds = (loadFailedIds(context) + fetchPendingIds(context, skey, clientId, trace))
            .distinct()
        trace.add(" 待收ID ${pendingIds.size}")
        val stillFailed = mutableListOf<String>()
        val selfId = AuthManager.userId(context).orEmpty()
        val received = mutableListOf<CampusMessage>()
        for (id in pendingIds.take(30)) {
            val message = runCatching { fetchMessage(context, skey, id, trace) }.getOrNull()
            if (message == null) {
                // 这次没拉到正文的 ID 记下来，下一轮补拉；不然服务器已经出队，这条就永远丢了。
                stillFailed += id
                continue
            }
            if (!message.outgoing && (selfId.isBlank() || message.sendUid != selfId)) received += message
        }
        saveFailedIds(context, stillFailed)
        trace.add(" 正文成功 ${pendingIds.take(30).size - stillFailed.size}")
        return received.distinctBy { it.id }
    }

    private fun loadFailedIds(context: Context): List<String> =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getString(KEY_FAILED_IDS, null).orEmpty().split('|')
            .filter { it.isNotBlank() }
            .takeLast(50)

    private fun saveFailedIds(context: Context, ids: List<String>) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putString(KEY_FAILED_IDS, ids.takeLast(50).joinToString("|"))
            .apply()
    }

    /**
     * 官方 Getui 收到推送后不会直接解析 payload，而是调用
     * m=orginfo&a=reSendMsgInfo&client_id=... 拿到待收消息 ID，
     * 再逐条 m=orginfo&a=getMsgInfo&msg_id=... 拉正文。
     *
     * 当前包不能直接复用官方推送 SDK 的签名，所以用一个持久化的设备标识
     * 注册成消息客户端；只要服务端按 client_id 排队，轮询就能拿到消息。
     */
    private fun ensureClientId(context: Context, skey: String, trace: StringBuilder? = null): String {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val existing = prefs.getString(KEY_CLIENT_ID, null)
            ?.takeIf { it.isNotBlank() }
        val clientId = existing ?: UUID.randomUUID().toString().replace("-", "")
        if (existing == null) {
            prefs.edit().putString(KEY_CLIENT_ID, clientId).apply()
        }
        val student = AuthManager.studentNumber(context).orEmpty()
            .ifBlank { AuthManager.userId(context).orEmpty() }
        if (student.isBlank()) return clientId
        if (prefs.getBoolean(KEY_CLIENT_REGISTERED, false) &&
            prefs.getString(KEY_CLIENT_ACCOUNT, "").orEmpty() == student
        ) {
            return clientId
        }
        val query = "m=user&a=setClientId" +
            "&client_id=" + enc(clientId) +
            "&client_id_ex=" + enc(clientId) +
            "&os_type=android"
        trace.add(" | setClientId")
        val root = runCatching { requestJson(context, query, skey, trace) }.getOrNull()
        if (root != null) {
            prefs.edit()
                .putBoolean(KEY_CLIENT_REGISTERED, true)
                .putString(KEY_CLIENT_ACCOUNT, student)
                .apply()
        }
        return clientId
    }

    private fun fetchPendingIds(
        context: Context,
        skey: String,
        clientId: String,
        trace: StringBuilder? = null
    ): List<String> {
        val query = "m=orginfo&a=reSendMsgInfo" +
            "&client_id=" + enc(clientId) +
            "&is_load_idphoto=1"
        trace.add(" | reSendMsgInfo(client=${clientId.take(6)}…)")
        val root = requestJson(context, query, skey, trace) ?: return emptyList()
        val data = root.optJSONObject("data") ?: root
        trace.add(" data键=${data.keys().asSequence().take(12).joinToString(",")}")
        val ids = mutableListOf<String>()
        for (key in listOf("msg_id", "app_msg_id", "conver_msg_id")) {
            val array = data.optJSONArray(key) ?: continue
            for (i in 0 until array.length()) {
                array.optString(i).takeIf { it.isNotBlank() }?.let { ids += it }
            }
        }
        return ids.distinct()
    }

    private fun fetchMessage(
        context: Context,
        skey: String,
        msgId: String,
        trace: StringBuilder? = null
    ): CampusMessage? {
        val query = "m=orginfo&a=getMsgInfo&msg_id=" + enc(msgId)
        val root = requestJson(context, query, skey, trace) ?: return null
        val messages = parseMessages(root, context)
        return messages.firstOrNull { it.remoteId == msgId || it.id == msgId }
            ?: messages.firstOrNull()
    }

    private fun requestJson(
        context: Context,
        query: String,
        skey: String,
        trace: StringBuilder? = null
    ): JSONObject? {
        val url = buildUrl(context, query)
        val connection = try {
            (URL(url).openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = 7_000
                readTimeout = 10_000
                useCaches = false
                setRequestProperty("Accept", "application/json")
                setRequestProperty("User-Agent", "Android/${Build.VERSION.RELEASE}")
                setRequestProperty("Cookie", "whistlekey=$skey")
                setRequestProperty("trideskey", skey)
                WhistleSigner.apply(this, url.substringAfter('?'))
            }
        } catch (_: Exception) {
            throw MessageNetworkException()
        }

        fun note(text: String) {
            trace.add(" $text")
        }
        try {
            val code = connection.responseCode
            note("http=$code")
            if (code in 300..399 || code == 401 || code == 403) {
                throw MessageAuthMissingException()
            }
            if (code !in 200..299) return null
            val text = (connection.inputStream ?: return null)
                .bufferedReader(Charsets.UTF_8)
                .use { it.readText() }
            if (text.trimStart().startsWith("<")) {
                note("返回HTML")
                throw MessageAuthMissingException()
            }
            val root = runCatching { JSONObject(text) }.getOrNull()
            if (root == null) {
                note("非JSON:" + text.take(60).replace('\n', ' '))
                return null
            }
            WhistleSigner.updateServerTime(root)
            if (root.optInt("ret", 0) != 0 || root.optInt("errcode", 0) != 0) {
                note(
                    "ret=" + root.optInt("ret", 0) +
                        " errcode=" + root.optInt("errcode", 0) +
                        " msg=" + root.optString("msg").take(60) +
                        " data=" + dataType(root.opt("data"))
                )
                return null
            }
            note("ok data=" + dataType(root.opt("data")))
            return root
        } catch (e: MessageAuthMissingException) {
            throw e
        } catch (e: Exception) {
            note("异常:" + e.javaClass.simpleName)
            return null
        } finally {
            connection.disconnect()
        }
    }

    private fun dataType(value: Any?): String = when (value) {
        null -> "无"
        is JSONObject -> "对象" + value.keys().asSequence().take(10).joinToString(",", "{", "}")
        is JSONArray -> "数组[" + value.length() + "]"
        else -> value.javaClass.simpleName
    }

    private fun buildUrl(context: Context, query: String): String {
        val extra = buildString {
            append("school=dlut")
            append("&device_type=android")
            append("&platform=android")
            append("&uid=0")
            append("&app_version=3.3.12")
            val userId = AuthManager.userId(context).orEmpty()
            if (userId.isNotBlank()) append("&aid=").append(enc(userId))
            append("&city_id=10")
            append("&identity=").append(enc(AuthManager.identity(context).orEmpty().ifBlank { "student" }))
            val student = AuthManager.studentNumber(context).orEmpty()
            if (student.isNotBlank()) append("&student_number=").append(enc(student))
            AuthManager.verify(context)?.takeIf { it.isNotBlank() }?.let {
                append("&verify=").append(enc(it))
            }
        }
        return "$BASE_URL?$query&$extra"
    }

    private fun parseMessages(root: JSONObject, context: Context): List<CampusMessage> {
        val data = root.opt("data")
        val arrays = mutableListOf<JSONArray>()
        fun collect(value: Any?) {
            when (value) {
                is JSONArray -> arrays += value
                is JSONObject -> {
                    val keys = listOf(
                        "msg_info", "msgInfo", "list_data", "listData", "list",
                        "messages", "message_list", "notice_list", "noticeList", "rows"
                    )
                    for (key in keys) {
                        val child = value.opt(key)
                        if (child is JSONArray) arrays += child
                        if (child is JSONObject && child !== value) collect(child)
                    }
                    val nestedData = value.opt("data")
                    if (nestedData != null && nestedData !== value) collect(nestedData)
                }
            }
        }
        collect(data)
        if (arrays.isEmpty()) collect(root)

        val result = mutableListOf<CampusMessage>()
        for (array in arrays) {
            for (i in 0 until array.length()) {
                val obj = array.optJSONObject(i) ?: continue
                val message = parseMessage(obj, context) ?: continue
                result += message
            }
        }
        // 有些接口把单条消息直接放在 data 对象上。
        if (result.isEmpty()) {
            val obj = data as? JSONObject ?: root
            parseMessage(obj, context)?.let { result += it }
        }
        return result
    }

    private fun parseMessage(obj: JSONObject, context: Context): CampusMessage? {
        val id = obj.optString("msg_id")
            .ifBlank { obj.optString("msgId") }
            .ifBlank { obj.optString("id") }
        val title = decode(obj.optString("title").ifBlank { obj.optString("msg_title") })
            .ifBlank { "新消息" }
        val content = extractContent(obj)
        if (id.isBlank() && title.isBlank() && content.isBlank()) return null

        val source = obj.optJSONObject("app_info")?.optString("app_name")
            ?.takeIf { it.isNotBlank() }
            ?: obj.optString("app_name").takeIf { it.isNotBlank() }
            ?: obj.optJSONObject("user_info")?.optString("name")?.takeIf { it.isNotBlank() }
            ?: "学校消息"
        val type = typeLabel(obj.optInt("msg_type", obj.optInt("msgType", 0)))
        val sendUid = obj.optString("send_uid").takeIf { it.isNotBlank() && it != "null" }
        val sendFlag = obj.optInt("is_send_flag", obj.optInt("isSendFlag", 0))
        val outgoing = sendFlag == 1
        val time = listOf(
            obj.optLong("send_time", 0L),
            obj.optLong("create_time", 0L),
            obj.optLong("recv_time", 0L),
            obj.optLong("time", 0L),
            obj.optLong("timestamp", 0L)
        ).maxOrNull()?.let { normalizeTime(it) } ?: 0L
        val readRaw = obj.opt("is_read") ?: obj.opt("isRead")
        val isRead = when (readRaw) {
            is Boolean -> readRaw
            is Number -> readRaw.toInt() != 0
            is String -> readRaw == "1" || readRaw.equals("true", true)
            else -> false
        }
        val fallbackId = "${title}_${time}_${source}_${content.take(24)}"
            .replace(Regex("\\s+"), "_")
            .take(80)
        return CampusMessage(
            id = id.ifBlank { fallbackId },
            title = title,
            content = content,
            source = source,
            timeMillis = time,
            isRead = isRead,
            type = type,
            sendUid = sendUid,
            outgoing = outgoing,
            remoteId = id.takeIf { it.isNotBlank() }
        )
    }

    /**
     * 官方消息详情使用 NoticeContentBean：
     * msg_content 可能只是摘要，完整正文在 message / rich_message / et_link / img_path。
     * 这里把这些字段统一拼成可读文本，避免“只有标题和时间”的空白消息。
     */
    private fun extractContent(obj: JSONObject): String {
        var result = ""
        fun add(value: String?) {
            val text = decode(value.orEmpty()).trim()
            if (text.isBlank() || text == "null") return
            if (result.isBlank()) {
                result = text
            } else if (!result.contains(text)) {
                result = result.trimEnd() + "\n" + text
            }
        }

        val directKeys = listOf(
            "msg_content", "content", "message", "msg_html", "content_html",
            "rich_content", "richContent", "body", "text", "summary"
        )
        directKeys.forEach { key ->
            val value = obj.opt(key)
            if (value is String) add(value)
        }

        val nestedKeys = listOf(
            "notice_content", "noticeContent", "content_info", "contentInfo",
            "msg_info", "msgInfo", "data", "message_info", "messageInfo"
        )
        nestedKeys.forEach { key ->
            val child = obj.opt(key)
            if (child is JSONObject) {
                add(extractContent(child))
            }
        }

        val arrayKeys = listOf(
            "message", "rich_message", "richMessage", "et_link", "img_path", "imgPath"
        )
        arrayKeys.forEach { key ->
            val array = obj.optJSONArray(key) ?: return@forEach
            val items = (0 until array.length()).mapNotNull { index ->
                array.optString(index).takeIf { it.isNotBlank() }
            }
            if (items.isNotEmpty()) add(items.joinToString("\n"))
        }

        val files = obj.optJSONArray("file") ?: obj.optJSONArray("files")
        if (files != null) {
            val items = (0 until files.length()).mapNotNull { index ->
                val file = files.optJSONObject(index) ?: return@mapNotNull null
                val name = file.optString("file_name")
                    .ifBlank { file.optString("name") }
                    .trim()
                val url = file.optString("url")
                    .ifBlank { file.optString("file_url") }
                    .trim()
                listOf(name.takeIf { it.isNotBlank() }, url.takeIf { it.isNotBlank() })
                    .filterNotNull()
                    .joinToString(" ")
                    .takeIf { it.isNotBlank() }
            }
            if (items.isNotEmpty()) add(items.joinToString("\n"))
        }

        val raw = result.trim()
        if (raw.startsWith("{") || raw.startsWith("[")) {
            runCatching {
                val parsed = org.json.JSONTokener(raw).nextValue()
                if (parsed is JSONObject) return extractContent(parsed)
            }
        }
        return raw
    }

    private fun normalizeTime(value: Long): Long {
        if (value <= 0L) return 0L
        return if (value < 1_000_000_000_000L) value * 1000L else value
    }

    private fun decode(value: String): String {
        if (value.isBlank() || value == "null") return ""
        return runCatching { URLDecoder.decode(value, "UTF-8") }.getOrDefault(value)
    }

    private fun typeLabel(type: Int): String = when (type) {
        0 -> "通知"
        1 -> "私信"
        2 -> "应用消息"
        4 -> "校内消息"
        100 -> "系统消息"
        else -> "消息"
    }

    private fun enc(value: String): String = URLEncoder.encode(value, "UTF-8")

    private fun loadCache(context: Context): List<CampusMessage> {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val account = accountId(context)
        if (account.isBlank() ||
            prefs.getString(KEY_MESSAGES_ACCOUNT, "").orEmpty() != account
        ) {
            return emptyList()
        }
        val raw = prefs.getString(KEY_MESSAGES, null) ?: return emptyList()
        return runCatching {
            val array = JSONArray(raw)
            (0 until array.length()).mapNotNull { i ->
                val obj = array.optJSONObject(i) ?: return@mapNotNull null
                CampusMessage(
                    id = obj.optString("id"),
                    title = obj.optString("title"),
                    content = obj.optString("content"),
                    source = obj.optString("source"),
                    timeMillis = obj.optLong("time", 0L),
                    isRead = obj.optBoolean("read", false),
                    type = obj.optString("type"),
                    sendUid = obj.optString("sendUid").takeIf { it.isNotBlank() },
                    outgoing = obj.optBoolean("outgoing", false),
                    remoteId = obj.optString("remoteId").takeIf { it.isNotBlank() }
                )
            }
        }.getOrDefault(emptyList())
    }

    private fun saveCache(context: Context, messages: List<CampusMessage>) {
        val array = JSONArray()
        messages.forEach { message ->
            array.put(JSONObject().apply {
                put("id", message.id)
                put("title", message.title)
                put("content", message.content)
                put("source", message.source)
                put("time", message.timeMillis)
                put("read", message.isRead)
                put("type", message.type)
                put("sendUid", message.sendUid.orEmpty())
                put("outgoing", message.outgoing)
                put("remoteId", message.remoteId.orEmpty())
            })
        }
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putString(KEY_MESSAGES, array.toString())
            .putString(KEY_MESSAGES_ACCOUNT, accountId(context))
            .apply()
    }

    private fun accountId(context: Context): String =
        AuthManager.studentNumber(context).orEmpty()
            .ifBlank { AuthManager.userId(context).orEmpty() }
            .trim()
}

// 让消息发送者过滤能按结构化字段判断；这里保留一个轻量扩展入口，
// 未来若接口返回 send_uid 可直接替换，而不影响上层 UI。
private fun CampusMessage.outgoingBy(context: Context): Boolean = false

private fun StringBuilder?.add(text: String) {
    this?.append(text)
}
