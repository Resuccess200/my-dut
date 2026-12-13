package com.zhchmmx.idutmaterial.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material.icons.outlined.OpenInNew
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.zhchmmx.idut.json.JSONObject
import com.zhchmmx.idut.platform.CookieBridge
import com.zhchmmx.idutmaterial.compat.LocalContext
import com.zhchmmx.idutmaterial.compat.toast
import com.zhchmmx.idutmaterial.data.AuthManager
import com.zhchmmx.idutmaterial.data.Diagnostics
import com.zhchmmx.idutmaterial.data.SportsPlatform
import com.zhchmmx.idutmaterial.data.SportsProbeState
import com.zhchmmx.idutmaterial.data.SportsRepository
import com.zhchmmx.idutmaterial.data.SportsSessionScript
import com.zhchmmx.idutmaterial.data.SportsSessionStore
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * 体育平台专用 WebView（iOS）。
 *
 * Android 的 SportsWebActivity 会先试校内直连，失败切 WebVPN，并从平台页面
 * 抓 token 供原生校园跑使用。iOS 侧直接走 WebVPN 的 https 入口，省掉内网
 * 直连在移动网络下必然超时的那一步；登录成功后的 token 抓取与 Android 一致。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun IosSportsWebScreen(route: IosRoute.SportsWeb, onBack: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val controller = remember(route) {
        IosWebController().apply {
            configure(
                desktop = false,
                weishao = true,
                thenUrl = null,
                thenMatch = null,
                sportsMode = true
            )
            onExternalOpenFailed = { scheme ->
                toast(context, "手机里没有能打开 ${scheme}:// 的应用")
            }
        }
    }
    var menuOpen by remember { mutableStateOf(false) }
    var status by remember { mutableStateOf("正在打开体育平台…") }
    var ready by remember { mutableStateOf(false) }
    var targetRequested by remember { mutableStateOf(false) }
    var targetLoaded by remember { mutableStateOf(false) }
    var targetReloads by remember { mutableStateOf(0) }
    var idleChecks by remember { mutableStateOf(0) }
    var sessionAccepted by remember { mutableStateOf(false) }
    var gatewayReloaded by remember { mutableStateOf(false) }
    var captureAttempts by remember { mutableStateOf(0) }
    var usedDirectFallback by remember { mutableStateOf(false) }
    val pollJob = remember { mutableStateOf<Job?>(null) }

    var target by remember(route.path) {
        mutableStateOf(SportsPlatform.webVpnUrl(route.path))
    }
    var direct by remember(route.path) {
        mutableStateOf(SportsPlatform.directUrl(route.path))
    }

    fun loadTarget(delayMs: Long = 0L) {
        if (targetRequested) return
        targetRequested = true
        scope.launch {
            if (delayMs > 0) delay(delayMs)
            status = "正在打开体育平台…"
            controller.load(target)
        }
    }

    /**
     * 页面没停在体育平台时的轮询，和 Android 的 scheduleTargetCheck 一套思路：
     * 先等页面自己跳完（网关/CAS 的中间页会停好几秒），连续多轮还不动才重新请求
     * 一次入口，最多两次，之后停手让用户手动刷新。
     *
     * 之前这里每次 onPageFinished 都无条件重载入口，页面只要没落在 /mobilenew
     * 就每 1.2 秒刷一次，永远打不开。
     */
    fun scheduleTargetCheck() {
        if (targetLoaded || sessionAccepted) return
        pollJob.value?.cancel()
        pollJob.value = scope.launch {
            while (true) {
                delay(1_500L)
                if (targetLoaded || sessionAccepted) return@launch
                val current = controller.currentUrl.orEmpty()
                if (isSportsPlatformPage(current)) return@launch
                if (isSportsLoginPage(current) || controller.loading) {
                    idleChecks = 0
                    continue
                }
                idleChecks += 1
                if (idleChecks < 8) continue
                idleChecks = 0
                if (targetReloads >= 2) {
                    status = "页面没有停在体育平台，点右上角刷新重试"
                    return@launch
                }
                targetReloads += 1
                targetRequested = false
                loadTarget()
                return@launch
            }
        }
    }

    LaunchedEffect(route) {
        AuthManager.injectSession(context)
        CookieBridge.flush()
        // 和 Android 的 SportsWebActivity 一样，先问学校服务端下发的原版入口；
        // 之前 iOS 直接拿写死的 /mobile 拼 WebVPN，平台换入口后就会白屏。
        val resolved = runCatching {
            SportsPlatform.entryUrl(context, route.path, force = true)
        }.getOrDefault(SportsPlatform.directUrl(route.path))
        target = when {
            SportsPlatform.isWebVpn(resolved) -> resolved
            resolved.startsWith("https://") -> resolved
            else -> SportsPlatform.wrap(resolved)
        }
        direct = resolved.takeIf { !SportsPlatform.isWebVpn(it) }
            ?: SportsPlatform.directUrl(route.path)
        ready = true
        targetLoaded = false
        targetReloads = 0
        idleChecks = 0
        controller.load(target)
        targetRequested = true
    }
    DisposableEffect(controller) {
        // 左滑返回时先让网页退历史，和返回按钮保持一致。
        IosNavHub.backInterceptor = { controller.goBack() }
        onDispose {
            IosNavHub.backInterceptor = null
            pollJob.value?.cancel()
            controller.release()
        }
    }

    controller.onPageFinished = { url ->
        when {
            isSportsPlatformPage(url) -> {
                targetLoaded = true
                idleChecks = 0
                status = "正在读取平台登录态…"
                captureSession(
                    controller, context, scope, captureAttempts, sessionAccepted,
                    route, onBack, gatewayReloaded,
                    onGatewayReload = {
                        gatewayReloaded = true
                        controller.reload()
                    },
                    onAccepted = {
                        sessionAccepted = true
                        status = "已连接体育平台"
                    },
                    onStatus = { status = it }
                )
                captureAttempts += 1
            }
            isSportsLoginPage(url) -> {
                status = "请完成统一身份认证登录"
                idleChecks = 0
                scheduleTargetCheck()
            }
            else -> {
                status = "正在进入体育平台…"
                scheduleTargetCheck()
            }
        }
    }
    controller.onPageError = { message ->
        if (!usedDirectFallback) {
            usedDirectFallback = true
            status = "校园网关连不上，尝试校内直连…"
            controller.load(direct)
        } else {
            status = "网页打不开：$message"
        }
    }

    Scaffold(
        modifier = Modifier.statusBarsPadding(),
        topBar = {
            TopAppBar(
                title = { Text(route.title) },
                windowInsets = WindowInsets(0, 0, 0, 0),
                navigationIcon = {
                    IconButton(onClick = {
                        if (!controller.goBack()) onBack()
                    }) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "返回")
                    }
                },
                actions = {
                    IconButton(onClick = { menuOpen = true }) {
                        Icon(Icons.Outlined.MoreVert, contentDescription = "更多")
                    }
                    DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                        DropdownMenuItem(
                            text = { Text("刷新") },
                            leadingIcon = { Icon(Icons.Outlined.Refresh, contentDescription = null) },
                            onClick = {
                                menuOpen = false
                                controller.reload()
                            }
                        )
                        DropdownMenuItem(
                            text = { Text("进入平台") },
                            leadingIcon = { Icon(Icons.Outlined.OpenInNew, contentDescription = null) },
                            onClick = {
                                menuOpen = false
                                // 手动操作不受自动重载次数限制。
                                targetRequested = false
                                targetLoaded = false
                                targetReloads = 0
                                idleChecks = 0
                                loadTarget()
                            }
                        )
                        DropdownMenuItem(
                            text = { Text("用浏览器打开") },
                            leadingIcon = { Icon(Icons.Outlined.OpenInNew, contentDescription = null) },
                            onClick = {
                                menuOpen = false
                                controller.openInBrowser()
                            }
                        )
                    }
                }
            )
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
        ) {
            if (controller.loading) {
                LinearProgressIndicator(
                    progress = { controller.progress.coerceIn(0f, 1f) },
                    modifier = Modifier.fillMaxWidth()
                )
            }
            Text(
                text = status,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 8.dp)
            )
            Box(modifier = Modifier.fillMaxSize()) {
                if (ready) {
                    IosWebView(
                        url = target,
                        controller = controller,
                        modifier = Modifier.fillMaxSize()
                    )
                } else {
                    CircularProgressIndicator(Modifier.align(Alignment.Center))
                }
            }
        }
    }
}

