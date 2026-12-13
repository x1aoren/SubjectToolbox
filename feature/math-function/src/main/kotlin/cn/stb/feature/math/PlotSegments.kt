package cn.stb.feature.math

import androidx.compose.runtime.saveable.Saver

/* ------------------------------------------------------------------
 * 点之间的连线
 *
 * 一条 [GraphSegment] 只是一串点 id：线段没有自己的坐标，
 * 端点在哪线段就在哪。所以拖动点、点沿曲线滑动、动点演示，
 * 折线都跟着变，不需要任何「同步」逻辑。
 *
 * 这里只放纯计算与 Saver，不依赖 Compose UI，单测直接调。
 * ---------------------------------------------------------------- */

/** 一张图最多连 16 条折线：再多画布就只剩线没有图了。 */
internal const val MAX_SEGMENTS = 16

/** 一条折线最多串 12 个点。 */
internal const val MAX_SEGMENT_VERTICES = 12

/**
 * 一条连线。
 *
 * [pointIds] 是按连线顺序排的点 id；[closed] 表示首尾是否相连（多边形）。
 * 目前只做开放折线，保留字段是为了以后加多边形时不必再改一次存储格式。
 */
internal data class GraphSegment(
    val id: Int,
    val pointIds: List<Int>,
    val visible: Boolean = true,
    val closed: Boolean = false,
) {
    /** 至少两个点才连得成一条线。 */
    internal val isDrawable: Boolean get() = pointIds.size >= 2
}

/**
 * 解析后用于绘制的一条折线。
 *
 * [vertices] 已经是能画的坐标：端点缺失、未定义的点会整颗剔掉，
 * 只要还剩两个及以上的点就照样连（中间断了一个点不影响整条线）。
 * 少于两个点时 [drawable] 为 false，界面上标成「端点不足」而不是画一条残线。
 */
internal data class ResolvedSegment(
    val id: Int,
    val vertices: List<Pair<Double, Double>>,
    val visible: Boolean,
    val closed: Boolean,
    /** 参与连线的点的标签，图上标注与面板说明共用。 */
    val labels: List<String>,
    /** 有端点缺失时给出说明，方便解释「为什么这条线少了一段」。 */
    val problem: String? = null,
) {
    internal val drawable: Boolean get() = visible && vertices.size >= 2
}

/** 新线段的 id：永远取现有最大值 +1，进程被回收后也不会和恢复出来的线段撞 id。 */
internal fun nextSegmentId(segments: Collection<GraphSegment>): Int =
    (segments.maxOfOrNull { it.id } ?: 0) + 1

/**
 * 把模型里的折线解析成可绘制的坐标。
 *
 * [resolved] 是本次已经解析过的点（含未定义标记）：只有「可见且已定义」的点
 * 才会成为折线的顶点——把未定义的点画在 (0,0) 上会产生穿透整张图的假线段。
 */
internal fun resolveSegments(
    segments: List<GraphSegment>,
    resolved: List<ResolvedPoint>,
): List<ResolvedSegment> {
    if (segments.isEmpty()) return emptyList()
    val byId = resolved.associateBy { it.id }
    return segments.map { segment ->
        val picked = segment.pointIds.mapNotNull { id -> byId[id] }
        val usable = picked.filter { it.defined && it.visible }
        val missing = segment.pointIds.size - picked.size
        val hidden = picked.size - usable.size
        val problem = when {
            missing > 0 && hidden > 0 -> "有 $missing 个端点已删除、$hidden 个暂时不可见"
            missing > 0 -> "有 $missing 个端点已删除"
            hidden > 0 -> "有 $hidden 个端点暂时不可见"
            else -> null
        }
        ResolvedSegment(
            id = segment.id,
            vertices = usable.map { it.x to it.y },
            visible = segment.visible,
            closed = segment.closed,
            labels = usable.map { it.label },
            problem = problem,
        )
    }
}

