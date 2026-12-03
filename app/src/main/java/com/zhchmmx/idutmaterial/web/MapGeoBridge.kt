package com.zhchmmx.idutmaterial.web

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.webkit.JavascriptInterface
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import com.zhchmmx.idutmaterial.data.Diagnostics

/**
 * 网页定位时的系统权限申请。
 *
 * WebView 默认对 onGeolocationPermissionsShowPrompt 的处理是"拒绝"，不接管这个回调
 * 网页永远拿不到位置；这里在网页第一次请求时才弹系统权限框，不在启动时无端要权限。
 */
class WebGeoPermission(private val activity: ComponentActivity) {

    private val geolocationPending = mutableListOf<Pair<String, android.webkit.GeolocationPermissions.Callback>>()
    private val waiters = mutableListOf<(Boolean) -> Unit>()
    private var deniedOnce = false

    private val launcher = activity.registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { result ->
        val granted = result[Manifest.permission.ACCESS_FINE_LOCATION] == true ||
            result[Manifest.permission.ACCESS_COARSE_LOCATION] == true
        deniedOnce = !granted

        val waiting = waiters.toList()
        waiters.clear()
        waiting.forEach { it(granted) }

        val geolocation = geolocationPending.toList()
        geolocationPending.clear()
        geolocation.forEach { (origin, callback) ->
            callback.invoke(origin, granted, granted)
        }
        if (!granted) toast("没有定位权限，网页拿不到位置")
    }

    /** 网页通过 WebView 原生回调要定位。 */
    fun request(origin: String?, callback: android.webkit.GeolocationPermissions.Callback?) {
        if (origin.isNullOrBlank() || callback == null) return
        if (hasPermission()) {
            callback.invoke(origin, true, true)
            return
        }
        if (deniedOnce) {
            callback.invoke(origin, false, false)
            toast("定位权限被拒绝，可在系统设置里为本应用开启")
            return
        }
        if (geolocationPending.none { it.first == origin }) {
            geolocationPending.add(origin to callback)
        }
        launchOnce { callback.invoke(origin, false, false) }
    }

    /** 原生侧要用定位前先确保有权限。 */
    fun ensure(callback: (Boolean) -> Unit) {
        if (hasPermission()) {
            callback(true)
            return
        }
        if (deniedOnce) {
            toast("定位权限被拒绝，可在系统设置里为本应用开启")
            callback(false)
            return
        }
        waiters.add(callback)
        launchOnce { callback(false) }
    }

    fun hasPermission(): Boolean =
        ContextCompat.checkSelfPermission(activity, Manifest.permission.ACCESS_FINE_LOCATION) ==
            PackageManager.PERMISSION_GRANTED ||
            ContextCompat.checkSelfPermission(activity, Manifest.permission.ACCESS_COARSE_LOCATION) ==
            PackageManager.PERMISSION_GRANTED

    private fun launchOnce(onDenied: () -> Unit) {
        if (waiters.isEmpty() && geolocationPending.isEmpty()) {
            onDenied()
            return
        }
        if (waiters.size + geolocationPending.size > 1) return
        launcher.launch(
            arrayOf(
                Manifest.permission.ACCESS_FINE_LOCATION,
                Manifest.permission.ACCESS_COARSE_LOCATION
            )
        )
    }

    private fun toast(message: String) {
        Toast.makeText(activity, message, Toast.LENGTH_SHORT).show()
    }
}

/**
 * 校园地图专用：网页是 http 的，浏览器安全策略会直接拒掉 geolocation，
 * 所以把 navigator.geolocation 整个换成走原生定位的假实现。
 *
 * 只在 [appliesTo] 命中的页面上生效，其他网站一律不注入。
 */
object MapGeoScope {

    /** 走 WebVPN 时地图的 https 入口，保证页面本身处在安全上下文里。 */
    const val VPN_URL =
        "https://webvpn.dlut.edu.cn/http/57787a7876706e323032336b6579402475191256f80f865ae449fe2ddfb88b"

    private const val VPN_PREFIX =
        "https://webvpn.dlut.edu.cn/http/57787a7876706e323032336b65794024"
    private const val DIRECT_HOST = "map.dlut.edu.cn"

    fun appliesTo(url: String?): Boolean {
        if (url.isNullOrBlank()) return false
        if (url.startsWith(VPN_PREFIX, ignoreCase = true)) return true
        val host = runCatching { java.net.URI(url).host }.getOrNull() ?: return false
        return host.equals(DIRECT_HOST, ignoreCase = true)
    }

