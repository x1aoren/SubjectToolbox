package cn.stb.feature.timetable

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.clickable
import androidx.compose.foundation.shape.CircleShape
import cn.stb.core.designsystem.Spacing
import cn.stb.core.designsystem.cardBorderColor
import cn.stb.core.designsystem.cardContainerColor
import cn.stb.core.designsystem.cardElevation
import cn.stb.core.designsystem.pageGutter
import cn.stb.core.model.AppGraph
import cn.stb.core.model.SchedulePeriod
import cn.stb.core.model.SubjectId
import cn.stb.core.model.TimetableCourse
import cn.stb.core.model.TimetableSheet
import cn.stb.core.model.TimetableSnapshot
import cn.stb.core.model.ToolIcon
import cn.stb.core.model.ToolId
import cn.stb.core.model.ToolSpec
import cn.stb.core.model.clockText
import cn.stb.core.model.weekdayLabelOf
import cn.stb.core.model.weekdayShortOf
import cn.stb.core.registry.ToolHost
import cn.stb.core.registry.ToolProvider
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * 「课程表」工具：放在通用栏。
 *
 * 打开时向云端要一次全量数据（本班课表 + 全部班级课表 + 作息段），
 * 所以切换班级、切换星期都是本地渲染，不再发请求。当前这节课会整行高亮并在顶部做摘要。
 */
class TimetableToolProvider : ToolProvider {
    override val spec = ToolSpec(
        id = ToolId("other.timetable"),
        subjectId = SubjectId("other"),
        title = "课程表",
        summary = "本班作息与课程 · 可看其他班级",
        glyph = "表",
        icon = ToolIcon.CALENDAR,
        keywords = listOf("课程表", "课表", "作息表", "时间表", "第几节", "上课", "下课"),
    )

    @Composable
    override fun Content(host: ToolHost) {
        TimetableScreen(onBack = host::close)
    }
}

private sealed interface TimetableUiState {
    data object Loading : TimetableUiState
    data class Ready(val snapshot: TimetableSnapshot) : TimetableUiState
    data class Failed(val message: String) : TimetableUiState
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TimetableScreen(onBack: () -> Unit) {
    val scope = rememberCoroutineScope()
    var state by remember { mutableStateOf<TimetableUiState>(TimetableUiState.Loading) }
    var refreshing by remember { mutableStateOf(false) }
    // null = 还没选过，跟本班走；空串是合法的选择（全局默认课表），不能用空串表示「未选择」
    var selectedGroupId by rememberSaveable { mutableStateOf<String?>(null) }
    // 0 = 跟随今天，1–7 = 用户选的星期
    var weekdayOverride by rememberSaveable { mutableStateOf(0) }

    // 服务端时间 + 本地流逝：不额外请求，也能在跨节时自动换高亮
    var nowMillis by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) {
        while (true) {
            nowMillis = System.currentTimeMillis()
            delay(15_000)
        }
    }

    fun load(force: Boolean) {
        scope.launch {
            refreshing = true
            AppGraph.cloud.loadTimetable(force = force).fold(
                onSuccess = { snapshot ->
                    state = TimetableUiState.Ready(snapshot)
                    if (selectedGroupId == null) selectedGroupId = snapshot.myGroupId
                },
                onFailure = { error ->
                    val current = state
                    if (current !is TimetableUiState.Ready) {
                        state = TimetableUiState.Failed(error.message ?: "课程表加载失败")
                    }
                },
            )
            refreshing = false
        }
    }

    LaunchedEffect(Unit) { load(force = false) }

    val snapshot = (state as? TimetableUiState.Ready)?.snapshot
    val position = snapshot?.let { clockAt(it, nowMillis) }
    val today = position?.first ?: 1
    val nowMinute = position?.second ?: 0
    val viewingWeekday = if (weekdayOverride == 0) today else weekdayOverride

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text("课程表")
                        Text(
                            text = when {
                                snapshot == null -> "正在获取云端作息表…"
                                else -> "${snapshot.weekdayLabel} ${clockText(nowMinute)} · " +
                                    snapshot.myGroupName.ifBlank { "未分组" }
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "返回")
                    }
                },
                actions = {
                    IconButton(onClick = { load(force = true) }, enabled = !refreshing) {
                        if (refreshing) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(18.dp),
                                strokeWidth = 2.dp,
                            )
                        } else {
                            Icon(Icons.Filled.Refresh, contentDescription = "刷新")
                        }
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.background,
                ),
            )
        },
    ) { padding ->
        Box(modifier = Modifier.fillMaxSize().padding(padding)) {
            when (val current = state) {
                TimetableUiState.Loading -> LoadingView()
                is TimetableUiState.Failed -> FailedView(current.message) { load(force = true) }
                is TimetableUiState.Ready -> TimetableBody(
                    snapshot = current.snapshot,
                    selectedGroupId = selectedGroupId ?: current.snapshot.myGroupId,
                    onSelectGroup = { selectedGroupId = it },
                    todayWeekday = today,
                    weekdayOverride = weekdayOverride,
                    onSelectWeekday = { weekdayOverride = it },
                    nowMinute = nowMinute,
                )
            }
        }
    }
}

