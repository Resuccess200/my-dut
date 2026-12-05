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
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import com.zhchmmx.idutmaterial.data.AuthManager
import com.zhchmmx.idutmaterial.data.ModuleCatalog
import com.zhchmmx.idutmaterial.data.SessionRefresher
import com.zhchmmx.idutmaterial.ui.ExamScreen
import com.zhchmmx.idutmaterial.ui.ExamUiState
import com.zhchmmx.idutmaterial.ui.theme.IdutTheme
import com.zhchmmx.idutmaterial.web.AcademicKind
import com.zhchmmx.idutmaterial.web.AcademicLoadResult
import com.zhchmmx.idutmaterial.web.AcademicWebReader

/**
 * 原生考试安排页：读取官方考试页面，按考试卡片展示时间、考场和座位。
 * 右上角可随时切到网页版。
 */
class ExamActivity : ComponentActivity() {

    private var state by mutableStateOf<ExamUiState>(ExamUiState.Loading)
    private var reader: AcademicWebReader? = null
    private var resumedOnce = false
    private var autoRetried = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            IdutTheme {
                Surface(
                    modifier = Modifier.fillMaxSize(),
                    color = MaterialTheme.colorScheme.background
                ) {
                    ExamScreen(
                        state = state,
                        onBack = { finish() },
                        onRefresh = { load() },
                        onOpenWeb = {
                            AuthManager.injectSession(this@ExamActivity)
                            openWeb(
                                this@ExamActivity,
                                ModuleCatalog.EXAM_URL,
                                "考试安排（网页版）",
                                true
                            )
                        },
                        onLogin = {
                            startActivity(Intent(this@ExamActivity, LoginActivity::class.java))
                        }
                    )
                }
            }
        }
        load()
    }

    override fun onResume() {
        super.onResume()
        if (resumedOnce && reader == null) load()
        resumedOnce = true
    }

    override fun onDestroy() {
        loadJob?.cancel()
        reader?.cancel()
        reader = null
        super.onDestroy()
    }

    private var loadJob: Job? = null

    private fun load() {
        loadJob?.cancel()
        reader?.cancel()
        reader = null
        autoRetried = false
        // 缓存优先：有上次的考试安排就直接展示，网络刷新成功后静默覆盖。
        val cached = com.zhchmmx.idutmaterial.data.ExamCache.load(this)
        state = if (cached != null) ExamUiState.Content(cached) else ExamUiState.Loading
        loadJob = lifecycleScope.launch {
            // 先按官方规则检查票据年龄，该换就换。
            withContext(Dispatchers.IO) { SessionRefresher.ensure(this@ExamActivity) }
            if (isFinishing || isDestroyed) return@launch
            reader = AcademicWebReader(
                activity = this@ExamActivity,
                kind = AcademicKind.EXAM,
            onResult = { result ->
                reader = null
                state = when (result) {
                    is AcademicLoadResult.Exam -> {
                        com.zhchmmx.idutmaterial.data.ExamCache.save(this@ExamActivity, result.data)
                        com.zhchmmx.idutmaterial.notification.ReminderScheduler
                            .updateExam(this@ExamActivity, result.data)
                        ExamUiState.Content(result.data)
                    }
                    is AcademicLoadResult.NeedLogin -> {
                        // 票据过期时先续一次期，成功就不打扰用户。
                        if (!autoRetried) {
                            autoRetried = true
                            lifecycleScope.launch {
                                val renewed = withContext(Dispatchers.IO) {
                                    SessionRefresher.ensure(this@ExamActivity, force = true)
                                }
                                if (renewed) load()
                                else if (cached == null) {
                                    state = ExamUiState.Failure(
                                        title = "需要重新登录",
                                        detail = result.message,
                                        needLogin = true
                                    )
                                }
                            }
                        }
                        if (cached != null) {
                            ExamUiState.Content(cached)
                        } else {
                            ExamUiState.Failure(
                                title = "正在恢复登录态…",
                                detail = "正在重新连接教务系统",
                                needLogin = false
                            )
                        }
                    }
                    is AcademicLoadResult.Error -> {
                        if (cached != null) {
                            ExamUiState.Content(cached)
                        } else {
                            ExamUiState.Failure(
                                title = "考试安排读取失败",
                                detail = result.message,
                                needLogin = false
                            )
                        }
                    }
                    is AcademicLoadResult.Grade -> {
                        if (cached != null) {
                            ExamUiState.Content(cached)
                        } else {
                            ExamUiState.Failure(
                                title = "考试安排读取失败",
                                detail = "页面返回的数据类型不正确，请重试。",
                                needLogin = false
                            )
                        }
                    }
                }
            }
                ).also { it.start() }
        }
    }
}
