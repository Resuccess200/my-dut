package com.zhchmmx.idutmaterial

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.MailOutline
import androidx.compose.material.icons.outlined.Person
import androidx.compose.material.icons.outlined.Widgets
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import com.zhchmmx.idutmaterial.data.AuthManager
import com.zhchmmx.idutmaterial.data.CampusModule
import com.zhchmmx.idutmaterial.data.HomeShortcutStore
import com.zhchmmx.idutmaterial.data.LoginBus
import com.zhchmmx.idutmaterial.data.ModuleCatalog
import com.zhchmmx.idutmaterial.data.MessageRepository
import com.zhchmmx.idutmaterial.data.OfficialServiceStore
import com.zhchmmx.idutmaterial.data.SchoolAppRepository
import com.zhchmmx.idutmaterial.data.SportsPlatform
import com.zhchmmx.idutmaterial.data.UpdateManager
import com.zhchmmx.idutmaterial.ui.HomeScreen
import com.zhchmmx.idutmaterial.ui.MessagesScreen
import com.zhchmmx.idutmaterial.ui.ProfileScreen
import com.zhchmmx.idutmaterial.ui.ServicesScreen
import com.zhchmmx.idutmaterial.ui.UpdateDialog
import com.zhchmmx.idutmaterial.notification.MessageNotifications
import com.zhchmmx.idutmaterial.ui.theme.IdutTheme
import com.zhchmmx.idutmaterial.web.SportsWebActivity
import com.zhchmmx.idutmaterial.web.WebActivity
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {

    private val notificationPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { /* 用户拒绝时消息页会保留“开启通知”入口。 */ }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        AuthManager.injectSession(this)
        LoginBus.refresh(this)
        val openMessages = intent?.getBooleanExtra(MessageNotifications.EXTRA_OPEN_MESSAGES, false) == true
        setContent {
            IdutTheme {
                AppRoot(startTab = if (openMessages) 1 else 0)
            }
        }
        requestNotificationPermissionIfNeeded()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        if (intent.getBooleanExtra(MessageNotifications.EXTRA_OPEN_MESSAGES, false)) {
            recreate()
        }
    }

    private fun requestNotificationPermissionIfNeeded() {
        if (Build.VERSION.SDK_INT < 33) return
        if (ContextCompat.checkSelfPermission(
                this,
                Manifest.permission.POST_NOTIFICATIONS
            ) != PackageManager.PERMISSION_GRANTED
        ) {
            notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }
}

