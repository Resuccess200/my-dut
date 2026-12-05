package com.zhchmmx.idutmaterial.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Apps
import androidx.compose.material.icons.outlined.ArrowBack
import androidx.compose.material.icons.outlined.ChevronRight
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.Language
import androidx.compose.material.icons.outlined.Login
import androidx.compose.material.icons.outlined.PhoneAndroid
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.zhchmmx.idutmaterial.data.OfficialAppEntry
import com.zhchmmx.idutmaterial.data.OfficialServiceStore
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

sealed interface AllServicesUiState {
    data object Loading : AllServicesUiState

    data class Content(
        val entries: List<OfficialAppEntry>,
        val fromCache: Boolean,
        val savedAt: Long
    ) : AllServicesUiState

    data class Failure(
        val message: String,
        val needLogin: Boolean
    ) : AllServicesUiState
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AllServicesScreen(
    state: AllServicesUiState,
    addedIds: Set<String>,
    onBack: () -> Unit,
    onRefresh: () -> Unit,
    onOpenEntry: (OfficialAppEntry) -> Unit,
    onAddEntry: (OfficialAppEntry) -> Unit,
    onRemoveEntry: (OfficialAppEntry) -> Unit,
    onLogin: () -> Unit
) {
    var query by rememberSaveable { mutableStateOf("") }
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("全部服务") },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.Outlined.ArrowBack, contentDescription = "返回")
                    }
                },
                actions = {
                    IconButton(
                        onClick = onRefresh,
                        enabled = state !is AllServicesUiState.Loading
                    ) {
                        Icon(Icons.Outlined.Refresh, contentDescription = "刷新")
                    }
                }
            )
        }
    ) { padding ->
        when (state) {
            AllServicesUiState.Loading -> LoadingPanel(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(padding)
            )

            is AllServicesUiState.Failure -> FailurePanel(
                state = state,
                onRetry = onRefresh,
                onLogin = onLogin,
                modifier = Modifier
                    .fillMaxSize()
                    .padding(padding)
            )

            is AllServicesUiState.Content -> ContentList(
                state = state,
                addedIds = addedIds,
                query = query,
                onQueryChange = { query = it },
                onOpenEntry = onOpenEntry,
                onAddEntry = onAddEntry,
                onRemoveEntry = onRemoveEntry,
                modifier = Modifier
                    .fillMaxSize()
                    .padding(padding)
            )
        }
    }
}