    val SCRIPT: String = """
        (function () {
          if (window.__idutGeoHooked) { return; }
          window.__idutGeoHooked = true;
          var seq = 0;
          var callbacks = {};
          window.__idutGeoCallbacks = callbacks;
          window.__idutGeoResolve = function (id, lat, lng, acc, err) {
            var cb = callbacks[id];
            delete callbacks[id];
            if (!cb) { return; }
            if (lat === null || lat === undefined) { cb(null, err); return; }
            cb({ lat: lat, lng: lng, acc: acc || 30 }, null);
          };
          function ask(success, failure, options) {
            var id = 'geo' + (++seq);
            var timeout = (options && options.timeout) || 9000;
            var done = false;
            var timer = setTimeout(function () {
              if (done) { return; }
              done = true;
              delete callbacks[id];
              if (failure) { failure({ code: 3, message: 'timeout' }); }
            }, timeout + 1000);
            callbacks[id] = function (pos, err) {
              if (done) { return; }
              done = true;
              clearTimeout(timer);
              if (!pos) {
                if (failure) { failure({ code: 2, message: err || 'unavailable' }); }
                return;
              }
              if (success) {
                success({
                  coords: {
                    latitude: pos.lat,
                    longitude: pos.lng,
                    accuracy: pos.acc,
                    altitude: null,
                    altitudeAccuracy: null,
                    heading: null,
                    speed: null
                  },
                  timestamp: new Date().getTime()
                });
              }
            };
            try {
              IdutGeo.request(id);
            } catch (e) {
              if (failure) { failure({ code: 2, message: 'bridge' }); }
            }
          }
          var fake = {
            getCurrentPosition: function (success, failure, options) { ask(success, failure, options); },
            watchPosition: function (success, failure, options) { ask(success, failure, options); return ++seq; },
            clearWatch: function () {}
          };
          try {
            Object.defineProperty(Navigator.prototype, 'geolocation', {
              configurable: true,
              get: function () { return fake; }
            });
          } catch (e) {
            try { navigator.geolocation.getCurrentPosition = fake.getCurrentPosition; } catch (ignore) {}
          }
        })();
    """.trimIndent()
}

/** 网页里的定位请求转到原生。 */
class MapGeoBridge(
    private val activity: ComponentActivity,
    private val ensurePermission: ((Boolean) -> Unit) -> Unit,
    private val evaluate: (String) -> Unit
) {

    @JavascriptInterface
    fun request(id: String) {
        val safeId = id.filter { it.isLetterOrDigit() }.take(32)
        activity.runOnUiThread {
            Diagnostics.log(activity, "校园地图：网页请求定位")
            ensurePermission { granted ->
                if (!granted) {
                    Diagnostics.log(activity, "校园地图：定位失败｜没有系统定位权限")
                    reply(safeId, null)
                    return@ensurePermission
                }
                DeviceLocation.fetch(activity, 9000L) { location ->
                    if (location == null) {
                        Diagnostics.log(activity, "校园地图：定位失败｜系统没返回坐标")
                        Toast.makeText(activity, "没取到设备位置，请确认系统定位已打开", Toast.LENGTH_SHORT).show()
                        reply(safeId, null)
                    } else {
                        val gcj = GeoCoord.wgs84ToGcj02(location.latitude, location.longitude)
                        Diagnostics.log(
                            activity,
                            "校园地图：已返回位置 %.5f,%.5f｜精度%d米".format(
                                gcj.first, gcj.second, location.accuracy.toInt()
                            )
                        )
                        reply(
                            safeId,
                            Triple(gcj.first, gcj.second, location.accuracy.coerceAtLeast(10f))
                        )
                    }
                }
            }
        }
    }

    private fun reply(id: String, point: Triple<Double, Double, Float>?) {
        val js = if (point == null) {
            "window.__idutGeoResolve && window.__idutGeoResolve('$id',null,null,0,'unavailable')"
        } else {
            "window.__idutGeoResolve && window.__idutGeoResolve('$id',${point.first},${point.second},${point.third},null)"
        }
        evaluate(js)
    }
}

/** 原生定位：优先上次已知位置，不允许就用单次请求，超时返回 null。 */
object DeviceLocation {

