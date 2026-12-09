package com.zhchmmx.idutmaterial.ui

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Campaign
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.MarkEmailRead
import androidx.compose.material.icons.outlined.Notifications
import androidx.compose.material.icons.outlined.NotificationsActive
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.ReceiptLong
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.zhchmmx.idutmaterial.data.CampusMessage
import com.zhchmmx.idutmaterial.data.Diagnostics
import com.zhchmmx.idutmaterial.data.GalleryBanner
import com.zhchmmx.idutmaterial.data.GalleryRepository
import com.zhchmmx.idutmaterial.data.MessageAuthMissingException
import com.zhchmmx.idutmaterial.data.MessageBlock
import com.zhchmmx.idutmaterial.data.MessageContent
import com.zhchmmx.idutmaterial.data.MessageFeed
import com.zhchmmx.idutmaterial.data.MessageRepository
import com.zhchmmx.idutmaterial.openWeb
import kotlinx.coroutines.delay
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MessagesScreen(
    refreshKey: Int,
    onLogin: () -> Unit,
    onUnreadCountChange: (Int) -> Unit = {}
) {
    val context = LocalContext.current
    var localRefresh by remember { mutableIntStateOf(0) }
    var feed by remember { mutableStateOf<MessageFeed?>(null) }
    var loading by remember { mutableStateOf(true) }
    var selectedMessage by remember { mutableStateOf<CampusMessage?>(null) }
    var banners by remember { mutableStateOf<List<GalleryBanner>>(emptyList()) }
    var notificationsAllowed by remember { mutableStateOf(hasNotificationPermission(context)) }
    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted -> notificationsAllowed = granted }

    LaunchedEffect(refreshKey, localRefresh) {
        banners = GalleryRepository.load(context, force = localRefresh > 0)
    }

    LaunchedEffect(refreshKey, localRefresh) {
        while (true) {
            if (feed == null) loading = true
            feed = MessageRepository.poll(context, notifyNew = true)
            loading = false
            delay(60_000L)
        }
    }

    val messages = feed?.messages.orEmpty()
    val unread = feed?.unreadCount ?: messages.count { !it.isRead }

    LaunchedEffect(unread, feed != null) {
        if (feed != null) onUnreadCountChange(unread)
    }

    fun markMessageRead(message: CampusMessage) {
        val updated = MessageRepository.markRead(context, message.id)
        feed = feed?.copy(
            messages = updated,
            unreadCount = updated.count { !it.isRead }
        )
    }

    fun markAllRead() {
        val updated = MessageRepository.markAllRead(context)
        feed = feed?.copy(
            messages = updated,
            unreadCount = updated.count { !it.isRead }
        )
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(top = 16.dp, bottom = 32.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        item {
            Row(
                modifier = Modifier.padding(horizontal = 20.dp),
                verticalAlignment = Alignment.Top
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            text = "消息",
                            style = MaterialTheme.typography.headlineMedium,
                            fontWeight = FontWeight.Bold
                        )
                        if (unread > 0) {
                            Spacer(Modifier.width(8.dp))
                            Surface(
                                shape = CircleShape,
                                color = MaterialTheme.colorScheme.primary
                            ) {
                                Text(
                                    text = if (unread > 99) "99+" else unread.toString(),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onPrimary,
                                    fontWeight = FontWeight.Bold,
                                    modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp)
                                )
                            }
                        }
                    }
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = "学校通知、应用消息和办事进度",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                TextButton(
                    onClick = { markAllRead() },
                    enabled = unread > 0
                ) {
                    Text("全部已读")
                }
                IconButton(onClick = { localRefresh += 1 }) {
                    Icon(Icons.Outlined.Refresh, contentDescription = "刷新消息")
                }
            }
        }

        if (banners.isNotEmpty()) {
            item {
                SchoolBanner(
                    banners = banners,
                    onBannerClick = { banner -> openWeb(context, banner.url, banner.title) }
                )
            }
        }

        if (!notificationsAllowed && Build.VERSION.SDK_INT >= 33) {
            item {
                Box(Modifier.padding(horizontal = 20.dp)) {
                    NotificationPermissionCard(
                        onEnable = {
                            permissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                        }
                    )
                }
            }
        }

        if (loading && feed == null) {
            item {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 20.dp)
                        .padding(top = 60.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    CircularProgressIndicator()
                    Spacer(Modifier.height(12.dp))
                    Text(
                        text = "正在同步消息…",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }

        if (Diagnostics.enabled(context) && feed?.syncTrace != null) {
            item {
                Text(
                    text = "调试：${feed?.syncTrace}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 20.dp)
                )
            }
        }
        val needLogin = feed?.error == "登录后查看消息"
        if (needLogin) {
            item {
                Box(Modifier.padding(horizontal = 20.dp)) {
                    MessageLoginCard(onLogin = onLogin)
                }
            }
        } else if (messages.isEmpty() && !loading) {
            item {
                Box(Modifier.padding(horizontal = 20.dp)) {
                    EmptyMessages(feed?.error)
                }
            }
        } else {
            if (feed?.error != null) {
                item {
                    Text(
                        text = "${feed?.error}，先显示已缓存的消息。",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.error,
                        modifier = Modifier.padding(horizontal = 20.dp)
                    )
                }
            }
            if (feed?.fromCache == true) {
                item {
                    Text(
                        text = "当前显示缓存消息，正在后台同步。",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 20.dp)
                    )
                }
            }
            itemsIndexed(messages, key = { _, item -> item.id }) { index, message ->
                val dateLabel = messageDateLabel(message.timeMillis)
                val previous = messages.getOrNull(index - 1)
                val showDate = index == 0 || previous == null ||
                    messageDateLabel(previous.timeMillis) != dateLabel
                Column(modifier = Modifier.padding(horizontal = 20.dp)) {
                    if (showDate) {
                        Text(
                            text = dateLabel,
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(top = 6.dp, bottom = 2.dp, start = 2.dp)
                        )
                    }
                    MessageCard(
                        message = message,
                        onClick = {
                            markMessageRead(message)
                            // 结构化正文里带原文链接的，直接打开原文；
                            // 只有标题 / 正文 / 图片的，才进详情面板。
                            val url = MessageContent.primaryUrl(message.content)
                            if (url.isNotBlank()) {
                                openWeb(context, url, message.title)
                            } else {
                                selectedMessage = message.copy(isRead = true)
                            }
                        }
                    )
                }
            }
        }
    }

    selectedMessage?.let { message ->
        MessageDetailSheet(message = message, onDismiss = { selectedMessage = null })
    }
}

