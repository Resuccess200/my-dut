package com.zhchmmx.idutmaterial.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ArrowBack
import androidx.compose.material.icons.outlined.CalendarMonth
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material.icons.outlined.Person
import androidx.compose.material.icons.outlined.Place
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.KeyboardArrowLeft
import androidx.compose.material.icons.outlined.KeyboardArrowRight
import androidx.compose.material.icons.outlined.OpenInNew
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.sp
import com.zhchmmx.idutmaterial.data.ScheduleRepository
import java.time.LocalDate
import kotlin.math.roundToInt

sealed interface ScheduleUiState {
    data object Loading : ScheduleUiState
    data class Content(val schedule: ScheduleRepository.Schedule) : ScheduleUiState
    data class Failure(
        val title: String,
        val detail: String,
        val needLogin: Boolean
    ) : ScheduleUiState
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ScheduleScreen(
    state: ScheduleUiState,
    selectedWeek: Int?,
    onBack: () -> Unit,
    onRetry: () -> Unit,
    onSelectWeek: (Int?) -> Unit,
    onOpenWeb: () -> Unit,
    onLogin: () -> Unit
) {
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("我的课表") },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.Outlined.ArrowBack, contentDescription = "返回")
                    }
                },
                actions = {
                    IconButton(onClick = onRetry) {
                        Icon(Icons.Outlined.Refresh, contentDescription = "刷新")
                    }
                    IconButton(onClick = onOpenWeb) {
                        Icon(Icons.Outlined.OpenInNew, contentDescription = "网页版")
                    }
                }
            )
        }
    ) { padding ->
        when (state) {
            ScheduleUiState.Loading -> LoadingState(Modifier.fillMaxSize().padding(padding))
            is ScheduleUiState.Failure -> FailureState(
                state = state,
                modifier = Modifier.fillMaxSize().padding(padding),
                onRetry = onRetry,
                onOpenWeb = onOpenWeb,
                onLogin = onLogin
            )

            is ScheduleUiState.Content -> ContentState(
                schedule = state.schedule,
                selectedWeek = selectedWeek,
                onSelectWeek = onSelectWeek,
                modifier = Modifier.fillMaxSize().padding(padding)
            )
        }
    }
}

