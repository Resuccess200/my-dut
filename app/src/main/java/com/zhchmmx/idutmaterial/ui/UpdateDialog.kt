package com.zhchmmx.idutmaterial.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.zhchmmx.idutmaterial.BuildConfig
import com.zhchmmx.idutmaterial.data.UpdateInfo
import com.zhchmmx.idutmaterial.data.UpdateUiState

@Composable
fun UpdateDialog(
    state: UpdateUiState,
    onDownload: (UpdateInfo) -> Unit,
    onDismiss: () -> Unit
) {
    when (state) {
        UpdateUiState.Idle, UpdateUiState.Checking -> Unit

        is UpdateUiState.Available -> AlertDialog(
            onDismissRequest = onDismiss,
            title = { Text("发现新版本 ${state.info.version}") },
            text = {
                Column {
                    Text(
                        text = "当前版本 ${BuildConfig.VERSION_NAME}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(Modifier.height(10.dp))
                    Text(
                        text = state.info.releaseNotes
                            .ifBlank { "新版本已发布。" }
                            .take(600),
                        style = MaterialTheme.typography.bodyMedium
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = { onDownload(state.info) }) {
                    Text("下载并安装")
                }
            },
            dismissButton = {
                TextButton(onClick = onDismiss) { Text("稍后") }
            }
        )

        is UpdateUiState.Downloading -> AlertDialog(
            onDismissRequest = {},
            title = { Text("正在下载更新") },
            text = {
                Column {
                    Text(
                        text = if (state.percent >= 0) {
                            "My大工 ${state.version} · ${state.percent}%"
                        } else {
                            "My大工 ${state.version} · 正在下载"
                        },
                        style = MaterialTheme.typography.bodyMedium
                    )
                    Spacer(Modifier.height(12.dp))
                    if (state.percent >= 0) {
                        LinearProgressIndicator(
                            progress = { state.percent / 100f },
                            modifier = Modifier.fillMaxWidth()
                        )
                    } else {
                        LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                    }
                }
            },
            confirmButton = {}
        )

        is UpdateUiState.NoUpdate -> AlertDialog(
            onDismissRequest = onDismiss,
            title = { Text("已是最新版本") },
            text = {
                Text(
                    "当前版本 ${BuildConfig.VERSION_NAME}，GitHub Release 上暂未发现更新的版本。",
                    style = MaterialTheme.typography.bodyMedium
                )
            },
            confirmButton = {
                TextButton(onClick = onDismiss) { Text("知道了") }
            }
        )

        is UpdateUiState.Error -> AlertDialog(
            onDismissRequest = onDismiss,
            title = { Text("更新没有完成") },
            text = {
                Text(state.message, style = MaterialTheme.typography.bodyMedium)
            },
            confirmButton = {
                TextButton(onClick = onDismiss) { Text("知道了") }
            }
        )
    }
}
