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
import com.zhchmmx.idutmaterial.data.SchoolAppRepository
import com.zhchmmx.idutmaterial.data.SessionRefresher
import com.zhchmmx.idutmaterial.data.SportsPlatform
import com.zhchmmx.idutmaterial.ui.GradeScreen
import com.zhchmmx.idutmaterial.ui.GradeUiState
import com.zhchmmx.idutmaterial.ui.theme.IdutTheme
import com.zhchmmx.idutmaterial.web.AcademicKind
import com.zhchmmx.idutmaterial.web.AcademicLoadResult
import com.zhchmmx.idutmaterial.web.AcademicWebReader
import com.zhchmmx.idutmaterial.web.WebActivity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/**
 * 原生成绩页：用当前教务登录态从培养方案读取已修课程，再渲染成 Material 列表。
 * 右上角保留网页版入口，页面识别失败时也不会没有退路。
 */
class GradeActivity : ComponentActivity() {

    private var state by mutableStateOf<GradeUiState>(GradeUiState.Loading)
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
                    GradeScreen(
                        state = state,
                        onBack = { finish() },
                        onRefresh = { load() },
                        onOpenWeb = {
                            openOfficialGrade()
                        },
                        onLogin = {
                            startActivity(Intent(this@GradeActivity, LoginActivity::class.java))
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
        state = GradeUiState.Loading
        loadJob = lifecycleScope.launch {
            // 先按官方规则检查票据年龄，该换就换。
            withContext(Dispatchers.IO) { SessionRefresher.ensure(this@GradeActivity) }
            if (isFinishing || isDestroyed) return@launch
            reader = AcademicWebReader(
                activity = this@GradeActivity,
                kind = AcademicKind.GRADE,
            onResult = { result ->
                reader = null
                state = when (result) {
                    is AcademicLoadResult.Grade -> GradeUiState.Content(result.data)
                    is AcademicLoadResult.NeedLogin -> {
                        // 票据过期时先续一次期，成功就不打扰用户。
                        if (!autoRetried) {
                            autoRetried = true
                            lifecycleScope.launch {
                                val renewed = withContext(Dispatchers.IO) {
                                    SessionRefresher.ensure(this@GradeActivity, force = true)
                                }
                                if (renewed) load()
                                else state = GradeUiState.Failure(
                                    title = "需要重新登录",
                                    detail = result.message,
                                    needLogin = true
                                )
                            }
                        }
                        GradeUiState.Failure(
                            title = "正在恢复登录态…",
                            detail = "正在重新连接教务系统",
                            needLogin = false
                        )
                    }
                    is AcademicLoadResult.Error -> {
                        openOfficialGrade(auto = true, message = result.message)
                        GradeUiState.Loading
                    }
                    is AcademicLoadResult.Exam -> GradeUiState.Failure(
                        title = "成绩读取失败",
                        detail = "页面返回的数据类型不正确，请重试。",
                        needLogin = false
                    )
                }
            }
            ).also { it.start() }
        }
    }

    /**
     * 培养方案接口拿不到时，按原版 iDUT 的服务端应用列表找到「成绩查询」入口，
     * 再用 websso/proxy 规则带着登录态打开，避免回退到更新不及时的旧成绩页。
     */
    private fun openOfficialGrade(auto: Boolean = false, message: String? = null) {
        reader?.cancel()
        reader = null
        state = GradeUiState.Loading
        lifecycleScope.launch {
            val entry = withTimeoutOrNull(30_000L) {
                SchoolAppRepository.resolve(
                    context = this@GradeActivity,
                    keywords = listOf("成绩查询", "成绩"),
                    cacheKey = "grade_query",
                    force = true
                )
            }
            if (entry == null) {
                state = GradeUiState.Failure(
                    title = "成绩暂时没读到",
                    detail = message ?: "原版成绩入口暂时没有打开，请稍后重试。",
                    needLogin = !AuthManager.isLoggedIn(this@GradeActivity)
                )
                return@launch
            }
            val url = SportsPlatform.officialUrl(
                raw = entry.url,
                type = entry.type,
                verify = AuthManager.verify(this@GradeActivity)
            )
            AuthManager.injectSession(this@GradeActivity)
            startActivity(
                Intent(this@GradeActivity, WebActivity::class.java).apply {
                    putExtra(WebActivity.EXTRA_URL, url)
                    putExtra(WebActivity.EXTRA_TITLE, "成绩查询")
                    putExtra(WebActivity.EXTRA_DESKTOP, false)
                }
            )
            if (auto) finish()
        }
    }
}
