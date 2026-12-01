package com.zhchmmx.idutmaterial.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.ui.platform.LocalContext
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ArrowBack
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.OpenInNew
import androidx.compose.material.icons.outlined.QrCode2
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.zhchmmx.idutmaterial.data.Diagnostics
import com.zhchmmx.idutmaterial.data.VirtualCardRepository
import java.util.Locale

sealed interface VirtualCardUiState {
    data object Loading : VirtualCardUiState

    data class Ready(
        val card: VirtualCardRepository.Card,
        val remainingSeconds: Int,
        val name: String?,
        val studentNumber: String?
    ) : VirtualCardUiState

    data class NeedLogin(val message: String) : VirtualCardUiState

    data class Failure(val message: String) : VirtualCardUiState

    data class Paid(val title: String, val description: String?) : VirtualCardUiState
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun VirtualCardScreen(
    state: VirtualCardUiState,
    onBack: () -> Unit,
    onRefresh: () -> Unit,
    onLogin: () -> Unit,
    onOpenWeb: () -> Unit,
    onDismissPaid: () -> Unit
) {
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("虚拟卡") },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.Outlined.ArrowBack, contentDescription = "返回")
                    }
                },
                actions = {
                    IconButton(onClick = onRefresh) {
                        Icon(Icons.Outlined.Refresh, contentDescription = "刷新二维码")
                    }
                }
            )
        }
    ) { padding ->
        when (state) {
            is VirtualCardUiState.Loading -> Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(padding)
                    .padding(32.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center
            ) {
                CircularProgressIndicator()
                Spacer(Modifier.height(18.dp))
                Text("正在生成虚拟卡二维码…", style = MaterialTheme.typography.titleSmall)
                Spacer(Modifier.height(6.dp))
                Text(
                    "二维码由学校服务端按时间生成，请稍候",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center
                )
            }

            is VirtualCardUiState.Ready -> VirtualCardContent(
                state = state,
                modifier = Modifier
                    .fillMaxSize()
                    .padding(padding)
                    .verticalScroll(rememberScrollState()),
                onRefresh = onRefresh
            )

            is VirtualCardUiState.NeedLogin -> VirtualCardMessage(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(padding),
                title = "需要重新登录",
                detail = state.message,
                primaryText = "账号登录",
                onPrimary = onLogin,
                onRetry = null,
                onOpenWeb = onOpenWeb
            )

            is VirtualCardUiState.Failure -> VirtualCardMessage(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(padding),
                title = "虚拟卡暂时不可用",
                detail = state.message,
                primaryText = "重试",
                onPrimary = onRefresh,
                onRetry = onRefresh,
                onOpenWeb = onOpenWeb
            )

            is VirtualCardUiState.Paid -> PaidContent(
                state = state,
                modifier = Modifier
                    .fillMaxSize()
                    .padding(padding),
                onDone = onDismissPaid,
                onAgain = onRefresh
            )
        }
    }
}

