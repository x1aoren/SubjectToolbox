package cn.stb.feature.math

import java.util.Locale
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.log10
import kotlin.math.max
import kotlin.math.sqrt

/* ------------------------------------------------------------------
 * 绘图数据模型与采样策略
 *
 * 这里只放纯计算（不依赖 Compose / Android），UI 与单测共用：
 * - 显式函数按屏幕像素密度采样，一张画布宽多少像素就采多少点，
 *   缩放/平板尺寸变化后线条密度跟着走，不再出现 700 点在宽屏上拉成折线；
 * - 隐式方程按像素决定网格，线段过多时自动降采样重算，
 *   宁可粗一点也不留下「一片空白」或把 GPU 压到画不出帧；
 * - 交点坐标在同一次采样里顺手求出来（沿已采样折线找符号变化 + 二分逼近）。
 * ---------------------------------------------------------------- */

/** 一个点（数据坐标，不是像素）。交点标注与测试都用它。 */
internal data class PlotPoint(val x: Double, val y: Double)

/** 一条曲线画出来的结果：颜色 + 若干段折线（数据坐标）。 */
internal data class Series(
    val colorArgb: Long,
    val segments: List<List<Pair<Double, Double>>>,
    /** 隐式等值线：拼接后的折线，绘制时再做一次平滑，消掉网格带来的台阶感。 */
    val smooth: Boolean = false,
    /** 等值线密到无法逐条描画时的半透明覆盖块（仅高频隐式曲线使用）。 */
    val coverage: List<CoverageRect> = emptyList(),
)

internal data class PlotData(
    val xMin: Double,
    val xMax: Double,
    val yMin: Double,
    val yMax: Double,
    val series: List<Series>,
    /** 同一坐标系里两两曲线的交点，已按视野裁剪、去重并限量。 */
    val intersections: List<PlotPoint> = emptyList(),
    /** 曲线与 x 轴、y 轴的交点，同样已裁剪、去重并限量。 */
    val axisIntersections: List<PlotPoint> = emptyList(),
)

/** 缩放上限（放大）：可视宽度最小 0.05，再小屏幕上一屏只剩几个像素的信息量。 */
internal const val MIN_X_SPAN = 0.05

/**
 * 缩放下限（缩小）：可视宽度最大 50000（原 5000）。
 *
 * 用来观察 x^2、e^x 这类在远处才拉开差距的函数；再大刻度数字会宽到摆不下。
 */
internal const val MAX_X_SPAN = 50_000.0

/** 单条隐式曲线最多保留的线段数：超过就降采样重算，保证始终有一帧能画出来。 */
internal const val MAX_IMPLICIT_SEGMENTS = 16_000

/** 隐式网格的像素预算：格子总数不越过它，极端函数也不会把计算拖到几百毫秒。 */
private const val MAX_IMPLICIT_CELLS = 180_000.0

/** 一张图上最多标注多少个交点，再多就只剩一团墨点。 */
internal const val MAX_INTERSECTIONS = 16

/**
 * 采样参数。
 *
 * [interactive] 为 true 表示正在拖动/缩放：降低采样密度，优先保证手势跟手；
 * 手停稳后 UI 会再算一次细的。默认值对应平板横屏的一屏绘图区，单测也用它。
 */
internal data class PlotOptions(
    val widthPx: Int = 1000,
    val heightPx: Int = 0,
    val interactive: Boolean = false,
    val showIntersections: Boolean = false,
    /**
     * 作图页签用来吸附：即使「显示交点坐标」关着，也把交点算出来当吸附目标。
     * 显示仍然由 showIntersections 控制，这里只影响计算。
     */
    val collectIntersections: Boolean = false,
    /** 「显示交点坐标」的子开关：把曲线与坐标轴的交点也一起标出来。 */
    val showAxisIntersections: Boolean = false,
    /** 采样过程中周期性询问；返回 false 时尽早收工（手势期间旧计算会被新计算取消）。 */
    val isActive: () -> Boolean = { true },
)

/** 解析后的曲线：公式 + 采样结果，求交点时要成对使用。 */
private data class ParsedCurve(val fn: PlotFn, val def: CurveDef)

private data class ImplicitSample(
    val segments: List<List<Pair<Double, Double>>>,
    val coverage: List<CoverageRect> = emptyList(),
)

/**
 * 把若干条曲线合成一张图：共用同一个 x 窗口与 y 轴范围，各自采样。
 *
 * 显式函数按 x 采样，能正确处理渐近线；带等号的方程走 marching squares 提等值线。
 * 解析失败的曲线直接跳过——学生正打到一半的表达式不该让整张图消失。
 * 每条曲线只在「定义域 ∩ 当前 x 窗口」里采样，避免把曲线画到绘图区外面。
 */
