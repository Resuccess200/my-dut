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
import com.zhchmmx.idutmaterial.data.ModuleCatalog
import com.zhchmmx.idutmaterial.data.ScheduleRepository
import com.zhchmmx.idutmaterial.ui.ScheduleScreen
import com.zhchmmx.idutmaterial.ui.ScheduleUiState
import com.zhchmmx.idutmaterial.ui.theme.IdutTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * 原生课表页：直接用 WebView 已登录的 Cookie 去教务系统抓 activities，
 * 再按周次、星期渲染成日历式网格；抓不到时可一键回到网页版。
 */
class ScheduleActivity : ComponentActivity() {

    private var state by mutableStateOf<ScheduleUiState>(ScheduleUiState.Loading)
    private var selectedWeek by mutableStateOf<Int?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            IdutTheme {
                Surface(
                    modifier = Modifier.fillMaxSize(),
                    color = MaterialTheme.colorScheme.background
                ) {
                    ScheduleScreen(
                        state = state,
                        selectedWeek = selectedWeek,
                        onBack = { finish() },
                        onRetry = { load() },
                        onSelectWeek = { selectedWeek = it },
                        onOpenWeb = {
                            openWeb(
                                this@ScheduleActivity,
                                ModuleCatalog.JXGL_COURSE,
                                "我的课表（网页版）",
                                true
                            )
                        },
                        onLogin = {
                            startActivity(Intent(this@ScheduleActivity, LoginActivity::class.java))
                        }
                    )
                }
            }
        }
        load()
    }

    private fun load() {
        state = ScheduleUiState.Loading
        selectedWeek = null
        lifecycleScope.launch {
            // 先按官方规则检查票据年龄，该换就换，再读课表。
            withContext(Dispatchers.IO) {
                com.zhchmmx.idutmaterial.data.SessionRefresher.ensure(this@ScheduleActivity)
            }
            var result = withContext(Dispatchers.IO) {
                ScheduleRepository.load()
            }
            // 票据只有 2 小时寿命：失效时先续一次期，成功了再读一次。
            if (result is ScheduleRepository.Result.NeedLogin) {
                val renewed = withContext(Dispatchers.IO) {
                    com.zhchmmx.idutmaterial.data.SessionRefresher.ensure(this@ScheduleActivity, force = true)
                }
                if (renewed) {
                    result = withContext(Dispatchers.IO) {
                        ScheduleRepository.load()
                    }
                }
            }
            state = when (result) {
                is ScheduleRepository.Result.Ok -> {
                    com.zhchmmx.idutmaterial.notification.ReminderScheduler
                        .updateSchedule(this@ScheduleActivity, result.schedule)
                    ScheduleUiState.Content(result.schedule)
                }

                is ScheduleRepository.Result.NeedLogin -> ScheduleUiState.Failure(
                    title = "需要重新登录",
                    detail = result.message,
                    needLogin = true
                )

                is ScheduleRepository.Result.Error -> {
                    ScheduleUiState.Failure(
                        title = "课表读取失败",
                        detail = result.message,
                        needLogin = false
                    )
                }
            }
        }
    }
}
