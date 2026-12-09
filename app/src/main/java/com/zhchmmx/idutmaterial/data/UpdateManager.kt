package com.zhchmmx.idutmaterial.data

import android.content.Context
import android.content.Intent
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import androidx.core.content.FileProvider
import com.zhchmmx.idutmaterial.BuildConfig
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL

sealed class UpdateUiState {
    object Idle : UpdateUiState()
    object Checking : UpdateUiState()
    data class Available(val info: UpdateInfo) : UpdateUiState()
    data class Downloading(val version: String, val percent: Int) : UpdateUiState()
    data class NoUpdate(val version: String) : UpdateUiState()
    data class Error(val message: String) : UpdateUiState()
}

/**
 * 首页顶部的更新横幅。自动检查不再弹窗：
 * 有更新就亮横幅，WiFi 下自动静默下载并在横幅里显示进度，
 * 下载完成后点击横幅安装；非 WiFi 不自动下载，点击横幅才开始下载。
 */
sealed class UpdateBannerState {
    object Hidden : UpdateBannerState()
    data class Available(val info: UpdateInfo) : UpdateBannerState()
    data class Downloading(val version: String, val notes: String, val percent: Int) : UpdateBannerState()
    data class Ready(val version: String, val notes: String, val file: File) : UpdateBannerState()
}

/**
 * 更新检查/下载的唯一状态源，避免页面和 Activity 各自维护一套。
 */
object UpdateManager {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val _state = MutableStateFlow<UpdateUiState>(UpdateUiState.Idle)
    val state: StateFlow<UpdateUiState> = _state.asStateFlow()

    private val _banner = MutableStateFlow<UpdateBannerState>(UpdateBannerState.Hidden)
    val banner: StateFlow<UpdateBannerState> = _banner.asStateFlow()

    private var downloadJob: Job? = null
    private var checking = false

    suspend fun check(context: Context, manual: Boolean = false) {
        if (checking || isDownloading()) return
        checking = true
        if (manual) _state.value = UpdateUiState.Checking
        val result = UpdateRepository.check(BuildConfig.VERSION_NAME)
        checking = false
        if (result is UpdateCheckResult.Available) {
            prepareBanner(context, result.info, autoDownload = !manual)
        } else {
            _banner.value = UpdateBannerState.Hidden
        }
        _state.value = when (result) {
            is UpdateCheckResult.Available -> {
                // 自动检查只用横幅提示，不弹窗；手动检查保留原对话框。
                if (manual) UpdateUiState.Available(result.info) else UpdateUiState.Idle
            }
            is UpdateCheckResult.NoUpdate -> {
                if (manual) UpdateUiState.NoUpdate(result.latestVersion ?: BuildConfig.VERSION_NAME)
                else UpdateUiState.Idle
            }

            is UpdateCheckResult.Failure -> {
                if (manual) UpdateUiState.Error(result.message)
                else UpdateUiState.Idle
            }
        }
    }

    /** 有更新时亮横幅；已下载过直接可安装，自动检查且 WiFi 下开始静默下载。 */
    private fun prepareBanner(context: Context, info: UpdateInfo, autoDownload: Boolean) {
        val cached = cachedApk(context, info.version)
        if (cached != null) {
            _banner.value = UpdateBannerState.Ready(info.version, info.releaseNotes, cached)
            return
        }
        _banner.value = UpdateBannerState.Available(info)
        if (autoDownload && isOnWifi(context)) {
            download(context, info, silent = true)
        }
    }

    fun download(context: Context, info: UpdateInfo, silent: Boolean = false) {
        if (isDownloading()) return
        downloadJob?.cancel()
        downloadJob = scope.launch {
            if (silent) {
                _banner.value = UpdateBannerState.Downloading(info.version, info.releaseNotes, -1)
            } else {
                _state.value = UpdateUiState.Downloading(info.version, -1)
            }
            val file = downloadWithMirrors(context, info) { percent ->
                if (silent) {
                    _banner.value = UpdateBannerState.Downloading(info.version, info.releaseNotes, percent)
                } else {
                    _state.value = UpdateUiState.Downloading(info.version, percent)
                }
            }
            if (file == null) {
                if (silent) {
                    // 下载失败回到“点击下载”状态，用户点横幅可重试。
                    _banner.value = UpdateBannerState.Available(info)
                } else {
                    _state.value = UpdateUiState.Error("更新包下载失败，请检查网络后重试。")
                }
                return@launch
            }
            if (silent) {
                cleanOldApks(context, file)
                _banner.value = UpdateBannerState.Ready(info.version, info.releaseNotes, file)
            } else {
                install(context, file)
            }
        }
    }