internal fun composePlot(
    curves: List<PlotFn>,
    xCenter: Double,
    xSpan: Double,
    yCenter: Double,
    params: Map<String, Double>,
    aspect: Double,
    options: PlotOptions = PlotOptions(),
): PlotData? {
    val parsed = curves.filter { it.visible }.mapNotNull { fn ->
        runCatching { parseCurve(fn.mode, fn.expr) }.getOrNull()?.let { ParsedCurve(fn, it) }
    }
    if (parsed.isEmpty()) return null
    if (!options.isActive()) return null

    val xMin = xCenter - xSpan / 2
    val xMax = xCenter + xSpan / 2

    // 视口完全由用户掌控（xCenter/xSpan/yCenter + 宽高比），不再按函数值自动缩放：
    // 拖动平移、修改表达式都不会让视野跳走。纵轴跨度 = 横轴跨度 × 宽高比，圆不会变形。
    val yHalf = (xSpan * aspect / 2).coerceAtLeast(1e-6)
    val yMin = yCenter - yHalf
    val yMax = yCenter + yHalf

    val count = explicitSampleCount(options)

    val series = parsed.map { parsedCurve ->
        val fn = parsedCurve.fn
        val def = parsedCurve.def
        val (drawMin, drawMax) = fn.effectiveDomain().xRange(xMin, xMax)
        var coverage: List<CoverageRect> = emptyList()
        val segments = if (drawMax <= drawMin) {
            emptyList()
        } else {
            when (def) {
                is CurveDef.Explicit -> def.f.sampleSegments(
                    xMin = drawMin,
                    xMax = drawMax,
                    count = count,
                    params = params,
                    yMin = yMin,
                    yMax = yMax,
                    isActive = options.isActive,
                )

                is CurveDef.Implicit -> {
                    val sampled = sampleImplicitCurve(
                        def = def,
                        xMin = drawMin,
                        xMax = drawMax,
                        yMin = yMin,
                        yMax = yMax,
                        params = params,
                        aspect = aspect,
                        options = options,
                    )
                    coverage = sampled.coverage
                    // 密集模式的点之间本来就没有连接关系，不做拼接
                    if (sampled.coverage.isNotEmpty()) sampled.segments else linkSegments(sampled.segments)
                }
            }
        }
        Series(
            colorArgb = fn.colorArgb,
            segments = segments,
            smooth = def is CurveDef.Implicit,
            coverage = coverage,
        )
    }

    // 交点标注只在细算时求：拖动过程中每帧都求一遍交点是纯浪费，手一停就会补上。
    // 作图页签即使关掉显示也要算，点击吸附到交点依赖它。
    val intersections = if (
        (options.showIntersections || options.collectIntersections) &&
        !options.interactive &&
        series.size > 1
    ) {
        findIntersections(
            curves = parsed.map { it.def }.zip(series),
            params = params,
            xMin = xMin,
            xMax = xMax,
            yMin = yMin,
            yMax = yMax,
            isActive = options.isActive,
        )
    } else {
        emptyList()
    }

    // 与坐标轴的交点单条曲线也要标，所以不看 series.size；它是「显示交点坐标」的子开关
    val axisIntersections = if (
        options.showIntersections && options.showAxisIntersections && !options.interactive
    ) {
        findAxisIntersections(
            curves = parsed.map { it.fn to it.def },
            params = params,
            xMin = xMin,
            xMax = xMax,
            yMin = yMin,
            yMax = yMax,
            isActive = options.isActive,
        )
    } else {
        emptyList()
    }

    return PlotData(
        xMin = xMin,
        xMax = xMax,
        yMin = yMin,
        yMax = yMax,
        series = series,
        intersections = intersections,
        axisIntersections = axisIntersections,
    )
}

/**
 * 显式函数的采样点数：跟着画布宽度走，约 1.7 点 / 像素（交互中降到 0.9）。
 *
 * 之前固定 700 点，平板横屏一屏一千多像素时每两个像素才一个点，
 * 陡峭段自然被拉成折线——这就是「锯齿」的来源。按像素采样后粗细一致。
 */
private fun explicitSampleCount(options: PlotOptions): Int {
    val width = options.widthPx.coerceIn(320, 4096)
    val perPixel = if (options.interactive) 0.9 else 1.7
    return (width * perPixel).toInt().coerceIn(600, 4096)
}

/**
 * 隐式方程的网格采样。
 *
 * 网格边长按像素取（细算从 2.4px 起步，交互中从 12px 起步），再按 16px 网格粗扫
 * 估算的线条密度放大到「一次能画完」的大小：sin(x*y) 放大或平移到线条极密的区域时，
 * 宁可粗一点也不截断成虚线，更不会一帧都出不来。细算时保留最多 16000 段给绘制用。
 */