@Composable
private fun LoadingView() {
    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            CircularProgressIndicator()
            Spacer(Modifier.height(Spacing.Md))
            Text(
                "正在获取云端作息表…",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun FailedView(message: String, onRetry: () -> Unit) {
    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(message, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.height(Spacing.Sm))
            TextButton(onClick = onRetry) { Text("重试") }
        }
    }
}

@Composable
private fun TimetableBody(
    snapshot: TimetableSnapshot,
    selectedGroupId: String,
    onSelectGroup: (String) -> Unit,
    todayWeekday: Int,
    weekdayOverride: Int,
    onSelectWeekday: (Int) -> Unit,
    nowMinute: Int,
) {
    val sheet = snapshot.sheets.firstOrNull { it.groupId == selectedGroupId }
    val viewingWeekday = if (weekdayOverride == 0) todayWeekday else weekdayOverride
    val gutter = pageGutter()

    if (snapshot.sheets.isEmpty()) {
        NoClassState()
        return
    }

    Column(modifier = Modifier.fillMaxSize()) {
        if (sheet != null) {
            SummaryCard(
                snapshot = snapshot,
                sheet = sheet,
                weekday = todayWeekday,
                nowMinute = nowMinute,
                modifier = Modifier.padding(horizontal = gutter, vertical = Spacing.Sm),
            )
        }

        GroupPicker(
            snapshot = snapshot,
            selectedGroupId = sheet?.groupId.orEmpty(),
            onSelect = onSelectGroup,
        )

        if (sheet == null) {
            UnassignedState(modifier = Modifier.weight(1f).fillMaxWidth())
            return@Column
        }

        WeekdayPicker(
            todayWeekday = todayWeekday,
            selected = viewingWeekday,
            onSelect = { onSelectWeekday(it) },
            onBackToToday = { onSelectWeekday(0) },
            followingToday = weekdayOverride == 0,
        )

        val periods = snapshot.periods.filter { it.appliesTo(viewingWeekday) }
        // 换星期 / 换班级时回到顶部，否则列表会停在上一次的位置
        val listState = rememberLazyListState()
        LaunchedEffect(viewingWeekday, sheet.groupId) { listState.scrollToItem(0) }
        if (periods.isEmpty()) {
            EmptyDay(weekday = viewingWeekday)
        } else {
            LazyColumn(
                state = listState,
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(
                    start = gutter,
                    end = gutter,
                    top = Spacing.Sm,
                    bottom = Spacing.Xl,
                ),
                verticalArrangement = Arrangement.spacedBy(Spacing.Sm),
            ) {
                items(periods, key = { it.id }) { period ->
                    val isNow = viewingWeekday == todayWeekday && period.startsAt(nowMinute)
                    val course = if (period.isClass) {
                        snapshot.course(sheet.courseIdAt(viewingWeekday, period.id))
                    } else {
                        null
                    }
                    if (period.isClass) {
                        CourseRow(
                            period = period,
                            course = course,
                            active = isNow,
                            remainingMinutes = (period.endMinute - nowMinute).coerceAtLeast(0),
                            showRemaining = isNow,
                        )
                    } else {
                        BreakRow(period = period, active = isNow)
                    }
                }
            }
        }
    }
}

