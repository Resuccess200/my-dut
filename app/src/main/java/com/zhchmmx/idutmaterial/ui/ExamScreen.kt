package com.zhchmmx.idutmaterial.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ArrowBack
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.OpenInNew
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
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.zhchmmx.idutmaterial.data.ExamData
import com.zhchmmx.idutmaterial.data.ExamRecord

sealed interface ExamUiState {
    data object Loading : ExamUiState
    data class Content(val data: ExamData) : ExamUiState
    data class Failure(
        val title: String,
        val detail: String,
        val needLogin: Boolean
    ) : ExamUiState
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ExamScreen(
    state: ExamUiState,
    onBack: () -> Unit,
    onRefresh: () -> Unit,
    onOpenWeb: () -> Unit,
    onLogin: () -> Unit
) {
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("考试安排") },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.Outlined.ArrowBack, contentDescription = "返回")
                    }
                },
                actions = {
                    IconButton(onClick = onRefresh) {
                        Icon(Icons.Outlined.Refresh, contentDescription = "刷新")
                    }
                    TextButton(onClick = onOpenWeb) {
                        Icon(Icons.Outlined.OpenInNew, contentDescription = null)
                        Spacer(Modifier.width(4.dp))
                        Text("网页版")
                    }
                }
            )
        }
    ) { padding ->
        when (state) {
            ExamUiState.Loading -> LoadingExam(Modifier.fillMaxSize().padding(padding))
            is ExamUiState.Failure -> FailureExam(
                state = state,
                modifier = Modifier.fillMaxSize().padding(padding),
                onRefresh = onRefresh,
                onOpenWeb = onOpenWeb,
                onLogin = onLogin
            )

            is ExamUiState.Content -> ExamContent(
                data = state.data,
                modifier = Modifier.fillMaxSize().padding(padding),
                onOpenWeb = onOpenWeb
            )
        }
    }
}

@Composable
private fun LoadingExam(modifier: Modifier) {
    Column(
        modifier = modifier.padding(32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        CircularProgressIndicator()
        Spacer(Modifier.height(18.dp))
        Text("正在读取考试安排…", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Medium)
        Spacer(Modifier.height(6.dp))
        Text(
            "从教务系统加载，首次可能需要几秒钟",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center
        )
    }
}

@Composable
private fun FailureExam(
    state: ExamUiState.Failure,
    modifier: Modifier,
    onRefresh: () -> Unit,
    onOpenWeb: () -> Unit,
    onLogin: () -> Unit
) {
    Column(
        modifier = modifier.padding(horizontal = 28.dp, vertical = 24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Icon(
            Icons.Outlined.ErrorOutline,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.error
        )
        Spacer(Modifier.height(14.dp))
        Text(state.title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
        Spacer(Modifier.height(8.dp))
        Text(
            state.detail,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center
        )
        Spacer(Modifier.height(22.dp))
        if (state.needLogin) {
            Button(onClick = onLogin) { Text("重新登录") }
            Spacer(Modifier.height(10.dp))
        }
        OutlinedButton(onClick = onRefresh) { Text("重新加载") }
        Spacer(Modifier.height(10.dp))
        TextButton(onClick = onOpenWeb) { Text("打开网页版") }
    }
}

@Composable
private fun ExamContent(
    data: ExamData,
    modifier: Modifier,
    onOpenWeb: () -> Unit
) {
    LazyColumn(
        modifier = modifier,
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        item {
            Card(
                shape = RoundedCornerShape(20.dp),
                colors = CardDefaults.cardColors(
                    containerColor = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.62f)
                )
            ) {
                Column(Modifier.fillMaxWidth().padding(18.dp)) {
                    Text("考试安排", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                    Spacer(Modifier.height(6.dp))
                    Text(
                        if (data.records.isEmpty()) "本学期没有考试安排"
                        else "${data.records.size} 场考试 · ${data.semesterName}",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }

        if (data.records.isEmpty()) {
            item {
                Column(
                    modifier = Modifier.fillMaxWidth().padding(vertical = 34.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Text("暂无考试", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                    Spacer(Modifier.height(6.dp))
                    Text(
                        "教务系统没有返回本学期的考试安排。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center
                    )
                    Spacer(Modifier.height(16.dp))
                    OutlinedButton(onClick = onOpenWeb) { Text("打开网页版") }
                }
            }
        } else {
            items(data.records) { record -> ExamCard(record) }
        }
        item { Spacer(Modifier.height(10.dp)) }
    }
}

@Composable
private fun ExamCard(record: ExamRecord) {
    Card(
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainerLow
        )
    ) {
        Column(Modifier.fillMaxWidth().padding(16.dp)) {
            Row(verticalAlignment = Alignment.Top) {
                Column(Modifier.weight(1f)) {
                    Text(
                        record.courseName,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                    if (!record.courseCode.isNullOrBlank()) {
                        Spacer(Modifier.height(2.dp))
                        Text(
                            "课程代码 ${record.courseCode}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
                if (!record.status.isNullOrBlank()) {
                    StatusPill(record.status)
                }
            }
            Spacer(Modifier.height(10.dp))
            Text(
                record.examTime,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.primary
            )
            Spacer(Modifier.height(5.dp))
            val where = listOfNotNull(
                record.place.takeIf { it.isNotBlank() },
                record.seat?.takeIf { it.isNotBlank() }?.let { "座位 $it" }
            ).joinToString(" · ")
            Text(
                where.ifBlank { "地点待定" },
                style = MaterialTheme.typography.bodyMedium
            )
            val meta = listOfNotNull(
                record.type?.takeIf { it.isNotBlank() },
                record.remark?.takeIf { it.isNotBlank() }
            ).joinToString(" · ")
            if (meta.isNotBlank()) {
                Spacer(Modifier.height(4.dp))
                Text(
                    meta,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

@Composable
private fun StatusPill(status: String) {
    val isAlert = status.contains("取消") || status.contains("延期")
    Surface(
        shape = RoundedCornerShape(50),
        color = if (isAlert) {
            MaterialTheme.colorScheme.errorContainer
        } else {
            MaterialTheme.colorScheme.secondaryContainer
        }
    ) {
        Text(
            status,
            modifier = Modifier.padding(horizontal = 9.dp, vertical = 4.dp),
            style = MaterialTheme.typography.labelSmall,
            color = if (isAlert) {
                MaterialTheme.colorScheme.onErrorContainer
            } else {
                MaterialTheme.colorScheme.onSecondaryContainer
            }
        )
    }
}
