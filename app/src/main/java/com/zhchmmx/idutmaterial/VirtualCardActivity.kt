package com.zhchmmx.idutmaterial

import android.content.Intent
import android.os.Bundle
import android.os.SystemClock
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
import com.zhchmmx.idutmaterial.data.VirtualCardRepository
import com.zhchmmx.idutmaterial.ui.VirtualCardScreen
import com.zhchmmx.idutmaterial.ui.VirtualCardUiState
import com.zhchmmx.idutmaterial.ui.theme.IdutTheme
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/**
 * 玉兰卡虚拟卡：出示自己的二维码给食堂机具扫。
 *
 * 二维码由学校服务端生成（[VirtualCardRepository]），官方 i大工 的
 * MyCardActivity 也是同一个接口。页面会倒计时自动刷新，并在后台轮询
 * 支付结果，扫成功时直接显示结果。
 */
class VirtualCardActivity : ComponentActivity() {

    private var state by mutableStateOf<VirtualCardUiState>(VirtualCardUiState.Loading)

    private var loadJob: Job? = null
    private var tickJob: Job? = null
    private var pollJob: Job? = null
    private var deadline = 0L
    private var resumedOnce = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            IdutTheme {
                Surface(
                    modifier = Modifier.fillMaxSize(),
                    color = MaterialTheme.colorScheme.background
                ) {
                    VirtualCardScreen(
                        state = state,
                        onBack = { finish() },
                        onRefresh = { load() },
                        onLogin = {
                            startActivity(Intent(this, LoginActivity::class.java))
                        },
                        onOpenWeb = {
                            AuthManager.injectSession(this)
                            openWeb(
                                this,
                                ModuleCatalog.ECARD_HOME,
                                "玉兰卡（网页版）",
                                weishao = true
                            )
                        },
                        onDismissPaid = { finish() }
                    )
                }
            }
        }
        load()
    }

    override fun onResume() {
        super.onResume()
        // 从登录页返回时自动重新生成；正在生成或已经出码时不动。
        if (resumedOnce && state is VirtualCardUiState.NeedLogin) load()
        resumedOnce = true
    }

    override fun onDestroy() {
        loadJob?.cancel()
        tickJob?.cancel()
        pollJob?.cancel()
        super.onDestroy()
    }

    private fun load() {
        loadJob?.cancel()
        tickJob?.cancel()
        pollJob?.cancel()
        state = VirtualCardUiState.Loading
        loadJob = lifecycleScope.launch {
            AuthManager.injectSession(this@VirtualCardActivity)
            when (val result = VirtualCardRepository.generate(this@VirtualCardActivity)) {
                is VirtualCardRepository.Result.Ok -> {
                    deadline = SystemClock.elapsedRealtime() +
                        VirtualCardRepository.QR_VALID_SECONDS * 1000L
                    state = VirtualCardUiState.Ready(
                        card = result.card,
                        remainingSeconds = VirtualCardRepository.QR_VALID_SECONDS,
                        name = AuthManager.displayName(this@VirtualCardActivity),
                        studentNumber = AuthManager.studentNumber(this@VirtualCardActivity)
                    )
                    startTick()
                    startPoll(result.card)
                }

                is VirtualCardRepository.Result.NeedLogin ->
                    state = VirtualCardUiState.NeedLogin(result.message)

                is VirtualCardRepository.Result.Error ->
                    state = VirtualCardUiState.Failure(result.message)
            }
        }
    }

    private fun startTick() {
        tickJob?.cancel()
        tickJob = lifecycleScope.launch {
            while (isActive) {
                val ready = state as? VirtualCardUiState.Ready ?: break
                val remaining = ((deadline - SystemClock.elapsedRealtime()) / 1000L)
                    .coerceAtLeast(0L)
                    .toInt()
                if (remaining != ready.remainingSeconds) {
                    state = ready.copy(remainingSeconds = remaining)
                }
                if (remaining <= 0) {
                    load()
                    break
                }
                delay(1000L)
            }
        }
    }

    private fun startPoll(card: VirtualCardRepository.Card) {
        pollJob?.cancel()
        pollJob = lifecycleScope.launch {
            while (isActive) {
                delay(5_000L)
                if (state !is VirtualCardUiState.Ready) break
                val result = VirtualCardRepository.poll(this@VirtualCardActivity, card)
                if (result != null) {
                    state = VirtualCardUiState.Paid(result.title, result.description)
                    tickJob?.cancel()
                    break
                }
            }
        }
    }
}
