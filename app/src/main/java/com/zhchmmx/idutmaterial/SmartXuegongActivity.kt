package com.zhchmmx.idutmaterial

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ArrowBack
import androidx.compose.material.icons.outlined.ErrorOutline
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
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.lifecycleScope
import com.zhchmmx.idutmaterial.data.AuthManager
import com.zhchmmx.idutmaterial.data.SchoolAppRepository
import com.zhchmmx.idutmaterial.data.SportsPlatform
import com.zhchmmx.idutmaterial.ui.theme.IdutTheme
import com.zhchmmx.idutmaterial.web.WebActivity
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/**
 * 智慧学工入口：原版 iDUT 从服务端应用列表拿实际地址，再按 websso/proxy 追加登录参数。
 * 这里不再写死公网页面，避免校外打开时落到错误页面。
 */
class SmartXuegongActivity : ComponentActivity() {

    private var loading by mutableStateOf(true)
    private var error by mutableStateOf<String?>(null)
    private var needLogin by mutableStateOf(false)
    private var job: kotlinx.coroutines.Job? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            IdutTheme {
                SmartXuegongScreen(
                    loading = loading,
                    error = error,
                    needLogin = needLogin,
                    onBack = { finish() },
                    onRetry = { load(force = true) },
                    onLogin = {
                        startActivity(Intent(this@SmartXuegongActivity, LoginActivity::class.java))
                        finish()
                    }
                )
            }
        }
        load(force = false)
    }

    override fun onDestroy() {
        job?.cancel()
        job = null
        super.onDestroy()
    }

    private fun load(force: Boolean) {
        job?.cancel()
        job = null
        val context = this
        val verify = AuthManager.verify(context)?.takeIf { it.isNotBlank() }
        if (!AuthManager.isLoggedIn(context)) {
            loading = false
            needLogin = true
            error = "请先登录后再打开智慧学工。"
            return
        }
        if (verify.isNullOrBlank()) {
            loading = false
            needLogin = true
            error = "当前网页登录态拿不到智慧学工入口，请使用账号密码登录后再试。"
            return
        }

        loading = true
        error = null
        needLogin = false
        job = lifecycleScope.launch {
            val entry = withTimeoutOrNull(30_000L) {
                SchoolAppRepository.resolve(
                    context = context,
                    keywords = listOf("智慧学工", "学工"),
                    cacheKey = "smart_xuegong",
                    force = force
                )
            }
            job = null
            if (entry == null) {
                loading = false
                error = "暂时没有拿到智慧学工入口，请稍后重试。"
                return@launch
            }
            val url = SportsPlatform.officialUrl(
                raw = entry.url,
                type = entry.type,
                verify = AuthManager.verify(context)
            )
            AuthManager.injectSession(context)
            startActivity(
                Intent(context, WebActivity::class.java).apply {
                    putExtra(WebActivity.EXTRA_URL, url)
                    putExtra(WebActivity.EXTRA_TITLE, "智慧学工")
                    putExtra(WebActivity.EXTRA_DESKTOP, false)
                }
            )
            finish()
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SmartXuegongScreen(
    loading: Boolean,
    error: String?,
    needLogin: Boolean,
    onBack: () -> Unit,
    onRetry: () -> Unit,
    onLogin: () -> Unit
) {
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("智慧学工") },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.Outlined.ArrowBack, contentDescription = "返回")
                    }
                }
            )
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .padding(horizontal = 28.dp, vertical = 24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) {
            if (loading) {
                CircularProgressIndicator()
                Spacer(Modifier.height(18.dp))
                Text(
                    text = "正在获取学校入口…",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Medium
                )
            } else {
                Card(
                    shape = RoundedCornerShape(20.dp),
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f)
                    ),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(24.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Icon(
                            Icons.Outlined.ErrorOutline,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.error,
                            modifier = Modifier.size(34.dp)
                        )
                        Spacer(Modifier.height(12.dp))
                        Text(
                            text = error ?: "暂时无法打开智慧学工。",
                            style = MaterialTheme.typography.bodyMedium,
                            textAlign = TextAlign.Center
                        )
                    }
                }
                Spacer(Modifier.height(18.dp))
                if (needLogin) {
                    Button(onClick = onLogin) { Text("去登录") }
                    Spacer(Modifier.height(10.dp))
                }
                OutlinedButton(onClick = onRetry) {
                    Icon(Icons.Outlined.Refresh, contentDescription = null)
                    Spacer(Modifier.size(6.dp))
                    Text("重新获取")
                }
            }
        }
    }
}