private fun sampleImplicitCurve(
    def: CurveDef.Implicit,
    xMin: Double,
    xMax: Double,
    yMin: Double,
    yMax: Double,
    params: Map<String, Double>,
    aspect: Double,
    options: PlotOptions,
): ImplicitSample {
    val width = options.widthPx.coerceIn(320, 4096).toFloat()
    val height = (if (options.heightPx > 0) options.heightPx.toFloat() else (width * aspect).toFloat())
        .coerceIn(240f, 4096f)

    val f = { x: Double, y: Double -> def.f.eval(x, params, y) }

    // 拖动中允许更粗的网格和更少的线段：手势优先，手停 350ms 后再按细精度重算
    val baseCell = if (options.interactive) 12f else 2.4f
    val maxSegments = if (options.interactive) 1_600 else MAX_IMPLICIT_SEGMENTS

    fun sample(cell: Float, limit: Int, refineDepth: Int = 0) = sampleImplicit(
        f = f,
        xMin = xMin,
        xMax = xMax,
        yMin = yMin,
        yMax = yMax,
        cols = ceil(width / cell).toInt().coerceIn(24, 640),
        rows = ceil(height / cell).toInt().coerceIn(24, 640),
        maxSegments = limit,
        isActive = options.isActive,
        refineDepth = refineDepth,
    )

    // 先粗扫一遍估算线条密度：sin(x*y) 在放大/平移后可能每屏上十万段，
    // 直接细算会撞上「线段上限」被截断，画出来是一截一截的虚线。
    // 按 16px 网格的实测段数反推合适的格子大小（密集时大致按 1/cell² 增长），
    // 保证一次就算完整，宁可粗一点也不留断线。
    val probeCell = 16f
    val probe = sample(probeCell, 60_000)
    val estimatedCell = if (probe.size >= 100) {
        probeCell * sqrt(probe.size / maxSegments.toDouble()).toFloat()
    } else {
        0f
    }
    // 16px 粗扫本身也会被高频函数混叠，只能当“疑似过密”的廉价筛子；
    // 是否真的过密由 sampleImplicitDense 里的二维过零统计决定，
    // 普通视野（含默认范围的 sin(x*y)）仍走下面的平滑 marching squares。
    if (!options.interactive && probe.size >= 1_200) {
        // 等值线已经接近或超过像素分辨率时，任何“连接相邻交点”的算法都会
        // 被迫猜测拓扑，视觉上就是小闭环/褶皱。改为：可分辨处只画验证过的零点，
        // 过密处用淡色覆盖，从头到尾不连接任何两个“看起来相邻”的交点。
        val dense = sampleImplicitDense(
            f = f,
            xMin = xMin,
            xMax = xMax,
            yMin = yMin,
            yMax = yMax,
            width = width,
            height = height,
            maxRoots = 120_000,
            isActive = options.isActive,
        )
        if (dense.isDense) return ImplicitSample(dense.segments, dense.coverage)
    }
    var cell = baseCell
    if (estimatedCell > 0f) cell = maxOf(baseCell, estimatedCell)
    // 像素预算：格子总数太多时整体放大单元格
    val budgetCell = sqrt(width.toDouble() * height / MAX_IMPLICIT_CELLS).toFloat()
    if (cell < budgetCell) cell = budgetCell

    // 粗扫只负责估算密度；真正出图时再做局部细分与中点校验。直接放粗网格
    // 虽然能压低线段数，却会把相邻的双曲线拼成小闭环（用户看到的“褶皱”）。
    val refineDepth = if (options.interactive) 1 else 3
    var segments = sample(cell, maxSegments, refineDepth)
    var attempt = 0
    // 估算偏差（鞍点、密集边缘）导致仍然超限时，再放粗一两档；每一档仍做可靠性校验，
    // 不会为了凑线段预算重新启用未经验证的假曲线。
    while (segments.size >= maxSegments && attempt < 3) {
        cell *= 1.7f
        segments = sample(cell, maxSegments, refineDepth)
        attempt++
    }
    return ImplicitSample(segments)
}

/**
 * 等值线密到接近像素级时的绘制。
 *
 * marching squares 的优势是把等值线连成拓扑正确的路径；但相邻等值线只有几像素时，
 * 「连接哪两个交点」已不可判定，硬连就是用户看到的小闭环和褶皱。这里分两步：
 *
 * 1. 用 6px 方格做局部线性检验，得到与采样相位无关的“画得清 / 画不清”地图。
 *    画不清的格子（里面确实有等值线）只用淡色覆盖。
 * 2. 在画得清的格子里，沿横向和纵向扫描线二分求根，每个根画一个点；
 *    点距 2px、线宽更粗，所以点会连成连续曲线，却从不需要猜测点与点的连接关系。
 *
 * 所有被画出来的点都是原方程验证过的零点；画不清的区域只是覆盖，不产生假线条。
 */
