package cn.stb.feature.math

import androidx.compose.runtime.saveable.Saver
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.round
import kotlin.math.sqrt

/* ------------------------------------------------------------------
 * 图上的点
 *
 * 三种点：
 * - 自由点：坐标就是模型里的值，拖动时直接改；
 * - 曲线上的点：显式函数只存 x，y 每次按 f(x) 算；隐式方程存一个种子坐标，
 *   每次解析用牛顿迭代投影回 F=0；
 * - 交点：存两条曲线 id 与种子坐标，每次解析重新求交，
 *   所以参数滑块一动，交点自己会跟着曲线走。
 *
 * 这里只放纯计算与 Saver，不依赖 Compose UI，单测直接调。
 * ---------------------------------------------------------------- */

internal enum class PointKind { FREE, ON_CURVE, INTERSECTION }

/**
 * 作图工具。
 *
 * 拖动：平移画布、拖动已有点；
 * 描点：点击加点并吸附；
 * 交点：只吸附到两曲线交点；
 * 连线：依次点两个及以上的点，把它们连成折线（不吸附，也不必真的连成直线）。
 */
internal enum class PointTool { SELECT, POINT, INTERSECTION, SEGMENT }

/** 一张图上最多标 26 个点，标签从 A 排到 Z。 */
internal const val MAX_POINTS = 26

internal data class GraphPoint(
    val id: Int,
    val label: String,
    val kind: PointKind,
    val x: Double,
    val y: Double,
    /** ON_CURVE：所属曲线；INTERSECTION：第一条曲线。 */
    val curveId: Int = 0,
    /** INTERSECTION：第二条曲线。 */
    val curveBId: Int = 0,
    val visible: Boolean = true,
    val showTangent: Boolean = false,
    val sliderMin: Double = -10.0,
    val sliderMax: Double = 10.0,
    val sliderStep: Double = 0.1,
)

/** 解析后用于绘制与展示的点。 */
internal data class ResolvedPoint(
    val id: Int,
    val label: String,
    val kind: PointKind,
    val x: Double,
    val y: Double,
    /** 坐标是否有效：跑出定义域、曲线失效、交点不存在时为 false。 */
    val defined: Boolean,
    val visible: Boolean,
    /** 关联曲线的颜色；自由点为 null，绘制时用主题色。 */
    val colorArgb: Long?,
    val showTangent: Boolean = false,
    /** 切线斜率；NaN 表示竖直切线；null 表示没有切线。 */
    val tangentSlope: Double? = null,
)

internal fun nextPointLabel(existing: Collection<GraphPoint>): String {
    val used = existing.mapTo(HashSet()) { it.label }
    for (code in 'A'.code..'Z'.code) {
        val candidate = code.toChar().toString()
        if (candidate !in used) return candidate
    }
    // 上限 26 个点，正常到不了这里；真撞上了也给个不重复的标签
    return "P${existing.size + 1}"
}

/** 曲线上的点默认滑块范围：定义域有限就用定义域，否则以原点为中心取 ±10。 */
internal fun defaultSliderRange(fn: PlotFn): Pair<Double, Double> {
    val domain = fn.effectiveDomain()
    val lo = domain.start ?: (domain.end?.minus(20.0) ?: -10.0)
    val hi = domain.end ?: (domain.start?.plus(20.0) ?: 10.0)
    return lo to hi
}

/* ------------------------------------------------------------------
 * 状态保存（旋转 / 进程重建后点不丢）
 * ---------------------------------------------------------------- */

private const val POINT_SEP = "\u0001"

