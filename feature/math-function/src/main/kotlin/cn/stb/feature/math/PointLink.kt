package cn.stb.feature.math

import java.util.Locale
import androidx.compose.runtime.saveable.Saver
import kotlin.math.abs

/* ------------------------------------------------------------------
 * 由点决定的函数
 *
 * 「把若干点连起来、函数跟着点动」这件事有两层意思：
 * - 折线：点之间画直线（[GraphSegment]，见 PlotSegments.kt），点到哪线跟到哪；
 * - 由点定函数：两点确定一条直线、三点确定一条抛物线，
 *   它是**真正的曲线**，有表达式、能求交点、能描点沿它滑，
 *   而且点一拖，系数当场重算。
 *
 * 这里只放纯计算与 Saver，不依赖 Compose UI，单测直接调。
 * ---------------------------------------------------------------- */

/** 由点决定的函数类型；[label] 是给用户看的中文名。 */
internal enum class LinkKind(val label: String) {
    /** 过两个点的直线。 */
    LINE("直线"),

    /** 过三个点的抛物线。 */
    PARABOLA("抛物线"),
    ;

    internal val pointCount: Int
        get() = when (this) {
            LINE -> 2
            PARABOLA -> 3
        }

    /** 最小点数的说明，面板与报错共用。 */
    internal val requirement: String
        get() = when (this) {
            LINE -> "选 2 个点"
            PARABOLA -> "选 3 个点"
        }
}

/**
 * 一条函数的「跟随」关系：它由哪几个点决定。
 *
 * [pointIds] 的顺序有意义：直线取前两个点，抛物线按输入顺序解系数。
 * 点的坐标每次采样前都会重算，所以拖动点、参数滑块变化、点的类型变化
 * （自由点改成曲线上的点）都会立刻反映到曲线上。
 */
internal data class FnLink(
    val kind: LinkKind,
    val pointIds: List<Int>,
)

/** 求解结果：系数齐全时 [coeffs] 有值，反之 [problem] 说明为什么画不出来。 */
internal data class LinkSolve(
    val coeffs: List<Double>?,
    val problem: String? = null,
) {
    internal val ok: Boolean get() = coeffs != null
}

/** 过两个点的直线系数：y = a·x + b。两点 x 相同时给不出函数（竖直线），返回原因。 */
internal fun solveLineThrough(
    x1: Double,
    y1: Double,
    x2: Double,
    y2: Double,
): LinkSolve {
    if (!x1.isFinite() || !y1.isFinite() || !x2.isFinite() || !y2.isFinite()) {
        return LinkSolve(null, "点还没有确定的坐标")
    }
    val dx = x2 - x1
    if (abs(dx) <= 1e-12) return LinkSolve(null, "两点的 x 相同，连成的是竖直线")
    val a = (y2 - y1) / dx
    val b = y1 - a * x1
    if (!a.isFinite() || !b.isFinite()) return LinkSolve(null, "这两个点定不出直线")
    return LinkSolve(listOf(a, b))
}

/**
 * 过三个点的抛物线系数：y = a·x² + b·x + c。
 *
 * 按克拉默法则解三阶线性方程组；三点共线（或有两个点 x 相同）时
 * 二次项系数为 0，这时如实说明「三点共线，退化成直线」而不是画一条假抛物线。
 */
internal fun solveParabolaThrough(
    x1: Double,
    y1: Double,
    x2: Double,
    y2: Double,
    x3: Double,
    y3: Double,
): LinkSolve {
    val values = doubleArrayOf(x1, y1, x2, y2, x3, y3)
    if (values.any { !it.isFinite() }) return LinkSolve(null, "点还没有确定的坐标")

    // 范德蒙德行列式：(x1−x2)(x1−x3)(x2−x3)。行列式为 0 说明 x 有重复。
    // 符号必须按这个顺序取：下面三个 Cramer 分子的符号都是照它配的，
    // 换成 (x2−x1)(x3−x1)(x3−x2) 会让 a、b、c 全部反号（曲线开口反了）。
    val det = (x1 - x2) * (x1 - x3) * (x2 - x3)
    if (abs(det) <= 1e-12) return LinkSolve(null, "有两个点的 x 相同，定不出抛物线")

    val a = (x3 * (y2 - y1) + x2 * (y1 - y3) + x1 * (y3 - y2)) / det
    val b = (x3 * x3 * (y1 - y2) + x2 * x2 * (y3 - y1) + x1 * x1 * (y2 - y3)) / det
    val c = (x2 * x3 * (x2 - x3) * y1 + x3 * x1 * (x3 - x1) * y2 + x1 * x2 * (x1 - x2) * y3) / det
    if (!a.isFinite() || !b.isFinite() || !c.isFinite()) {
        return LinkSolve(null, "这三个点定不出抛物线")
    }
    if (abs(a) <= 1e-9) return LinkSolve(null, "三点几乎在一条直线上，退化成直线")
    return LinkSolve(listOf(a, b, c))
}