private fun sampleImplicitDense(
    f: (Double, Double) -> Double,
    xMin: Double,
    xMax: Double,
    yMin: Double,
    yMax: Double,
    width: Float,
    height: Float,
    maxRoots: Int,
    isActive: () -> Boolean,
): DenseSample {
    val unitsPerPxX = ((xMax - xMin) / width).coerceAtLeast(1e-12)
    val unitsPerPxY = ((yMax - yMin) / height).coerceAtLeast(1e-12)
    val cellPx = 6
    val gridCols = ceil(width / cellPx).toInt().coerceIn(1, 1_024)
    val gridRows = ceil(height / cellPx).toInt().coerceIn(1, 1_024)
    val maxCols = ceil(width).toInt()
    val maxRows = ceil(height).toInt()

    fun xAt(px: Double) = xMin + px * unitsPerPxX
    fun yAt(py: Double) = yMin + py * unitsPerPxY

    /**
     * 局部线性检验：每个 6px 方格取四角、四边中点和中心共 9 个样本。
     * 中心 / 边中点的真实值与四角双线性插值一致，说明函数在这一格里近似线性，
     * 等值线画得清；偏差大说明格里挤了多条等值线（或曲率极高），只能覆盖。
     *
     * 采样节点必须抖动：等距采样高频函数时，某些相位下样本会呈现出周期性的
     * “假线性 / 假稀疏”窗口，无论用一个格子的样本数过零还是做线性检验都会被骗。
     */
    val nodePx = 3
    val nodeCols = ceil(width / nodePx).toInt().coerceIn(1, 2_048)
    val nodeRows = ceil(height / nodePx).toInt().coerceIn(1, 1_024)
    // 节点位置做确定性抖动（±0.9px）。等距采样高频函数时，某些相位下相邻样本会
    // “看起来一样”，被误判成线性；抖动后真正线性的区域仍然线性，高频区域无法伪装。
    fun jitter(index: Int, salt: Int): Double {
        var hash = index * 3_747_613_93 + salt * 668_265_263
        hash = (hash xor (hash shr 13)) * 1_274_126_177
        hash = hash xor (hash shr 16)
        return ((hash and 0xFFFF).toDouble() / 65_535.0 - 0.5) * 1.8
    }
    fun nodeX(c: Int) = xAt(minOf(c * nodePx, maxCols) + jitter(c, 11))
    fun nodeY(r: Int) = yAt(minOf(r * nodePx, maxRows) + jitter(r, 23))
    val nodeXs = DoubleArray(nodeCols + 1) { c -> nodeX(c) }
    val nodeYs = DoubleArray(nodeRows + 1) { r -> nodeY(r) }
    val nodes = Array(nodeRows + 1) { r ->
        val y = nodeYs[r]
        DoubleArray(nodeCols + 1) { c -> f(nodeXs[c], y) }
    }

    val resolvable = BooleanArray(gridCols * gridRows)
    val tint = BooleanArray(gridCols * gridRows)
    val zeroEvidence = BooleanArray(gridCols * gridRows)
    var nonlinearCells = 0
    for (row in 0 until gridRows) {
        val r0 = row * 2
        val r1 = minOf(r0 + 2, nodeRows)
        val rm = (r0 + r1) / 2
        for (column in 0 until gridCols) {
            val c0 = column * 2
            val c1 = minOf(c0 + 2, nodeCols)
            val cm = (c0 + c1) / 2
            val bottomLeft = nodes[r0][c0]
            val bottomRight = nodes[r0][c1]
            val topRight = nodes[r1][c1]
            val topLeft = nodes[r1][c0]
            val centre = nodes[rm][cm]
            val midBottom = nodes[r0][cm]
            val midRight = nodes[rm][c1]
            val midTop = nodes[r1][cm]
            val midLeft = nodes[rm][c0]
            val samples = doubleArrayOf(bottomLeft, bottomRight, topRight, topLeft, centre, midBottom, midRight, midTop, midLeft)
            var scale = 1e-9
            var allFinite = true
            var mixedSigns = false
            var touchesZero = false
            var previousSign = 0
            samples.forEach { value ->
                if (!value.isFinite()) allFinite = false
                scale = maxOf(scale, abs(value))
                if (value == 0.0) touchesZero = true
                val sign = when {
                    value > 0 -> 1
                    value < 0 -> -1
                    else -> 0
                }
                if (previousSign != 0 && sign != 0 && sign != previousSign) mixedSigns = true
                if (sign != 0) previousSign = sign
            }
            fun linearError(actual: Double, a: Double, b: Double) = abs(actual - (a + b) / 2)
            val error = maxOf(
                abs(centre - (bottomLeft + bottomRight + topRight + topLeft) / 4),
                linearError(midBottom, bottomLeft, bottomRight),
                linearError(midRight, bottomRight, topRight),
                linearError(midTop, topLeft, topRight),
                linearError(midLeft, bottomLeft, topLeft),
            )
            val cell = row * gridCols + column
            val linear = allFinite && error <= scale * LINEAR_TOLERANCE
            resolvable[cell] = linear
            // 格里有等值线经过的证据：变号、恰好为 0，或某个样本已贴近 0（相对格内幅值）。
            // 像 sin(x*y)+2 这种整格都不含零线的函数，再“密”也不该着色。
            zeroEvidence[cell] = allFinite && (mixedSigns || touchesZero || samples.any { abs(it) <= scale * 0.3 })
            tint[cell] = !linear && allFinite
            if (tint[cell] && zeroEvidence[cell]) nonlinearCells++
        }
    }

    // 高频函数的 9 个样本偶尔全部离 0 较远，会留下零星的“白点”格子；
    // 周围一圈多数格子都有零线经过时，把它一并着色（形态学闭运算）。
    for (row in 0 until gridRows) {
        for (column in 0 until gridCols) {
            val cell = row * gridCols + column
            if (!tint[cell] || zeroEvidence[cell]) continue
            var neighbours = 0
            for (yy in maxOf(0, row - 1)..minOf(gridRows - 1, row + 1)) {
                for (xx in maxOf(0, column - 1)..minOf(gridCols - 1, column + 1)) {
                    if (zeroEvidence[yy * gridCols + xx]) neighbours++
                }
            }
            if (neighbours < 2) tint[cell] = false
        }
    }

    // 默认视野等一般情况仍交给平滑 marching squares；只有大面积画不清才切换表达方式
    if (nonlinearCells < 20 || nonlinearCells < resolvable.size * 0.6) {
        return DenseSample(emptyList(), emptyList(), isDense = false)
    }

    val coverage = ArrayList<CoverageRect>()
    for (row in 0 until gridRows) {
        for (column in 0 until gridCols) {
            if (!tint[row * gridCols + column]) continue
            coverage += CoverageRect(
                xMin = xAt((column * cellPx).toDouble()),
                yMin = yAt((row * cellPx).toDouble()),
                xMax = xAt(((column + 1) * cellPx).toDouble()),
                yMax = yAt(((row + 1) * cellPx).toDouble()),
                alpha = TINT_ALPHA,
            )
        }
    }

    fun refineRoot(lo0: Double, hi0: Double, vLo0: Double, vHi0: Double, at: (Double) -> Double): Double? {
        var lo = lo0
        var hi = hi0
        var vLo = vLo0
        repeat(24) {
            val mid = (lo + hi) / 2
            val value = at(mid)
            if (!value.isFinite()) return null
            if ((vLo < 0) == (value < 0)) {
                lo = mid
                vLo = value
            } else {
                hi = mid
            }
        }
        val root = (lo + hi) / 2
        val residual = at(root)
        // 排除跨极点产生的假根：连续函数二分后残差会明显小于端点变化量
        val tolerance = maxOf(abs(vLo0), abs(vHi0), 1e-9) * 0.08
        return if (residual.isFinite() && abs(residual) <= tolerance) root else null
    }

    /**
     * 沿一条扫描线只走非过密的格子：按 1px 采点，符号变化处在像素坐标里二分。
     * 整段都等于 0（例如 sin(x*y) 的坐标轴）只在进入零段时记一个点，避免一整排重复点。
     * 返回 false 表示点数预算已用完。
     */
    fun scanLine(
        lengthPx: Int,
        resolvableAlongLine: BooleanArray,
        valueAt: (Double) -> Double,
        emit: (Double) -> Boolean,
    ): Boolean {
        var previous = valueAt(0.0)
        var cell = 0
        while (cell < resolvableAlongLine.size) {
            if (!resolvableAlongLine[cell]) {
                val boundary = minOf(lengthPx, (cell + 1) * cellPx)
                previous = valueAt(boundary.toDouble())
                cell++
                continue
            }
            val end = minOf(lengthPx, (cell + 1) * cellPx)
            var position = cell * cellPx
            while (position < end) {
                val next = minOf(end, position + 1)
                val value = valueAt(next.toDouble())
                if (previous.isFinite() && value.isFinite()) {
                    val root = when {
                        previous == 0.0 -> null
                        value == 0.0 -> next.toDouble()
                        (previous < 0) != (value < 0) -> refineRoot(position.toDouble(), next.toDouble(), previous, value, valueAt)
                        else -> null
                    }
                    if (root != null && !emit(root)) return false
                }
                previous = value
                position = next
            }
            cell++
        }
        return true
    }

    fun collect(stepPx: Int): Pair<List<List<Pair<Double, Double>>>, Boolean> {
        val dots = ArrayList<List<Pair<Double, Double>>>(maxRoots.coerceAtMost(16_384))
        fun emit(x: Double, y: Double): Boolean {
            if (dots.size >= maxRoots) return false
            // 0.4px 的短线配合圆头线帽就是一个点；不依赖梯度，也不会把相邻曲线连起来
            dots += listOf(x to y, (x + 0.4 * unitsPerPxX) to y)
            return true
        }

        val horizontalCells = BooleanArray(gridCols)
        val horizontalLines = ceil(height / stepPx).toInt()
        for (line in 0..horizontalLines) {
            if (line % 8 == 0 && !isActive()) return dots to false
            val linePx = minOf(line * stepPx, maxRows)
            val lineCell = minOf(linePx / cellPx, gridRows - 1)
            for (column in 0 until gridCols) {
                horizontalCells[column] = resolvable[lineCell * gridCols + column]
            }
            val y = yAt(linePx.toDouble())
            scanLine(maxCols, horizontalCells, { px -> f(xAt(px), y) }) { px -> emit(xAt(px), y) }
                .let { if (!it) return dots to true }
        }

        val verticalCells = BooleanArray(gridRows)
        val verticalLines = ceil(width / stepPx).toInt()
        for (line in 0..verticalLines) {
            if (line % 8 == 0 && !isActive()) return dots to false
            val linePx = minOf(line * stepPx, maxCols)
            val lineCell = minOf(linePx / cellPx, gridCols - 1)
            for (row in 0 until gridRows) {
                verticalCells[row] = resolvable[row * gridCols + lineCell]
            }
            val x = xAt(linePx.toDouble())
            scanLine(maxRows, verticalCells, { py -> f(x, yAt(py)) }) { py -> emit(x, yAt(py)) }
                .let { if (!it) return dots to true }
        }
        return dots to false
    }

    var stepPx = 2
    var dots: List<List<Pair<Double, Double>>> = emptyList()
    repeat(3) {
        val (found, overflow) = collect(stepPx)
        dots = found
        if (!overflow) return DenseSample(dots, coverage)
        stepPx = ceil(stepPx * 1.6).toInt()
    }
    return DenseSample(dots, coverage)
}