internal val PointListSaver: Saver<List<GraphPoint>, List<String>> = Saver(
    save = { list ->
        list.map { p ->
            listOf(
                p.id.toString(),
                p.label,
                p.kind.name,
                p.x.toString(),
                p.y.toString(),
                p.curveId.toString(),
                p.curveBId.toString(),
                p.visible.toString(),
                p.showTangent.toString(),
                p.sliderMin.toString(),
                p.sliderMax.toString(),
                p.sliderStep.toString(),
            ).joinToString(POINT_SEP)
        }
    },
    restore = { saved ->
        saved.mapNotNull { raw ->
            val parts = raw.split(POINT_SEP, limit = 12)
            if (parts.size < 12) return@mapNotNull null
            val id = parts[0].toIntOrNull() ?: return@mapNotNull null
            val label = parts[1].ifBlank { return@mapNotNull null }
            val kind = runCatching { PointKind.valueOf(parts[2]) }.getOrNull()
                ?: return@mapNotNull null
            val x = parts[3].toDoubleOrNull() ?: return@mapNotNull null
            val y = parts[4].toDoubleOrNull() ?: return@mapNotNull null
            val min = parts[9].toDoubleOrNull() ?: -10.0
            val max = parts[10].toDoubleOrNull() ?: 10.0
            val step = parts[11].toDoubleOrNull() ?: 0.1
            val validRange = min < max && step > 0
            GraphPoint(
                id = id,
                label = label,
                kind = kind,
                x = x,
                y = y,
                curveId = parts[5].toIntOrNull() ?: 0,
                curveBId = parts[6].toIntOrNull() ?: 0,
                visible = parts[7].toBoolean(),
                showTangent = parts[8].toBoolean(),
                sliderMin = if (validRange) min else -10.0,
                sliderMax = if (validRange) max else 10.0,
                sliderStep = if (validRange) step else 0.1,
            )
        }
    },
)

/* ------------------------------------------------------------------
 * 数值工具
 * ---------------------------------------------------------------- */

/** 显式 → y−f(x)，隐式 → F(x,y)；交点处它们都为 0。 */
private fun signedValueOf(
    def: CurveDef,
    params: Map<String, Double>,
): (Double, Double) -> Double = when (def) {
    is CurveDef.Explicit -> { x, y -> y - def.f.eval(x, params) }
    is CurveDef.Implicit -> { x, y -> def.f.eval(x, params, y) }
}

/**
 * 把点投影回隐式曲线 F=0。
 *
 * 用牛顿迭代沿梯度方向收：Δp = −F·∇F/|∇F|²。单步限制在半个视野以内，
 * 离曲线很远时不会一步跳到另一支上去。返回 null 表示收不住，调用方把点标成未定义。
 */
internal fun projectOntoImplicit(
    def: CurveDef.Implicit,
    params: Map<String, Double>,
    startX: Double,
    startY: Double,
    spanX: Double,
    spanY: Double,
): Pair<Double, Double>? {
    if (!startX.isFinite() || !startY.isFinite()) return null
    val initial = def.f.eval(startX, params, startY)
    if (!initial.isFinite()) return null
    val tolerance = max(1e-7, abs(initial) * 1e-4)

    var x = startX
    var y = startY
    val hx = max(spanX * 1e-6, 1e-9)
    val hy = max(spanY * 1e-6, 1e-9)
    for (round in 0 until 14) {
        val value = def.f.eval(x, params, y)
        if (!value.isFinite()) return null
        if (abs(value) <= tolerance) return x to y
        val fx = (def.f.eval(x + hx, params, y) - def.f.eval(x - hx, params, y)) / (2 * hx)
        val fy = (def.f.eval(x, params, y + hy) - def.f.eval(x, params, y - hy)) / (2 * hy)
        val gradient = fx * fx + fy * fy
        if (!gradient.isFinite() || gradient < 1e-24) break
        var dx = -value * fx / gradient
        var dy = -value * fy / gradient
        // 单步不超过半个视野，避免离曲线太远时跳到另一支
        val limit = max(abs(dx) / (spanX * 0.5), abs(dy) / (spanY * 0.5))
        if (limit.isFinite() && limit > 1.0) {
            dx /= limit
            dy /= limit
        }
        x += dx
        y += dy
        if (!x.isFinite() || !y.isFinite()) return null
    }
    val residual = def.f.eval(x, params, y)
    return if (residual.isFinite() && abs(residual) <= max(tolerance, 1e-5)) x to y else null
}

/** 隐式曲线在某个 x 处的竖直截线：要么得到若干 y，要么整列都在曲线上。 */
internal data class ImplicitColumnResult(
    /** 整列都是解（例如 sin(x)=0 的竖线），只靠 x 定不出唯一的点。 */
    val wholeColumn: Boolean = false,
    /** 求得的 y，从大到小；[wholeColumn] 为 true 时为空。 */
    val ys: List<Double> = emptyList(),
)