/** 按跟随关系求解系数；点数不足时给出原因。 */
internal fun solveLink(kind: LinkKind, points: List<GraphPoint>): LinkSolve {
    if (points.size < kind.pointCount) {
        return LinkSolve(null, "还需要 ${kind.pointCount - points.size} 个点")
    }
    val coords = points.take(kind.pointCount)
    return when (kind) {
        LinkKind.LINE -> solveLineThrough(coords[0].x, coords[0].y, coords[1].x, coords[1].y)
        LinkKind.PARABOLA -> solveParabolaThrough(
            coords[0].x, coords[0].y,
            coords[1].x, coords[1].y,
            coords[2].x, coords[2].y,
        )
    }
}

/**
 * 系数 → 一条能被自家解析器读回的显式表达式。
 *
 * 直线给 [a,b]、抛物线给 [a,b,c]（高次项在前），都由这一个函数生成。
 * 必须写回表达式而不是塞一个「多项式对象」：曲线采样、求交点、描点吸附、
 * 精确取点全都走 [parseCurve]，表达式是唯一能让这些能力自动复用的接口。
 *
 * 系数为 0 的中间项整段省掉；一次项系数为 ±1 时写 `+x` / `-x`，不写 `1*x`。
 * 例：[1,0,-4] → `x^2-4`；[-2,3] → `-2*x+3`；[1,2,-3,0] 这种末项为 0 只省掉那一项。
 */
internal fun polynomialExpression(coeffs: List<Double>): String {
    if (coeffs.isEmpty()) return "0"
    val builder = StringBuilder()
    coeffs.forEachIndexed { index, raw ->
        val power = coeffs.lastIndex - index
        val value = roundCoefficient(raw)
        if (value == 0.0) return@forEachIndexed
        val negative = value < 0
        val magnitude = abs(value)
        val sign = when {
            builder.isEmpty() -> if (negative) "-" else ""
            negative -> "-"
            else -> "+"
        }
        builder.append(sign)
        val needsNumber = magnitude != 1.0 || power == 0
        // 系数是 ±1 且带 x 时不写数字，也就不要补 "*"——否则会拼出以 "*" 开头的 `*x^2`。
        if (needsNumber) {
            builder.append(numberLiteral(magnitude))
            if (power > 0) builder.append('*')
        }
        when (power) {
            0 -> Unit
            1 -> builder.append('x')
            else -> builder.append("x^").append(power)
        }
    }
    return builder.toString().ifEmpty { "0" }
}

/** 系数吸附到 1e-10：拖点拖出来的 2.0000000000000004 不该原样显示给学生。 */
private fun roundCoefficient(value: Double): Double {
    if (!value.isFinite()) return 0.0
    val rounded = Math.round(value * 1e10) / 1e10
    return if (abs(rounded) < 1e-10) 0.0 else rounded
}

/** 表达式里的数字：最多 6 位小数，去掉尾随 0。 */
private fun numberLiteral(value: Double): String {
    val text = String.format(Locale.US, "%.6f", value).trimEnd('0').trimEnd('.')
    return text.ifEmpty { "0" }
}

/**
 * 一条「由点决定」的曲线在这一次求解后的样子。
 *
 * [expr] 是给用户看的表达式（也是真正拿去采样的那条），[problem] 说明它为什么暂时画不出来。
 */
internal data class LinkedCurve(
    val expr: String,
    val problem: String? = null,
    /** 参与求解的点的标签，用于「由 A、B 决定」这类说明。 */
    val pointLabels: List<String> = emptyList(),
)

/**
 * 把一条带 [FnLink] 的函数解成当前时刻的表达式。
 *
 * 点被删掉、点未定义、两点 x 相同……都返回带 [LinkedCurve.problem] 的结果，
 * 界面据此把曲线标成「暂时画不出」，而不是沿用上一次的老系数画一条假曲线。
 */