/** 方格内真实值与双线性插值的允许偏差（相对于格内样本幅值）。 */
private const val LINEAR_TOLERANCE = 0.18

/** 画不清区域的着色：比曲线淡得多，只表示“这里有等值线”。 */
private const val TINT_ALPHA = 0.16f

/** 像素级过密区域的半透明覆盖块（数据坐标 + 不透明度）。 */
internal data class CoverageRect(
    val xMin: Double,
    val yMin: Double,
    val xMax: Double,
    val yMax: Double,
    val alpha: Float,
)

private data class DenseSample(
    val segments: List<List<Pair<Double, Double>>>,
    val coverage: List<CoverageRect>,
    /** 画面里确实有相当一部分区域密到画不清；否则调用方应走常规等值线。 */
    val isDense: Boolean = true,
)

/**
 * 把 marching squares 产出的短线段接成折线。
 *
 * 同一张网格上，相邻格子的线段端点算出来是同一对 double，因此可以按端点精确拼接。
 * 拼接后一条 sin(x*y) 的等值线从几百段碎线变成一条长折线：
 * - 建路径时 moveTo 少了两个数量级，绘制时圆头线帽也从每段两个减到每条两个；
 * - 相邻线段之间不会再有圆帽叠出来的「小疙瘩」，视觉上更顺。
 */
