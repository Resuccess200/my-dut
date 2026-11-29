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
        runCatching {
            com.zhchmmx.idutmaterial.notification.MessageNotifications.ensureChannel(this)
            com.zhchmmx.idutmaterial.notification.ReminderNotifications.ensureChannels(this)
            com.zhchmmx.idutmaterial.notification.MessagePollingScheduler.schedule(this)
            com.zhchmmx.idutmaterial.notification.ReminderScheduler.onAppStart(this)
        }
    }
}