@Composable
private fun NotificationPermissionCard(onEnable: () -> Unit) {
    Surface(
        shape = RoundedCornerShape(18.dp),
        color = MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.7f),
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                Icons.Outlined.NotificationsActive,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onTertiaryContainer
            )
            Spacer(Modifier.width(12.dp))
            Text(
                text = "开启通知，新消息到达时会在系统通知栏提醒",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onTertiaryContainer,
                modifier = Modifier.weight(1f)
            )
            TextButton(onClick = onEnable) { Text("开启") }
        }
    }
}

@Composable
private fun MessageLoginCard(onLogin: () -> Unit) {
    Card(
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.primaryContainer
        ),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(20.dp)) {
            Text(
                text = "登录后查看消息",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onPrimaryContainer
            )
            Spacer(Modifier.height(6.dp))
            Text(
                text = "用统一身份认证登录一次，学校通知和应用消息会同步到这里。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onPrimaryContainer
            )
            Spacer(Modifier.height(14.dp))
            OutlinedButton(onClick = onLogin) { Text("去登录") }
        }
    }
}

@Composable
private fun EmptyMessages(error: String?) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 48.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Icon(
            imageVector = if (error != null) Icons.Outlined.ErrorOutline else Icons.Outlined.MarkEmailRead,
            contentDescription = null,
            tint = if (error != null) MaterialTheme.colorScheme.error
            else MaterialTheme.colorScheme.primary,
            modifier = Modifier.size(44.dp)
        )
        Spacer(Modifier.height(12.dp))
        Text(
            text = if (error != null) "暂时无法获取消息" else "还没有消息",
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.SemiBold
        )
        if (error != null) {
            Spacer(Modifier.height(4.dp))
            Text(
                text = error,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
private fun MessageCard(message: CampusMessage, onClick: () -> Unit) {
    // 正文可能是 [{"title":..,"url":..}] 这种 JSON 串，列表里只取其中一句做摘要。
    val blocks = remember(message.content) { MessageContent.parse(message.content) }
    val preview = remember(blocks, message.content) {
        when {
            blocks.isEmpty() -> plainText(message.content)
            else -> blocks.firstOrNull { it.description.isNotBlank() }?.description
                ?: "点击查看原文"
        }
    }
    Card(
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(
            containerColor = if (message.isRead) {
                MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.22f)
            } else {
                MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f)
            }
        ),
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
    ) {
        Row(
            modifier = Modifier.padding(14.dp),
            verticalAlignment = Alignment.Top
        ) {
            Box(
                modifier = Modifier
                    .size(40.dp)
                    .background(
                        MaterialTheme.colorScheme.primary.copy(alpha = 0.12f),
                        RoundedCornerShape(12.dp)
                    ),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = messageIcon(message),
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(20.dp)
                )
            }
            Spacer(Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = message.title,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = if (message.isRead) FontWeight.Medium else FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                    Spacer(Modifier.width(6.dp))
                    Text(
                        text = messageTime(message.timeMillis),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Spacer(Modifier.height(3.dp))
                Text(
                    text = message.source.ifBlank { message.type },
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.primary
                )
                if (preview.isNotBlank()) {
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = preview,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                } else {
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = "点开查看详情",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
            if (!message.isRead) {
                Spacer(Modifier.width(8.dp))
                Box(
                    modifier = Modifier
                        .padding(top = 4.dp)
                        .size(8.dp)
                        .background(MaterialTheme.colorScheme.primary, CircleShape)
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun MessageDetailSheet(message: CampusMessage, onDismiss: () -> Unit) {
    val context = LocalContext.current
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var detail by remember(message.id) { mutableStateOf(message) }
    var loading by remember(message.id) { mutableStateOf(message.content.isBlank()) }
    var detailError by remember(message.id) { mutableStateOf<String?>(null) }
    val blocks = remember(detail.content) { MessageContent.parse(detail.content) }

    LaunchedEffect(message.id) {
        if (message.content.isNotBlank()) {
            loading = false
            return@LaunchedEffect
        }
        loading = true
        detailError = null
        runCatching { MessageRepository.fetchDetail(context, message) }
            .onSuccess { fetched ->
                if (fetched != null) detail = fetched
            }
            .onFailure { error ->
                detailError = if (error is MessageAuthMissingException) {
                    "登录状态已失效，请重新登录后再查看。"
                } else {
                    "正文读取失败，请稍后重试。"
                }
            }
        loading = false
    }

    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = sheetState) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(start = 24.dp, end = 24.dp, bottom = 32.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    modifier = Modifier
                        .size(44.dp)
                        .background(
                            MaterialTheme.colorScheme.primary.copy(alpha = 0.12f),
                            RoundedCornerShape(14.dp)
                        ),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        messageIcon(detail),
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary
                    )
                }
                Spacer(Modifier.width(14.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = detail.title,
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = buildString {
                            append(detail.source.ifBlank { detail.type })
                            append(" · ")
                            append(messageFullTime(detail.timeMillis))
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                IconButton(onClick = onDismiss) {
                    Icon(Icons.Outlined.Close, contentDescription = "关闭")
                }
            }

            Spacer(Modifier.height(16.dp))
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f))
            Spacer(Modifier.height(16.dp))

            when {
                loading -> {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(18.dp),
                            strokeWidth = 2.dp
                        )
                        Spacer(Modifier.width(10.dp))
                        Text(
                            text = "正在读取正文…",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }

                detailError != null -> {
                    Text(
                        text = detailError.orEmpty(),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                detail.content.isBlank() -> {
                    Text(
                        text = "学校这条消息只下发了标题和时间，没有提供正文。",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                blocks.isNotEmpty() -> {
                    blocks.forEachIndexed { index, block ->
                        if (index > 0) Spacer(Modifier.height(18.dp))
                        StructuredBlock(
                            block = block,
                            messageTitle = detail.title,
                            onOpenUrl = { url -> openWeb(context, url, detail.title) }
                        )
                    }
                }

                else -> {
                    SelectionContainer {
                        LinkifiedText(
                            text = detail.content,
                            style = MaterialTheme.typography.bodyLarge,
                            onOpenUrl = { url -> openWeb(context, url, detail.title) }
                        )
                    }
                }
            }

            Spacer(Modifier.height(16.dp))
            Text(
                text = "消息内容以学校官方通知为准。",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

private fun messageIcon(message: CampusMessage) = when {
    message.type.contains("通知") -> Icons.Outlined.Campaign
    message.type.contains("办事") || message.type.contains("审批") -> Icons.Outlined.ReceiptLong
    message.type.contains("系统") -> Icons.Outlined.Notifications
    else -> Icons.Outlined.NotificationsActive
}

private fun hasNotificationPermission(context: android.content.Context): Boolean {
    if (Build.VERSION.SDK_INT < 33) return true
    return ContextCompat.checkSelfPermission(
        context,
        Manifest.permission.POST_NOTIFICATIONS
    ) == PackageManager.PERMISSION_GRANTED
}

@Composable
private fun StructuredBlock(
    block: MessageBlock,
    messageTitle: String,
    onOpenUrl: (String) -> Unit
) {
    Column {
        // 块标题和消息标题一样就不重复显示。
        if (block.title.isNotBlank() && block.title != messageTitle) {
            Text(
                text = block.title,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold
            )
            Spacer(Modifier.height(6.dp))
        }
        if (block.description.isNotBlank()) {
            SelectionContainer {
                LinkifiedText(
                    text = block.description,
                    style = MaterialTheme.typography.bodyLarge,
                    onOpenUrl = onOpenUrl
                )
            }
        }
        if (block.picUrl.isNotBlank()) {
            if (block.description.isNotBlank()) Spacer(Modifier.height(10.dp))
            RemoteImage(url = block.picUrl)
        }
        if (block.url.isNotBlank()) {
            Spacer(Modifier.height(12.dp))
            OutlinedButton(
                onClick = { onOpenUrl(block.url) },
                modifier = Modifier.fillMaxWidth()
            ) {
                Text("查看原文")
            }
        }
    }
}

/** 正文里带学校图床图片时的简易加载：带上 Cookie 请求，失败就不显示。 */
@Composable
private fun RemoteImage(url: String) {
    var bitmap by remember(url) { mutableStateOf<android.graphics.Bitmap?>(null) }
    LaunchedEffect(url) {
        bitmap = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
            runCatching {
                val connection = java.net.URL(url).openConnection() as java.net.HttpURLConnection
                connection.connectTimeout = 8_000
                connection.readTimeout = 12_000
                android.webkit.CookieManager.getInstance().getCookie(url)
                    ?.takeIf { it.isNotBlank() }
                    ?.let { connection.setRequestProperty("Cookie", it) }
                connection.inputStream.use { android.graphics.BitmapFactory.decodeStream(it) }
            }.getOrNull()
        }
    }
    val image = bitmap ?: return
    Image(
        bitmap = image.asImageBitmap(),
        contentDescription = null,
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp)),
        contentScale = ContentScale.FillWidth
    )
}

private fun plainText(raw: String): String {
    return runCatching {
        android.text.Html.fromHtml(raw, android.text.Html.FROM_HTML_MODE_LEGACY).toString()
    }.getOrDefault(raw)
        .replace("\u00A0", " ")
        .trim()
}

private fun messageDateLabel(timeMillis: Long): String {
    if (timeMillis <= 0L) return "较早"
    val date = Instant.ofEpochMilli(timeMillis).atZone(ZoneId.systemDefault()).toLocalDate()
    val today = LocalDate.now()
    return when {
        date == today -> "今天"
        date == today.minusDays(1) -> "昨天"
        else -> "${date.monthValue} 月 ${date.dayOfMonth} 日"
    }
}

private fun messageTime(timeMillis: Long): String {
    if (timeMillis <= 0L) return ""
    return DateTimeFormatter.ofPattern("HH:mm")
        .format(Instant.ofEpochMilli(timeMillis).atZone(ZoneId.systemDefault()))
}

private fun messageFullTime(timeMillis: Long): String {
    if (timeMillis <= 0L) return "时间未知"
    return DateTimeFormatter.ofPattern("M 月 d 日 HH:mm")
        .format(Instant.ofEpochMilli(timeMillis).atZone(ZoneId.systemDefault()))
}
