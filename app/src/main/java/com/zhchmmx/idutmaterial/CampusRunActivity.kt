package com.zhchmmx.idutmaterial

import android.app.NotificationManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.PowerManager
import android.provider.Settings
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.DirectionsRun
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.Login
import androidx.compose.material.icons.outlined.OpenInNew
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Speed
import androidx.compose.material.icons.outlined.Timer
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.zhchmmx.idutmaterial.data.AuthManager
import com.zhchmmx.idutmaterial.data.CampusRunSnapshot
import com.zhchmmx.idutmaterial.data.Diagnostics
import com.zhchmmx.idutmaterial.data.SportsAuthExpiredException
import com.zhchmmx.idutmaterial.data.SportsPlatform
import com.zhchmmx.idutmaterial.data.SportsRepository
import com.zhchmmx.idutmaterial.data.SportsSessionMissingException
import com.zhchmmx.idutmaterial.data.SportsSessionStore
import com.zhchmmx.idutmaterial.notification.CampusRunNotifications
import com.zhchmmx.idutmaterial.ui.theme.IdutTheme
import com.zhchmmx.idutmaterial.web.SportsWebActivity
import kotlinx.coroutines.delay
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

class CampusRunActivity : ComponentActivity() {

    private var refreshKey by mutableIntStateOf(0)

    private val loginLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode == RESULT_OK) {
            // 不在这里刷状态：onResume 紧跟着就会触发一次，两次并发加载会把页面闪一下。
            Toast.makeText(this, "体育平台登录成功", Toast.LENGTH_SHORT).show()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        AuthManager.injectSession(this)
        ensureMonitoring()

        setContent {
            IdutTheme {
                CampusRunRoute(
                    refreshKey = refreshKey,
                    onBack = { finish() },
                    onLogin = { openLogin() },
                    onRefresh = { refreshKey += 1 },
                    onOpenRunWeb = {
                        openSportsWeb(SportsPlatform.PATH_RUN, "校园跑网页版")
                    },
                    onOpenPhysiqueWeb = {
                        openSportsWeb(SportsPlatform.PATH_PHYSIQUE, "体质测评")
                    }
                )
            }
        }
    }

    override fun onResume() {
        super.onResume()
        ensureMonitoring()
        refreshKey += 1
    }

    /**
     * 后台监测默认开启；用户不再需要手动拨开关。
     * 没有体育平台登录态时不启动，避免无意义的前台服务。
     */
    private fun ensureMonitoring() {
        if (!com.zhchmmx.idutmaterial.data.AppSettings
                .isCampusRunMonitoringEnabled(this)
        ) {
            CampusRunService.stop(this)
            return
        }
        if (SportsSessionStore.get(this) == null) return
        if (!SportsSessionStore.isMonitoring(this)) {
            SportsSessionStore.setMonitoring(this, true)
        }
        CampusRunService.start(this)
    }

    private fun openLogin() {
        val intent = Intent(this, SportsWebActivity::class.java).apply {
            putExtra(SportsWebActivity.EXTRA_MODE, SportsWebActivity.MODE_LOGIN)
            putExtra(SportsWebActivity.EXTRA_PATH, SportsPlatform.PATH_RUN)
            putExtra(SportsWebActivity.EXTRA_TITLE, "登录体育平台")
        }
        loginLauncher.launch(intent)
    }

    private fun openSportsWeb(path: String, title: String) {
        startActivity(
            Intent(this, SportsWebActivity::class.java).apply {
                putExtra(SportsWebActivity.EXTRA_MODE, SportsWebActivity.MODE_VIEW)
                putExtra(SportsWebActivity.EXTRA_PATH, path)
                putExtra(SportsWebActivity.EXTRA_TITLE, title)
            }
        )
    }
}