@Composable
private fun LoadingState(modifier: Modifier) {
    Column(
        modifier = modifier.padding(32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        CircularProgressIndicator()
        Spacer(Modifier.height(18.dp))
        Text(
            text = "正在从教务系统读取课表…",
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.Medium
        )
        Spacer(Modifier.height(6.dp))
        Text(
            text = "首次加载可能需要几秒钟",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center
        )
    }
}

@Composable
private fun FailureState(
    state: ScheduleUiState.Failure,
    modifier: Modifier,
    onRetry: () -> Unit,
    onOpenWeb: () -> Unit,
    onLogin: () -> Unit
) {
    Column(
        modifier = modifier.padding(horizontal = 28.dp, vertical = 24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Icon(
            imageVector = Icons.Outlined.ErrorOutline,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.error,
            modifier = Modifier.size(48.dp)
        )
        Spacer(Modifier.height(14.dp))
        Text(
            text = state.title,
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.SemiBold,
            textAlign = TextAlign.Center
        )
        Spacer(Modifier.height(8.dp))
        Text(
            text = state.detail.ifBlank { "没有拿到可解析的课表数据" },
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
            maxLines = 6,
            overflow = TextOverflow.Ellipsis
        )
        Spacer(Modifier.height(20.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Button(onClick = onRetry) { Text("重试") }
            OutlinedButton(onClick = onOpenWeb) { Text("网页版") }
        }
        if (state.needLogin) {
            Spacer(Modifier.height(8.dp))
            TextButton(onClick = onLogin) { Text("去登录") }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ContentState(
    schedule: ScheduleRepository.Schedule,
    selectedWeek: Int?,
    onSelectWeek: (Int?) -> Unit,
    modifier: Modifier
) {
    val courses = schedule.courses
    val currentWeek = schedule.currentWeek?.takeIf { it in 1..30 }
    val maxWeek = listOfNotNull(
        courses
            .filter { !it.weeksAll }
            .flatMap { it.weeks }
            .maxOrNull(),
        currentWeek
    ).maxOrNull()?.coerceIn(1, 30) ?: 20
    val firstCourseWeek = courses
        .filter { !it.weeksAll }
        .flatMap { it.weeks }
        .minOrNull() ?: 1
    val defaultWeek = currentWeek ?: firstCourseWeek
    val activeWeek = (selectedWeek ?: defaultWeek).coerceIn(1, maxWeek)
    val isCurrentWeek = currentWeek == activeWeek
    val filtered = courses.filter { it.weeksAll || activeWeek in it.weeks }
    val courseCount = courses.map { it.name }.distinct().size
    val todayDate = remember { LocalDate.now() }
    val today = todayDate.dayOfWeek.value
    val weekStart = currentWeek?.let { current ->
        todayDate
            .minusDays((today - 1).toLong())
            .plusWeeks((activeWeek - current).toLong())
    }
    val maxPeriod = maxOf(
        12,
        schedule.timeSlots.maxOfOrNull { it.indexNo } ?: 0,
        filtered.maxOfOrNull { it.endUnit } ?: 0
    )
    var selectedCourse by remember { mutableStateOf<ScheduleRepository.Course?>(null) }
    var showWeekPicker by rememberSaveable { mutableStateOf(false) }

    BoxWithConstraints(modifier = modifier) {
        val timeWidth = 42.dp
        val dayWidth = ((maxWidth - timeWidth - 16.dp) / 7).coerceAtLeast(37.dp)
        val rowHeight = 56.dp
        val gridHeight = rowHeight * maxPeriod
        val scroll = rememberScrollState()

        Column(Modifier.fillMaxSize()) {
            ScheduleHeader(
                schedule = schedule,
                activeWeek = activeWeek,
                currentWeek = currentWeek,
                courseCount = courseCount,
                maxWeek = maxWeek,
                onSelectWeek = onSelectWeek,
                onOpenWeekPicker = { showWeekPicker = true }
            )
            HorizontalDivider(
                color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f)
            )
            Column(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .weekSwipe(
                        enabled = maxWeek > 1,
                        key = activeWeek,
                        onSwipeLeft = {
                            if (activeWeek < maxWeek) onSelectWeek(activeWeek + 1)
                        },
                        onSwipeRight = {
                            if (activeWeek > 1) onSelectWeek(activeWeek - 1)
                        }
                    )
            ) {
                DayHeader(
                    timeWidth = timeWidth,
                    dayWidth = dayWidth,
                    today = today,
                    highlightToday = isCurrentWeek,
                    weekStart = weekStart
                )
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .verticalScroll(scroll)
                ) {
                    if (filtered.isEmpty()) {
                        Text(
                            text = if (courses.isEmpty()) "这一学期暂时没有排课" else "这周没有课",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            textAlign = TextAlign.Center,
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(top = 14.dp, bottom = 4.dp)
                        )
                    }
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 8.dp)
                            .height(gridHeight)
                    ) {
                        TimeAxis(
                            timeSlots = schedule.timeSlots,
                            maxPeriod = maxPeriod,
                            rowHeight = rowHeight,
                            width = timeWidth
                        )
                        for (day in 1..7) {
                            DayColumn(
                                day = day,
                                dayWidth = dayWidth,
                                rowHeight = rowHeight,
                                maxPeriod = maxPeriod,
                                courses = filtered.filter { it.weekday == day },
                                highlightToday = isCurrentWeek && today == day,
                                onCourseClick = { selectedCourse = it }
                            )
                        }
                    }
                    Text(
                        text = "数据来自综合教学管理系统，本页只读展示；以教务系统网页版为准。",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 20.dp, vertical = 20.dp)
                    )
                }
            }
        }
    }

    if (showWeekPicker) {
        WeekPickerDialog(
            maxWeek = maxWeek,
            activeWeek = activeWeek,
            currentWeek = currentWeek,
            onSelect = {
                onSelectWeek(it)
                showWeekPicker = false
            },
            onDismiss = { showWeekPicker = false }
        )
    }

    selectedCourse?.let { course ->
        CourseDetailSheet(
            course = course,
            schedule = schedule,
            onDismiss = { selectedCourse = null }
        )
    }
}

@Composable
private fun WeekPickerDialog(
    maxWeek: Int,
    activeWeek: Int,
    currentWeek: Int?,
    onSelect: (Int) -> Unit,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("跳转到周次") },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 330.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                (1..maxWeek).chunked(5).forEach { row ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        row.forEach { week ->
                            FilterChip(
                                selected = week == activeWeek,
                                onClick = { onSelect(week) },
                                label = {
                                    Text(
                                        text = if (week == currentWeek) "$week 本周" else "$week",
                                        maxLines = 1
                                    )
                                },
                                modifier = Modifier.weight(1f)
                            )
                        }
                        repeat(5 - row.size) {
                            Spacer(Modifier.weight(1f))
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text("取消") }
        }
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun CourseDetailSheet(
    course: ScheduleRepository.Course,
    schedule: ScheduleRepository.Schedule,
    onDismiss: () -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val startSlot = schedule.timeSlots.firstOrNull { it.indexNo == course.startUnit }
    val endSlot = schedule.timeSlots.firstOrNull { it.indexNo == course.endUnit }
    val clockText = if (startSlot != null && endSlot != null) {
        "${startSlot.start} - ${endSlot.end}"
    } else {
        "未提供"
    }
    val weekCount = if (course.weeksAll) null else course.weeks.size

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(start = 24.dp, end = 24.dp, bottom = 32.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    modifier = Modifier
                        .size(44.dp)
                        .clip(RoundedCornerShape(14.dp))
                        .background(courseColor(course.name)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Outlined.CalendarMonth,
                        contentDescription = null,
                        tint = Color(0xFF23313F)
                    )
                }
                Spacer(Modifier.width(14.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = course.name,
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = "${dayName(course.weekday)} · 第 ${course.startUnit}-${course.endUnit} 节",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                IconButton(onClick = onDismiss) {
                    Icon(Icons.Outlined.Close, contentDescription = "关闭")
                }
            }

            Spacer(Modifier.height(20.dp))
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f))
            Spacer(Modifier.height(8.dp))

            DetailRow(
                icon = Icons.Outlined.Schedule,
                label = "上课时间",
                value = clockText
            )
            DetailRow(
                icon = Icons.Outlined.CalendarMonth,
                label = "周次",
                value = buildString {
                    append(course.weeksText())
                    if (weekCount != null && weekCount > 0) {
                        append(" · 共 ").append(weekCount).append(" 周")
                    }
                }
            )
            DetailRow(
                icon = Icons.Outlined.Place,
                label = "教室",
                value = course.room?.takeIf { it.isNotBlank() } ?: "未安排"
            )
            DetailRow(
                icon = Icons.Outlined.Person,
                label = "教师",
                value = course.teachers?.takeIf { it.isNotBlank() } ?: "未安排"
            )
            DetailRow(
                icon = Icons.Outlined.CalendarMonth,
                label = "学期",
                value = schedule.semesterName ?: "本学期"
            )

            Spacer(Modifier.height(8.dp))
            Text(
                text = "课程详情来自教务系统课表，课程代码、学分等信息以网页版为准。",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
private fun DetailRow(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    value: String
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.primary,
            modifier = Modifier.size(20.dp)
        )
        Spacer(Modifier.width(12.dp))
        Text(
            text = label,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.width(64.dp)
        )
        Text(
            text = value,
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = FontWeight.Medium
        )
    }
}