    fun fetch(context: Context, timeoutMs: Long, onResult: (Location?) -> Unit) {
        val manager = context.getSystemService(Context.LOCATION_SERVICE) as? LocationManager
        if (manager == null) {
            onResult(null)
            return
        }
        val providers = listOf(
            LocationManager.NETWORK_PROVIDER,
            LocationManager.GPS_PROVIDER,
            LocationManager.PASSIVE_PROVIDER
        )
        var best: Location? = null
        for (provider in providers) {
            val location = runCatching { manager.getLastKnownLocation(provider) }.getOrNull() ?: continue
            if (best == null || location.time > best.time) best = location
        }
        val fresh = best != null && System.currentTimeMillis() - best.time < 120_000L
        if (fresh) {
            onResult(best)
            return
        }
        val networkOn = runCatching { manager.isProviderEnabled(LocationManager.NETWORK_PROVIDER) }
            .getOrDefault(false)
        val gpsOn = runCatching { manager.isProviderEnabled(LocationManager.GPS_PROVIDER) }
            .getOrDefault(false)
        if (!networkOn && !gpsOn) {
            onResult(best)
            return
        }

        var done = false
        val handler = Handler(Looper.getMainLooper())
        val finish: (Location?) -> Unit = { location ->
            if (!done) {
                done = true
                onResult(location ?: best)
            }
        }
        val listener = object : LocationListener {
            override fun onLocationChanged(location: Location) {
                finish(location)
            }

            override fun onStatusChanged(provider: String?, status: Int, extras: Bundle?) {}

            override fun onProviderEnabled(provider: String) {}

            override fun onProviderDisabled(provider: String) {}
        }
        val provider = if (networkOn) LocationManager.NETWORK_PROVIDER else LocationManager.GPS_PROVIDER
        runCatching { manager.requestLocationUpdates(provider, 0L, 0f, listener, Looper.getMainLooper()) }
        handler.postDelayed({
            runCatching { manager.removeUpdates(listener) }
            finish(null)
        }, timeoutMs.coerceAtLeast(3_000L))
    }
}

/** WGS84 → GCJ-02，腾讯地图底图用 GCJ-02，不转会偏几百米。 */
object GeoCoord {

    private const val A = 6378245.0
    private const val EE = 0.00669342162296594323

    fun wgs84ToGcj02(lat: Double, lng: Double): Pair<Double, Double> {
        if (outOfChina(lat, lng)) return lat to lng
        var dLat = transformLat(lng - 105.0, lat - 35.0)
        var dLng = transformLng(lng - 105.0, lat - 35.0)
        val radLat = lat / 180.0 * Math.PI
        var magic = Math.sin(radLat)
        magic = 1 - EE * magic * magic
        val sqrtMagic = Math.sqrt(magic)
        dLat = (dLat * 180.0) / ((A * (1 - EE)) / (magic * sqrtMagic) * Math.PI)
        dLng = (dLng * 180.0) / (A / sqrtMagic * Math.cos(radLat) * Math.PI)
        return (lat + dLat) to (lng + dLng)
    }

    private fun outOfChina(lat: Double, lng: Double): Boolean =
        lng < 72.004 || lng > 137.8347 || lat < 0.8293 || lat > 55.8271

    private fun transformLat(x: Double, y: Double): Double {
        var ret = -100.0 + 2.0 * x + 3.0 * y + 0.2 * y * y + 0.1 * x * y + 0.2 * Math.sqrt(Math.abs(x))
        ret += (20.0 * Math.sin(6.0 * x * Math.PI) + 20.0 * Math.sin(2.0 * x * Math.PI)) * 2.0 / 3.0
        ret += (20.0 * Math.sin(y * Math.PI) + 40.0 * Math.sin(y / 3.0 * Math.PI)) * 2.0 / 3.0
        ret += (160.0 * Math.sin(y / 12.0 * Math.PI) + 320 * Math.sin(y * Math.PI / 30.0)) * 2.0 / 3.0
        return ret
    }

    private fun transformLng(x: Double, y: Double): Double {
        var ret = 300.0 + x + 2.0 * y + 0.1 * x * x + 0.1 * x * y + 0.1 * Math.sqrt(Math.abs(x))
        ret += (20.0 * Math.sin(6.0 * x * Math.PI) + 20.0 * Math.sin(2.0 * x * Math.PI)) * 2.0 / 3.0
        ret += (20.0 * Math.sin(x * Math.PI) + 40.0 * Math.sin(x / 3.0 * Math.PI)) * 2.0 / 3.0
        ret += (150.0 * Math.sin(x / 12.0 * Math.PI) + 300.0 * Math.sin(x / 30.0 * Math.PI)) * 2.0 / 3.0
        return ret
    }
}