private data class CampusRunUiState(
    val hasSession: Boolean = false,
    val snapshot: CampusRunSnapshot? = null,
    val error: String? = null,
    val monitoring: Boolean = false,
    val loading: Boolean = true
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun CampusRunRoute(
    refreshKey: Int,
    onBack: () -> Unit,
    onLogin: () -> Unit,
    onRefresh: () -> Unit,
    onOpenRunWeb: () -> Unit,
    onOpenPhysiqueWeb: () -> Unit
) {
    val context = LocalContext.current
    var state by remember { mutableStateOf(CampusRunUiState()) }

    LaunchedEffect(refreshKey) {
        while (true) {
            state = loadCampusRunState(context)
            delay(if (state.snapshot?.isRunning == true) 10_000L else 30_000L)
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("校园跑") },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = "返回")
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.surface
                )
            )
        }
    ) { padding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding),
            contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 8.dp, bottom = 32.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            item {
                if (!state.hasSession) {
                    LoginCard(error = state.error, onLogin = onLogin)
                } else {
                    RunStatusCard(state.snapshot, state.error)
                }
            }

            if (state.hasSession && state.monitoring) {
                item {
                    BackgroundGuardCard(refreshKey = refreshKey)
                }

                item {
                    CountdownCard(state.snapshot)
                }

                item {
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        OutlinedButton(
                            onClick = onRefresh,
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(Icons.Outlined.Refresh, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("刷新")
                        }
                        OutlinedButton(
                            onClick = onOpenRunWeb,
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(Icons.Outlined.OpenInNew, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("网页版")
                        }
                    }
                    state.error?.let { error ->
                        Spacer(Modifier.height(8.dp))
                        Text(
                            text = error,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error
                        )
                    }
                }

                item {
                    RunCountCard(state.snapshot)
                }
            }

            item {
                TextButton(onClick = onOpenPhysiqueWeb) {
                    Text("打开体质测评网页")
                }
            }

            item {
                Text(
                    text = "数据来自学校体育与健康平台；校园跑状态约每 10 秒更新一次。",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    fontSize = 11.sp
                )
            }

            item {
                Text(
                    text = "必须完全允许本应用的后台行为，灵动岛 / 实时活动里的跑步状态才能在后台自动刷新；" +
                        "也可以手动点击刷新按钮进行手动刷新。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

@Composable
private fun LoginCard(error: String?, onLogin: () -> Unit) {
    Card(
        shape = androidx.compose.foundation.shape.RoundedCornerShape(24.dp),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.primaryContainer
        ),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(20.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    Icons.Outlined.Login,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onPrimaryContainer
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    text = "先登录体育平台",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onPrimaryContainer
                )
            }
            Spacer(Modifier.height(6.dp))
            Text(
                text = error ?: "用统一身份认证登录一次，之后就能直接查看校园跑状态。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onPrimaryContainer
            )
            Spacer(Modifier.height(14.dp))
            Button(onClick = onLogin) {
                Text("登录体育平台")
            }
        }
    }
}

