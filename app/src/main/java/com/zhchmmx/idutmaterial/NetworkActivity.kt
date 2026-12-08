package com.zhchmmx.idutmaterial

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.lifecycle.lifecycleScope
import com.zhchmmx.idutmaterial.data.AuthManager
import com.zhchmmx.idutmaterial.data.ModuleCatalog
import com.zhchmmx.idutmaterial.data.NetworkRepository
import com.zhchmmx.idutmaterial.ui.NetworkScreen
import com.zhchmmx.idutmaterial.ui.NetworkUiState
import com.zhchmmx.idutmaterial.web.NetworkWebReader
import com.zhchmmx.idutmaterial.ui.theme.IdutTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * 原生网络自助页：显示本月已用流量、剩余流量和网费余额。
 * 右上角保留网页版入口，充值、断网等操作仍交给官方页面。
 */
class NetworkActivity : ComponentActivity() {

    private var state by mutableStateOf<NetworkUiState>(NetworkUiState.Loading)
    private var webReader: NetworkWebReader? = null
    private var loadJob: Job? = null
    private var generation = 0
    private var resumedOnce = false
    private var lastAutoRefreshAt = 0L

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            IdutTheme {
                Surface(
                    modifier = Modifier.fillMaxSize(),
                    color = MaterialTheme.colorScheme.background
                ) {
                    NetworkScreen(
                        state = state,
                        onBack = { finish() },
                        onRefresh = { load() },
                        onOpenWeb = {
                            AuthManager.injectSession(this@NetworkActivity)
                            openWeb(
                                this@NetworkActivity,
                                ModuleCatalog.NETWORK_SELF,
                                "网络自助（网页版）",
                                false
                            )
                        },
                        onNetPay = {
                            AuthManager.injectSession(this@NetworkActivity)
                            openWeb(
                                this@NetworkActivity,
                                ModuleCatalog.ECARD_HOME,
                                "网费充值",
                                weishao = true,
                                thenUrl = ModuleCatalog.ECARD_NETPAY,
                                thenMatch = "openNetPay"
                            )
                        }
                    )
                }
            }
        }
        load()
    }

    override fun onResume() {
        super.onResume()
        val now = System.currentTimeMillis()
        if (resumedOnce && webReader == null && now - lastAutoRefreshAt >= 30_000L) {
            load()
        }
        resumedOnce = true
    }

    override fun onDestroy() {
        generation += 1
        loadJob?.cancel()
        loadJob = null
        webReader?.cancel()
        webReader = null
        super.onDestroy()
    }

    /**
     * 同一时间只允许一个刷新任务。旧请求即使晚回来，也会因为 generation 不一致
     * 被丢掉，不会覆盖用户刚刷新出来的新数据。
     */
    private fun load() {
        generation += 1
        val current = generation
        lastAutoRefreshAt = System.currentTimeMillis()
        loadJob?.cancel()
        webReader?.cancel()
        webReader = null

        NetworkRepository.cached(this)?.let {
            state = NetworkUiState.Content(it, fromCache = true)
        } ?: run {
            state = NetworkUiState.Loading
        }

        loadJob = lifecycleScope.launch {
            val result = withContext(Dispatchers.IO) {
                NetworkRepository.load(this@NetworkActivity)
            }
            if (current != generation) return@launch
            when (result) {
                is NetworkRepository.Result.Ok -> {
                    val stable = NetworkRepository.stabilize(
                        this@NetworkActivity,
                        result.status
                    )
                    NetworkRepository.cache(this@NetworkActivity, stable)
                    state = NetworkUiState.Content(
                        stable,
                        fromCache = stable !== result.status
                    )
                }

                is NetworkRepository.Result.Error -> {
                    NetworkRepository.cached(this@NetworkActivity)?.let {
                        state = NetworkUiState.Content(it, fromCache = true)
                    }
                    loadViaWeb(current)
                }
            }
        }
    }

    private fun loadViaWeb(generationAtStart: Int) {
        if (webReader != null) return
        val reader = NetworkWebReader(
            activity = this,
            onResult = result@ { status ->
                if (generationAtStart != generation) return@result
                val stable = NetworkRepository.stabilize(this, status)
                NetworkRepository.cache(this, stable)
                state = NetworkUiState.Content(
                    stable,
                    fromCache = stable !== status
                )
                webReader = null
            },
            onFailure = failure@ { message ->
                if (generationAtStart != generation) return@failure
                val cache = NetworkRepository.cached(this)
                state = if (cache != null) {
                    NetworkUiState.Content(cache, fromCache = true)
                } else {
                    NetworkUiState.Failure(message)
                }
                webReader = null
            }
        )
        webReader = reader
        reader.start()
    }
}
