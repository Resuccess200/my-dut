package com.zhchmmx.idutmaterial.data

import android.content.Context
import android.content.Intent
import android.net.Uri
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
 * 更新检查/下载的唯一状态源，避免页面和 Activity 各自维护一套。
 */
object UpdateManager {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val _state = MutableStateFlow<UpdateUiState>(UpdateUiState.Idle)
    val state: StateFlow<UpdateUiState> = _state.asStateFlow()

    private var downloadJob: Job? = null
    private var checking = false

    suspend fun check(context: Context, manual: Boolean = false) {
        if (checking || _state.value is UpdateUiState.Downloading) return
        checking = true
        _state.value = UpdateUiState.Checking
        val result = UpdateRepository.check(BuildConfig.VERSION_NAME)
        checking = false
        _state.value = when (result) {
            is UpdateCheckResult.Available -> UpdateUiState.Available(result.info)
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

    fun download(context: Context, info: UpdateInfo) {
        if (_state.value is UpdateUiState.Downloading) return
        downloadJob?.cancel()
        downloadJob = scope.launch {
            _state.value = UpdateUiState.Downloading(info.version, -1)
            val file = downloadWithMirrors(context, info)
            if (file == null) {
                _state.value = UpdateUiState.Error("更新包下载失败，请检查网络后重试。")
                return@launch
            }
            install(context, file)
        }
    }

    fun dismiss() {
        if (_state.value !is UpdateUiState.Checking &&
            _state.value !is UpdateUiState.Downloading
        ) {
            _state.value = UpdateUiState.Idle
        }
    }

    private fun downloadWithMirrors(context: Context, info: UpdateInfo): File? {
        val urls = buildList {
            UpdateRepository.downloadMirrors.forEach { prefix ->
                add(UpdateRepository.mirrorUrl(prefix, info.downloadUrl))
            }
            add(UpdateRepository.directFallbackUrl(info.downloadUrl))
        }
        urls.forEach { url ->
            val file = downloadOne(context, url, info.version)
            if (file != null) return file
        }
        return null
    }

    private fun downloadOne(context: Context, url: String, version: String): File? {
        val dir = File(context.cacheDir, "updates").apply { mkdirs() }
        val safeVersion = version.replace(Regex("[^A-Za-z0-9._-]"), "_")
        val target = File(dir, "MyDUT-$safeVersion.apk")
        val temp = File(dir, "MyDUT-$safeVersion.apk.part")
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
                            _state.value = UpdateUiState.Downloading(version, percent)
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