/** 顶部摘要：正在上什么课，剩多久；课间 / 没课时给出相同时段的信息。 */
@Composable
private fun SummaryCard(
    snapshot: TimetableSnapshot,
    sheet: TimetableSheet,
    weekday: Int,
    nowMinute: Int,
    modifier: Modifier = Modifier,
) {
    val period = snapshot.periods.firstOrNull { it.appliesTo(weekday) && it.startsAt(nowMinute) }
    val course = period?.let { snapshot.course(sheet.courseIdAt(weekday, it.id)) }
    val next = snapshot.periods.firstOrNull { it.appliesTo(weekday) && it.startMinute > nowMinute }

    val accent = MaterialTheme.colorScheme.primary
    val title: String
    val detail: String
    when {
        period == null -> {
            title = "现在没有课"
            detail = next?.let { "下一段：${it.name} ${it.rangeLabel}" } ?: "今天是${weekdayLabelOf(weekday)}，没有更多安排"
        }
        period.isClass && course != null -> {
            title = course.name
            detail = "${period.name} ${period.rangeLabel} · 还剩 ${(period.endMinute - nowMinute).coerceAtLeast(0)} 分钟"
        }
        period.isClass -> {
            title = "${period.name} · 未安排课程"
            detail = period.rangeLabel
        }
        else -> {
            title = period.name
            detail = "${period.rangeLabel} · 还剩 ${(period.endMinute - nowMinute).coerceAtLeast(0)} 分钟上课"
        }
    }

    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        color = if (period?.isClass == true && course != null) {
            MaterialTheme.colorScheme.primaryContainer
        } else {
            cardContainerColor()
        },
        border = androidx.compose.foundation.BorderStroke(1.dp, cardBorderColor()),
        shadowElevation = cardElevation(),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = Spacing.Lg, vertical = Spacing.Md),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "${weekdayLabelOf(weekday)} · ${clockText(nowMinute)}",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(
                    text = title,
                    style = MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = if (period?.isClass == true && course != null) {
                        MaterialTheme.colorScheme.onPrimaryContainer
                    } else {
                        MaterialTheme.colorScheme.onSurface
                    },
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = detail,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            if (period?.isClass == true) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .background(accent.copy(alpha = 0.12f), CircleShape)
                        .padding(horizontal = Spacing.Md, vertical = Spacing.Xs),
                ) {
                    Box(
                        modifier = Modifier
                            .size(6.dp)
                            .background(accent, CircleShape),
                    )
                    Spacer(Modifier.width(Spacing.Xs))
                    Text(
                        text = "正在上课",
                        style = MaterialTheme.typography.labelMedium,
                        color = accent,
                    )
                }
            } else if (period != null) {
                Text(
                    text = "课间",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

/** 班级选择：本班在最前，其余班级按名称排列。 */
@Composable
private fun GroupPicker(
    snapshot: TimetableSnapshot,
    selectedGroupId: String,
    onSelect: (String) -> Unit,
) {
    val mine = snapshot.sheets.firstOrNull { it.groupId == snapshot.myGroupId }
    val others = snapshot.sheets.filter { it.groupId != snapshot.myGroupId }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = pageGutter()),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = "查看班级",
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.width(Spacing.Sm))
        LazyRow(horizontalArrangement = Arrangement.spacedBy(Spacing.Sm)) {
            if (mine != null) {
                item(key = mine.groupId) {
                    GroupChip(
                        label = mine.name.ifBlank { "本班" },
                        badge = "本班",
                        selected = selectedGroupId == mine.groupId,
                        onClick = { onSelect(mine.groupId) },
                    )
                }
            }
            items(others, key = { it.groupId }) { sheet ->
                GroupChip(
                    label = sheet.name.ifBlank { "未命名班级" },
                    badge = null,
                    selected = selectedGroupId == sheet.groupId,
                    onClick = { onSelect(sheet.groupId) },
                )
            }
        }
    }
}

@Composable
private fun GroupChip(
    label: String,
    badge: String?,
    selected: Boolean,
    onClick: () -> Unit,
) {
    val container = if (selected) MaterialTheme.colorScheme.primary else cardContainerColor()
    val content = if (selected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface
    Surface(
        shape = CircleShape,
        color = container,
        border = if (selected) null else androidx.compose.foundation.BorderStroke(1.dp, cardBorderColor()),
        modifier = Modifier.clickable(onClick = onClick),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = Spacing.Md, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelLarge,
                color = content,
                maxLines = 1,
            )
            if (badge != null) {
                Spacer(Modifier.width(Spacing.Xs))
                Text(
                    text = badge,
                    style = MaterialTheme.typography.labelSmall,
                    color = if (selected) content.copy(alpha = 0.85f) else MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

/** 星期条：默认跟随今天，「今天」带一个小圆点；右侧可以点回今天。 */
@Composable
private fun WeekdayPicker(
    todayWeekday: Int,
    selected: Int,
    onSelect: (Int) -> Unit,
    onBackToToday: () -> Unit,
    followingToday: Boolean,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = pageGutter(), vertical = Spacing.Xs),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        (1..7).forEach { day ->
            val isSelected = day == selected
            val isToday = day == todayWeekday
            Surface(
                shape = RoundedCornerShape(10.dp),
                color = when {
                    isSelected -> MaterialTheme.colorScheme.primaryContainer
                    else -> Color.Transparent
                },
                modifier = Modifier
                    .padding(end = Spacing.Xs)
                    .clickable { onSelect(day) },
            ) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    modifier = Modifier.padding(horizontal = Spacing.Md, vertical = 6.dp),
                ) {
                    Text(
                        text = weekdayShortOf(day),
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Normal,
                        color = if (isSelected) {
                            MaterialTheme.colorScheme.onPrimaryContainer
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        },
                    )
                    Box(
                        modifier = Modifier
                            .padding(top = 2.dp)
                            .size(4.dp)
                            .background(
                                if (isToday) MaterialTheme.colorScheme.primary else Color.Transparent,
                                CircleShape,
                            ),
                    )
                }
            }
        }
        Spacer(Modifier.weight(1f))
        if (!followingToday) {
            TextButton(onClick = onBackToToday) { Text("回到今天") }
        }
    }
}