internal fun resolveLinkedCurve(
    link: FnLink,
    resolved: List<ResolvedPoint>,
    modelPoints: List<GraphPoint>,
): LinkedCurve {
    val byId = resolved.associateBy { it.id }
    val picked = link.pointIds.mapNotNull { id -> byId[id] }
    val labels = link.pointIds.mapNotNull { id -> modelPoints.firstOrNull { it.id == id }?.label }

    if (picked.size < link.kind.pointCount) {
        return LinkedCurve(
            expr = "",
            problem = "依赖的点已被删除",
            pointLabels = labels,
        )
    }
    val undefined = picked.take(link.kind.pointCount).firstOrNull { !it.defined }
    if (undefined != null) {
        return LinkedCurve(
            expr = "",
            problem = "点 ${undefined.label} 现在没有确定的坐标",
            pointLabels = labels,
        )
    }
    val points = picked.take(link.kind.pointCount).mapIndexed { index, item ->
        GraphPoint(
            id = item.id,
            label = item.label,
            kind = item.kind,
            x = item.x,
            y = item.y,
            curveId = 0,
        )
    }
    val solved = solveLink(link.kind, points)
    val coeffs = solved.coeffs
    if (coeffs == null) {
        return LinkedCurve(expr = "", problem = solved.problem, pointLabels = labels)
    }
    return LinkedCurve(
        expr = polynomialExpression(coeffs),
        problem = null,
        pointLabels = labels,
    )
}

/**
 * 一次算出所有函数的「实际表达式」。
 *
 * 普通函数原样返回；带跟随关系的函数用它当场解出来的表达式替换。
 * 采样、求交、描点吸附、精确取点因此全部自动支持由点定的函数——
 * 它们只认 [PlotFn.expr]，不需要知道这条曲线是怎么来的。
 */
internal fun resolveLinkedFunctions(
    functions: List<PlotFn>,
    resolvedPoints: List<ResolvedPoint>,
    modelPoints: List<GraphPoint>,
): List<PlotFn> {
    if (functions.none { it.link != null }) return functions
    val cache = HashMap<Int, LinkedCurve>()
    return functions.map { fn ->
        val link = fn.link ?: return@map fn
        val curve = cache.getOrPut(fn.id) { resolveLinkedCurve(link, resolvedPoints, modelPoints) }
        if (curve.expr.isBlank()) fn else fn.copy(expr = curve.expr)
    }
}

/** 一条跟随函数此刻的状态说明，面板与函数行共用；正常时返回 null。 */
internal fun linkedCurveProblem(
    link: FnLink,
    resolvedPoints: List<ResolvedPoint>,
    modelPoints: List<GraphPoint>,
): String? = resolveLinkedCurve(link, resolvedPoints, modelPoints).problem

/**
 * 点与函数的一轮联合解析结果。
 *
 * 两者会互相依赖：由点决定的曲线要读点的坐标，而点又可能描在这条曲线上。
 * 所以先按「没有跟随函数的版本」解一次点，再解出跟随函数的表达式、重解一次点。
 * 两趟足够收敛——跟随函数只依赖它的那几个点，不会因为第二趟而再变。
 */
internal data class ResolvedScene(
    val functions: List<PlotFn>,
    val points: List<ResolvedPoint>,
)

internal fun resolvePointState(
    functions: List<PlotFn>,
    points: List<GraphPoint>,
    params: Map<String, Double>,
    xMin: Double,
    xMax: Double,
    yMin: Double,
    yMax: Double,
): ResolvedScene {
    var curves = functions
    var resolved = resolveGraphPoints(points, curves, params, xMin, xMax, yMin, yMax)
    if (functions.any { it.link != null }) {
        curves = resolveLinkedFunctions(functions, resolved, points)
        resolved = resolveGraphPoints(points, curves, params, xMin, xMax, yMin, yMax)
    }
    return ResolvedScene(curves, resolved)
}

/* ------------------------------------------------------------------
 * 状态保存（旋转 / 进程重建后跟随关系不丢）
 * ---------------------------------------------------------------- */

private const val LINK_SEP = "\u0001"
private const val ID_SEP = ","

/** `LINE` + id 列表；空列表也照样写出来，恢复时按点数不足处理。 */
internal fun FnLink.encode(): String =
    kind.name + LINK_SEP + pointIds.joinToString(ID_SEP)

internal fun decodeFnLink(raw: String): FnLink? {
    val parts = raw.split(LINK_SEP, limit = 2)
    if (parts.size < 2) return null
    val kind = runCatching { LinkKind.valueOf(parts[0]) }.getOrNull() ?: return null
    val ids = parts[1].split(ID_SEP)
        .filter { it.isNotBlank() }
        .mapNotNull { it.toIntOrNull() }
        .distinct()
    if (ids.isEmpty()) return null
    return FnLink(kind, ids)
}

/** 跟随关系列表的 Saver：与函数列表同一个思路，字段内 \u0001、字段间由调用方用 \u0002 拼。 */
internal val LinkSaver: Saver<FnLink?, String> = Saver(
    save = { link -> link?.encode() ?: "" },
    restore = { raw -> decodeFnLink(raw) },
)