/**
 * 求 F(x, y)=0 在固定 x 处的所有 y。
 *
 * 沿这条竖线扫描符号变化再二分；像 x=y² 这样在端点相切、符号不翻转的位置
 * 另外找 |F| 的局部极小值补上，否则切点会被漏掉。
 *
 * [yMin] / [yMax] 一般传当前视野的纵轴范围：视野外的解标出来也看不见。
 */
internal fun implicitYRootsAtX(
    def: CurveDef.Implicit,
    params: Map<String, Double>,
    x: Double,
    yMin: Double,
    yMax: Double,
    samples: Int = 640,
): ImplicitColumnResult {
    if (!x.isFinite() || !yMin.isFinite() || !yMax.isFinite() || yMax <= yMin) {
        return ImplicitColumnResult()
    }
    val count = samples.coerceIn(16, 4096)
    val step = (yMax - yMin) / count
    val grid = DoubleArray(count + 1) { yMin + it * step }
    val values = DoubleArray(count + 1) { index -> def.f.eval(x, params, grid[index]) }

    var scale = 0.0
    var hasFinite = false
    values.forEach { value ->
        if (value.isFinite()) {
            hasFinite = true
            scale = max(scale, abs(value))
        }
    }
    if (!hasFinite) return ImplicitColumnResult()
    // 整列都等于 0：竖直线，x 单独定不出点
    if (scale <= 1e-10) return ImplicitColumnResult(wholeColumn = true)

    val roots = ArrayList<Double>()
    fun addRoot(y: Double) {
        if (!y.isFinite()) return
        // 相邻两次采样算出的同一个点只留一个
        if (roots.any { abs(it - y) <= step * 0.5 }) return
        roots += y
    }

    fun bisect(lo: Double, hi: Double, valueLo: Double, valueHi: Double): Double? {
        var left = lo
        var right = hi
        var leftValue = valueLo
        repeat(48) {
            val mid = (left + right) / 2
            val value = def.f.eval(x, params, mid)
            if (!value.isFinite()) return null
            if ((leftValue < 0) == (value < 0)) {
                left = mid
                leftValue = value
            } else {
                right = mid
            }
        }
        val root = (left + right) / 2
        val residual = def.f.eval(x, params, root)
        // 分母上出现极点时符号也会翻转，残差仍然很大，据此剔掉假根
        val tolerance = max(max(abs(valueLo), abs(valueHi)) * 1e-3, 1e-12)
        return if (residual.isFinite() && abs(residual) <= tolerance) root else null
    }

    values.forEachIndexed { index, value ->
        if (value == 0.0) addRoot(grid[index])
    }
    for (index in 0 until count) {
        val valueLo = values[index]
        val valueHi = values[index + 1]
        if (!valueLo.isFinite() || !valueHi.isFinite()) continue
        if (valueLo * valueHi < 0.0) {
            bisect(grid[index], grid[index + 1], valueLo, valueHi)?.let(::addRoot)
        }
    }

    // 相切处符号不翻转，靠 |F| 的局部极小值补一个根
    for (index in 1 until count) {
        val value = values[index]
        val previous = values[index - 1]
        val next = values[index + 1]
        if (!value.isFinite() || !previous.isFinite() || !next.isFinite()) continue
        if (abs(value) > scale * 1e-3) continue
        if (abs(value) > abs(previous) || abs(value) > abs(next)) continue
        var left = grid[index - 1]
        var right = grid[index + 1]
        var refineOk = true
        for (round in 0 until 64) {
            val third = (right - left) / 3
            val leftProbe = left + third
            val rightProbe = right - third
            val leftValue = def.f.eval(x, params, leftProbe)
            val rightValue = def.f.eval(x, params, rightProbe)
            if (!leftValue.isFinite() || !rightValue.isFinite()) {
                refineOk = false
                break
            }
            if (abs(leftValue) <= abs(rightValue)) right = rightProbe else left = leftProbe
        }
        if (!refineOk) continue
        val y = (left + right) / 2
        val residual = def.f.eval(x, params, y)
        if (residual.isFinite() && abs(residual) <= scale * 1e-9 + 1e-12) addRoot(y)
    }

    return ImplicitColumnResult(ys = roots.sortedDescending())
}