@Composable
private fun LoadingPanel(modifier: Modifier = Modifier) {
    Box(modifier = modifier, contentAlignment = Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            CircularProgressIndicator()
            Spacer(Modifier.height(16.dp))
            Text(
                text = "正在获取原版服务列表…",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
private fun FailurePanel(
    state: AllServicesUiState.Failure,
    onRetry: () -> Unit,
    onLogin: () -> Unit,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier.padding(horizontal = 32.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Icon(
            imageVector = Icons.Outlined.ErrorOutline,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(42.dp)
        )
        Spacer(Modifier.height(14.dp))
        Text(
            text = "服务列表没有加载出来",
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.SemiBold
        )
        Spacer(Modifier.height(8.dp))
        Text(
            text = state.message,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center
        )
        Spacer(Modifier.height(20.dp))
        if (state.needLogin) {
            Button(onClick = onLogin) {
                Icon(Icons.Outlined.Login, contentDescription = null)
                Spacer(Modifier.width(6.dp))
                Text("去登录")
            }
        } else {
            Button(onClick = onRetry) {
                Icon(Icons.Outlined.Refresh, contentDescription = null)
                Spacer(Modifier.width(6.dp))
                Text("重试")
            }
        }
    }
}

@Composable
private fun ContentList(
    state: AllServicesUiState.Content,
    addedIds: Set<String>,
    query: String,
    onQueryChange: (String) -> Unit,
    onOpenEntry: (OfficialAppEntry) -> Unit,
    onAddEntry: (OfficialAppEntry) -> Unit,
    onRemoveEntry: (OfficialAppEntry) -> Unit,
    modifier: Modifier = Modifier
) {
    val filtered = remember(query, state.entries) {
        if (query.isBlank()) {
            state.entries
        } else {
            state.entries.filter { entry ->
                entry.name.contains(query, ignoreCase = true) ||
                    entry.description.contains(query, ignoreCase = true) ||
                    entry.category?.contains(query, ignoreCase = true) == true ||
                    typeLabel(entry.type).contains(query, ignoreCase = true)
            }
        }
    }

    LazyColumn(
        modifier = modifier,
        contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 16.dp, bottom = 32.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            Column {
                Text(
                    text = "原版服务",
                    style = MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.Bold
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    text = "按学校服务端原始列表展示，未做去重和排序。",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.height(12.dp))
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.55f)
                ) {
                    Text(
                        text = "这些入口只保证按官方方式打开，不保证全部可用。点右侧 + 加入服务列表，已加入的可点垃圾桶移除。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSecondaryContainer,
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp)
                    )
                }
                Spacer(Modifier.height(12.dp))
                OutlinedTextField(
                    value = query,
                    onValueChange = onQueryChange,
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                    shape = RoundedCornerShape(18.dp),
                    placeholder = { Text("搜索原版服务") },
                    leadingIcon = {
                        Icon(Icons.Outlined.Search, contentDescription = null)
                    }
                )
                Spacer(Modifier.height(10.dp))
                Text(
                    text = buildString {
                        if (query.isBlank()) {
                            append("共 ${state.entries.size} 项")
                        } else {
                            append("匹配 ${filtered.size} 项 / 共 ${state.entries.size} 项")
                        }
                        if (state.fromCache) {
                            append(" · 上次缓存 ")
                            append(formatCacheTime(state.savedAt))
                            append("，点右上角刷新")
                        }
                    },
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        if (filtered.isEmpty()) {
            item {
                Text(
                    text = "没有匹配的原版服务，换个关键词试试。",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        } else {
            itemsIndexed(
                items = filtered,
                key = { index, entry -> "${entry.appId}-${entry.name}-$index" }
            ) { _, entry ->
                OfficialServiceRow(
                    entry = entry,
                    added = OfficialServiceStore.idFor(entry) in addedIds,
                    onClick = { onOpenEntry(entry) },
                    onAdd = { onAddEntry(entry) },
                    onRemove = { onRemoveEntry(entry) }
                )
            }
        }
    }
}

@Composable
private fun OfficialServiceRow(
    entry: OfficialAppEntry,
    added: Boolean,
    onClick: () -> Unit,
    onAdd: () -> Unit,
    onRemove: () -> Unit
) {
    val hasUrl = entry.url.startsWith("http")
    Surface(
        shape = RoundedCornerShape(20.dp),
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.28f),
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
    ) {
        Row(
            modifier = Modifier.padding(start = 16.dp, end = 4.dp, top = 14.dp, bottom = 14.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .size(40.dp)
                    .clip(CircleShape)
                    .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.12f)),
                contentAlignment = Alignment.Center
            ) {
                RemoteServiceIcon(
                    iconUrl = entry.icon,
                    fallback = serviceIcon(entry),
                    size = if (entry.icon.isNullOrBlank()) 20.dp else 40.dp,
                    fallbackSize = 20.dp,
                    contentDescription = entry.name
                )
            }
            Spacer(Modifier.width(14.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = entry.name,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = typeLabel(entry.type),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    if (added) {
                        Text(
                            text = " · 已加入服务",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.primary
                        )
                    } else if (!hasUrl) {
                        Text(
                            text = " · 暂不支持",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.error
                        )
                    }
                }
            }
            if (hasUrl) {
                if (added) {
                    IconButton(onClick = onRemove) {
                        Icon(
                            imageVector = Icons.Outlined.DeleteOutline,
                            contentDescription = "从服务列表移除",
                            tint = MaterialTheme.colorScheme.error
                        )
                    }
                } else {
                    IconButton(onClick = onAdd) {
                        Icon(
                            imageVector = Icons.Outlined.Add,
                            contentDescription = "加入服务列表",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
                Icon(
                    imageVector = Icons.Outlined.ChevronRight,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

private fun serviceIcon(entry: OfficialAppEntry): ImageVector {
    return when {
        entry.type.equals("native", ignoreCase = true) -> Icons.Outlined.PhoneAndroid
        entry.url.startsWith("http") -> Icons.Outlined.Language
        else -> Icons.Outlined.Apps
    }
}

private fun typeLabel(type: String): String {
    return when (type.lowercase(Locale.ROOT)) {
        "websso" -> "网页登录"
        "proxy" -> "代理"
        "lightapp" -> "轻应用"
        "native" -> "原生模块"
        "app_center" -> "应用中心"
        "" -> "未标类型"
        else -> type
    }
}

private fun formatCacheTime(millis: Long): String {
    if (millis <= 0L) return "未知时间"
    return SimpleDateFormat("MM-dd HH:mm", Locale.CHINA).format(Date(millis))
}
