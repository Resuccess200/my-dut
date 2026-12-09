package com.zhchmmx.idutmaterial.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.ui.platform.LocalContext
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AddCircleOutline
import androidx.compose.material.icons.outlined.ArrowBack
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.OpenInNew
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.zhchmmx.idutmaterial.data.Campus
import com.zhchmmx.idutmaterial.data.Diagnostics
import com.zhchmmx.idutmaterial.data.NetworkRepository
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToLong

sealed interface NetworkUiState {
    data object Loading : NetworkUiState
    data class Content(
        val status: NetworkRepository.Status,
        val fromCache: Boolean = false,
        val refreshing: Boolean = false,
        val needLogin: Boolean = false,
        val notice: String? = null
    ) : NetworkUiState

    data class Failure(
        val message: String,
        val needLogin: Boolean = false
    ) : NetworkUiState
}

enum class NetworkUnit(val label: String) {
    GB("GB"),
    MB("MB");

    fun format(bytes: Long): String {
        val divisor = if (this == GB) 1024.0 * 1024.0 * 1024.0 else 1024.0 * 1024.0
        val decimals = if (this == GB) 2 else 1
        return String.format(Locale.CHINA, "%.${decimals}f %s", bytes / divisor, label)
    }

    fun toggle(): NetworkUnit = if (this == GB) MB else GB
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun NetworkScreen(
    campus: Campus,
    state: NetworkUiState,
    showNetPay: Boolean,
    onBack: () -> Unit,
    onRefresh: () -> Unit,
    onLogin: () -> Unit,
    onOpenWeb: () -> Unit,
    onNetPay: () -> Unit
) {
    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Text(if (campus == Campus.PANJIN) "网络自助 · 盘锦" else "网络自助")
                },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.Outlined.ArrowBack, contentDescription = "返回")
                    }
                },
                actions = {
                    IconButton(onClick = onRefresh) {
                        Icon(Icons.Outlined.Refresh, contentDescription = "刷新")
                    }
                    TextButton(onClick = onOpenWeb) {
                        Icon(Icons.Outlined.OpenInNew, contentDescription = null)
                        Spacer(Modifier.width(4.dp))
                        Text("网页版")
                    }
                }
            )
        }
    ) { padding ->
        when (state) {
            NetworkUiState.Loading -> LoadingNetwork(
                campus = campus,
                modifier = Modifier.fillMaxSize().padding(padding)
            )
            is NetworkUiState.Failure -> FailureNetwork(
                message = state.message,
                needLogin = state.needLogin,
                modifier = Modifier.fillMaxSize().padding(padding),
                onRefresh = onRefresh,
                onLogin = onLogin,
                onOpenWeb = onOpenWeb
            )

            is NetworkUiState.Content -> NetworkContent(
                campus = campus,
                state = state,
                showNetPay = showNetPay,
                modifier = Modifier.fillMaxSize().padding(padding),
                onLogin = onLogin,
                onOpenWeb = onOpenWeb,
                onNetPay = onNetPay
            )
        }
    }
}

private fun formatQuotaGb(bytes: Long): String {
    val gb = bytes / (1024.0 * 1024.0 * 1024.0)
    val rounded = gb.roundToLong()
    return if (abs(gb - rounded) < 0.005) "$rounded GB" else String.format(Locale.CHINA, "%.2f GB", gb)
}

