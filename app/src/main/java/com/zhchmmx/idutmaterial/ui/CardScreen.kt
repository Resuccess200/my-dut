package com.zhchmmx.idutmaterial.ui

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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AddCircleOutline
import androidx.compose.material.icons.outlined.ArrowBack
import androidx.compose.material.icons.outlined.CreditCard
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.OpenInNew
import androidx.compose.material.icons.outlined.QrCode2
import androidx.compose.material.icons.outlined.ReceiptLong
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
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.zhchmmx.idutmaterial.data.CardRepository
import java.util.Locale

/** 玉兰卡页是否显示「出示虚拟卡」按钮。 */
private const val SHOW_VIRTUAL_CARD_ENTRY = false

sealed interface CardUiState {
    data class Loading(val message: String? = null) : CardUiState

    data class Content(
        val info: CardRepository.CardInfo,
        val name: String?,
        val studentNumber: String?
    ) : CardUiState

    data class Failure(
        val title: String,
        val detail: String,
        val needLogin: Boolean
    ) : CardUiState
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CardScreen(
    state: CardUiState,
    onBack: () -> Unit,
    onRefresh: () -> Unit,
    onOpenWeb: () -> Unit,
    onVirtualCard: () -> Unit,
    onLogin: () -> Unit
) {
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("玉兰卡") },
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
                        Icon(
                            Icons.Outlined.OpenInNew,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(Modifier.width(4.dp))
                        Text("网页版")
                    }
                }
            )
        }
    ) { padding ->
        when (state) {
            is CardUiState.Loading -> CardLoading(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(padding),
                message = state.message
            )

            is CardUiState.Failure -> CardFailure(
                state = state,
                modifier = Modifier
                    .fillMaxSize()
                    .padding(padding),
                onRetry = onRefresh,
                onOpenWeb = onOpenWeb,
                onLogin = onLogin
            )

            is CardUiState.Content -> CardContent(
                state = state,
                modifier = Modifier
                    .fillMaxSize()
                    .padding(padding)
                    .verticalScroll(rememberScrollState()),
                onOpenWeb = onOpenWeb,
                onVirtualCard = onVirtualCard
            )
        }
    }
}

