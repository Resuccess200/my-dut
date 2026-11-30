package com.zhchmmx.idutmaterial

import android.app.Activity
import android.app.Application
import android.os.Bundle
import android.os.SystemClock
import android.webkit.CookieManager
import com.zhchmmx.idutmaterial.data.AuthManager
import com.zhchmmx.idutmaterial.data.DebugOverlay
import com.zhchmmx.idutmaterial.data.SessionRefresher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/**
 * 在应用启动时（主线程）先把 WebView / CookieManager 初始化好，
 * 这样课表仓库在 IO 线程读取 Cookie 时不会碰到 WebView 未初始化的问题。
 */
class IDUTApp : Application() {

    private val io = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var lastSessionRefresh = 0L

    override fun onCreate() {
        super.onCreate()
        runCatching {
            CookieManager.getInstance().setAcceptCookie(true)
        }
        // 课表/考试是原生请求，直接读 CookieManager；进程被杀后 WebView 的
        // Cookie 可能只剩一部分，这里每次启动都按本地保存的 TGT 重新铺一遍。
        runCatching { AuthManager.injectSession(this) }

        // 打开 App 就顺手续一次票据，不必等后台闹钟；闹钟被系统压掉时也能兜住。
        lastSessionRefresh = SystemClock.elapsedRealtime()
        io.launch { runCatching { SessionRefresher.ensure(this@IDUTApp) } }

        // 从后台切回来时同样续一次，10 分钟内不重复请求。
        registerActivityLifecycleCallbacks(object : ActivityLifecycleCallbacks {
            override fun onActivityResumed(activity: Activity) {
                runCatching { DebugOverlay.attach(activity) }
                val now = SystemClock.elapsedRealtime()
                if (now - lastSessionRefresh < 10 * 60 * 1000L) return
                lastSessionRefresh = now
                io.launch {
                    runCatching { SessionRefresher.ensure(this@IDUTApp) }
                }
                io.launch { runCatching { SessionRefresher.ensureSkey(this@IDUTApp) } }
            }

            override fun onActivityCreated(activity: Activity, savedInstanceState: Bundle?) {
                runCatching { DebugOverlay.attach(activity) }
            }
            override fun onActivityStarted(activity: Activity) = Unit
            override fun onActivityPaused(activity: Activity) = Unit
            override fun onActivityStopped(activity: Activity) = Unit
            override fun onActivitySaveInstanceState(activity: Activity, outState: Bundle) = Unit
            override fun onActivityDestroyed(activity: Activity) = Unit
        })

        runCatching {
            com.zhchmmx.idutmaterial.notification.MessageNotifications.ensureChannel(this)
            com.zhchmmx.idutmaterial.notification.ReminderNotifications.ensureChannels(this)
            com.zhchmmx.idutmaterial.notification.MessagePollingScheduler.schedule(this)
            com.zhchmmx.idutmaterial.notification.ReminderScheduler.onAppStart(this)
        }
    }
}
