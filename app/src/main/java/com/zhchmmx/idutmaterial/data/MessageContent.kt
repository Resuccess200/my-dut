package com.zhchmmx.idutmaterial.data

import org.json.JSONArray
import org.json.JSONObject

/** 学校下发的结构化正文里的一块内容。 */
data class MessageBlock(
    val title: String = "",
    val description: String = "",
    val picUrl: String = "",
    val url: String = ""
)

/**
 * 消息正文有两种形态：
 * 1. 正常文本 / HTML；
 * 2. 一段 JSON 数组字符串，例如
 *    `[{"title":"…","description":"","picurl":"","url":"https://api.m.dlut.edu.cn/oauth/authorize?…"}]`
 *
 * 第二种现在会被原样显示成一堆 `{"` 和 `\`，所以这里先把它解成结构化内容，
 * 界面上按标题、正文、图片、原文按钮渲染。解不出来就返回空列表，调用方回退原文。
 */
object MessageContent {

    private val TITLE_KEYS = listOf("title", "name", "subject")
    private val DESC_KEYS = listOf("description", "desc", "content", "summary", "text")
    private val PIC_KEYS = listOf("picurl", "pic_url", "picUrl", "image", "imageUrl", "img", "cover")
    private val URL_KEYS = listOf("url", "link", "href", "redirectUrl")

    fun parse(raw: String): List<MessageBlock> {
        val text = raw.trim()
        if (text.isEmpty()) return emptyList()
        // 只有以 [ 或 { 开头的才可能是结构化正文，普通中文/英文正文直接跳过。
        if (!text.startsWith("[") && !text.startsWith("{")) return emptyList()
        return runCatching {
            val blocks = when (text.first()) {
                '[' -> JSONArray(text).let { array ->
                    (0 until array.length()).mapNotNull { index ->
                        array.optJSONObject(index)?.let(::toBlock)
                    }
                }

                else -> listOfNotNull(JSONObject(text).let(::toBlock))
            }
            blocks.filter { it.hasAnything() }
        }.getOrDefault(emptyList())
    }

    /** 列表页的摘要：优先正文，其次标题，都没有就回退提示语。 */
    fun preview(raw: String): String {
        val blocks = parse(raw)
        if (blocks.isEmpty()) return ""
        val block = blocks.firstOrNull { it.description.isNotBlank() }
            ?: blocks.firstOrNull { it.title.isNotBlank() }
            ?: return ""
        return block.description.ifBlank { "" }
    }

    /** 第一条带原文链接的地址。 */
    fun primaryUrl(raw: String): String =
        parse(raw).firstOrNull { it.url.isNotBlank() }?.url.orEmpty()

    private fun toBlock(json: JSONObject): MessageBlock = MessageBlock(
        title = pick(json, TITLE_KEYS),
        description = pick(json, DESC_KEYS),
        picUrl = pick(json, PIC_KEYS),
        url = pick(json, URL_KEYS)
    )

    private fun pick(json: JSONObject, keys: List<String>): String {
        for (key in keys) {
            val value = json.optString(key).trim()
            if (value.isNotEmpty() && value != "null") return value
        }
        return ""
    }

    private fun MessageBlock.hasAnything(): Boolean =
        title.isNotBlank() || description.isNotBlank() ||
            picUrl.isNotBlank() || url.isNotBlank()
}