/** 一行课程：左边时间段，右边课程名；当前这节课整行高亮 + 「进行中」。 */
@Composable
private fun CourseRow(
    period: SchedulePeriod,
    course: TimetableCourse?,
    active: Boolean,
    remainingMinutes: Int,
    showRemaining: Boolean,
) {
    val border = if (active) MaterialTheme.colorScheme.primary else cardBorderColor()
    val container = if (active) {
        MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f)
    } else {
        cardContainerColor()
    }
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = container,
        border = androidx.compose.foundation.BorderStroke(if (active) 1.5.dp else 1.dp, border),
        shadowElevation = if (active) 0.dp else cardElevation(),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = Spacing.Lg, vertical = Spacing.Md),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(modifier = Modifier.widthIn(min = 104.dp)) {
                Text(
                    text = period.name,
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.Medium,
                    color = if (active) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                )
                Text(
                    text = period.rangeLabel,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            Box(
                modifier = Modifier
                    .padding(horizontal = Spacing.Md)
                    .width(3.dp)
                    .height(30.dp)
                    .background(
                        course?.let { toneColor(it.tone) } ?: MaterialTheme.colorScheme.outlineVariant,
                        RoundedCornerShape(2.dp),
                    ),
            )

            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = course?.name ?: "未安排",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = if (course != null) FontWeight.SemiBold else FontWeight.Normal,
                    color = if (course != null) {
                        MaterialTheme.colorScheme.onSurface
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    },
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (active && showRemaining) {
                    Text(
                        text = "还剩 $remainingMinutes 分钟",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.primary,
                    )
                }
            }

            if (active) {
                Text(
                    text = "现在",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onPrimary,
                    modifier = Modifier
                        .background(MaterialTheme.colorScheme.primary, CircleShape)
                        .padding(horizontal = Spacing.Sm, vertical = 2.dp),
                )
            }
        }
    }
}

/** 课间 / 午休：细一行，不占课程格。 */
@Composable
private fun BreakRow(period: SchedulePeriod, active: Boolean) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = Spacing.Sm, vertical = 2.dp)
            .border(
                width = if (active) 1.dp else 0.dp,
                color = if (active) MaterialTheme.colorScheme.primary.copy(alpha = 0.5f) else Color.Transparent,
                shape = RoundedCornerShape(10.dp),
            )
            .padding(horizontal = Spacing.Md, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = period.name,
            style = MaterialTheme.typography.labelMedium,
            color = if (active) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.width(Spacing.Sm))
        Text(
            text = period.rangeLabel,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.weight(1f))
        if (active) {
            Text(
                text = "课间",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.primary,
            )
        }
    }
}

@Composable
private fun UnassignedState(modifier: Modifier = Modifier) {
    Box(modifier = modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(
                "本机还没有归入班级",
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurface,
            )
            Spacer(Modifier.height(Spacing.Xs))
            Text(
                "请老师把设备加入班级分组；也可以先在上面选一个班级看看他们的课表",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun NoClassState() {
    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(
                "还没有班级课表",
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurface,
            )
            Spacer(Modifier.height(Spacing.Xs))
            Text(
                "课表按班级保存，等老师在后台给班级排好课就能看到了",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun EmptyDay(weekday: Int) {
    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Text(
            text = "${weekdayLabelOf(weekday)}没有安排课程",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

/** 按课程色系给出左边那条色带；未知色调退回中性灰。 */
@Composable
private fun toneColor(tone: String): Color = when (tone) {
    "blue" -> Color(0xFF3B6FB0)
    "violet" -> Color(0xFF6B4A8F)
    "green" -> Color(0xFF2E7D6F)
    "amber" -> Color(0xFFB0761F)
    "red" -> Color(0xFFB3453A)
    else -> MaterialTheme.colorScheme.outline
}

/**
 * 服务端给的「那一刻」加上本地流逝的时间。
 *
 * 平板时钟即使和学校服务器差几分钟也没关系：以服务端时间为基准，
 * 只用 elapsedRealtime 推进行内偏移，跨节时高亮会自然滑动到下一条。
 */
private fun clockAt(snapshot: TimetableSnapshot, nowMillis: Long): Pair<Int, Int> {
    val elapsedMinutes = ((nowMillis - snapshot.loadedAtMillis) / 60_000L).toInt().coerceAtLeast(0)
    var minute = snapshot.minuteOfDay + elapsedMinutes
    var day = snapshot.weekday
    while (minute >= 1440) {
        minute -= 1440
        day = if (day >= 7) 1 else day + 1
    }
    return day to minute
}