    /** 横幅点击进入安装。 */
    fun installReady(context: Context) {
        val ready = _banner.value as? UpdateBannerState.Ready ?: return
        install(context, ready.file)
    }

    private fun isDownloading(): Boolean =
        _state.value is UpdateUiState.Downloading ||
            _banner.value is UpdateBannerState.Downloading

    private fun isOnWifi(context: Context): Boolean {
        val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
            ?: return false
        val caps = cm.getNetworkCapabilities(cm.activeNetwork) ?: return false
        // 校园 WiFi 未登录时没有真实外网，等验证通过再下载，避免白跑一轮镜像。
        if (!caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)) return false
        return caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) ||
            caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET)
    }

    private fun apkFile(context: Context, version: String): File {
        val dir = File(context.cacheDir, "updates").apply { mkdirs() }
        val safeVersion = version.replace(Regex("[^A-Za-z0-9._-]"), "_")
        return File(dir, "MyDUT-$safeVersion.apk")
    }

    private fun cachedApk(context: Context, version: String): File? =
        apkFile(context, version).takeIf { it.exists() && isZip(it) }

    private fun cleanOldApks(context: Context, keep: File) {
        runCatching {
            File(context.cacheDir, "updates").listFiles()?.forEach { file ->
                if (file != keep) file.delete()
            }
        }
    }

    fun dismiss() {
        if (_state.value !is UpdateUiState.Checking &&
            _state.value !is UpdateUiState.Downloading
        ) {
            _state.value = UpdateUiState.Idle
        }
    }

    private fun downloadWithMirrors(
        context: Context,
        info: UpdateInfo,
        onProgress: (Int) -> Unit
    ): File? {
        val urls = buildList {
            UpdateRepository.downloadMirrors.forEach { prefix ->
                add(UpdateRepository.mirrorUrl(prefix, info.downloadUrl))
            }
            add(UpdateRepository.directFallbackUrl(info.downloadUrl))
        }
        urls.forEach { url ->
            val file = downloadOne(context, url, info.version, onProgress)
            if (file != null) return file
        }
        return null
    }

    private fun downloadOne(
        context: Context,
        url: String,
        version: String,
        onProgress: (Int) -> Unit
    ): File? {
        val target = apkFile(context, version)
        val temp = File(target.parentFile, "${target.name}.part")
        var connection: HttpURLConnection? = null
        return try {
            connection = (URL(url).openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = 15_000
                readTimeout = 30_000
                useCaches = false
                instanceFollowRedirects = true
                setRequestProperty("Accept", "application/vnd.android.package-archive")
                setRequestProperty("User-Agent", "MyDUT")
            }
            if (connection.responseCode !in 200..299) return null

            if (temp.exists()) temp.delete()
            val total = connection.contentLengthLong
            connection.inputStream.use { input ->
                FileOutputStream(temp).use { output ->
                    val buffer = ByteArray(8 * 1024)
                    var downloaded = 0L
                    var lastPercent = -2
                    while (true) {
                        val read = input.read(buffer)
                        if (read <= 0) break
                        output.write(buffer, 0, read)
                        downloaded += read
                        val percent = if (total > 0) {
                            ((downloaded * 100) / total).toInt().coerceIn(0, 100)
                        } else {
                            -1
                        }
                        if (percent != lastPercent) {
                            lastPercent = percent
                            onProgress(percent)
                        }
                    }
                }
            }
            if (!isZip(temp)) {
                temp.delete()
                return null
            }
            if (target.exists()) target.delete()
            if (!temp.renameTo(target)) {
                temp.copyTo(target, overwrite = true)
                temp.delete()
            }
            target
        } catch (_: Exception) {
            temp.delete()
            null
        } finally {
            connection?.disconnect()
        }
    }

    private fun isZip(file: File): Boolean {
        if (!file.exists() || file.length() < 4) return false
        return FileInputStream(file).use { input ->
            input.read() == 0x50 && input.read() == 0x4B
        }
    }

    private fun install(context: Context, file: File) {
        val uri = FileProvider.getUriForFile(
            context,
            "${context.packageName}.fileprovider",
            file
        )
        val intent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, "application/vnd.android.package-archive")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        runCatching {
            context.startActivity(intent)
            _state.value = UpdateUiState.Idle
        }.onFailure {
            _state.value = UpdateUiState.Error("安装器没有打开，请稍后重试。")
        }
    }
}