@Composable
private fun ScheduleHeader(
    schedule: ScheduleRepository.Schedule,
    activeWeek: Int,
    currentWeek: Int?,
    courseCount: Int,
    maxWeek: Int,
    onSelectWeek: (Int?) -> Unit,
    onOpenWeekPicker: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 10.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = schedule.semesterName ?: "本学期课表",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    text = "$courseCount 门课程 · 共 $maxWeek 周",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            if (currentWeek != null && activeWeek != currentWeek) {
                TextButton(onClick = { onSelectWeek(currentWeek) }) {
                    Text("回到本周")
                }
            }
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(
                onClick = { onSelectWeek(activeWeek - 1) },
                enabled = activeWeek > 1
            ) {
                Icon(Icons.Outlined.KeyboardArrowLeft, contentDescription = "上一周")
            }
            Column(
                modifier = Modifier
                    .weight(1f)
                    .clip(RoundedCornerShape(14.dp))
                    .clickable(onClick = onOpenWeekPicker)
                    .padding(vertical = 4.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = "第 $activeWeek 周",
                        style = MaterialTheme.typography.headlineSmall,
                        fontWeight = FontWeight.Bold
                    )
                    Spacer(Modifier.width(2.dp))
                    Icon(
                        imageVector = Icons.Outlined.ExpandMore,
                        contentDescription = "选择周次",
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(20.dp)
                    )
                }
                if (currentWeek == activeWeek) {
                    Text(
                        text = "本周",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.primary
                    )
                }
            }
            IconButton(
                onClick = { onSelectWeek(activeWeek + 1) },
                enabled = activeWeek < maxWeek
            ) {
                Icon(Icons.Outlined.KeyboardArrowRight, contentDescription = "下一周")
            }
        }
    }
}

@Composable
private fun DayHeader(
    timeWidth: Dp,
    dayWidth: Dp,
    today: Int,
    highlightToday: Boolean,
    weekStart: LocalDate?
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 8.dp)
    ) {
        Spacer(Modifier.width(timeWidth))
        for (day in 1..7) {
            val isToday = highlightToday && today == day
            val date = weekStart?.plusDays((day - 1).toLong())
            Column(
                modifier = Modifier
                    .width(dayWidth)
                    .padding(vertical = 5.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Text(
                    text = dayName(day),
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = if (isToday) {
                        MaterialTheme.colorScheme.primary
                    } else {
                        MaterialTheme.colorScheme.onSurface
                    }
                )
                if (date != null) {
                    Text(
                        text = "${date.monthValue}/${date.dayOfMonth}",
                        fontSize = 9.sp,
                        color = if (isToday) {
                            MaterialTheme.colorScheme.primary
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        }
                    )
                } else if (isToday) {
                    Text(
                        text = "今天",
                        fontSize = 9.sp,
                        color = MaterialTheme.colorScheme.primary
                    )
                }
            }
        }
    }
}