/**
 * 从种子坐标出发，用二维牛顿迭代求两条曲线的新交点。
 *
 * 参数滑块变化后交点要跟着走，所以不能只在创建时算一次；
 * 收敛不到（两条曲线不再相交）返回 null。
 */
internal fun refineIntersection(
    defA: CurveDef,
    defB: CurveDef,
    params: Map<String, Double>,
    seedX: Double,
    seedY: Double,
    spanX: Double,
    spanY: Double,
): Pair<Double, Double>? {
    val ga = signedValueOf(defA, params)
    val gb = signedValueOf(defB, params)
    val a0 = ga(seedX, seedY)
    val b0 = gb(seedX, seedY)
    if (!a0.isFinite() || !b0.isFinite()) return null
    val tolerance = max(1e-8, max(abs(a0), abs(b0)) * 1e-4)

    var x = seedX
    var y = seedY
    val hx = max(spanX * 1e-6, 1e-9)
    val hy = max(spanY * 1e-6, 1e-9)
    repeat(20) {
        val a = ga(x, y)
        val b = gb(x, y)
        if (!a.isFinite() || !b.isFinite()) return null
        if (abs(a) <= tolerance && abs(b) <= tolerance) return x to y
        val aX = (ga(x + hx, y) - ga(x - hx, y)) / (2 * hx)
        val aY = (ga(x, y + hy) - ga(x, y - hy)) / (2 * hy)
        val bX = (gb(x + hx, y) - gb(x - hx, y)) / (2 * hx)
        val bY = (gb(x, y + hy) - gb(x, y - hy)) / (2 * hy)
        val det = aX * bY - aY * bX
        if (!det.isFinite() || abs(det) < 1e-14) return null
        var dx = (b * aY - a * bY) / det
        var dy = (a * bX - b * aX) / det
        val limit = max(abs(dx) / (spanX * 0.2), abs(dy) / (spanY * 0.2))
        if (limit.isFinite() && limit > 1.0) {
            dx /= limit
            dy /= limit
        }
        x += dx
        y += dy
        if (!x.isFinite() || !y.isFinite()) return null
    }
    val a = ga(x, y)
    val b = gb(x, y)
    val relaxed = max(tolerance, 1e-5)
    return if (a.isFinite() && b.isFinite() && abs(a) <= relaxed && abs(b) <= relaxed) x to y else null
}

/** 点处的切线斜率。显式用差商求 f'(x)，隐式用 −Fx/Fy；Fy 为 0 时返回 NaN 表示竖直。 */
internal fun tangentSlopeOf(
    def: CurveDef,
    params: Map<String, Double>,
    x: Double,
    y: Double,
    spanX: Double,
    spanY: Double,
): Double? {
    val hx = max(spanX * 1e-5, 1e-9)
    val hy = max(spanY * 1e-5, 1e-9)
    return when (def) {
        is CurveDef.Explicit -> {
            val left = def.f.eval(x - hx, params)
            val right = def.f.eval(x + hx, params)
            if (left.isFinite() && right.isFinite()) (right - left) / (2 * hx) else null
        }

        is CurveDef.Implicit -> {
            val fx = (def.f.eval(x + hx, params, y) - def.f.eval(x - hx, params, y)) / (2 * hx)
            val fy = (def.f.eval(x, params, y + hy) - def.f.eval(x, params, y - hy)) / (2 * hy)
            if (!fx.isFinite() || !fy.isFinite()) return null
            val scale = max(abs(fx), abs(fy))
            if (scale < 1e-12) return null
            if (abs(fy) < scale * 1e-6) Double.NaN else -fx / fy
        }
    }
}

/* ------------------------------------------------------------------
 * 点解析
 * ---------------------------------------------------------------- */

/**
 * 把模型里的点解析成可绘制的坐标。
 *
 * 显式曲线上的点跟着 f(x) 走；隐式曲线上的点投影回曲线；交点重新求交。
 * 曲线被删、定义域外、交点消失时 [ResolvedPoint.defined] 为 false，界面上置灰而不是画在错误的位置。
 */
