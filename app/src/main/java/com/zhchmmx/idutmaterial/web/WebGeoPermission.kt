package com.zhchmmx.idutmaterial.web

import android.Manifest
import android.content.pm.PackageManager
import android.webkit.GeolocationPermissions
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat

/**
 * 网页调用定位时，先把系统定位权限要到手，再把结果回给 WebView。
 *
 * WebView 默认对 onGeolocationPermissionsShowPrompt 的处理是"拒绝"，
 * 所以不接管这个回调的话，网页永远拿不到位置。这里在网页第一次请求时才弹系统权限框，
 * 用户同意后再放行，不会在启动时无端要权限。
 */
class WebGeoPermission(private val activity: ComponentActivity) {

    private val pending = mutableListOf<Pair<String, GeolocationPermissions.Callback>>()
    private var deniedOnce = false

    private val launcher = activity.registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { result ->
        val granted = result[Manifest.permission.ACCESS_FINE_LOCATION] == true ||
            result[Manifest.permission.ACCESS_COARSE_LOCATION] == true
        val waiting = pending.toList()
        pending.clear()
        waiting.forEach { (origin, callback) -> callback.invoke(origin, granted, granted) }
        if (granted) {
            deniedOnce = false
        } else {
            deniedOnce = true
            toast("没有定位权限，网页拿不到位置")
        }
    }

    fun request(origin: String?, callback: GeolocationPermissions.Callback?) {
        if (origin.isNullOrBlank() || callback == null) return
        if (hasPermission()) {
            callback.invoke(origin, true, true)
            return
        }
        // 已经被拒过一次就不再反复弹系统框，直接回绝并提示去设置里开
        if (deniedOnce) {
            callback.invoke(origin, false, false)
            toast("定位权限被拒绝，可在系统设置里为本应用开启")
            return
        }
        if (pending.none { it.first == origin }) pending.add(origin to callback)
        if (pending.size == 1) launcher.launch(
            arrayOf(
                Manifest.permission.ACCESS_FINE_LOCATION,
                Manifest.permission.ACCESS_COARSE_LOCATION
            )
        )
    }

    private fun hasPermission(): Boolean =
        ContextCompat.checkSelfPermission(activity, Manifest.permission.ACCESS_FINE_LOCATION) ==
            PackageManager.PERMISSION_GRANTED ||
            ContextCompat.checkSelfPermission(activity, Manifest.permission.ACCESS_COARSE_LOCATION) ==
            PackageManager.PERMISSION_GRANTED

    private fun toast(message: String) {
        Toast.makeText(activity, message, Toast.LENGTH_SHORT).show()
    }
}
