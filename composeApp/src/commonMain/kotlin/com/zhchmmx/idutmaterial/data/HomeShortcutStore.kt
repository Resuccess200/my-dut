package com.zhchmmx.idutmaterial.data

import com.zhchmmx.idutmaterial.compat.applicationContext
import com.zhchmmx.idutmaterial.compat.getSharedPreferences
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

import com.zhchmmx.idutmaterial.compat.PlatformContext as Context

/**
 * 首页「常用服务」的本地顺序与显隐配置。
 * 没有保存过时沿用原来的默认快捷入口；保存过就完全以本地列表为准。
 */
object HomeShortcutStore {

    private const val PREFS = "home_shortcuts"
    private const val KEY_IDS = "ids"

    /**
     * 首页和服务页是两个页面，服务页长按加进首页时首页不会重新组合。
     * 用一个版本号通知所有订阅者重新读一遍本地列表。
     */
    private val _version = MutableStateFlow(0)
    val version: StateFlow<Int> = _version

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
        _version.value += 1
    }

    /**
     * 把新入口补进首页常用服务：已经在列表里的不动，用户自己排的顺序也不动。
     * 默认补进来的原版服务入口（智慧学工 / 智慧图书馆 / 办事大厅）走这里。
     */
    fun append(context: Context, ids: List<String>) {
        val missing = ids.filter { it.isNotBlank() }.distinct()
        if (missing.isEmpty()) return
        val current = load(context)
        val next = current + missing.filterNot { it in current }
        if (next.size == current.size) return
        save(context, next)
    }

    private fun prefs(context: Context) =
        context.applicationContext.getSharedPreferences(PREFS, 0)
}