internal fun resolveGraphPoints(
    points: List<GraphPoint>,
    curves: List<PlotFn>,
    params: Map<String, Double>,
    xMin: Double,
    xMax: Double,
    yMin: Double,
    yMax: Double,
): List<ResolvedPoint> {
    if (points.isEmpty()) return emptyList()
    val spanX = (xMax - xMin).coerceAtLeast(1e-9)
    val spanY = (yMax - yMin).coerceAtLeast(1e-9)
    val byId = curves.associateBy { it.id }
    val parsedCache = HashMap<Int, CurveDef?>()

    fun defOf(id: Int): CurveDef? {
        if (parsedCache.containsKey(id)) return parsedCache[id]
        val fn = byId[id]
        val def = fn?.let { runCatching { parseCurve(it.mode, it.expr) }.getOrNull() }
        parsedCache[id] = def
        return def
    }

    return points.map { point ->
        when (point.kind) {
            PointKind.FREE -> ResolvedPoint(
                id = point.id,
                label = point.label,
                kind = point.kind,
                x = point.x,
                y = point.y,
                defined = point.x.isFinite() && point.y.isFinite(),
                visible = point.visible,
                colorArgb = null,
            )

            PointKind.ON_CURVE -> {
                val fn = byId[point.curveId]
                val def = defOf(point.curveId)
                if (fn == null || def == null) {
                    ResolvedPoint(point.id, point.label, point.kind, point.x, point.y, false, false, null)
                } else {
                    val domain = fn.effectiveDomain()
                    var x = point.x
                    var y = point.y
                    var defined = true
                    when (def) {
                        is CurveDef.Explicit -> {
                            if (!domain.contains(x)) {
                                defined = false
                                y = Double.NaN
                            } else {
                                y = def.f.eval(x, params)
                                if (!y.isFinite()) defined = false
                            }
                        }

                        is CurveDef.Implicit -> {
                            val projected = projectOntoImplicit(def, params, x, y, spanX, spanY)
                            if (projected == null) {
                                defined = false
                            } else {
                                x = projected.first
                                y = projected.second
                                if (!domain.contains(x)) defined = false
                            }
                        }
                    }
                    val slope = if (defined && point.showTangent) {
                        tangentSlopeOf(def, params, x, y, spanX, spanY)
                    } else {
                        null
                    }
                    ResolvedPoint(
                        id = point.id,
                        label = point.label,
                        kind = point.kind,
                        x = x,
                        y = y,
                        defined = defined,
                        visible = point.visible && fn.visible,
                        colorArgb = fn.colorArgb,
                        showTangent = point.showTangent,
                        tangentSlope = slope,
                    )
                }
            }

            PointKind.INTERSECTION -> {
                val fnA = byId[point.curveId]
                val fnB = byId[point.curveBId]
                val defA = defOf(point.curveId)
                val defB = defOf(point.curveBId)
                if (fnA == null || fnB == null || defA == null || defB == null) {
                    ResolvedPoint(point.id, point.label, point.kind, point.x, point.y, false, false, null)
                } else {
                    val refined = refineIntersection(
                        defA = defA,
                        defB = defB,
                        params = params,
                        seedX = point.x,
                        seedY = point.y,
                        spanX = spanX,
                        spanY = spanY,
                    )
                    if (refined == null) {
                        ResolvedPoint(
                            id = point.id,
                            label = point.label,
                            kind = point.kind,
                            x = point.x,
                            y = point.y,
                            defined = false,
                            visible = false,
                            colorArgb = fnA.colorArgb,
                        )
                    } else {
                        ResolvedPoint(
                            id = point.id,
                            label = point.label,
                            kind = point.kind,
                            x = refined.first,
                            y = refined.second,
                            defined = true,
                            visible = point.visible && fnA.visible && fnB.visible,
                            colorArgb = fnA.colorArgb,
                        )
                    }
                }
            }
        }
    }
}

/* ------------------------------------------------------------------
 * 点击吸附
 * ---------------------------------------------------------------- */

internal data class SnapResult(
    val x: Double,
    val y: Double,
    val kind: PointKind,
    val curveId: Int = 0,
    val curveBId: Int = 0,
)