internal fun linkSegments(
    raw: List<List<Pair<Double, Double>>>,
): List<List<Pair<Double, Double>>> {
    if (raw.size < 2) return raw

    val lines = ArrayList<ArrayDeque<Pair<Double, Double>>>()
    val heads = HashMap<Pair<Double, Double>, Int>()
    val tails = HashMap<Pair<Double, Double>, Int>()

    fun headOf(index: Int, point: Pair<Double, Double>): Boolean =
        lines[index].firstOrNull() == point

    fun tailOf(index: Int, point: Pair<Double, Double>): Boolean =
        lines[index].lastOrNull() == point

    for (segment in raw) {
        if (segment.size != 2) {
            // 显式函数的折线本来就是一整段，原样保留
            lines += ArrayDeque(segment)
            continue
        }
        val a = segment[0]
        val b = segment[1]

        val tailLine = tails[a]
        if (tailLine != null && tailLine < lines.size && tailOf(tailLine, a)) {
            lines[tailLine].addLast(b)
            tails.remove(a)
            tails[b] = tailLine
            continue
        }

        val headLine = heads[b]
        if (headLine != null && headLine < lines.size && headOf(headLine, b)) {
            lines[headLine].addFirst(a)
            heads.remove(b)
            heads[a] = headLine
            continue
        }

        // 线段方向与已有折线相反：接到头部 / 尾部
        val headLineA = heads[a]
        if (headLineA != null && headLineA < lines.size && headOf(headLineA, a)) {
            lines[headLineA].addFirst(b)
            heads.remove(a)
            heads[b] = headLineA
            continue
        }

        val tailLineB = tails[b]
        if (tailLineB != null && tailLineB < lines.size && tailOf(tailLineB, b)) {
            lines[tailLineB].addLast(a)
            tails.remove(b)
            tails[a] = tailLineB
            continue
        }

        val index = lines.size
        lines += ArrayDeque(listOf(a, b))
        heads[a] = index
        tails[b] = index
    }

    return lines.map { it.toList() }
}

/**
 * 求两条曲线的交点。
 *
 * 做法：沿前一条曲线已经采样好的折线走，把后一条曲线的「带符号距离」代进去
 * （显式是 y−f(x)，隐式就是 F(x,y)），符号变化处沿折线二分逼近。
 * 这样显式 / 隐式两两组合都能算，不用为每种组合单独写求根器。
 */
