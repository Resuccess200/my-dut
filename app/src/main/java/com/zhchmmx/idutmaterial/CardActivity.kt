package com.zhchmmx.idutmaterial

import android.content.Intent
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
import com.zhchmmx.idutmaterial.data.CardRepository
import com.zhchmmx.idutmaterial.data.ModuleCatalog
import com.zhchmmx.idutmaterial.ui.CardScreen
import com.zhchmmx.idutmaterial.ui.CardUiState
import com.zhchmmx.idutmaterial.ui.theme.IdutTheme
import com.zhchmmx.idutmaterial.web.CardBalanceWebReader
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * 原生玉兰卡页：默认显示 Material 余额卡，右上角可切到官方玉兰卡 H5。
 * 余额优先走 lightapp 的 ecard 接口；网页登录没有 verify 时，用隐藏 WebView
 * 从官方 H5 同步余额，再交给原生卡片显示。
 */
class CardActivity : ComponentActivity() {

    private var state by mutableStateOf<CardUiState>(CardUiState.Loading())
    private var resumedOnce = false
    private var webReader: CardBalanceWebReader? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            IdutTheme {
                Surface(
                    modifier = Modifier.fillMaxSize(),
                    color = MaterialTheme.colorScheme.background
                ) {
                    CardScreen(
                        state = state,
                        onBack = { finish() },
                        onRefresh = { load() },
                        onOpenWeb = {
                            AuthManager.injectSession(this@CardActivity)
                            openWeb(
                                this@CardActivity,
                                ModuleCatalog.ECARD_HOME,
                                "玉兰卡（网页版）",
                                weishao = true
                            )
                        },
                        onRecharge = {
                            AuthManager.injectSession(this@CardActivity)
                            openWeb(
                                this@CardActivity,
                                ModuleCatalog.ECARD_HOME,
                                "玉兰卡充值",
                                weishao = true,
                                thenUrl = ModuleCatalog.ECARD_RECHARGE,
                                thenMatch = "openCardPayNew"
                            )
                        },
                        onTransactions = {
                            AuthManager.injectSession(this@CardActivity)
                            openWeb(
                                this@CardActivity,
                                ModuleCatalog.ECARD_HOME,
                                "交易流水",
                                weishao = true,
                                thenUrl = ModuleCatalog.ECARD_TRANSACTIONS,
                                thenMatch = "openQueryCardSelfTrade"
                            )
                        },
                        onLogin = {
                            startActivity(
                                Intent(this@CardActivity, LoginActivity::class.java)
                            )
                        },
                        onVirtualCard = {
                            startActivity(
                                Intent(this@CardActivity, VirtualCardActivity::class.java)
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
        // 从登录页或网页版返回时刷新一次；首次启动由 onCreate 负责。
        // 隐藏 WebView 正在同步时不要打断它。
        if (resumedOnce && webReader == null) load()
        resumedOnce = true
    }

    override fun onDestroy() {
        webReader?.cancel()
        webReader = null
        super.onDestroy()
    }

    private fun load() {
        webReader?.cancel()
        webReader = null
        state = CardUiState.Loading()
        lifecycleScope.launch {
            AuthManager.injectSession(this@CardActivity)
            val result = withContext(Dispatchers.IO) {
                CardRepository.load(this@CardActivity)
            }
            when (result) {
                is CardRepository.Result.Ok -> state = CardUiState.Content(
                    info = result.info,
                    name = AuthManager.displayName(this@CardActivity),
                    studentNumber = AuthManager.studentNumber(this@CardActivity)
                )

                is CardRepository.Result.NeedLogin -> startWebFallback(
                    message = result.message
                )

                is CardRepository.Result.Error -> {
                    startWebFallback(
                        message = result.message
                    )
                }
            }
        }
    }

    /**
     * 官方 H5 本身就是可用的登录态；用隐藏 WebView 打开同一页面，
     * 从可见文本里读出余额，成功后仍然显示 Material 卡片。
     */
    private fun startWebFallback(message: String) {
        webReader?.cancel()
        state = CardUiState.Loading("正在同步余额，请稍候…")
        val reader = CardBalanceWebReader(
            activity = this,
            onBalance = { balance ->
                webReader = null
                CardRepository.cache(this, balance)
                state = CardUiState.Content(
                    info = CardRepository.CardInfo(
                        balance = balance,
                        lastTime = null,
                        source = "官方玉兰卡网页"
                    ),
                    name = AuthManager.displayName(this),
                    studentNumber = AuthManager.studentNumber(this)
                )
            },
            onFailure = {
                webReader = null
                state = CardUiState.Failure(
                    title = "玉兰卡余额读取失败",
                    detail = "余额暂时没有读到，请重试，或打开官方网页版查看。",
                    needLogin = true
                )
            }
        )
        webReader = reader
        reader.start()
    }
}