/**
 * 把点击位置吸附成点。
 *
 * 优先级：交点 > 曲线 > 坐标轴 / 网格 > 自由点；半径都按屏幕像素算，
 * 所以放大缩小后手感一致。交点工具只返回交点，附近没有交点时返回 null。
 *
 * [curves] 与 [series] 必须同序（都是「可见且能解析」的曲线），
 * [pxPerUnitX] / [pxPerUnitY] 是每单位数据坐标占多少像素。
 */
internal fun snapTap(
    tapX: Double,
    tapY: Double,
    tool: PointTool,
    snapping: Boolean,
    curves: List<Pair<PlotFn, CurveDef>>,
    series: List<Series>,
    intersections: List<PlotPoint>,
    params: Map<String, Double>,
    xMin: Double,
    xMax: Double,
    yMin: Double,
    yMax: Double,
    pxPerUnitX: Double,
    pxPerUnitY: Double,
    intersectionRadiusPx: Double,
    curveRadiusPx: Double,
    axisRadiusPx: Double,
    gridRadiusPx: Double,
    gridStepX: Double,
    gridStepY: Double,
): SnapResult? {
    fun screenDistance(x: Double, y: Double): Double =
        hypot((x - tapX) * pxPerUnitX, (y - tapY) * pxPerUnitY)

    var bestIntersection: PlotPoint? = null
    if (snapping && intersections.isNotEmpty()) {
        var bestDistance = Double.MAX_VALUE
        intersections.forEach { candidate ->
            val distance = screenDistance(candidate.x, candidate.y)
            if (distance <= intersectionRadiusPx && distance < bestDistance) {
                bestDistance = distance
                bestIntersection = candidate
            }
        }
    }

    if (tool == PointTool.INTERSECTION) {
        val hit = bestIntersection ?: return null
        val owners = nearestCurveIndices(hit.x, hit.y, curves, series, xMin, xMax, yMin, yMax)
        if (owners.size < 2) return null
        return SnapResult(
            x = hit.x,
            y = hit.y,
            kind = PointKind.INTERSECTION,
            curveId = curves[owners[0]].first.id,
            curveBId = curves[owners[1]].first.id,
        )
    }

    bestIntersection?.let { hit ->
        val owners = nearestCurveIndices(hit.x, hit.y, curves, series, xMin, xMax, yMin, yMax)
        if (owners.size >= 2) {
            return SnapResult(
                x = hit.x,
                y = hit.y,
                kind = PointKind.INTERSECTION,
                curveId = curves[owners[0]].first.id,
                curveBId = curves[owners[1]].first.id,
            )
        }
        if (owners.size == 1) {
            return SnapResult(hit.x, hit.y, PointKind.ON_CURVE, curveId = curves[owners[0]].first.id)
        }
    }

    if (snapping) {
        var bestCurve: SnapResult? = null
        var bestDistance = Double.MAX_VALUE
        curves.forEachIndexed { index, (fn, def) ->
            val candidate = nearestPointOnCurve(
                fn = fn,
                def = def,
                series = series.getOrNull(index),
                tapX = tapX,
                tapY = tapY,
                params = params,
                xMin = xMin,
                xMax = xMax,
                yMin = yMin,
                yMax = yMax,
            ) ?: return@forEachIndexed
            val distance = screenDistance(candidate.first, candidate.second)
            if (distance <= curveRadiusPx && distance < bestDistance) {
                bestDistance = distance
                bestCurve = SnapResult(candidate.first, candidate.second, PointKind.ON_CURVE, fn.id)
            }
        }
        bestCurve?.let { return it }
    }

    var x = tapX
    var y = tapY
    if (snapping) {
        val unitX = pxPerUnitX.coerceAtLeast(1e-12)
        val unitY = pxPerUnitY.coerceAtLeast(1e-12)
        x = snapCoordinate(tapX, gridStepX, gridRadiusPx / unitX, axisRadiusPx / unitX)
        y = snapCoordinate(tapY, gridStepY, gridRadiusPx / unitY, axisRadiusPx / unitY)
    }
    return SnapResult(x, y, PointKind.FREE)
}