@Composable
private fun RunStatusCard(snapshot: CampusRunSnapshot?, error: String?) {
    val running = snapshot?.isRunning == true
    val completed = snapshot?.isCompleted == true && snapshot.success != false
    val failed = snapshot?.isCompleted == true && snapshot.success == false
    val statusText = when {
        snapshot?.statusLabel != null -> snapshot.statusLabel
        error != null -> "暂时无法读取"
        else -> "读取中…"
    }
    // 完成态用绿色，但深色模式下不能还是浅绿底，否则整块卡片会发白
    val darkTheme = androidx.compose.foundation.isSystemInDarkTheme()
    val green = if (darkTheme) Color(0xFF8BD99A) else Color(0xFF2E7D32)
    val greenContainer = if (darkTheme) Color(0xFF1B3323) else Color(0xFFE7F4E8)
    Card(
        shape = androidx.compose.foundation.shape.RoundedCornerShape(24.dp),
        colors = CardDefaults.cardColors(
            containerColor = when {
                running -> MaterialTheme.colorScheme.primaryContainer
                completed -> greenContainer
                failed -> MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.55f)
                else -> MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f)
            }
        ),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(20.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    imageVector = if (completed) Icons.Outlined.CheckCircle
                    else Icons.Outlined.DirectionsRun,
                    contentDescription = null,
                    tint = when {
                        completed -> green
                        running -> MaterialTheme.colorScheme.onPrimaryContainer
                        else -> MaterialTheme.colorScheme.primary
                    }
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    text = buildString {
                        append("健身长跑")
                        append(" · ").append(snapshot?.period ?: SportsRepository.currentPeriodLabel())
                    },
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = when {
                        running -> MaterialTheme.colorScheme.onPrimaryContainer
                        completed -> green
                        else -> MaterialTheme.colorScheme.onSurface
                    }
                )
            }
            Spacer(Modifier.height(14.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (completed) {
                    Icon(
                        Icons.Outlined.CheckCircle,
                        contentDescription = "已跑完",
                        tint = green,
                        modifier = Modifier.size(26.dp)
                    )
                    Spacer(Modifier.width(8.dp))
                }
                Text(
                    text = statusText,
                    style = MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.Bold,
                    color = when {
                        completed -> green
                        running -> MaterialTheme.colorScheme.onPrimaryContainer
                        failed -> MaterialTheme.colorScheme.onErrorContainer
                        else -> MaterialTheme.colorScheme.onSurface
                    }
                )
            }
            Spacer(Modifier.height(4.dp))
            val goal = snapshot?.goalMeters?.coerceAtLeast(1) ?: 3000
            val distance = snapshot?.distanceMeters ?: 0
            Text(
                text = when {
                    snapshot == null -> "稍后刷新重试"
                    completed -> "${if (distance > 0) distance else goal} 米 · 合格"
                    failed -> "${distance} 米 · 未达标"
                    running -> "${distance} 米"
                    distance > 0 -> "本次 ${distance} 米"
                    snapshot.hasTask -> "当前没有进行中的校园跑"
                    else -> "今日没有校园跑任务"
                },
                style = MaterialTheme.typography.displaySmall,
                fontWeight = FontWeight.Bold,
                color = when {
                    completed -> green
                    running -> MaterialTheme.colorScheme.onPrimaryContainer
                    failed -> MaterialTheme.colorScheme.onErrorContainer
                    else -> MaterialTheme.colorScheme.onSurface
                }
            )
            Spacer(Modifier.height(16.dp))
            LinearProgressIndicator(
                progress = { (distance.toFloat() / goal).coerceIn(0f, 1f) },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(8.dp),
                color = when {
                    completed -> green
                    running -> MaterialTheme.colorScheme.onPrimaryContainer
                    else -> MaterialTheme.colorScheme.primary
                },
                trackColor = when {
                    completed -> green.copy(alpha = 0.22f)
                    running -> MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.22f)
                    else -> MaterialTheme.colorScheme.surfaceVariant
                }
            )
            Spacer(Modifier.height(8.dp))
            Row(modifier = Modifier.fillMaxWidth()) {
                Text(
                    text = "已记录 ${distance} 米",
                    style = MaterialTheme.typography.bodySmall,
                    color = when {
                        completed -> green
                        running -> MaterialTheme.colorScheme.onPrimaryContainer
                        else -> MaterialTheme.colorScheme.onSurfaceVariant
                    }
                )
                Spacer(Modifier.weight(1f))
                Text(
                    text = "目标 ${goal} 米",
                    style = MaterialTheme.typography.bodySmall,
                    color = when {
                        completed -> green
                        running -> MaterialTheme.colorScheme.onPrimaryContainer
                        else -> MaterialTheme.colorScheme.onSurfaceVariant
                    }
                )
            }
            if (snapshot?.timeText != null) {
                Spacer(Modifier.height(8.dp))
                Text(
                    text = "锻炼时长 ${snapshot.timeText}",
                    style = MaterialTheme.typography.bodySmall,
                    color = if (running) MaterialTheme.colorScheme.onPrimaryContainer
                    else MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Spacer(Modifier.height(8.dp))
            Text(
                text = "更新于 ${formatTime(snapshot?.updatedAt ?: System.currentTimeMillis())}",
                style = MaterialTheme.typography.labelSmall,
                color = if (running) MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.72f)
                else MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
private fun CountdownCard(snapshot: CampusRunSnapshot?) {
    val running = snapshot?.isRunning == true
    Card(
        shape = androidx.compose.foundation.shape.RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f)
        ),
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier.padding(18.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                Icons.Outlined.Timer,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary
            )
            Spacer(Modifier.width(14.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "距下一个打卡点",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Text(
                    text = when {
                        snapshot == null -> "暂无数据"
                        running -> snapshot.countdownSeconds?.let {
                            CampusRunNotifications.formatCountdown(it)
                        } ?: "暂无倒计时"
                        snapshot.isCompleted && snapshot.success == false -> "已结束 · 未通过"
                        snapshot.isCompleted -> "已完成"
                        !snapshot.hasTask -> "今日无任务"
                        else -> "未起跑"
                    },
                    style = MaterialTheme.typography.headlineMedium,
                    fontWeight = FontWeight.SemiBold
                )
            }
            Icon(
                Icons.Outlined.Speed,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
private fun RunCountCard(snapshot: CampusRunSnapshot?) {
    val target = snapshot?.targetCount?.coerceAtLeast(1) ?: 30
    val done = snapshot?.completedCount
    val progress = when {
        done != null -> (done.toFloat() / target).coerceIn(0f, 1f)
        else -> 0f
    }
    Card(
        shape = androidx.compose.foundation.shape.RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.32f)
        ),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(18.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    Icons.Outlined.DirectionsRun,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary
                )
                Spacer(Modifier.width(12.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "本学期校园跑",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold
                    )
                    Text(
                        text = if (done != null) "已跑 $done / $target 次" else "共 $target 次",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Text(
                    text = if (done != null) "${done}/${target}" else "目标 $target 次",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.primary
                )
            }
            Spacer(Modifier.height(12.dp))
            LinearProgressIndicator(
                progress = { progress },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(7.dp),
                color = MaterialTheme.colorScheme.primary,
                trackColor = MaterialTheme.colorScheme.surfaceVariant
            )
        }
    }
}

@Composable
private fun BackgroundGuardCard(refreshKey: Int) {
    val context = LocalContext.current
    val batteryIgnored = remember(refreshKey) { isIgnoringBatteryOptimizations(context) }
    val liveAllowed = remember(refreshKey) { canPostPromotedNotifications(context) }
    val colorOs = remember { isColorOs() }
    if (batteryIgnored && liveAllowed) return

    Card(
        shape = androidx.compose.foundation.shape.RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.32f)
        ),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(18.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    Icons.Outlined.ErrorOutline,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary
                )
                Spacer(Modifier.width(10.dp))
                Text(
                    text = "让实时活动跟手",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold
                )
            }
            Spacer(Modifier.height(6.dp))
            Text(
                text = "系统冻结本应用时，灵动岛/实时活动会停在最后一次刷新的时刻。" +
                    "下面三项每开一项，被冻结的概率都会明显下降。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(Modifier.height(12.dp))

            GuardRow(
                done = batteryIgnored,
                title = "忽略电池优化",
                subtitle = "让系统不把本应用列入省电限制名单",
                action = "去开启",
                onClick = { requestIgnoreBatteryOptimizations(context) }
            )
            if (colorOs) {
                GuardRow(
                    done = false,
                    title = "允许自启动",
                    subtitle = "ColorOS 官方说明：自启动或关联启动任一打开，应用速冻即失效",
                    action = "去设置",
                    onClick = { openAutoStartSettings(context) }
                )
                GuardRow(
                    done = false,
                    title = "耗电管理选「完全允许后台行为」",
                    subtitle = "这是最后一步；能接受它的用户可以直接一劳永逸",
                    action = "去设置",
                    onClick = { openPowerUsageSettings(context) }
                )
            } else {
                GuardRow(
                    done = false,
                    title = "系统后台设置",
                    subtitle = "把本应用设为允许后台运行",
                    action = "去设置",
                    onClick = { openAutoStartSettings(context) }
                )
            }
            if (!liveAllowed) {
                GuardRow(
                    done = false,
                    title = "实时活动（Live Updates）",
                    subtitle = "Android 16 需要单独打开，流体云才会常驻",
                    action = "去开启",
                    onClick = { openLiveUpdateSettings(context) }
                )
            }
        }
    }
}