@Composable
private fun AppRoot(startTab: Int = 0) {
    val context = LocalContext.current
    var selectedTab by rememberSaveable { mutableIntStateOf(startTab) }
    var refreshKey by remember { mutableIntStateOf(0) }
    var unreadCount by remember {
        mutableIntStateOf(MessageRepository.cached(context).count { !it.isRead })
    }
    val loggedIn by LoginBus.state.collectAsState()
    val updateState by UpdateManager.state.collectAsState()
    val scope = rememberCoroutineScope()

    LaunchedEffect(Unit) {
        UpdateManager.check(context, manual = false)
    }
    LaunchedEffect(Unit) {
        AuthManager.injectSession(context)
        LoginBus.refresh(context)
        // 应用在前台时每分钟同步一次消息；后台由 AlarmManager 兜底。
        while (true) {
            runCatching { MessageRepository.poll(context, notifyNew = true) }
                .onSuccess { unreadCount = it.unreadCount }
            kotlinx.coroutines.delay(60_000L)
        }
    }

    // 登录后顺手缓存原版服务端的“成绩查询”入口，之后点成绩可以直接开网页。
    LaunchedEffect(loggedIn) {
        if (loggedIn) {
            runCatching {
                SchoolAppRepository.resolve(
                    context = context,
                    keywords = listOf("成绩查询", "成绩"),
                    cacheKey = "grade_query",
                    force = false
                )
            }
        }
    }

    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                LoginBus.refresh(context)
                refreshKey += 1
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    val openModule: (CampusModule) -> Unit = { module ->
        if (module.id == "schedule") {
            context.startActivity(Intent(context, ScheduleActivity::class.java))
        } else if (module.id == "score") {
            // 成绩不再进入原生页：能拿到原版服务端入口就直接打开，
            // 没有缓存时打开教务成绩网页；不在点击后等待联网解析。
            val cached = SchoolAppRepository.cached(context, "grade_query")
            val url = if (cached != null) {
                SportsPlatform.officialUrl(
                    raw = cached.url,
                    type = cached.type,
                    verify = AuthManager.verify(context)
                )
            } else {
                ModuleCatalog.GRADE_URL
            }
            AuthManager.injectSession(context)
            context.startActivity(
                Intent(context, WebActivity::class.java).apply {
                    putExtra(WebActivity.EXTRA_URL, url)
                    putExtra(WebActivity.EXTRA_TITLE, "成绩查询")
                    putExtra(WebActivity.EXTRA_DESKTOP, cached == null)
                }
            )
        } else if (module.id == "exam") {
            context.startActivity(Intent(context, ExamActivity::class.java))
        } else if (module.id == "ecard") {
            context.startActivity(Intent(context, CardActivity::class.java))
        } else if (module.id == "network") {
            context.startActivity(Intent(context, NetworkActivity::class.java))
        } else if (module.id == "campus_run") {
            context.startActivity(Intent(context, CampusRunActivity::class.java))
        } else if (module.id == "smart_xuegong") {
            context.startActivity(Intent(context, SmartXuegongActivity::class.java))
        } else if (module.id == "physique") {
            context.startActivity(
                Intent(context, SportsWebActivity::class.java).apply {
                    putExtra(SportsWebActivity.EXTRA_MODE, SportsWebActivity.MODE_VIEW)
                    putExtra(SportsWebActivity.EXTRA_PATH, SportsPlatform.PATH_PHYSIQUE)
                    putExtra(SportsWebActivity.EXTRA_TITLE, "体质测评")
                }
            )
        } else if (module.id == "campus_map") {
            // 地图走自带入口，不碰原版服务；定位由 WebActivity 里的原生桥接管。
            openWeb(context, module.url, module.name)
        } else if (module.isOfficial) {
            AuthManager.injectSession(context)
            val url = SportsPlatform.officialUrl(
                raw = module.url,
                type = module.officialType,
                verify = AuthManager.verify(context)
            )
            openWeb(
                context = context,
                url = url,
                title = module.name,
                desktop = module.desktopMode,
                weishao = true
            )
        } else {
            AuthManager.injectSession(context)
            openWeb(context, module.url, module.name, module.desktopMode)
        }
    }

    val openLogin: () -> Unit = {
        context.startActivity(Intent(context, LoginActivity::class.java))
    }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        bottomBar = {
            NavigationBar(
                containerColor = MaterialTheme.colorScheme.surfaceContainer
            ) {
                NavigationBarItem(
                    selected = selectedTab == 0,
                    onClick = { selectedTab = 0 },
                    icon = { Icon(Icons.Outlined.Home, contentDescription = null) },
                    label = { Text("首页") }
                )
                NavigationBarItem(
                    selected = selectedTab == 1,
                    onClick = { selectedTab = 1 },
                    icon = {
                        BadgedBox(
                            badge = {
                                if (unreadCount > 0) {
                                    Badge(
                                        containerColor = MaterialTheme.colorScheme.primary,
                                        contentColor = MaterialTheme.colorScheme.onPrimary
                                    ) {
                                        Text(
                                            if (unreadCount > 99) "99+"
                                            else unreadCount.toString()
                                        )
                                    }
                                }
                            }
                        ) {
                            Icon(Icons.Outlined.MailOutline, contentDescription = null)
                        }
                    },
                    label = { Text("消息") }
                )
                NavigationBarItem(
                    selected = selectedTab == 2,
                    onClick = { selectedTab = 2 },
                    icon = { Icon(Icons.Outlined.Widgets, contentDescription = null) },
                    label = { Text("服务") }
                )
                NavigationBarItem(
                    selected = selectedTab == 3,
                    onClick = { selectedTab = 3 },
                    icon = { Icon(Icons.Outlined.Person, contentDescription = null) },
                    label = { Text("我的") }
                )
            }
        }
    ) { innerPadding ->
        com.zhchmmx.idutmaterial.ui.theme.AppBackground(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
        ) {
            when (selectedTab) {
                0 -> HomeScreen(
                    loggedIn = loggedIn,
                    refreshKey = refreshKey,
                    onOpenModule = openModule,
                    onLogin = openLogin
                )

                1 -> MessagesScreen(
                    refreshKey = refreshKey,
                    onLogin = openLogin,
                    onUnreadCountChange = { unreadCount = it }
                )

                2 -> ServicesScreen(
                    refreshKey = refreshKey,
                    onOpenModule = openModule,
                    onRemoveOfficial = { module ->
                        OfficialServiceStore.remove(context, module.id)
                        HomeShortcutStore.save(
                            context,
                            HomeShortcutStore.load(context) - module.id
                        )
                        refreshKey += 1
                        Toast.makeText(context, "已从服务列表移除", Toast.LENGTH_SHORT).show()
                    },
                    onOpenAllServices = {
                        context.startActivity(
                            Intent(context, AllServicesActivity::class.java)
                        )
                    }
                )

                else -> ProfileScreen(
                    loggedIn = loggedIn,
                    onLogin = openLogin,
                    onLoggedOut = { /* LoginBus 已自动刷新 */ },
                    onCheckUpdate = {
                        scope.launch { UpdateManager.check(context, manual = true) }
                    }
                )
            }
        }
    }

    UpdateDialog(
        state = updateState,
        onDownload = { info -> UpdateManager.download(context, info) },
        onDismiss = UpdateManager::dismiss
    )
}

fun openWeb(
    context: Context,
    url: String,
    title: String,
    desktop: Boolean = false,
    weishao: Boolean = false,
    thenUrl: String? = null,
    thenMatch: String? = null
) {
    val intent = Intent(context, WebActivity::class.java).apply {
        putExtra(WebActivity.EXTRA_URL, url)
        putExtra(WebActivity.EXTRA_TITLE, title)
        putExtra(WebActivity.EXTRA_DESKTOP, desktop)
        putExtra(WebActivity.EXTRA_WEISHAO, weishao)
        putExtra(WebActivity.EXTRA_THEN_URL, thenUrl)
        putExtra(WebActivity.EXTRA_THEN_MATCH, thenMatch)
    }
    context.startActivity(intent)
}
