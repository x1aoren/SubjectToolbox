package cn.stb.feature.math

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlin.math.roundToInt

/* ------------------------------------------------------------------
 * 作图面板：工具、点列表、动点滑块
 * ---------------------------------------------------------------- */

/** 精确取点对话框里的候选曲线：跟着函数列表编号走，如 f2。 */
internal data class PointCurve(val fn: PlotFn, val label: String)

/**
 * 作图面板。
 *
 * 与编辑面板同处一个位置，由顶部子页签切换。点列表只负责展示与操作，
 * 点的增删、吸附、解析都在 [MathScreen] 与 [PlotPoints] 里完成。
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun PointPanel(
    tool: PointTool,
    onToolChange: (PointTool) -> Unit,
    points: List<GraphPoint>,
    resolved: List<ResolvedPoint>,
    curves: List<PointCurve>,
    curveLabels: Map<Int, String>,
    selectedId: Int,
    playingIds: Set<Int>,
    coordinateSpan: Double,
    params: Map<String, Double>,
    yMin: Double,
    yMax: Double,
    hint: String?,
    /** 已连好的折线（模型）与解析结果（坐标），两者一一对应。 */
    segments: List<GraphSegment>,
    resolvedSegments: List<ResolvedSegment>,
    selectedSegmentId: Int,
    linkingIds: List<Int>,
    /** 全部函数，用来在「由点定函数」里显示已有的跟随关系。 */
    functions: List<PlotFn>,
    /** 跟随型函数画不出来的原因，键是函数 id。 */
    linkProblems: Map<Int, LinkedCurve>,
    onSelect: (Int) -> Unit,
    onToggleVisible: (Int) -> Unit,
    onDelete: (Int) -> Unit,
    onSlider: (Int, Double) -> Unit,
    onRange: (Int, Double, Double, Double) -> Unit,
    onToggleTangent: (Int) -> Unit,
    onTogglePlay: (Int) -> Unit,
    onPrecisePoint: (Int, Double, Double) -> Unit,
    onSelectSegment: (Int) -> Unit,
    onDeleteSegment: (Int) -> Unit,
    onUndoLinkPoint: () -> Unit,
    onFinishLinking: () -> Unit,
    onCreateLinked: (LinkKind, List<Int>) -> Unit,
    onUnlink: (Int) -> Unit,
    onShowFunction: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    var rangePointId by rememberSaveable { mutableIntStateOf(0) }
    var preciseOpen by rememberSaveable { mutableStateOf(false) }
    // 「由点定函数」里勾选的点，按勾选顺序给系数用
    var pickedIds by rememberSaveable { mutableStateOf(listOf<Int>()) }
    var linkKindName by rememberSaveable { mutableStateOf(LinkKind.LINE.name) }
    var linkError by remember { mutableStateOf<String?>(null) }

    val resolvedById = remember(resolved) { resolved.associateBy { it.id } }
    val functionsById = remember(curves) { curves.associate { it.fn.id to it.fn } }
    val linkKind = runCatching { LinkKind.valueOf(linkKindName) }.getOrDefault(LinkKind.LINE)

    // 点被删掉后，勾选里的僵尸 id 一并清掉
    LaunchedEffect(points) {
        val alive = pickedIds.filter { id -> points.any { it.id == id } }
        if (alive != pickedIds) pickedIds = alive
    }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 12.dp, vertical = 6.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = "作图工具",
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.weight(1f))
            Text(
                text = "${points.size}/$MAX_POINTS",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }

        Spacer(Modifier.height(4.dp))

        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            ToolChip(
                tool = PointTool.SELECT,
                label = "拖动",
                description = "移动画布，或直接拖动已有点",
                selected = tool == PointTool.SELECT,
                onClick = { onToolChange(PointTool.SELECT) },
            )
            ToolChip(
                tool = PointTool.POINT,
                label = "描点",
                description = "点一下图像加一个点，靠近曲线与交点会自动吸附",
                selected = tool == PointTool.POINT,
                onClick = { onToolChange(PointTool.POINT) },
            )
            ToolChip(
                tool = PointTool.INTERSECTION,
                label = "交点",
                description = "点两条曲线的交叉处，标出交点",
                selected = tool == PointTool.INTERSECTION,
                onClick = { onToolChange(PointTool.INTERSECTION) },
            )
            ToolChip(
                tool = PointTool.SEGMENT,
                label = "连线",
                description = "依次点已有点把它们连成折线，点同一个点或空白处结束",
                selected = tool == PointTool.SEGMENT,
                onClick = { onToolChange(PointTool.SEGMENT) },
            )
        }

        // 连线进行中：把「还差几步」说清楚，并给一个撤销
        if (linkingIds.isNotEmpty()) {
            Spacer(Modifier.height(6.dp))
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(10.dp),
                color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.5f),
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = "已选 ${linkingIds.size} 个点" + when {
                            linkingIds.size == 1 -> "，再点一个点"
                            else -> "，继续点或点空白处结束"
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onPrimaryContainer,
                        modifier = Modifier.weight(1f),
                    )
                    TextButton(
                        onClick = onUndoLinkPoint,
                        contentPadding = PaddingValues(horizontal = 6.dp, vertical = 0.dp),
                        modifier = Modifier.height(24.dp),
                    ) {
                        Text("撤销", style = MaterialTheme.typography.labelSmall)
                    }
                    if (linkingIds.size >= 2) {
                        TextButton(
                            onClick = onFinishLinking,
                            contentPadding = PaddingValues(horizontal = 6.dp, vertical = 0.dp),
                            modifier = Modifier.height(24.dp),
                        ) {
                            Text("结束", style = MaterialTheme.typography.labelSmall)
                        }
                    }
                }
            }
        }

        if (hint != null) {
            Spacer(Modifier.height(6.dp))
            Text(
                text = hint,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.tertiary,
            )
        }

        Spacer(Modifier.height(10.dp))

        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = "点列表",
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.weight(1f))
            Text(
                text = if (segments.isEmpty()) "" else "线条 ${segments.size}/$MAX_SEGMENTS",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }

        Spacer(Modifier.height(4.dp))

        if (points.isEmpty()) {
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(14.dp),
                color = MaterialTheme.colorScheme.surface,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
            ) {
                Text(
                    text = "选「描点」，点一下图像就能加点；靠近交点、曲线或网格刻度会自动吸附上去。" +
                        "有两个点之后，用「连线」把它们连起来，或用「由点定函数」让它变成一条直线。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(14.dp),
                )
            }
        } else {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                points.forEach { point ->
                    val item = resolvedById[point.id]
                    PointRow(
                        point = point,
                        item = item,
                        curveLabels = curveLabels,
                        coordinateSpan = coordinateSpan,
                        selected = point.id == selectedId,
                        playing = point.id in playingIds,
                        linking = point.id in linkingIds,
                        onSelect = { onSelect(point.id) },
                        onToggleVisible = { onToggleVisible(point.id) },
                        onTogglePlay = { onTogglePlay(point.id) },
                        onDelete = { onDelete(point.id) },
                    )
                    if (point.id == selectedId) {
                        PointDetailCard(
                            point = point,
                            item = item,
                            curve = functionsById[point.curveId],
                            playing = point.id in playingIds,
                            onSlider = { value -> onSlider(point.id, value) },
                            onOpenRange = { rangePointId = point.id },
                            onToggleTangent = { onToggleTangent(point.id) },
                            onTogglePlay = { onTogglePlay(point.id) },
                        )
                    }
                }
            }
        }

        if (segments.isNotEmpty()) {
            Spacer(Modifier.height(10.dp))
            Text(
                text = "连线段",
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(4.dp))
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                segments.forEach { segment ->
                    val resolvedSegment = resolvedSegments.firstOrNull { it.id == segment.id }
                    SegmentRow(
                        segment = segment,
                        resolvedSegment = resolvedSegment,
                        pointLabels = segment.pointIds.map { id ->
                            points.firstOrNull { it.id == id }?.label ?: "?"
                        },
                        selected = segment.id == selectedSegmentId,
                        onSelect = { onSelectSegment(segment.id) },
                        onDelete = { onDeleteSegment(segment.id) },
                    )
                }
            }
        }

        // 由点定函数只在「连线」工具下出现：它和连线是同一件事的两种用法（连成线 / 连成曲线），
        // 摆在其他工具下只会占地方，学生也不会在这里找它
        if (tool == PointTool.SEGMENT) {
            Spacer(Modifier.height(10.dp))
            Text(
                text = "由点定函数",
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(2.dp))
            Text(
                text = "选好点再生成：两点定一条直线，三点定一条抛物线。之后拖动这些点，曲线和表达式都跟着变。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(6.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                LinkKind.entries.forEach { kind ->
                    FilterChip(
                        selected = kind == linkKind,
                        onClick = {
                            linkKindName = kind.name
                            linkError = null
                        },
                        label = { Text(kind.label, style = MaterialTheme.typography.labelMedium) },
                    )
                }
            }
            Spacer(Modifier.height(6.dp))
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                points.forEach { point ->
                    val order = pickedIds.indexOf(point.id)
                    FilterChip(
                        selected = order >= 0,
                        onClick = {
                            linkError = null
                            pickedIds = if (order >= 0) {
                                pickedIds - point.id
                            } else {
                                // 超过这个类型需要的点数时，从最早选的那个挤出去
                                val next = pickedIds + point.id
                                if (next.size > linkKind.pointCount) next.drop(next.size - linkKind.pointCount) else next
                            }
                        },
                        label = {
                            Text(
                                // 标上序号：抛物线的系数依赖点的顺序，看不到顺序就没法解释结果
                                text = if (order >= 0) "${order + 1}·${point.label}" else point.label,
                                style = MaterialTheme.typography.labelMedium.copy(
                                    fontFamily = FontFamily.Monospace,
                                ),
                            )
                        },
                    )
                }
            }
            if (linkError != null) {
                Spacer(Modifier.height(4.dp))
                Text(
                    text = linkError!!,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                )
            }
            Spacer(Modifier.height(6.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(
                    onClick = {
                        val picked = pickedIds.distinct()
                        if (picked.size != linkKind.pointCount) {
                            linkError = "「${linkKind.label}」需要${linkKind.requirement}，现在选了 ${picked.size} 个"
                        } else {
                            onCreateLinked(linkKind, picked)
                            pickedIds = emptyList()
                        }
                    },
                    enabled = points.size >= linkKind.pointCount,
                    modifier = Modifier.weight(1f).height(34.dp),
                    shape = RoundedCornerShape(10.dp),
                ) {
                    Text(
                        text = "生成${linkKind.label}",
                        style = MaterialTheme.typography.labelLarge,
                    )
                }
                OutlinedButton(
                    onClick = { pickedIds = emptyList(); linkError = null },
                    enabled = pickedIds.isNotEmpty(),
                    modifier = Modifier.height(34.dp),
                    shape = RoundedCornerShape(10.dp),
                ) {
                    Text("清空", style = MaterialTheme.typography.labelLarge)
                }
            }

            // 已有的跟随关系：一眼看出哪条曲线被哪几个点拴着，也能就地解除
            val linkedFns = functions.filter { it.link != null }
            if (linkedFns.isNotEmpty()) {
                Spacer(Modifier.height(8.dp))
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    linkedFns.forEach { fn ->
                        val index = functions.indexOfFirst { it.id == fn.id }
                        val problem = linkProblems[fn.id]?.problem
                        Surface(
                            onClick = { onShowFunction(fn.id) },
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(10.dp),
                            color = MaterialTheme.colorScheme.surface,
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                        ) {
                            Row(
                                modifier = Modifier.padding(start = 8.dp, end = 4.dp, top = 2.dp, bottom = 2.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Box(
                                    Modifier
                                        .size(9.dp)
                                        .clip(CircleShape)
                                        .background(Color(fn.colorArgb)),
                                )
                                Spacer(Modifier.width(6.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = "${fnLabel(index, fn.mode).substringBefore("(")} · " +
                                            (fn.link?.kind?.label ?: "") +
                                            "（${fn.link?.pointIds?.size ?: 0} 点）",
                                        style = MaterialTheme.typography.bodySmall.copy(
                                            fontFamily = FontFamily.Monospace,
                                        ),
                                        color = MaterialTheme.colorScheme.onSurface,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    if (problem != null) {
                                        Text(
                                            text = problem,
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.error,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    }
                                }
                                TextButton(
                                    onClick = { onUnlink(fn.id) },
                                    contentPadding = PaddingValues(horizontal = 6.dp, vertical = 0.dp),
                                    modifier = Modifier.height(26.dp),
                                ) {
                                    Text("解除", style = MaterialTheme.typography.labelSmall)
                                }
                            }
                        }
                    }
                }
            }
        }

        // 精确取点只在「描点」工具下出现：它是描点的精确版（输入 x 而不是点画布），
        // 摆在拖动/交点/连线下都只是噪音
        if (tool == PointTool.POINT) {
            Spacer(Modifier.height(10.dp))

            OutlinedButton(
                onClick = { preciseOpen = true },
                enabled = curves.isNotEmpty(),
                modifier = Modifier.fillMaxWidth().height(34.dp),
                shape = RoundedCornerShape(10.dp),
            ) {
                Text("精确取点", style = MaterialTheme.typography.labelLarge)
            }

            Spacer(Modifier.height(10.dp))
        }
    }

    val rangePoint = points.firstOrNull { it.id == rangePointId }
    if (rangePoint != null) {
        PointRangeDialog(
            point = rangePoint,
            onDismiss = { rangePointId = 0 },
            onConfirm = { min, max, step ->
                rangePointId = 0
                onRange(rangePoint.id, min, max, step)
            },
        )
    }

    if (preciseOpen) {
        PrecisePointDialog(
            curves = curves,
            params = params,
            yMin = yMin,
            yMax = yMax,
            onDismiss = { preciseOpen = false },
            onConfirm = { curveId, x, y ->
                preciseOpen = false
                onPrecisePoint(curveId, x, y)
            },
        )
    }
}

/* ------------------------------------------------------------------
 * 工具按钮与点列表
 * ---------------------------------------------------------------- */

@Composable
private fun ToolChip(
    tool: PointTool,
    label: String,
    description: String,
    selected: Boolean,
    onClick: () -> Unit,
) {
    FilterChip(
        selected = selected,
        onClick = onClick,
        leadingIcon = { ToolGlyph(tool = tool) },
        label = {
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium,
            )
        },
        modifier = Modifier.semantics { contentDescription = description },
    )
}