@Composable
private fun GuardRow(
    done: Boolean,
    title: String,
    subtitle: String,
    action: String,
    onClick: () -> Unit
) {
    val doneGreen = if (androidx.compose.foundation.isSystemInDarkTheme()) {
        Color(0xFF8BD99A)
    } else {
        Color(0xFF2E7D32)
    }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            imageVector = if (done) Icons.Outlined.CheckCircle else Icons.Outlined.ErrorOutline,
            contentDescription = null,
            tint = if (done) doneGreen else MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(18.dp)
        )
        Spacer(Modifier.width(10.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.SemiBold
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        if (!done) {
            TextButton(onClick = onClick) { Text(action) }
        }
    }
}

private fun isIgnoringBatteryOptimizations(context: Context): Boolean = try {
    context.getSystemService(PowerManager::class.java)
        .isIgnoringBatteryOptimizations(context.packageName)
} catch (_: Throwable) {
    false
}

private fun canPostPromotedNotifications(context: Context): Boolean {
    if (Build.VERSION.SDK_INT < 36) return true
    return try {
        context.getSystemService(NotificationManager::class.java).canPostPromotedNotifications()
    } catch (_: Throwable) {
        true
    }
}

private fun isColorOs(): Boolean {
    val brand = (Build.BRAND + " " + Build.MANUFACTURER + " " + Build.DISPLAY).lowercase()
    return brand.contains("oppo") || brand.contains("oplus") ||
        brand.contains("realme") || brand.contains("oneplus")
}

