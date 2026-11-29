package com.zhchmmx.idutmaterial

import android.app.Application
import android.webkit.CookieManager

/**
 * 在应用启动时（主线程）先把 WebView / CookieManager 初始化好，
 * 这样课表仓库在 IO 线程读取 Cookie 时不会碰到 WebView 未初始化的问题。
 */
class IDUTApp : Application() {
    override fun onCreate() {
        super.onCreate()
        runCatching {
            CookieManager.getInstance().setAcceptCookie(true)
        }
        // 课表/考试是原生请求，直接读 CookieManager；进程被杀后 WebView 的
        // Cookie 可能只剩一部分，这里每次启动都按本地保存的 TGT 重新铺一遍。
        runCatching {
            com.zhchmmx.idutmaterial.data.AuthManager.injectSession(this)
        }
        runCatching {
            com.zhchmmx.idutmaterial.notification.MessageNotifications.ensureChannel(this)
            com.zhchmmx.idutmaterial.notification.ReminderNotifications.ensureChannels(this)
            com.zhchmmx.idutmaterial.notification.MessagePollingScheduler.schedule(this)
            com.zhchmmx.idutmaterial.notification.ReminderScheduler.onAppStart(this)
        }
    }
}
