package com.zhchmmx.idutmaterial.data

import android.content.Context

/**
 * 首页「常用服务」的本地顺序与显隐配置。
 * 没有保存过时沿用原来的默认快捷入口；保存过就完全以本地列表为准。
 */
object HomeShortcutStore {

    private const val PREFS = "home_shortcuts"
    private const val KEY_IDS = "ids"

    fun defaultIds(): List<String> = ModuleCatalog.quickAccess.map { it.id }

    fun load(context: Context): List<String> {
        val stored = prefs(context).getString(KEY_IDS, null)
            ?: return defaultIds()
        return stored
            .split(',')
            .map { it.trim() }
            .filter { it.isNotBlank() }
            .distinct()
    }

    fun save(context: Context, ids: List<String>) {
        prefs(context).edit()
            .putString(KEY_IDS, ids.distinct().joinToString(","))
            .apply()
    }

    private fun prefs(context: Context) =
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
}