@Composable
private fun CardLoading(modifier: Modifier, message: String?) {
    Column(
        modifier = modifier.padding(32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        CircularProgressIndicator()
        Spacer(Modifier.height(18.dp))
        Text(
            text = "正在读取玉兰卡余额…",
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.Medium
        )
        Spacer(Modifier.height(6.dp))
        Text(
            text = message ?: "正在同步余额，请稍候…",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center
        )
    }
}

@Composable
private fun CardFailure(
    state: CardUiState.Failure,
    modifier: Modifier,
    onRetry: () -> Unit,
    onOpenWeb: () -> Unit,
    onLogin: () -> Unit
) {
    Column(
        modifier = modifier
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 24.dp, vertical = 28.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Icon(
            imageVector = Icons.Outlined.ErrorOutline,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.error,
            modifier = Modifier.size(48.dp)
        )
        Spacer(Modifier.height(14.dp))
        Text(
            text = state.title,
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.SemiBold,
            textAlign = TextAlign.Center
        )
        Spacer(Modifier.height(8.dp))
        Text(
            text = state.detail,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center
        )
        Spacer(Modifier.height(24.dp))
        Button(onClick = onRetry, modifier = Modifier.fillMaxWidth()) {
            Text("重试")
        }
        Spacer(Modifier.height(10.dp))
        OutlinedButton(onClick = onOpenWeb, modifier = Modifier.fillMaxWidth()) {
            Icon(Icons.Outlined.OpenInNew, contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(6.dp))
            Text("打开官方网页版")
        }
        if (state.needLogin) {
            Spacer(Modifier.height(8.dp))
            TextButton(onClick = onLogin) {
                Text("账号登录")
            }
        }
    }
}

@Composable
private fun CardContent(
    state: CardUiState.Content,
    modifier: Modifier,
    onOpenWeb: () -> Unit,
    onVirtualCard: () -> Unit
) {
    val info = state.info
    val balanceText = info.balance.toDoubleOrNull()
        ?.let { String.format(Locale.US, "%.2f", it) }
        ?: info.balance

    // 卡面渐变跟着强调色走：上深下浅，文字颜色按主题的 onPrimary 取，
    // 浅色主题里是白字，深色主题里强调色本身是浅色，就自动换成深字。
    val scheme = MaterialTheme.colorScheme
    val cardTop = lerp(scheme.primary, Color.Black, 0.30f)
    val cardMid = scheme.primary
    val cardBottom = lerp(scheme.primary, Color.White, 0.16f)
    val cardInk = scheme.onPrimary

    Column(modifier = modifier.padding(horizontal = 20.dp, vertical = 20.dp)) {
        Card(
            shape = RoundedCornerShape(28.dp),
            colors = CardDefaults.cardColors(containerColor = Color.Transparent),
            elevation = CardDefaults.cardElevation(defaultElevation = 5.dp)
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(
                        Brush.linearGradient(
                            listOf(cardTop, cardMid, cardBottom)
                        )
                    )
                    .padding(24.dp)
            ) {
                Column {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            Icons.Outlined.CreditCard,
                            contentDescription = null,
                            tint = cardInk.copy(alpha = 0.9f),
                            modifier = Modifier.size(22.dp)
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(
                            text = "玉兰卡余额",
                            color = cardInk.copy(alpha = 0.88f),
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Medium
                        )
                    }
                    Spacer(Modifier.height(18.dp))
                    Text(
                        text = "¥$balanceText",
                        color = cardInk,
                        fontSize = 42.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Spacer(Modifier.height(18.dp))
                    Text(
                        text = state.name ?: "已登录用户",
                        color = cardInk,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Spacer(Modifier.height(2.dp))
                    Text(
                        text = "学号 ${state.studentNumber ?: "-"}",
                        color = cardInk.copy(alpha = 0.72f),
                        style = MaterialTheme.typography.bodySmall
                    )
                    Spacer(Modifier.height(18.dp))
                    HorizontalDivider(color = cardInk.copy(alpha = 0.18f))
                    Spacer(Modifier.height(12.dp))
                    Text(
                        text = info.lastTime ?: "刚刚同步",
                        color = cardInk.copy(alpha = 0.72f),
                        style = MaterialTheme.typography.bodySmall
                    )
                }
            }
        }

        // 只隐藏本页的「出示虚拟卡」入口；原生虚拟卡页和网页版跳转过来的那条路都不动。
        if (SHOW_VIRTUAL_CARD_ENTRY) {
            Spacer(Modifier.height(22.dp))
            Button(
                onClick = onVirtualCard,
                modifier = Modifier.fillMaxWidth()
            ) {
                Icon(Icons.Outlined.QrCode2, contentDescription = null, modifier = Modifier.size(20.dp))
                Spacer(Modifier.width(8.dp))
                Text("出示虚拟卡")
            }
            Spacer(Modifier.height(8.dp))
            Text(
                text = "在食堂机具上扫这个二维码即可消费，和实体卡共用余额。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }

        Spacer(Modifier.height(22.dp))
        Text(
            text = "常用操作",
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.SemiBold
        )
        Spacer(Modifier.height(10.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            FilledTonalButton(
                onClick = onOpenWeb,
                modifier = Modifier.weight(1f)
            ) {
                Icon(Icons.Outlined.AddCircleOutline, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text("充值")
            }
            OutlinedButton(
                onClick = onOpenWeb,
                modifier = Modifier.weight(1f)
            ) {
                Icon(Icons.Outlined.ReceiptLong, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text("交易流水")
            }
        }

        Spacer(Modifier.height(18.dp))
        Text(
            text = "充值、交易流水仍在学校官方页面完成。",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )

        Spacer(Modifier.height(14.dp))
        Text(
            text = "充值后余额可能有几秒延迟，点右上角刷新即可。",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Spacer(Modifier.height(12.dp))
    }
}