/**
 * 三个工具的图标，照着几何画板的意象自己画：
 * 拖动是四向箭头，描点是圆点加刻度圈，交点是两条交叉线加中心点。
 */
@Composable
private fun ToolGlyph(tool: PointTool, modifier: Modifier = Modifier) {
    val color = LocalContentColor.current
    val surface = MaterialTheme.colorScheme.surfaceVariant
    Canvas(modifier = modifier.size(18.dp)) {
        val stroke = 1.5.dp.toPx()
        val cx = size.width / 2f
        val cy = size.height / 2f
        when (tool) {
            PointTool.SELECT -> {
                val arm = size.minDimension / 2f - 2.2.dp.toPx()
                val tick = 2.4.dp.toPx()
                drawLine(color, Offset(cx - arm, cy), Offset(cx + arm, cy), stroke, cap = StrokeCap.Round)
                drawLine(color, Offset(cx, cy - arm), Offset(cx, cy + arm), stroke, cap = StrokeCap.Round)
                // 四端的箭头
                drawLine(color, Offset(cx - arm, cy), Offset(cx - arm + tick, cy - tick), stroke, cap = StrokeCap.Round)
                drawLine(color, Offset(cx - arm, cy), Offset(cx - arm + tick, cy + tick), stroke, cap = StrokeCap.Round)
                drawLine(color, Offset(cx + arm, cy), Offset(cx + arm - tick, cy - tick), stroke, cap = StrokeCap.Round)
                drawLine(color, Offset(cx + arm, cy), Offset(cx + arm - tick, cy + tick), stroke, cap = StrokeCap.Round)
                drawLine(color, Offset(cx, cy - arm), Offset(cx - tick, cy - arm + tick), stroke, cap = StrokeCap.Round)
                drawLine(color, Offset(cx, cy - arm), Offset(cx + tick, cy - arm + tick), stroke, cap = StrokeCap.Round)
                drawLine(color, Offset(cx, cy + arm), Offset(cx - tick, cy + arm - tick), stroke, cap = StrokeCap.Round)
                drawLine(color, Offset(cx, cy + arm), Offset(cx + tick, cy + arm - tick), stroke, cap = StrokeCap.Round)
            }

            PointTool.POINT -> {
                drawCircle(
                    color = color.copy(alpha = 0.55f),
                    radius = 6.2.dp.toPx(),
                    center = Offset(cx, cy),
                    style = Stroke(width = stroke),
                )
                drawCircle(color = color, radius = 2.2.dp.toPx(), center = Offset(cx, cy))
                // 口径刻度：上下左右各一小段
                drawLine(color, Offset(cx - 8.4.dp.toPx(), cy), Offset(cx - 5.4.dp.toPx(), cy), stroke)
                drawLine(color, Offset(cx + 5.4.dp.toPx(), cy), Offset(cx + 8.4.dp.toPx(), cy), stroke)
                drawLine(color, Offset(cx, cy - 8.4.dp.toPx()), Offset(cx, cy - 5.4.dp.toPx()), stroke)
                drawLine(color, Offset(cx, cy + 5.4.dp.toPx()), Offset(cx, cy + 8.4.dp.toPx()), stroke)
            }

            PointTool.INTERSECTION -> {
                val inset = 2.6.dp.toPx()
                drawLine(
                    color = color,
                    start = Offset(inset, inset),
                    end = Offset(size.width - inset, size.height - inset),
                    strokeWidth = stroke,
                    cap = StrokeCap.Round,
                )
                drawLine(
                    color = color,
                    start = Offset(size.width - inset, inset),
                    end = Offset(inset, size.height - inset),
                    strokeWidth = stroke,
                    cap = StrokeCap.Round,
                )
                // 中心点用底色挖一圈，交叉处更清楚
                drawCircle(surface, radius = 3.8.dp.toPx(), center = Offset(cx, cy))
                drawCircle(color, radius = 2.2.dp.toPx(), center = Offset(cx, cy))
            }

            PointTool.SEGMENT -> {
                // 三个点连成折线：左下 → 右上 → 右下，末端点实心强调
                val r = 2.1.dp.toPx()
                val a = Offset(size.width * 0.16f, size.height * 0.82f)
                val b = Offset(size.width * 0.5f, size.height * 0.24f)
                val c = Offset(size.width * 0.86f, size.height * 0.78f)
                drawLine(color, a, b, stroke, cap = StrokeCap.Round)
                drawLine(color, b, c, stroke, cap = StrokeCap.Round)
                drawCircle(surface, radius = r + 1.2.dp.toPx(), center = a)
                drawCircle(surface, radius = r + 1.2.dp.toPx(), center = b)
                drawCircle(surface, radius = r + 1.2.dp.toPx(), center = c)
                drawCircle(color, radius = r, center = a)
                drawCircle(color, radius = r, center = b)
                drawCircle(color, radius = r, center = c)
            }
        }
    }
}