/** 线段列表的 Saver；字段内 \u0001、线段间由调用方用 \u0002 拼。 */
private const val SEGMENT_SEP = "\u0001"
private const val ID_SEP = ","

internal val SegmentListSaver: Saver<List<GraphSegment>, List<String>> = Saver(
    save = { list ->
        list.map { segment ->
            listOf(
                segment.id.toString(),
                segment.visible.toString(),
                segment.closed.toString(),
                segment.pointIds.joinToString(ID_SEP),
            ).joinToString(SEGMENT_SEP)
        }
    },
    restore = { saved ->
        saved.mapNotNull { raw ->
            val parts = raw.split(SEGMENT_SEP, limit = 4)
            if (parts.size < 4) return@mapNotNull null
            val id = parts[0].toIntOrNull() ?: return@mapNotNull null
            val ids = parts[3].split(ID_SEP)
                .filter { it.isNotBlank() }
                .mapNotNull { it.toIntOrNull() }
                .distinct()
            if (ids.size < 2) return@mapNotNull null
            GraphSegment(
                id = id,
                pointIds = ids,
                visible = parts[1].toBoolean(),
                closed = parts[2].toBoolean(),
            )
        }
    },
)

/**
 * 一条连线在 x 轴上的投影区间，用于在函数列表里当作「定义域」显示。
 *
 * 连线本身不是 y=f(x)：它可能竖直、可能来回折。所以这里给的是它能被
 * 看作函数的那一段——**轮廓包络**（x 的最小值到最大值），而不是逐点的
 * 单调片段。数据少（最多 12 个顶点）、学生看的是「这条线横跨多宽」，
 * 包络比拆成若干单调段更好理解，也不必引入分段函数的概念。
 *
 * [isEmpty] 为 true 表示区间算不出来（端点坐标非有限值、或两端顺序反了），
 * 这时函数列表里宁可不写定义域，也不要写一个错的。
 */
internal data class SegmentSpan(
    val start: Double,
    val end: Double,
) {
    val isEmpty: Boolean get() = !start.isFinite() || !end.isFinite() || end < start
}

/**
 * 折线的投影区间；不足两个可用顶点时返回 null。
 *
 * 竖直折线（所有顶点 x 相同）返回 `start == end` 的退化区间——界面上
 * 写成 `{3}`，与曲线的定义域标签同一套写法。
 */
internal fun segmentSpan(segment: ResolvedSegment): SegmentSpan? {
    val xs = segment.vertices.map { it.first }.filter { it.isFinite() }
    if (xs.size < 2) return null
    return SegmentSpan(xs.min(), xs.max())
}

/**
 * 区间写成定义域标签 `{a,b}`，与曲线行用同一套写法。
 *
 * 折线是连续的，它经过区间内每一个 x，所以投影区间确实就是它的定义域。
 * 所有顶点 x 相同（竖直折线）时退化成单点，写成 `{a}`。
 */
internal fun SegmentSpan.label(): String =
    if (start == end) "{${formatBound(start)}}" else "{${formatBound(start)},${formatBound(end)}}"

/** 端点数字：最多两位小数，去掉尾随 0（画布上的坐标本来就只有两位精度）。 */
private fun formatBound(value: Double): String {
    val text = String.format(java.util.Locale.US, "%.2f", value).trimEnd('0').trimEnd('.')
    return if (text == "-0") "0" else text
}

/**
 * 从点列表里删掉某几个点之后，把线段一并收拾：
 * 去掉被删的端点，剩不到两个点的线段整条丢弃。
 */
internal fun pruneSegments(
    segments: List<GraphSegment>,
    removedPointIds: Set<Int>,
): List<GraphSegment> {
    if (removedPointIds.isEmpty()) return segments
    return segments.mapNotNull { segment ->
        if (segment.pointIds.none { it in removedPointIds }) {
            segment
        } else {
            val kept = segment.pointIds.filterNot { it in removedPointIds }
            if (kept.size < 2) null else segment.copy(pointIds = kept)
        }
    }
}