package com.zhchmmx.idutmaterial.data

import android.app.Activity
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.graphics.Color
import android.net.Uri
import android.os.Build
import android.view.Gravity
import android.view.View
import android.webkit.CookieManager
import android.webkit.WebView
import android.widget.FrameLayout
import android.widget.Toast
import com.google.android.material.floatingactionbutton.FloatingActionButton
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** 页面自己补充的调试信息；值一律不输出，只输出有无、长度、年龄、域名。 */
interface Diagnosable {
    fun diagBlock(): String
}

/**
 * 调试模式：设置里打开后，每个页面右下角出现「复制诊断」按钮。
 *
 * 复制内容 = 公共登录态快照 + 当前页面自己的信息 + 最近 30 条事件。
 * 所有 token / Cookie 值都不输出；URL 只保留域名、路径和参数名。
 */
object Diagnostics {

    private const val PREFS = "idut_diag"
    private const val KEY_ENABLED = "debug_mode"
    private const val KEY_EVENTS = "events"
    private const val KEY_LAST_ENTRY = "last_entry"
    private const val MAX_EVENTS = 30

    private val SENSITIVE_PARAMS = setOf("ticket", "token", "verify", "pword", "skey", "password", "castgc")

    private fun prefs(context: Context) = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun enabled(context: Context): Boolean = prefs(context).getBoolean(KEY_ENABLED, false)

    fun setEnabled(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean(KEY_ENABLED, enabled).apply()
    }

    private fun time(now: Long = System.currentTimeMillis()): String =
        SimpleDateFormat("MM-dd HH:mm:ss", Locale.CHINA).format(Date(now))

    /** 记一条事件，只保留最近 30 条。 */
    fun log(context: Context, message: String) {
        val prefs = prefs(context)
        val lines = prefs.getString(KEY_EVENTS, "").orEmpty().lines().filter { it.isNotBlank() }
        val next = (lines + "${time()}  $message").takeLast(MAX_EVENTS)
        prefs.edit().putString(KEY_EVENTS, next.joinToString("\n")).apply()
    }

    fun recordEntry(context: Context, name: String, type: String, url: String, openWith: String?) {
        val info = "「$name」type=${type.ifBlank { "无" }} 域名=${Uri.parse(url).host} " +
            "open_with=${openWith ?: "无"} " +
            "带verify=${url.contains("verify=") || url.contains("token=")}"
        prefs(context).edit().putString(KEY_LAST_ENTRY, "${time()}  $info").apply()
    }

    fun lastEntry(context: Context): String? =
        prefs(context).getString(KEY_LAST_ENTRY, null)

    /** URL 脱敏：只留域名、路径、hash 路由和参数名。 */
    fun safeUrl(url: String?): String {
        if (url.isNullOrBlank()) return "无"
        return try {
            val uri = Uri.parse(url)
            val sb = StringBuilder("${uri.scheme}://${uri.host}${uri.path.orEmpty()}")
            val names = uri.queryParameterNames
            if (names.isNotEmpty()) sb.append("?").append(names.sorted().joinToString("&"))
            uri.fragment?.substringBefore('?')?.let { sb.append("#").append(it) }
            sb.toString()
        } catch (_: Exception) {
            "无法解析"
        }
    }

    private fun ageMinutes(savedAt: Long): String =
        if (savedAt <= 0L) "无记录" else "${(System.currentTimeMillis() - savedAt) / 60000}分钟前"

    private fun cookieNames(url: String): String {
        val cookie = CookieManager.getInstance().getCookie(url).orEmpty()
        if (cookie.isBlank()) return "无"
        return cookie.split(';').map { it.trim().substringBefore('=') }.joinToString(", ")
    }

    fun snapshot(context: Context, activity: Activity?): String = buildString {
        appendLine("My大工 ${com.zhchmmx.idutmaterial.BuildConfig.VERSION_NAME} (${com.zhchmmx.idutmaterial.BuildConfig.VERSION_CODE})")
        appendLine("Android ${Build.VERSION.RELEASE}，WebView " +
            (WebView.getCurrentWebViewPackage()?.versionName ?: "未知"))
        appendLine("时间 ${time()}")
        appendLine("页面 ${activity?.javaClass?.simpleName ?: "无"}")
        appendLine()
        appendLine("登录方式：" +
            if (!AuthManager.skey(context).isNullOrBlank()) "账号登录" else "网页登录")
        appendLine("skey：${if (AuthManager.skey(context).isNullOrBlank()) "无" else "有"}，" +
            "${ageMinutes(AuthManager.skeySavedAt(context))}拿到，" +
            "有效期${AuthManager.skeyExpiresHours(context)}h")
        appendLine("skey续期：${AuthManager.skeyRefreshStatus(context)}")
        appendLine("verify：" + if (AuthManager.verify(context).isNullOrBlank()) "无" else "有")
        appendLine("tgtinfo：" + if (AuthManager.tgtJson(context).isNullOrBlank()) "无" else "有" +
            "，${ageMinutes(AuthManager.tgtSavedAt(context))}拿到")
        appendLine("pword：" + if (AuthManager.pword(context).isNullOrBlank()) "无" else "有")
        appendLine("CAS Cookie：${cookieNames("https://sso.dlut.edu.cn/cas/login")}")
        appendLine("service.m Cookie：${cookieNames("https://service.m.dlut.edu.cn/")}")
        appendLine("webvpn Cookie：${cookieNames("https://webvpn.dlut.edu.cn/")}")
        (activity as? Diagnosable)?.diagBlock()?.let {
            appendLine()
            appendLine("--- 当前页面 ---")
            append(it)
        }
        val events = prefs(context).getString(KEY_EVENTS, "").orEmpty()
        if (events.isNotBlank()) {
            appendLine()
            appendLine("--- 最近事件 ---")
            append(events)
            appendLine()
        }
    }
}

/** 右下角的「复制诊断」按钮，由 Application 在每个 Activity 创建/恢复时挂上。 */
object DebugOverlay {

    private const val TAG_VIEW = "idut_diag_button"
    private val SKIP = listOf("PortraitCaptureActivity")

    fun attach(activity: Activity) {
        if (!Diagnostics.enabled(activity)) return
        val name = activity.javaClass.simpleName
        if (name in SKIP || name.contains("Scan") || name.contains("Camera")) return
        val root = activity.window?.decorView as? android.view.ViewGroup ?: return
        if (root.findViewWithTag<View>(TAG_VIEW) != null) return

        val density = activity.resources.displayMetrics.density
        val button = android.widget.TextView(activity).apply {
            tag = TAG_VIEW
            text = "诊断"
            setTextColor(Color.WHITE)
            textSize = 13f
            gravity = Gravity.CENTER
            setPadding((14 * density).toInt(), 0, (14 * density).toInt(), 0)
            background = android.graphics.drawable.GradientDrawable().apply {
                cornerRadius = 24 * density
                setColor(Color.parseColor("#1565C0"))
            }
            elevation = 8 * density
            alpha = 1f
            setOnClickListener {
                val text = Diagnostics.snapshot(activity, activity)
                activity.getSystemService(ClipboardManager::class.java)
                    .setPrimaryClip(ClipData.newPlainText("My大工诊断", text))
                Toast.makeText(activity, "诊断信息已复制", Toast.LENGTH_SHORT).show()
            }
        }
        val lp = FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.WRAP_CONTENT,
            (44 * density).toInt()
        ).apply {
            gravity = Gravity.BOTTOM or Gravity.END
            setMargins(0, 0, (16 * density).toInt(), (96 * density).toInt())
        }
        root.addView(button, lp)
    }
}