/**
 * 一条连线：颜色点 + 端点标签 + 解析后的状态 + 删除。
 *
 * 点一下选中（画布上会加粗显示），这样能确认自己要删的是哪一条。
 */
@Composable
private fun SegmentRow(
    segment: GraphSegment,
    resolvedSegment: ResolvedSegment?,
    pointLabels: List<String>,
    selected: Boolean,
    onSelect: () -> Unit,
    onDelete: () -> Unit,
) {
    val color = MaterialTheme.colorScheme.onSurfaceVariant
    val label = pointLabels.joinToString("—")
    val note = when {
        !segment.visible -> "已隐藏"
        resolvedSegment == null -> "端点不足"
        !resolvedSegment.drawable -> "端点不足"
        resolvedSegment.problem != null -> resolvedSegment.problem
        else -> if (segment.closed) "闭合折线" else "${pointLabels.size} 个端点"
    }
    Surface(
        onClick = onSelect,
        shape = RoundedCornerShape(12.dp),
        color = if (selected) {
            MaterialTheme.colorScheme.primary.copy(alpha = 0.10f)
        } else {
            MaterialTheme.colorScheme.surface
        },
        border = BorderStroke(
            1.dp,
            if (selected) {
                MaterialTheme.colorScheme.primary.copy(alpha = 0.45f)
            } else {
                MaterialTheme.colorScheme.outlineVariant
            },
        ),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            modifier = Modifier.padding(start = 10.dp, end = 4.dp, top = 2.dp, bottom = 2.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = label.ifBlank { "—" },
                    style = MaterialTheme.typography.bodyMedium.copy(fontFamily = FontFamily.Monospace),
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = note,
                    style = MaterialTheme.typography.bodySmall,
                    color = if (resolvedSegment?.drawable == true) {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f)
                    },
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            IconButton(onClick = onDelete, modifier = Modifier.size(28.dp)) {
                Icon(
                    Icons.Filled.Delete,
                    contentDescription = "删除连线 $label",
                    modifier = Modifier.size(15.dp),
                    tint = color,
                )
            }
        }
    }
}

