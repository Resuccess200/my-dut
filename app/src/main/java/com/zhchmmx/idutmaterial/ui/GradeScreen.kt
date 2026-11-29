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
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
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
import androidx.compose.ui.unit.sp
import com.zhchmmx.idutmaterial.data.GradeCourse
import com.zhchmmx.idutmaterial.data.GradeData
import com.zhchmmx.idutmaterial.data.gradePointForScore
import java.util.Locale

sealed interface GradeUiState {
    data object Loading : GradeUiState
    data class Content(val data: GradeData) : GradeUiState
    data class Failure(
        val title: String,
        val detail: String,
        val needLogin: Boolean
    ) : GradeUiState
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun GradeScreen(
    state: GradeUiState,
    onBack: () -> Unit,
    onRefresh: () -> Unit,
    onOpenWeb: () -> Unit,
    onLogin: () -> Unit
) {
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("成绩查询") },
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
            GradeUiState.Loading -> LoadingGrade(Modifier.fillMaxSize().padding(padding))
            is GradeUiState.Failure -> FailureGrade(
                state = state,
                modifier = Modifier.fillMaxSize().padding(padding),
                onRefresh = onRefresh,
                onOpenWeb = onOpenWeb,
                onLogin = onLogin
            )

            is GradeUiState.Content -> GradeContent(
                data = state.data,
                modifier = Modifier.fillMaxSize().padding(padding),
                onOpenWeb = onOpenWeb
            )
        }
    }
}

@Composable
private fun LoadingGrade(modifier: Modifier) {
    Column(
        modifier = modifier.padding(32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        CircularProgressIndicator()
        Spacer(Modifier.height(18.dp))
        Text("正在读取成绩…", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Medium)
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
private fun FailureGrade(
    state: GradeUiState.Failure,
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
private fun GradeContent(
    data: GradeData,
    modifier: Modifier,
    onOpenWeb: () -> Unit
) {
    val courses = data.courses
    val groups = courses.groupBy { it.semester }
    val numeric = courses.mapNotNull { course ->
        val credit = course.credit?.toDoubleOrNull()
        val score = course.score?.toDoubleOrNull()
        if (credit != null && credit > 0 && score != null) {
            credit to score
        } else {
            null
        }
    }
    val totalCredits = numeric.sumOf { it.first }
    val weightedAverage = if (totalCredits > 0) {
        numeric.sumOf { it.first * it.second } / totalCredits
    } else {
        null
    }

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
                    Text("成绩单", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                    Spacer(Modifier.height(6.dp))
                    Text(
                        if (courses.isEmpty()) "暂无可显示的成绩"
                        else "${courses.size} 门课程 · ${data.semesters.size} 个学期",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(Modifier.height(4.dp))
                    Text(
                        "数据来自培养方案",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    if (totalCredits > 0) {
                        Spacer(Modifier.height(14.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Stat("总学分", formatNumber(totalCredits))
                            if (weightedAverage != null) {
                                Stat("加权平均", String.format(Locale.CHINA, "%.1f", weightedAverage))
                            }
                            val averageGpa = data.gpa
                            if (averageGpa != null) {
                                Stat("平均绩点", String.format(Locale.CHINA, "%.2f", averageGpa))
                            }
                        }
                    }
                    if (courses.isNotEmpty()) {
                        Spacer(Modifier.height(8.dp))
                        Text(
                            "绩点按大工 5.0 制计算，等级制课程不计入。",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        }

        if (courses.isEmpty()) {
            item {
                EmptyGrade(
                    title = "暂无成绩",
                    detail = "教务系统暂时没有返回成绩，可能是本学期成绩还没公布。",
                    onOpenWeb = onOpenWeb
                )
            }
        } else {
            groups.forEach { (semester, semesterCourses) ->
                item(key = "header-$semester") {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(top = 10.dp, start = 4.dp, end = 4.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            semester,
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.weight(1f)
                        )
                        Text(
                            "${semesterCourses.size} 门",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Spacer(Modifier.height(4.dp))
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
                }
                items(semesterCourses) { course ->
                    GradeCard(course)
                }
            }
        }
        item { Spacer(Modifier.height(10.dp)) }
    }
}

@Composable
private fun Stat(label: String, value: String) {
    Column {
        Text(label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(value, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
    }
}

@Composable
private fun GradeCard(course: GradeCourse) {
    val score = course.score ?: "—"
    val shownGpa = course.gpa?.takeIf { it.isNotBlank() }
        ?: gradePointForScore(course.score)?.let { String.format(Locale.CHINA, "%.1f", it) }
    Card(
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainerLow
        )
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(16.dp),
            verticalAlignment = Alignment.Top
        ) {
            Column(Modifier.weight(1f)) {
                Text(
                    course.name,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                if (!course.code.isNullOrBlank()) {
                    Spacer(Modifier.height(3.dp))
                    Text(
                        "课程代码 ${course.code}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                val meta = listOfNotNull(
                    course.credit?.takeIf { it.isNotBlank() }?.let { "$it 学分" },
                    course.type?.takeIf { it.isNotBlank() }
                ).joinToString(" · ")
                if (meta.isNotBlank()) {
                    Spacer(Modifier.height(5.dp))
                    Text(
                        meta,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
            Spacer(Modifier.width(14.dp))
            Column(horizontalAlignment = Alignment.End) {
                Text(
                    score,
                    style = if (score.length > 4) MaterialTheme.typography.titleMedium else MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.primary
                )
                if (!shownGpa.isNullOrBlank()) {
                    Spacer(Modifier.height(3.dp))
                    Text(
                        "绩点 $shownGpa",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
    }
}

@Composable
private fun EmptyGrade(title: String, detail: String, onOpenWeb: () -> Unit) {
    Column(
        modifier = Modifier.fillMaxWidth().padding(vertical = 34.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
        Spacer(Modifier.height(6.dp))
        Text(
            detail,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center
        )
        Spacer(Modifier.height(16.dp))
        OutlinedButton(onClick = onOpenWeb) { Text("打开网页版") }
    }
}

private fun formatNumber(value: Double): String {
    return if (value == value.toLong().toDouble()) value.toLong().toString()
    else String.format(Locale.CHINA, "%.1f", value)
}