internal fun findIntersections(
    curves: List<Pair<CurveDef, Series>>,
    params: Map<String, Double>,
    xMin: Double,
    xMax: Double,
    yMin: Double,
    yMax: Double,
    isActive: () -> Boolean = { true },
): List<PlotPoint> {
    if (curves.size < 2) return emptyList()

    val spanX = (xMax - xMin).coerceAtLeast(1e-12)
    val spanY = (yMax - yMin).coerceAtLeast(1e-12)
    val found = mutableListOf<PlotPoint>()

    fun addPoint(x: Double, y: Double) {
        if (x < xMin - spanX * 0.02 || x > xMax + spanX * 0.02) return
        if (y < yMin - spanY * 0.02 || y > yMax + spanY * 0.02) return
        // 4px 以内视为同一个交点：相邻网格段会各报一次
        val duplicate = found.any {
            abs(it.x - x) < spanX * 0.004 && abs(it.y - y) < spanY * 0.004
        }
        if (!duplicate) found += PlotPoint(x, y)
    }

    for (i in curves.indices) {
        val segments = curves[i].second.segments
        if (segments.isEmpty()) continue
        for (j in i + 1 until curves.size) {
            val signed = signedFunctionOf(curves[j].first, params)
            // 密度太高时按段抽稀，交点判定不必逐段都做
            val stride = ceil(segments.size / 900.0).toInt().coerceAtLeast(1)
            var index = 0
            while (index < segments.size) {
                val segment = segments[index]
                if (segment.size >= 2) {
                    var previous = segment[0]
                    var sPrevious = signed(previous.first, previous.second)
                    for (k in 1 until segment.size) {
                        val next = segment[k]
                        val sNext = signed(next.first, next.second)
                        if (sPrevious.isFinite() && sNext.isFinite()) {
                            if (sPrevious == 0.0) addPoint(previous.first, previous.second)
                            if (sNext == 0.0) addPoint(next.first, next.second)
                            if (sPrevious * sNext < 0.0) {
                                bisectIntersection(
                                    x0 = previous.first,
                                    y0 = previous.second,
                                    x1 = next.first,
                                    y1 = next.second,
                                    s0 = sPrevious,
                                    s1 = sNext,
                                    signed = signed,
                                    addPoint = { x, y -> addPoint(x, y) },
                                )
                            }
                        }
                        previous = next
                        sPrevious = sNext
                    }
                }
                index += stride
                if (!isActive()) return spreadIntersections(found)
            }
        }
    }
    return spreadIntersections(found)
}

/**
 * 求曲线与坐标轴的交点。
 *
 * 与曲线之间的交点不同，这里直接把轴上的点代进去扫：x 轴就是 y=0，沿 x 采样；
 * y 轴就是 x=0，隐式方程沿 y 采样。显式函数的纵轴截距只有一个点 (0, f(0))。
 * 曲线本身贴着轴走（整段都是 0）时不记点，否则会沿轴标出一排重复坐标。
 */
internal fun findAxisIntersections(
    curves: List<Pair<PlotFn, CurveDef>>,
    params: Map<String, Double>,
    xMin: Double,
    xMax: Double,
    yMin: Double,
    yMax: Double,
    isActive: () -> Boolean = { true },
): List<PlotPoint> {
    val spanX = (xMax - xMin).coerceAtLeast(1e-12)
    val spanY = (yMax - yMin).coerceAtLeast(1e-12)
    val found = mutableListOf<PlotPoint>()
    val scanSteps = 800

    fun addPoint(x: Double, y: Double) {
        if (x < xMin - spanX * 0.02 || x > xMax + spanX * 0.02) return
        if (y < yMin - spanY * 0.02 || y > yMax + spanY * 0.02) return
        val duplicate = found.any {
            abs(it.x - x) < spanX * 0.004 && abs(it.y - y) < spanY * 0.004
        }
        if (!duplicate) found += PlotPoint(x, y)
    }

    fun scanAxis(
        start: Double,
        end: Double,
        valueAt: (Double) -> Double,
        toPoint: (Double) -> PlotPoint,
    ) {
        var previousT = start
        var previous = valueAt(start)
        for (step in 1..scanSteps) {
            val t = start + (end - start) * step / scanSteps
            val value = valueAt(t)
            if (previous.isFinite() && value.isFinite()) {
                if (value == 0.0 && previous != 0.0) {
                    val point = toPoint(t)
                    addPoint(point.x, point.y)
                }
                if (previous * value < 0.0) {
                    val root = bisectAxisRoot(previousT, t, previous, value, valueAt)
                    if (root != null) {
                        val point = toPoint(root)
                        addPoint(point.x, point.y)
                    }
                }
            }
            previousT = t
            previous = value
            if (step % 64 == 0 && !isActive()) return
        }
    }

    for ((fn, def) in curves) {
        if (!isActive()) break
        val domain = fn.effectiveDomain()
        when (def) {
            is CurveDef.Explicit -> {
                if (0.0 in yMin..yMax) {
                    scanAxis(
                        start = xMin,
                        end = xMax,
                        valueAt = { x -> if (domain.contains(x)) def.f.eval(x, params) else Double.NaN },
                        toPoint = { x -> PlotPoint(x, 0.0) },
                    )
                }
                if (0.0 in xMin..xMax && domain.contains(0.0)) {
                    val y = def.f.eval(0.0, params)
                    if (y.isFinite()) addPoint(0.0, y)
                }
            }

            is CurveDef.Implicit -> {
                if (0.0 in yMin..yMax) {
                    scanAxis(
                        start = xMin,
                        end = xMax,
                        valueAt = { x ->
                            if (domain.contains(x)) def.f.eval(x, params, 0.0) else Double.NaN
                        },
                        toPoint = { x -> PlotPoint(x, 0.0) },
                    )
                }
                if (0.0 in xMin..xMax && domain.contains(0.0)) {
                    scanAxis(
                        start = yMin,
                        end = yMax,
                        valueAt = { y -> def.f.eval(0.0, params, y) },
                        toPoint = { y -> PlotPoint(0.0, y) },
                    )
                }
            }
        }
    }
    return spreadIntersections(found)
}