/** 一行点：颜色点（点一下切换显隐）+ 标签 + 坐标 + 类型说明 + 删除。 */
@Composable
private fun PointRow(
    point: GraphPoint,
    item: ResolvedPoint?,
    curveLabels: Map<Int, String>,
    coordinateSpan: Double,
    selected: Boolean,
    playing: Boolean,
    /** 正在连的线是否已经把这个点选作端点。 */
    linking: Boolean,
    onSelect: () -> Unit,
    onToggleVisible: () -> Unit,
    onTogglePlay: () -> Unit,
    onDelete: () -> Unit,
) {
    val color = item?.colorArgb?.let { Color(it) } ?: MaterialTheme.colorScheme.primary
    val defined = item?.defined == true
    val coordinates = if (defined) {
        "(${formatRangeValue(item.x, coordinateSpan)}, ${formatRangeValue(item.y, coordinateSpan)})"
    } else {
        "—"
    }
    val kindText = when (point.kind) {
        PointKind.FREE -> "自由点"
        PointKind.ON_CURVE -> "在 ${curveLabels[point.curveId] ?: "曲线上"}"
        PointKind.INTERSECTION -> {
            val first = curveLabels[point.curveId] ?: "曲线"
            val second = curveLabels[point.curveBId] ?: "曲线"
            "$first 与 $second 的交点"
        }
    }
    val note = when {
        !point.visible -> " · 已隐藏"
        item?.visible == false -> " · 所属曲线已隐藏"
        !defined -> " · 未定义"
        linking -> " · 已选为端点"
        else -> ""
    }

    Surface(
        onClick = onSelect,
        shape = RoundedCornerShape(12.dp),
        color = if (selected) color.copy(alpha = 0.10f) else MaterialTheme.colorScheme.surface,
        border = BorderStroke(
            1.dp,
            if (selected) color.copy(alpha = 0.45f) else MaterialTheme.colorScheme.outlineVariant,
        ),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            modifier = Modifier.padding(start = 6.dp, end = 4.dp, top = 2.dp, bottom = 2.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                modifier = Modifier
                    .size(28.dp)
                    .clickable(
                        onClickLabel = if (point.visible) "隐藏该点" else "显示该点",
                        onClick = onToggleVisible,
                    ),
                contentAlignment = Alignment.Center,
            ) {
                Box(
                    modifier = Modifier
                        .size(11.dp)
                        .clip(CircleShape)
                        .background(if (point.visible) color else Color.Transparent)
                        .border(
                            width = 1.5.dp,
                            color = if (point.visible) color else color.copy(alpha = 0.45f),
                            shape = CircleShape,
                        ),
                )
            }
            Text(
                text = point.label,
                style = MaterialTheme.typography.labelLarge.copy(fontFamily = FontFamily.Monospace),
                color = if (point.visible) color else MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.width(8.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = coordinates,
                    style = MaterialTheme.typography.bodyMedium.copy(fontFamily = FontFamily.Monospace),
                    color = if (defined) {
                        MaterialTheme.colorScheme.onSurface
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f)
                    },
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = kindText + note,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            // 曲线上的点才有「沿曲线走」这件事：每一行都给开关，多个点可以同时演示
            if (point.kind == PointKind.ON_CURVE) {
                IconButton(onClick = onTogglePlay, modifier = Modifier.size(28.dp)) {
                    PlayPauseGlyph(
                        playing = playing,
                        modifier = Modifier.semantics {
                            contentDescription = if (playing) "暂停演示 ${point.label}" else "演示动点 ${point.label}"
                        },
                    )
                }
            }
            IconButton(onClick = onDelete, modifier = Modifier.size(28.dp)) {
                Icon(
                    Icons.Filled.Delete,
                    contentDescription = "删除点 ${point.label}",
                    modifier = Modifier.size(15.dp),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

/**
 * 选中点的详情卡：曲线上的点带滑块与演示按钮，所有点都能开切线。
 */
@Composable
private fun PointDetailCard(
    point: GraphPoint,
    item: ResolvedPoint?,
    curve: PlotFn?,
    playing: Boolean,
    onSlider: (Double) -> Unit,
    onOpenRange: () -> Unit,
    onToggleTangent: () -> Unit,
    onTogglePlay: () -> Unit,
) {
    Surface(
        modifier = Modifier.fillMaxWidth().padding(start = 22.dp),
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
    ) {
        Column(modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp)) {
            val explicitOnCurve = point.kind == PointKind.ON_CURVE && curve?.mode == FnMode.EXPLICIT
            when {
                explicitOnCurve -> {
                    val start = point.sliderMin
                    val end = point.sliderMax
                    val sliderValue = point.x.coerceIn(start, end).toFloat()
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            text = "沿曲线滑动",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Spacer(Modifier.weight(1f))
                        Text(
                            text = "x = ${formatParamValue(point.x, point.sliderStep)}",
                            style = MaterialTheme.typography.bodyMedium.copy(
                                fontFamily = FontFamily.Monospace,
                            ),
                            color = MaterialTheme.colorScheme.primary,
                        )
                        IconButton(
                            onClick = onTogglePlay,
                            modifier = Modifier.size(28.dp),
                        ) {
                            PlayPauseGlyph(
                                playing = playing,
                                modifier = Modifier.semantics {
                                    contentDescription = if (playing) "暂停演示" else "演示动点"
                                },
                            )
                        }
                        IconButton(onClick = onOpenRange, modifier = Modifier.size(28.dp)) {
                            Icon(
                                Icons.Filled.Settings,
                                contentDescription = "设置滑动范围",
                                modifier = Modifier.size(16.dp),
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                    Slider(
                        value = sliderValue,
                        onValueChange = { raw ->
                            onSlider(
                                snapToStep(raw.toDouble(), start, end, point.sliderStep),
                            )
                        },
                        valueRange = start.toFloat()..end.toFloat(),
                        steps = sliderStepsOf(start, end, point.sliderStep),
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Row(modifier = Modifier.fillMaxWidth()) {
                        Text(
                            text = formatMathNumber(start),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Spacer(Modifier.weight(1f))
                        Text(
                            text = "步进 ${formatMathNumber(point.sliderStep)}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.8f),
                        )
                        Spacer(Modifier.weight(1f))
                        Text(
                            text = formatMathNumber(end),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }

                point.kind == PointKind.ON_CURVE -> Text(
                    text = "隐式曲线上的点：直接在图像上拖动它，会贴着曲线滑动。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )

                point.kind == PointKind.INTERSECTION -> Text(
                    text = "交点会跟随函数与滑块自动重算；两条曲线不再相交时显示为未定义。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )

                else -> Text(
                    text = "自由点：拖动即可移动；想让它贴着曲线，用「描点」重新点一下曲线。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            // 切线只属于某一条曲线上的点：交点同时落在两条曲线上，没有唯一的切线
            if (point.kind == PointKind.ON_CURVE) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = "切线",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    val slope = item?.tangentSlope
                    if (point.showTangent && slope != null) {
                        Spacer(Modifier.width(8.dp))
                        Text(
                            text = if (slope.isNaN()) {
                                "竖直切线"
                            } else {
                                "斜率 ${formatMathNumber(slope, 2)}"
                            },
                            style = MaterialTheme.typography.bodySmall.copy(
                                fontFamily = FontFamily.Monospace,
                            ),
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Spacer(Modifier.weight(1f))
                    Switch(checked = point.showTangent, onCheckedChange = { onToggleTangent() })
                }
            }
        }
    }
}

/** Slider 的刻度数：与参数滑块保持同一套兜底，避免步进离谱时画上万根刻度线。 */
private fun sliderStepsOf(start: Double, end: Double, step: Double): Int {
    if (!step.isFinite() || step <= 0) return 0
    val intervals = ((end - start) / step).roundToInt() - 1
    return intervals.coerceIn(0, 1000)
}

/**
 * 播放 / 暂停图标：播放是实心三角，暂停是两根圆角竖条。
 *
 * Material 的基础图标集里没有 Pause，为它单独引整个扩展包太重，直接画两笔。
 */
@Composable
internal fun PlayPauseGlyph(playing: Boolean, modifier: Modifier = Modifier) {
    val color = LocalContentColor.current
    Canvas(modifier = modifier.size(16.dp)) {
        if (playing) {
            val barWidth = size.width * 0.26f
            val gap = size.width * 0.16f
            val left = (size.width - barWidth * 2 - gap) / 2f
            val inset = 1.dp.toPx()
            drawRoundRect(
                color = color,
                topLeft = Offset(left, inset),
                size = Size(barWidth, size.height - inset * 2),
                cornerRadius = CornerRadius(1.dp.toPx()),
            )
            drawRoundRect(
                color = color,
                topLeft = Offset(left + barWidth + gap, inset),
                size = Size(barWidth, size.height - inset * 2),
                cornerRadius = CornerRadius(1.dp.toPx()),
            )
        } else {
            val triangle = Path().apply {
                moveTo(size.width * 0.2f, size.height * 0.1f)
                lineTo(size.width * 0.88f, size.height * 0.5f)
                lineTo(size.width * 0.2f, size.height * 0.9f)
                close()
            }
            drawPath(triangle, color)
        }
    }
}

/* ------------------------------------------------------------------
 * 对话框
 * ---------------------------------------------------------------- */

/** 动点滑块的范围设置：最小值、最大值、步进。校验规则与参数滑块共用。 */
@Composable
private fun PointRangeDialog(
    point: GraphPoint,
    onDismiss: () -> Unit,
    onConfirm: (Double, Double, Double) -> Unit,
) {
    var minText by rememberSaveable { mutableStateOf(editPointNumber(point.sliderMin)) }
    var maxText by rememberSaveable { mutableStateOf(editPointNumber(point.sliderMax)) }
    var stepText by rememberSaveable { mutableStateOf(editPointNumber(point.sliderStep)) }

    val min = minText.trim().toDoubleOrNull()
    val max = maxText.trim().toDoubleOrNull()
    val step = stepText.trim().toDoubleOrNull()
    val error = when {
        min == null || max == null || step == null -> "最小值、最大值、步进都要填数字"
        else -> validateParamRange(min, max, step)
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("设置滑动范围") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    text = "拖动滑块时，点在这段 x 范围内沿曲线滑动。超出函数定义域的部分不会显示点。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    PointNumberField(
                        value = minText,
                        onValueChange = { minText = it },
                        label = "最小值",
                        isError = min == null,
                        modifier = Modifier.weight(1f),
                    )
                    PointNumberField(
                        value = maxText,
                        onValueChange = { maxText = it },
                        label = "最大值",
                        isError = max == null,
                        modifier = Modifier.weight(1f),
                    )
                }
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    PointNumberField(
                        value = stepText,
                        onValueChange = { stepText = it },
                        label = "步进",
                        isError = step == null,
                        modifier = Modifier.weight(1f),
                    )
                    Spacer(Modifier.weight(1f))
                }
                if (error != null) {
                    Text(
                        text = error,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                    )
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = {
                    if (min != null && max != null && step != null && error == null) {
                        onConfirm(min, max, step)
                    }
                },
                enabled = error == null,
            ) { Text("确定") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("取消") }
        },
    )
}

/**
 * 精确取点：选一条曲线输入 x。
 *
 * 显式函数直接算出 f(x)；隐式方程列出这个 x 处所有对应的 y 让用户挑，
 * 如果整个 y 范围都是解（竖直线），改为再填一个 y。
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun PrecisePointDialog(
    curves: List<PointCurve>,
    params: Map<String, Double>,
    yMin: Double,
    yMax: Double,
    onDismiss: () -> Unit,
    onConfirm: (Int, Double, Double) -> Unit,
) {
    var selectedId by rememberSaveable { mutableIntStateOf(curves.firstOrNull()?.fn?.id ?: 0) }
    var xText by rememberSaveable { mutableStateOf("0") }
    var yText by rememberSaveable { mutableStateOf("0") }

    val curve = curves.firstOrNull { it.fn.id == selectedId } ?: curves.firstOrNull()
    val def = remember(curve) {
        curve?.let { runCatching { parseCurve(it.fn.mode, it.fn.expr) }.getOrNull() }
    }
    val parsedX = parseDomainBound(xText)
    val x = parsedX.getOrNull()
    val explicitY = if (def is CurveDef.Explicit && x != null) def.f.eval(x, params) else null
    val column = remember(def, x, params, yMin, yMax) {
        if (def is CurveDef.Implicit && x != null) {
            implicitYRootsAtX(def, params, x, yMin, yMax)
        } else {
            null
        }
    }
    // x 或曲线一换就回到第一个候选
    var selectedRoot by remember(curve?.fn?.id, x) { mutableIntStateOf(0) }
    val roots = column?.ys.orEmpty()
    val wholeColumn = column?.wholeColumn == true
    val chosenY = roots.getOrNull(selectedRoot) ?: roots.firstOrNull()
    val parsedY = parseDomainBound(yText)
    val typedY = parsedY.getOrNull()

    val finalY: Double? = when (def) {
        is CurveDef.Explicit -> explicitY
        is CurveDef.Implicit -> if (wholeColumn) typedY else chosenY
        null -> null
    }

    val error = when {
        curve == null -> "没有可用的函数"
        parsedX.isFailure -> parsedX.exceptionOrNull()?.message ?: "看不懂这个数字"
        x == null -> "请输入 x 的值"
        !curve.fn.effectiveDomain().contains(x) -> "超出这条函数的定义域"
        def == null -> "这条表达式解析失败"
        def is CurveDef.Explicit && (explicitY == null || !explicitY.isFinite()) ->
            "这个 x 处没有定义"

        def is CurveDef.Implicit && column == null -> "请输入有效的 x"
        def is CurveDef.Implicit && wholeColumn -> when {
            parsedY.isFailure -> parsedY.exceptionOrNull()?.message ?: "看不懂这个数字"
            typedY == null -> "这个 x 处的整列都是曲线，请再填一个 y"
            else -> null
        }

        def is CurveDef.Implicit && roots.isEmpty() -> "这条曲线在当前视野的这个 x 处没有点"
        else -> null
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("精确取点") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    text = "选一条函数，输入 x 的值（支持 pi、1/2 这样的写法）。" +
                        "显式函数直接落点；隐式方程会列出这个 x 处所有对应的 y，挑一个。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                if (curves.isNotEmpty()) {
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        curves.forEach { option ->
                            FilterChip(
                                selected = option.fn.id == selectedId,
                                onClick = { selectedId = option.fn.id },
                                label = {
                                    Text(
                                        text = option.label,
                                        style = MaterialTheme.typography.labelMedium.copy(
                                            fontFamily = FontFamily.Monospace,
                                        ),
                                    )
                                },
                            )
                        }
                    }
                }
                OutlinedTextField(
                    value = xText,
                    onValueChange = { xText = it },
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text("x =") },
                    singleLine = true,
                    isError = error != null,
                    supportingText = if (error != null) {
                        { Text(error) }
                    } else {
                        null
                    },
                    textStyle = MaterialTheme.typography.bodyMedium.copy(fontFamily = FontFamily.Monospace),
                    shape = RoundedCornerShape(12.dp),
                )
                if (roots.isNotEmpty() && !wholeColumn) {
                    Text(
                        text = "对应的 y",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        roots.take(8).forEachIndexed { index, y ->
                            FilterChip(
                                selected = index == selectedRoot,
                                onClick = { selectedRoot = index },
                                label = {
                                    Text(
                                        text = "y = ${formatMathNumber(y)}",
                                        style = MaterialTheme.typography.labelMedium.copy(
                                            fontFamily = FontFamily.Monospace,
                                        ),
                                    )
                                },
                            )
                        }
                    }
                }
                if (wholeColumn) {
                    OutlinedTextField(
                        value = yText,
                        onValueChange = { yText = it },
                        modifier = Modifier.fillMaxWidth(),
                        label = { Text("y =") },
                        singleLine = true,
                        isError = parsedY.isFailure || typedY == null,
                        supportingText = { Text("这个 x 处的整列都在曲线上，请再指定 y") },
                        textStyle = MaterialTheme.typography.bodyMedium.copy(fontFamily = FontFamily.Monospace),
                        shape = RoundedCornerShape(12.dp),
                    )
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = {
                    if (curve != null && x != null && finalY != null && error == null) {
                        onConfirm(curve.fn.id, x, finalY)
                    }
                },
                enabled = error == null && finalY?.isFinite() == true,
            ) { Text("添加") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("取消") }
        },
    )
}

@Composable
private fun PointNumberField(
    value: String,
    onValueChange: (String) -> Unit,
    label: String,
    isError: Boolean,
    modifier: Modifier = Modifier,
) {
    OutlinedTextField(
        value = value,
        onValueChange = onValueChange,
        modifier = modifier,
        label = { Text(label) },
        singleLine = true,
        isError = isError,
        textStyle = MaterialTheme.typography.bodyMedium.copy(fontFamily = FontFamily.Monospace),
        shape = RoundedCornerShape(12.dp),
    )
}

/** 回填范围输入框：去掉 Double.toString 多余的 .0。 */
private fun editPointNumber(value: Double): String {
    if (!value.isFinite()) return "0"
    val text = value.toString()
    if ('e' in text || 'E' in text) return text
    return text.trimEnd('0').trimEnd('.').ifEmpty { "0" }
}
