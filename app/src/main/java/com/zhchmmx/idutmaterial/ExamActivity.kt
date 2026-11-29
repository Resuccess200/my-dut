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
import com.zhchmmx.idutmaterial.data.AuthManager
import com.zhchmmx.idutmaterial.data.ModuleCatalog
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
        reader?.cancel()
        reader = null
        super.onDestroy()
    }

    private fun load() {
        reader?.cancel()
        reader = null
        state = ExamUiState.Loading
        reader = AcademicWebReader(
            activity = this,
            kind = AcademicKind.EXAM,
            onResult = { result ->
                reader = null
                state = when (result) {
                    is AcademicLoadResult.Exam -> {
                        com.zhchmmx.idutmaterial.notification.ReminderScheduler
                            .updateExam(this@ExamActivity, result.data)
                        ExamUiState.Content(result.data)
                    }
                    is AcademicLoadResult.NeedLogin -> ExamUiState.Failure(
                        title = "需要重新登录",
                        detail = result.message,
                        needLogin = true
                    )
                    is AcademicLoadResult.Error -> ExamUiState.Failure(
                        title = "考试安排读取失败",
                        detail = result.message,
                        needLogin = false
                    )
                    is AcademicLoadResult.Grade -> ExamUiState.Failure(
                        title = "考试安排读取失败",
                        detail = "页面返回的数据类型不正确，请重试。",
                        needLogin = false
                    )
                }
            }
        ).also { it.start() }
    }
}