@Composable
private fun VirtualCardContent(
    state: VirtualCardUiState.Ready,
    modifier: Modifier,
    onRefresh: () -> Unit
) {
    val bitmap = remember(state.card.url) { qrBitmap(state.card.url, 720) }
    val minutes = state.remainingSeconds / 60
    val seconds = state.remainingSeconds % 60

    Column(
        modifier = modifier.padding(horizontal = 20.dp, vertical = 16.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Card(
            shape = RoundedCornerShape(24.dp),
            colors = CardDefaults.cardColors(containerColor = Color.White),
            elevation = CardDefaults.cardElevation(defaultElevation = 4.dp)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 22.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        Icons.Outlined.QrCode2,
                        contentDescription = null,
                        tint = Color(0xFF004C99),
                        modifier = Modifier.size(20.dp)
                    )
                    Spacer(Modifier.width(6.dp))
                    Text(
                        "玉兰卡虚拟卡",
                        color = Color(0xFF004C99),
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold
                    )
                }
                Spacer(Modifier.height(14.dp))
                if (bitmap != null) {
                    Image(
                        bitmap = bitmap.asImageBitmap(),
                        contentDescription = "虚拟卡二维码",
                        contentScale = ContentScale.Fit,
                        modifier = Modifier
                            .size(248.dp)
                            .clip(RoundedCornerShape(8.dp))
                    )
                } else {
                    Box(
                        modifier = Modifier
                            .size(248.dp)
                            .background(Color(0xFFF2F2F2), RoundedCornerShape(8.dp)),
                        contentAlignment = Alignment.Center
                    ) {
                        Text("二维码生成失败，请点刷新", color = Color(0xFF666666))
                    }
                }
                Spacer(Modifier.height(14.dp))
                Text(
                    text = String.format(Locale.US, "%d:%02d 后自动刷新", minutes, seconds),
                    style = MaterialTheme.typography.bodySmall,
                    color = Color(0xFF808080)
                )
                Spacer(Modifier.height(10.dp))
                Text(
                    text = state.name ?: "已登录用户",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = Color(0xFF1A1A1A)
                )
                Text(
                    text = "学号 ${state.studentNumber ?: "-"}",
                    style = MaterialTheme.typography.bodySmall,
                    color = Color(0xFF808080)
                )
            }
        }

        if (Diagnostics.enabled(LocalContext.current)) {
            // 调试用：把二维码里实际编码的内容原样显示出来，方便和官方 App 的对比。
            Text(
                text = "调试：二维码内容=${state.card.url}",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(Modifier.height(8.dp))
        }
        Spacer(Modifier.height(18.dp))
        Text(
            text = "把二维码对准食堂机具的扫码口即可消费，虚拟卡和实体卡共用余额。",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center
        )
        Spacer(Modifier.height(8.dp))
        Text(
            text = "为安全起见，二维码会定时刷新；如果机具提示过期，点刷新即可。",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center
        )
        Spacer(Modifier.height(18.dp))
        OutlinedButton(onClick = onRefresh, modifier = Modifier.fillMaxWidth()) {
            Icon(Icons.Outlined.Refresh, contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(6.dp))
            Text("刷新二维码")
        }
    }
}

@Composable
private fun PaidContent(
    state: VirtualCardUiState.Paid,
    modifier: Modifier,
    onDone: () -> Unit,
    onAgain: () -> Unit
) {
    Column(
        modifier = modifier.padding(32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Icon(
            Icons.Outlined.CheckCircle,
            contentDescription = null,
            tint = Color(0xFF2E7D32),
            modifier = Modifier.size(64.dp)
        )
        Spacer(Modifier.height(16.dp))
        Text(
            text = state.title,
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.SemiBold,
            textAlign = TextAlign.Center
        )
        if (!state.description.isNullOrBlank()) {
            Spacer(Modifier.height(8.dp))
            Text(
                text = state.description,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center
            )
        }
        Spacer(Modifier.height(28.dp))
        Button(onClick = onDone, modifier = Modifier.fillMaxWidth()) {
            Text("完成")
        }
        Spacer(Modifier.height(10.dp))
        OutlinedButton(onClick = onAgain, modifier = Modifier.fillMaxWidth()) {
            Text("再出示一次")
        }
    }
}

@Composable
private fun VirtualCardMessage(
    modifier: Modifier,
    title: String,
    detail: String,
    primaryText: String,
    onPrimary: () -> Unit,
    onRetry: (() -> Unit)?,
    onOpenWeb: () -> Unit
) {
    Column(
        modifier = modifier
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 24.dp, vertical = 28.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Icon(
            Icons.Outlined.ErrorOutline,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.error,
            modifier = Modifier.size(48.dp)
        )
        Spacer(Modifier.height(14.dp))
        Text(
            text = title,
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.SemiBold,
            textAlign = TextAlign.Center
        )
        Spacer(Modifier.height(8.dp))
        Text(
            text = detail,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center
        )
        Spacer(Modifier.height(24.dp))
        Button(onClick = onPrimary, modifier = Modifier.fillMaxWidth()) {
            Text(primaryText)
        }
        if (onRetry != null && primaryText != "重试") {
            Spacer(Modifier.height(10.dp))
            OutlinedButton(onClick = onRetry, modifier = Modifier.fillMaxWidth()) {
                Text("重试")
            }
        }
        Spacer(Modifier.height(10.dp))
        TextButton(onClick = onOpenWeb, modifier = Modifier.fillMaxWidth()) {
            Icon(Icons.Outlined.OpenInNew, contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(6.dp))
            Text("打开玉兰卡网页版")
        }
    }
}