/** 沿一条轴在两点之间二分求零点，残差过大（跨极点）的假根剔掉。 */
private fun bisectAxisRoot(
    lo0: Double,
    hi0: Double,
    vLo0: Double,
    vHi0: Double,
    valueAt: (Double) -> Double,
): Double? {
    var lo = lo0
    var hi = hi0
    var vLo = vLo0
    repeat(24) {
        val mid = (lo + hi) / 2
        val value = valueAt(mid)
        if (!value.isFinite()) return null
        if ((vLo < 0) == (value < 0)) {
            lo = mid
            vLo = value
        } else {
            hi = mid
        }
    }
    val root = (lo + hi) / 2
    val residual = valueAt(root)
    val tolerance = maxOf(abs(vLo0), abs(vHi0), 1e-9) * 0.05
    return if (residual.isFinite() && abs(residual) <= tolerance) root else null
}

/** 显式 → y−f(x)，隐式 → F(x,y)。交点处两者的值都为 0。 */
private fun signedFunctionOf(
    def: CurveDef,
    params: Map<String, Double>,
): (Double, Double) -> Double = when (def) {
    is CurveDef.Explicit -> { x, y -> y - def.f.eval(x, params) }
    is CurveDef.Implicit -> { x, y -> def.f.eval(x, params, y) }
}

/**
 * 在两点之间二分求零点。
 *
 * 二分结束时再用一次残差校验：分母上出现极点（1/x 这类）时符号也会翻转，
 * 但二分点上的值会很大，据此把这些假交点剔掉。
 */
private fun bisectIntersection(
    x0: Double,
    y0: Double,
    x1: Double,
    y1: Double,
    s0: Double,
    s1: Double,
    signed: (Double, Double) -> Double,
    addPoint: (Double, Double) -> Unit,
) {
    var lo = 0.0
    var hi = 1.0
    var sLo = s0
    for (step in 0 until 24) {
        val mid = (lo + hi) / 2
        val sMid = signed(x0 + (x1 - x0) * mid, y0 + (y1 - y0) * mid)
        if (!sMid.isFinite()) return
        if (sLo * sMid <= 0.0) {
            hi = mid
        } else {
            lo = mid
            sLo = sMid
        }
    }
    val t = (lo + hi) / 2
    val px = x0 + (x1 - x0) * t
    val py = y0 + (y1 - y0) * t
    val residual = signed(px, py)
    if (!residual.isFinite()) return
    // 真交点经过 24 次二分后残差接近 0；极点附近的假交点残差仍然很大
    val tolerance = (abs(s0) + abs(s1)).coerceAtLeast(1e-12) * 0.05
    if (abs(residual) <= tolerance) addPoint(px, py)
}

/**
 * 去重后按 x 均匀抽取：交点太密时（比如 sin(x) 与 sin(2x)）只保留分散的若干个，
 * 免得标注糊成一片。结果始终按 x 升序。
 */
private fun spreadIntersections(points: List<PlotPoint>): List<PlotPoint> {
    if (points.size <= MAX_INTERSECTIONS) return points.sortedBy { it.x }
    val sorted = points.sortedBy { it.x }
    return List(MAX_INTERSECTIONS) { index ->
        sorted[(index * (sorted.size - 1) / (MAX_INTERSECTIONS - 1)).coerceIn(0, sorted.lastIndex)]
    }.distinct()
}

/* ------------------------------------------------------------------
 * 刻度与坐标文字
 * ---------------------------------------------------------------- */

/**
 * 刻度标签：小数位数跟着刻度间隔走。
 *
 * 深度放大时刻度会小到 1e-4，原来固定最多 3 位小数会让所有刻度都显示成 0.000；
 * 现在按间隔算位数，间隔小于 1e-6 时改用科学计数法（否则一串 0 没法读）。
 */
internal fun formatAxisTick(value: Double, step: Double): String {
    if (!value.isFinite()) return ""
    val digits = if (step <= 0 || !step.isFinite()) {
        2
    } else {
        ceil(-log10(step) - 1e-9).toInt().coerceIn(0, 9)
    }
    val text = if (digits > 6) {
        String.format(Locale.US, "%.1e", value)
    } else {
        String.format(Locale.US, "%.${digits}f", value)
    }
    return normalizeZero(text)
}

/** 视野范围的文字：小数位数按跨度自适应，小跨度看得清两端差别，大跨度不拖一串零。 */
internal fun formatRangeValue(value: Double, span: Double): String {
    if (!value.isFinite()) return "—"
    val digits = when {
        span >= 1_000 -> 0
        else -> ceil(-log10(max(span, 1e-12) / 60.0)).toInt().coerceIn(2, 7)
    }
    val text = if (digits > 6) {
        String.format(Locale.US, "%.2e", value)
    } else {
        String.format(Locale.US, "%.${digits}f", value)
    }
    return normalizeZero(text)
}

private fun normalizeZero(text: String): String {
    if (text.isEmpty()) return text
    val negativeZero = text.startsWith("-") && text.drop(1).all { it == '0' || it == '.' }
    return if (negativeZero) text.substring(1) else text
}