@Composable
private fun TimeAxis(
    timeSlots: List<ScheduleRepository.TimeSlot>,
    maxPeriod: Int,
    rowHeight: Dp,
    width: Dp
) {
    Box(
        modifier = Modifier
            .width(width)
            .height(rowHeight * maxPeriod)
    ) {
        for (period in 1..maxPeriod) {
            val slot = timeSlots.firstOrNull { it.indexNo == period }
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(rowHeight)
                    .offset(y = rowHeight * (period - 1)),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center
            ) {
                Text(
                    text = "$period",
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                if (slot != null) {
                    Text(
                        text = slot.start,
                        fontSize = 8.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f)
                    )
                }
            }
        }
    }
}

@Composable
private fun DayColumn(
    day: Int,
    dayWidth: Dp,
    rowHeight: Dp,
    maxPeriod: Int,
    courses: List<ScheduleRepository.Course>,
    highlightToday: Boolean,
    onCourseClick: (ScheduleRepository.Course) -> Unit
) {
    val background = if (highlightToday) {
        MaterialTheme.colorScheme.primary.copy(alpha = 0.06f)
    } else {
        Color.Transparent
    }
    Box(
        modifier = Modifier
            .width(dayWidth)
            .height(rowHeight * maxPeriod)
            .background(background)
            .drawBehind {
                val stroke = 0.6.dp.toPx()
                val step = rowHeight.toPx()
                val lineColor = Color(0xFFB8C2CC).copy(alpha = 0.22f)
                for (i in 0..maxPeriod) {
                    val y = i * step
                    drawLine(
                        color = lineColor,
                        start = Offset(0f, y),
                        end = Offset(size.width, y),
                        strokeWidth = stroke
                    )
                }
            }
    ) {
        for (course in courses) {
            val start = course.startUnit.coerceIn(1, maxPeriod)
            val end = course.endUnit.coerceIn(start, maxPeriod)
            val blockHeight = (rowHeight * (end - start + 1) - 4.dp).coerceAtLeast(28.dp)
            val courseColor = courseColor(course.name)
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 2.dp)
                    .offset(y = rowHeight * (start - 1) + 2.dp)
                    .height(blockHeight)
                    .clip(RoundedCornerShape(9.dp))
                    .background(courseColor)
                    .clickable { onCourseClick(course) }
                    .padding(horizontal = 4.dp, vertical = 3.dp)
            ) {
                Column {
                    Text(
                        text = course.name,
                        fontSize = 10.sp,
                        lineHeight = 12.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = Color(0xFF23313F),
                        maxLines = if (blockHeight < 44.dp) 2 else 3,
                        overflow = TextOverflow.Ellipsis
                    )
                    val subtitle = course.room?.takeIf { it.isNotBlank() }
                        ?: course.teachers?.takeIf { it.isNotBlank() }
                    if (!subtitle.isNullOrBlank() && blockHeight >= 40.dp) {
                        Text(
                            text = subtitle,
                            fontSize = 8.sp,
                            lineHeight = 10.sp,
                            color = Color(0xFF4A5B6B),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
        }
    }
}

private fun Modifier.weekSwipe(
    enabled: Boolean,
    key: Any?,
    onSwipeLeft: () -> Unit,
    onSwipeRight: () -> Unit
): Modifier {
    if (!enabled) return this
    return pointerInput(enabled, key) {
        var total = 0f
        detectHorizontalDragGestures(
            onDragStart = { total = 0f },
            onHorizontalDrag = { _, dragAmount ->
                total += dragAmount
            },
            onDragEnd = {
                val threshold = 56.dp.toPx()
                if (total <= -threshold) onSwipeLeft()
                else if (total >= threshold) onSwipeRight()
                total = 0f
            },
            onDragCancel = { total = 0f }
        )
    }
}

private val COURSE_COLORS = listOf(
    Color(0xFFDCEBFF),
    Color(0xFFFFE4D7),
    Color(0xFFE1F3D7),
    Color(0xFFFBE1F0),
    Color(0xFFFFF0C7),
    Color(0xFFE5E0FF),
    Color(0xFFD8F1EF),
    Color(0xFFF2E8D8)
)

private fun courseColor(name: String): Color {
    val index = (name.hashCode() and Int.MAX_VALUE) % COURSE_COLORS.size
    return COURSE_COLORS[index]
}

private fun dayName(day: Int): String = when (day) {
    1 -> "周一"
    2 -> "周二"
    3 -> "周三"
    4 -> "周四"
    5 -> "周五"
    6 -> "周六"
    else -> "周日"
}