private fun requestIgnoreBatteryOptimizations(context: Context) {
    try {
        context.startActivity(
            Intent(
                Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,
                Uri.parse("package:${context.packageName}")
            ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        )
    } catch (_: Throwable) {
        try {
            context.startActivity(
                Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            )
        } catch (_: Throwable) {
            Toast.makeText(context, "请在系统设置里允许本应用后台运行", Toast.LENGTH_SHORT).show()
        }
    }
}

private fun openLiveUpdateSettings(context: Context) {
    if (Build.VERSION.SDK_INT < 36) return
    try {
        context.startActivity(
            Intent(Settings.ACTION_APP_NOTIFICATION_PROMOTION_SETTINGS).apply {
                putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
        )
    } catch (_: Throwable) {
        try {
            context.startActivity(
                Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).apply {
                    putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
                    data = Uri.parse("package:${context.packageName}")
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
            )
        } catch (_: Throwable) {
            Toast.makeText(context, "请在系统设置里开启通知", Toast.LENGTH_SHORT).show()
        }
    }
}

/**
 * ColorOS 的自启动页。官方说明：允许自启动 / 关联启动任一打开，应用速冻就失效，
 * 这比「完全允许后台行为」轻得多，所以单独给一个入口。
 */
private fun openAutoStartSettings(context: Context) {
    val candidates = listOf(
        ComponentName(
            "com.oplus.safecenter",
            "com.oplus.safecenter.permission.startup.StartupAppListActivity"
        ),
        ComponentName(
            "com.coloros.safecenter",
            "com.coloros.safecenter.permission.startup.StartupAppListActivity"
        ),
        ComponentName(
            "com.coloros.oppoguardelf",
            "com.coloros.oppoguardelf.permission.startup.StartupAppListActivity"
        )
    )
    for (component in candidates) {
        val intent = Intent().apply {
            this.component = component
            putExtra("pkg_name", context.packageName)
            putExtra("packageName", context.packageName)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        if (intent.resolveActivity(context.packageManager) == null) continue
        try {
            context.startActivity(intent)
            return
        } catch (_: Throwable) {
        }
    }
    openPowerUsageSettings(context)
}

/** ColorOS / realme UI 的耗电管理页；不同版本类名不一样，逐个尝试。 */
private fun openPowerUsageSettings(context: Context) {
    val candidates = listOf(
        ComponentName(
            "com.oplus.battery",
            "com.oplus.powermanager.fuelgaue.PowerUsageModelActivity"
        ),
        ComponentName(
            "com.coloros.oppoguardelf",
            "com.coloros.powermanager.fuelgaue.PowerUsageModelActivity"
        ),
        ComponentName(
            "com.oplus.battery",
            "com.oplus.battery.fuelgaue.PowerUsageModelActivity"
        )
    )
    for (component in candidates) {
        val intent = Intent().apply {
            this.component = component
            putExtra("pkg_name", context.packageName)
            putExtra("packageName", context.packageName)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        if (intent.resolveActivity(context.packageManager) == null) continue
        try {
            context.startActivity(intent)
            return
        } catch (_: Throwable) {
        }
    }
    try {
        context.startActivity(
            Intent(
                Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                Uri.parse("package:${context.packageName}")
            ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        )
    } catch (_: Throwable) {
        Toast.makeText(context, "请到系统设置里调整本应用的后台权限", Toast.LENGTH_SHORT).show()
    }
}

private suspend fun loadCampusRunState(context: Context): CampusRunUiState {
    val session = SportsSessionStore.get(context)
    if (session == null) {
        return CampusRunUiState(
            hasSession = false,
            monitoring = SportsSessionStore.isMonitoring(context),
            loading = false
        )
    }
    return try {
        val snapshot = SportsRepository.load(context)
        CampusRunUiState(
            hasSession = true,
            snapshot = snapshot,
            monitoring = SportsSessionStore.isMonitoring(context),
            loading = false
        )
    } catch (e: SportsAuthExpiredException) {
        if (!e.strong) {
            // 平台没有明确说 token 无效（超时 / 302 / 返回兜底页），
            // 不能直接清会话把人踢回登录页——那会变成“反复退出重进”的死循环。
            Diagnostics.log(
                context,
                "校园跑：登录态可疑｜${SportsRepository.lastDiagnostic ?: e.detail}"
            )
            return CampusRunUiState(
                hasSession = true,
                error = "平台暂时没响应，点「网页版」重新登录后再刷新。",
                monitoring = SportsSessionStore.isMonitoring(context),
                loading = false
            )
        }
        // 刚登录完成时 WebView 的 Cookie / token 可能还没完全落盘，
        // 第一次接口拿到 302 很常见；先等一秒再试一次，别立刻清会话并弹回登录。
        delay(1_200)
        if (SportsSessionStore.get(context) != null) {
            try {
                val snapshot = SportsRepository.load(context)
                return CampusRunUiState(
                    hasSession = true,
                    snapshot = snapshot,
                    monitoring = SportsSessionStore.isMonitoring(context),
                    loading = false
                )
            } catch (_: Exception) {
                // 仍然失败才按真正的登录失效处理。
            }
        }
        SportsSessionStore.clear(context)
        SportsSessionStore.setMonitoring(context, false)
        CampusRunUiState(
            hasSession = false,
            error = "登录已过期，请重新登录体育平台。",
            loading = false
        )
    } catch (e: SportsSessionMissingException) {
        CampusRunUiState(
            hasSession = false,
            error = "请先登录体育平台。",
            loading = false
        )
    } catch (e: Exception) {
        // 以前这里只回一句“暂时无法读取”，真实原因（HTTP 码 / 超时 / 哪个 base）
        // 全被吞掉，诊断面板看不出来。现在原样记一条。
        Diagnostics.log(
            context,
            "校园跑：取数失败｜${SportsRepository.lastDiagnostic ?: e.message ?: e.javaClass.simpleName}"
        )
        CampusRunUiState(
            hasSession = true,
            error = "暂时无法获取校园跑状态，请稍后重试。",
            monitoring = SportsSessionStore.isMonitoring(context),
            loading = false
        )
    }
}

private fun formatTime(timestamp: Long): String {
    return try {
        DateTimeFormatter.ofPattern("HH:mm:ss")
            .format(Instant.ofEpochMilli(timestamp).atZone(ZoneId.systemDefault()))
    } catch (_: Exception) {
        ""
    }
}
