package com.zhchmmx.idutmaterial.data

import android.content.Context
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Apps
import androidx.compose.material.icons.outlined.Language
import androidx.compose.ui.graphics.vector.ImageVector
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

/**
 * 从“全部服务”页手工加入服务列表的原版入口。
 *
 * 这里保存的是入口快照：名称、网页地址、官方类型和图标地址。
 * 它和 ModuleCatalog 的本地模块分开存放，只有用户主动添加后才会出现在服务列表里。
 */
object OfficialServiceStore {

    private const val PREFS = "official_service_entries"
    private const val KEY_ENTRIES = "entries"

    fun load(context: Context): List<CampusModule> {
        val raw = prefs(context).getString(KEY_ENTRIES, null) ?: return emptyList()
        return runCatching {
            val array = JSONArray(raw)
            (0 until array.length()).mapNotNull { index ->
                val item = array.optJSONObject(index) ?: return@mapNotNull null
                val id = item.optString("id").trim()
                val name = item.optString("name").trim()
                val url = item.optString("url").trim()
                if (id.isBlank() || name.isBlank() || !url.startsWith("http")) return@mapNotNull null
                CampusModule(
                    id = id,
                    name = name,
                    description = item.optString("description")
                        .ifBlank { "原版服务入口" },
                    url = url,
                    category = ModuleCategory.CAMPUS,
                    icon = fallbackIcon(item.optString("type")),
                    note = "原版",
                    iconUrl = item.optString("icon_url").takeIf { it.isNotBlank() },
                    officialType = item.optString("type").takeIf { it.isNotBlank() },
                    officialAppId = item.optString("app_id").takeIf { it.isNotBlank() },
                    isOfficial = true
                )
            }
        }.getOrDefault(emptyList())
    }

    fun addedIds(context: Context): Set<String> = load(context).map { it.id }.toSet()

    fun remove(context: Context, id: String): Boolean {
        val current = load(context)
        if (current.none { it.id == id }) return false
        save(context, current.filterNot { it.id == id })
        return true
    }

    fun add(context: Context, entry: OfficialAppEntry): Boolean {
        val url = entry.url.trim()
        if (!url.startsWith("http")) return false
        val current = load(context)
        val id = idFor(entry)
        if (current.any { it.id == id }) return false
        val next = current + CampusModule(
            id = id,
            name = entry.name,
            description = entry.description.ifBlank { "原版服务入口" },
            url = url,
            category = ModuleCategory.CAMPUS,
            icon = fallbackIcon(entry.type),
            note = "原版",
            iconUrl = entry.icon,
            officialType = entry.type.takeIf { it.isNotBlank() },
            officialAppId = entry.appId.takeIf { it.isNotBlank() },
            isOfficial = true
        )
        save(context, next)
        return true
    }

    fun idFor(entry: OfficialAppEntry): String {
        val seed = entry.appId
            .ifBlank { entry.url }
            .ifBlank { entry.name }
        return "official_" + UUID.nameUUIDFromBytes(seed.toByteArray(Charsets.UTF_8))
    }

    private fun save(context: Context, modules: List<CampusModule>) {
        val array = JSONArray()
        modules.forEach { module ->
            array.put(
                JSONObject()
                    .put("id", module.id)
                    .put("name", module.name)
                    .put("description", module.description)
                    .put("url", module.url)
                    .put("type", module.officialType)
                    .put("app_id", module.officialAppId)
                    .put("icon_url", module.iconUrl)
            )
        }
        prefs(context).edit().putString(KEY_ENTRIES, array.toString()).apply()
    }

    private fun fallbackIcon(type: String): ImageVector {
        return if (type.equals("native", ignoreCase = true)) {
            Icons.Outlined.Apps
        } else {
            Icons.Outlined.Language
        }
    }

    private fun prefs(context: Context) =
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
}