@Composable
private fun NetworkContent(
    campus: Campus,
    state: NetworkUiState.Content,
    showNetPay: Boolean,
    modifier: Modifier,
    onLogin: () -> Unit,
    onOpenWeb: () -> Unit,
    onNetPay: () -> Unit
) {
    val status = state.status
    val hasQuota = status.totalBytes > 0L
    var unit by remember { mutableStateOf(NetworkUnit.GB) }
    Column(
        modifier = modifier.padding(horizontal = 20.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Card(
            shape = RoundedCornerShape(24.dp),
            colors = CardDefaults.cardColors(
                containerColor = MaterialTheme.colorScheme.primaryContainer
            ),
            modifier = Modifier
                .fillMaxWidth()
                .clickable { unit = unit.toggle() }
        ) {
            Column(Modifier.padding(20.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = "已用流量",
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.onPrimaryContainer,
                        modifier = Modifier.weight(1f)
                    )
                    Surface(
                        shape = RoundedCornerShape(50),
                        color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.10f)
                    ) {
                        Text(
                            text = "点按切换单位",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onPrimaryContainer,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
                        )
                    }
                }
                Spacer(Modifier.height(10.dp))
                Text(
                    text = unit.format(status.usedBytes),
                    style = MaterialTheme.typography.headlineLarge,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onPrimaryContainer
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    text = if (hasQuota) {
                        "套餐 ${formatQuotaGb(status.totalBytes)} · 剩余 ${NetworkUnit.GB.format(status.remainingBytes)}"
                    } else {
                        "按量计费或无免费流量包"
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.8f)
                )
            }
        }

        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Card(
                shape = RoundedCornerShape(20.dp),
                colors = CardDefaults.cardColors(
                    containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.32f)
                ),
                modifier = Modifier.weight(1f)
            ) {
                Column(Modifier.padding(16.dp)) {
                    Text("剩余流量", style = MaterialTheme.typography.labelMedium)
                    Spacer(Modifier.height(6.dp))
                    Text(
                        text = if (hasQuota) NetworkUnit.GB.format(status.remainingBytes) else "—",
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold
                    )
                }
            }
            Card(
                shape = RoundedCornerShape(20.dp),
                colors = CardDefaults.cardColors(
                    containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.32f)
                ),
                modifier = Modifier.weight(1f)
            ) {
                Column(Modifier.padding(16.dp)) {
                    Text("网费余额", style = MaterialTheme.typography.labelMedium)
                    Spacer(Modifier.height(6.dp))
                    Text(
                        text = status.feeDisplayText(),
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold
                    )
                }
            }
        }

        val detailRows = buildList {
            status.packageName?.let { add("当前套餐" to it) }
            status.periodDesc?.let { period ->
                val text = status.remainingDays?.let { "$period（剩 $it 天）" } ?: period
                add("计费周期" to text)
            }
            status.feeOutYuan?.let { add("本周期消费" to "¥$it") }
        }
        if (detailRows.isNotEmpty()) {
            Card(
                shape = RoundedCornerShape(20.dp),
                colors = CardDefaults.cardColors(
                    containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.32f)
                ),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(Modifier.padding(horizontal = 16.dp, vertical = 12.dp)) {
                    detailRows.forEachIndexed { index, (label, value) ->
                        if (index > 0) {
                            HorizontalDivider(
                                modifier = Modifier.padding(vertical = 10.dp),
                                color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f)
                            )
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = label,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Spacer(Modifier.width(12.dp))
                            Text(
                                text = value,
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.Medium,
                                textAlign = TextAlign.End,
                                modifier = Modifier.weight(1f)
                            )
                        }
                    }
                }
            }
        }

        if (showNetPay) {
            FilledTonalButton(
                onClick = onNetPay,
                modifier = Modifier.fillMaxWidth()
            ) {
                Icon(Icons.Outlined.AddCircleOutline, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text("网费充值")
            }
        }

        if (Diagnostics.enabled(LocalContext.current)) {
            Text(
                text = "调试：来源=${status.source} 校区=${status.campus} 已用=${status.usedBytes} 总额=${status.totalBytes} 剩余=${status.remainingBytes} 网费=${status.feeUnits ?: "null"}",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }

        if (state.fromCache) {
            if (state.refreshing) {
                Text(
                    text = "正在同步最新数据，当前显示上次记录（${NetworkRepository.timeText(status.updatedAt)}）。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            } else {
                val reason = state.notice?.let { "$it；" } ?: "这次没刷新成功，"
                Text(
                    text = "${reason}上面是上次同步的数据（${NetworkRepository.timeText(status.updatedAt)}）。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error
                )
                if (state.needLogin) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilledTonalButton(onClick = onLogin) { Text("去登录") }
                        TextButton(onClick = onOpenWeb) { Text("网页版登录") }
                    }
                }
            }
        }

        Text(
            text = if (campus == Campus.PANJIN) {
                "流量和网费来自盘锦校区锐捷自助中心；变更套餐、改密码、管理设备请点右上角网页版。"
            } else {
                "流量和网费来自校园网自助系统；断网、改密码请点右上角网页版。"
            },
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

@Composable
private fun LoadingNetwork(campus: Campus, modifier: Modifier) {
    Column(
        modifier = modifier.padding(32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        CircularProgressIndicator()
        Spacer(Modifier.height(18.dp))
        Text(
            text = "正在读取流量…",
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.Medium
        )
        Spacer(Modifier.height(6.dp))
        Text(
            text = if (campus == Campus.PANJIN) {
                "正在通过统一认证连接盘锦自助中心，首次同步可能需要几秒钟"
            } else {
                "读取校园网自助状态，通常几秒钟"
            },
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center
        )
    }
}

@Composable
private fun FailureNetwork(
    message: String,
    needLogin: Boolean,
    modifier: Modifier,
    onRefresh: () -> Unit,
    onLogin: () -> Unit,
    onOpenWeb: () -> Unit
) {
    Column(
        modifier = modifier.padding(horizontal = 32.dp, vertical = 24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Icon(
            imageVector = Icons.Outlined.ErrorOutline,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.error
        )
        Spacer(Modifier.height(14.dp))
        Text(
            text = if (needLogin) "需要登录" else "流量数据没读到",
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.SemiBold,
            textAlign = TextAlign.Center
        )
        Spacer(Modifier.height(6.dp))
        Text(
            text = message,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center
        )
        Spacer(Modifier.height(18.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            if (needLogin) {
                Button(onClick = onLogin) { Text("去登录") }
                FilledTonalButton(onClick = onRefresh) { Text("重试") }
            } else {
                Button(onClick = onRefresh) { Text("重试") }
            }
            TextButton(onClick = onOpenWeb) { Text("打开网页版") }
        }
    }
}