/** 坐标轴优先于网格：贴轴时直接取 0，否则在刻度容差内吸到最近的网格线。 */
private fun snapCoordinate(
    value: Double,
    step: Double,
    gridTolerance: Double,
    axisTolerance: Double,
): Double {
    if (abs(value) <= axisTolerance) return 0.0
    if (step.isFinite() && step > 0) {
        val snapped = round(value / step) * step
        if (abs(value - snapped) <= gridTolerance) return snapped
    }
    return value
}

/** 离点击位置最近的点，按数据坐标归一化比较（隐式曲线没有 f(x) 可代，只能找采样折线）。 */
private fun nearestPointOnSeries(
    series: Series,
    x: Double,
    y: Double,
    spanX: Double,
    spanY: Double,
): Pair<Double, Double>? {
    var best: Pair<Double, Double>? = null
    var bestDistance = Double.MAX_VALUE
    val stride = max(1, series.segments.size / 4_000)
    var index = 0
    while (index < series.segments.size) {
        series.segments[index].forEach { point ->
            val dx = (point.first - x) / spanX
            val dy = (point.second - y) / spanY
            val distance = dx * dx + dy * dy
            if (distance < bestDistance) {
                bestDistance = distance
                best = point
            }
        }
        index += stride
    }
    return best
}

/** 一条曲线上离点击位置最近的点；显式直接取同 x 处的函数值，隐式先找采样点再投影回曲线。 */
private fun nearestPointOnCurve(
    fn: PlotFn,
    def: CurveDef,
    series: Series?,
    tapX: Double,
    tapY: Double,
    params: Map<String, Double>,
    xMin: Double,
    xMax: Double,
    yMin: Double,
    yMax: Double,
): Pair<Double, Double>? {
    val spanX = (xMax - xMin).coerceAtLeast(1e-9)
    val spanY = (yMax - yMin).coerceAtLeast(1e-9)
    return when (def) {
        is CurveDef.Explicit -> {
            val domain = fn.effectiveDomain()
            val lo = maxOf(xMin, domain.start ?: xMin)
            val hi = minOf(xMax, domain.end ?: xMax)
            if (hi < lo) {
                null
            } else {
                val x = tapX.coerceIn(lo, hi)
                val y = def.f.eval(x, params)
                if (y.isFinite()) x to y else null
            }
        }

        is CurveDef.Implicit -> {
            // 场景比当前曲线慢一拍时序列还没生成，这时用点击位置本身当起点，
            // 隐式曲线照样能吸附，不会白白落成一个自由点。
            val seeds = buildList {
                series?.let { s -> nearestPointOnSeries(s, tapX, tapY, spanX, spanY)?.let(::add) }
                add(tapX to tapY)
            }
            seeds.mapNotNull { (seedX, seedY) ->
                projectOntoImplicit(def, params, seedX, seedY, spanX, spanY)
            }.minByOrNull { (x, y) ->
                val dx = (x - tapX) / spanX
                val dy = (y - tapY) / spanY
                dx * dx + dy * dy
            }
        }
    }
}

/** 找出经过交点的那两条曲线（取采样折线离它最近的两个）。 */
private fun nearestCurveIndices(
    x: Double,
    y: Double,
    curves: List<Pair<PlotFn, CurveDef>>,
    series: List<Series>,
    xMin: Double,
    xMax: Double,
    yMin: Double,
    yMax: Double,
): List<Int> {
    val spanX = (xMax - xMin).coerceAtLeast(1e-12)
    val spanY = (yMax - yMin).coerceAtLeast(1e-12)
    val ranked = curves.indices.mapNotNull { index ->
        val s = series.getOrNull(index) ?: return@mapNotNull null
        var best = Double.MAX_VALUE
        val stride = max(1, s.segments.size / 4_000)
        var i = 0
        while (i < s.segments.size) {
            s.segments[i].forEach { point ->
                val dx = (point.first - x) / spanX
                val dy = (point.second - y) / spanY
                val distance = dx * dx + dy * dy
                if (distance < best) best = distance
            }
            i += stride
        }
        if (best == Double.MAX_VALUE) null else index to sqrt(best)
    }.sortedBy { it.second }
    return ranked.take(2).filter { it.second <= 0.01 }.map { it.first }
}