private fun isSportsLoginPage(url: String): Boolean =
    url.contains("/cas/login") ||
        url.contains("sso.dlut.edu.cn") ||
        url.contains("webvpn.dlut.edu.cn/login")

private fun isSportsPlatformPage(url: String): Boolean {
    val path = url.substringBefore('?').substringBefore('#')
    return path.contains("/mobilenew/") ||
        path.endsWith("/mobilenew") ||
        path.contains("/mobile/") ||
        path.endsWith("/mobile")
}

private fun captureSession(
    controller: IosWebController,
    context: com.zhchmmx.idutmaterial.compat.PlatformContext,
    scope: kotlinx.coroutines.CoroutineScope,
    attempt: Int,
    alreadyAccepted: Boolean,
    route: IosRoute.SportsWeb,
    onBack: () -> Unit,
    gatewayReloaded: Boolean,
    onGatewayReload: () -> Unit,
    onAccepted: () -> Unit,
    onStatus: (String) -> Unit
) {
    if (alreadyAccepted) return
    if (attempt > 60) return
    // 平台一直不认这个登录态就别无限转圈，把原因摆到界面上。
    if (attempt >= 8) {
        onStatus("平台没接受登录态，点右上角刷新重试")
        Diagnostics.log(context, "体育平台登录态反复被拒，已停止重试")
        return
    }
    controller.evaluate(SportsSessionScript.SCRIPT) { raw ->
        val json = runCatching { JSONObject(raw ?: "{}") }.getOrNull()
        val token = json?.optString("token").orEmpty()
        val userId = json?.optString("userId").orEmpty()
        val apiBase = json?.optString("apiBase").orEmpty()
        val source = json?.optString("tokenSource").orEmpty().ifBlank { "storage" }
        val header = json?.optString("authHeader").orEmpty().ifBlank { "storage" }
        val userAgent = json?.optString("userAgent").orEmpty()
        val bodyKeys = json?.optString("bodyKeys").orEmpty()
        val probeDetail = json?.optString("authAbnormal").orEmpty()
        // 页面自己那发请求的状态码：302 说明连页面都被网关踢回登录页。
        val authStatus = json?.optInt("authStatus", 0) ?: 0
        if (token.isBlank() || apiBase.isBlank()) {
            scope.launch {
                delay(1_000L)
                captureSession(
                    controller, context, scope, attempt + 1, alreadyAccepted,
                    route, onBack, gatewayReloaded, onGatewayReload, onAccepted, onStatus
                )
            }
            return@evaluate
        }
        scope.launch {
            // WKWebView 的 Cookie 在 WebKit 自己的存储里，先同步到 HTTP 层，
            // 否则探活请求会拿着空 Cookie 去访问平台。
            CookieBridge.syncFromPlatform()
            val probe = SportsRepository.probe(context, token, userId, apiBase, userAgent)
            if (probe.state == SportsProbeState.OK) {
                SportsSessionStore.save(context, token, probe.userId, probe.apiBase, userAgent)
                Diagnostics.log(
                    context,
                    "体育平台已连接｜token=$source($header)｜${probe.detail.take(80)}"
                )
                onAccepted()
                if (route.loginMode) onBack()
            } else {
                // 把真实原因留在诊断里：是平台拒了 token，还是根本没连上接口。
                Diagnostics.log(
                    context,
                    "探活失败｜token=$source($header)｜abnormal=${probeDetail.ifBlank { "无" }}｜" +
                        "body=${bodyKeys.ifBlank { "无" }}｜page=${authStatus}｜" +
                        probe.detail.take(120)
                )
                // 302 = 网关不认这份会话。网页走一次完整跳转，CAS 会自动重新登录
                // 并把新票写回 WK；同步完再探一次。只自动来一次，避免无限刷新。
                val gatewayExpired = probe.detail.contains("302") || authStatus == 302
                if (gatewayExpired && !gatewayReloaded) {
                    onStatus("校园网关登录已过期，正在自动重新登录…")
                    onGatewayReload()
                    delay(6_000L)
                    captureSession(
                        controller, context, scope, attempt + 1, alreadyAccepted,
                        route, onBack, true, onGatewayReload, onAccepted, onStatus
                    )
                    return@launch
                }
                delay(if (probe.state == SportsProbeState.REJECTED) 3_000L else 1_500L)
                captureSession(
                    controller, context, scope, attempt + 1, alreadyAccepted,
                    route, onBack, gatewayReloaded, onGatewayReload, onAccepted, onStatus
                )
            }
        }
    }
}
