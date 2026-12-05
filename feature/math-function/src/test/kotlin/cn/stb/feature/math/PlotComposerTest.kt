package cn.stb.feature.math

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.sqrt

class PlotComposerTest {

    private fun plot(
        curves: List<PlotFn>,
        xCenter: Double = 0.0,
        xSpan: Double = 10.0,
        yCenter: Double = 0.0,
        aspect: Double = 0.6,
        params: Map<String, Double> = emptyMap(),
    ) = composePlot(curves, xCenter, xSpan, yCenter, params, aspect)

    @Test
    fun `两条曲线各自成序列并保留颜色`() {
        val result = plot(
            listOf(
                PlotFn(1, "sin(x)", 0xFF34558B),
                PlotFn(2, "cos(x)", 0xFFB4453A),
            ),
        )

        assertNotNull(result)
        assertEquals(2, result!!.series.size)
        assertEquals(0xFF34558B, result.series[0].colorArgb)
        assertEquals(0xFFB4453A, result.series[1].colorArgb)
    }

    @Test
    fun `隐藏的曲线不参与绘制`() {
        val result = plot(
            listOf(
                PlotFn(1, "sin(x)", 1L, visible = true),
                PlotFn(2, "cos(x)", 2L, visible = false),
            ),
        )

        assertEquals(1, result!!.series.size)
    }

    @Test
    fun `语法错误的曲线被跳过而不是让整张图失败`() {
        val result = plot(
            listOf(
                PlotFn(1, "sin(x)", 1L),
                PlotFn(2, "2+", 2L),
            ),
        )

        assertEquals(1, result!!.series.size)
    }

    @Test
    fun `全部不可用时返回 null`() {
        assertNull(plot(emptyList()))
        assertNull(plot(listOf(PlotFn(1, "", 1L))))
        assertNull(plot(listOf(PlotFn(1, "sin(x)", 1L, visible = false))))
    }

    @Test
    fun `视口不随函数值自动缩放`() {
        // 取消「跟随」后的契约：y 范围只由 yCenter 与宽高比决定，
        // 幅值再大的曲线也不会把视野拉走，用户平移到哪就显示哪。
        val result = plot(
            listOf(
                PlotFn(1, "sin(x)", 1L),
                PlotFn(2, "10*sin(x)", 2L),
            ),
            xSpan = 7.0,
        )

        assertNotNull(result)
        val expectedHalf = 7.0 * 0.6 / 2
        assertEquals(0.0 - expectedHalf, result!!.yMin, 1e-9)
        assertEquals(0.0 + expectedHalf, result.yMax, 1e-9)
    }

    @Test
    fun `参数变化不影响视口`() {
        val small = plot(listOf(PlotFn(1, "a*x", 1L)), xSpan = 2.0, params = mapOf("a" to 1.0))
        val large = plot(listOf(PlotFn(1, "a*x", 1L)), xSpan = 2.0, params = mapOf("a" to 4.0))

        assertEquals(small!!.yMax, large!!.yMax, 1e-9)
        assertEquals(small.yMin, large.yMin, 1e-9)
    }

    @Test
    fun `x 窗口随中心与跨度移动`() {
        val result = plot(listOf(PlotFn(1, "x", 1L)), xCenter = 5.0, xSpan = 4.0)

        assertEquals(3.0, result!!.xMin, 1e-9)
        assertEquals(7.0, result.xMax, 1e-9)
    }

    /* ---------------- 定义域 ---------------- */

    @Test
    fun `定义域裁剪显式函数的采样范围`() {
        val result = plot(
            listOf(PlotFn(1, "x", 1L, domain = Domain(-1.0, 1.0))),
            xSpan = 10.0,
        )

        val points = result!!.series.first().segments.flatten()
        assertTrue("应当有采样点", points.isNotEmpty())
        assertTrue("所有点的 x 都应在定义域内", points.all { it.first in -1.0..1.0 })
        assertEquals(-1.0, points.minOf { it.first }, 1e-9)
        assertEquals(1.0, points.maxOf { it.first }, 1e-9)
    }

    @Test
    fun `空的定义域不画线`() {
        val result = plot(listOf(PlotFn(1, "x", 1L, domain = Domain(-10.0, -20.0))), xSpan = 10.0)

        assertTrue(result!!.series.first().segments.isEmpty())
    }

    @Test
    fun `单边定义域只画半边`() {
        val result = plot(
            listOf(PlotFn(1, "sqrt(x)", 1L, domain = Domain(0.0, null))),
            xSpan = 10.0,
        )

        val points = result!!.series.first().segments.flatten()
        assertTrue(points.isNotEmpty())
        assertTrue(points.all { it.first >= -1e-9 })
    }

    @Test
    fun `视野移到定义域外时不再采样`() {
        // 定义域 [0,10]，视野 [20,40]：交集为空，连一个点都不该算出来。
        // 之前直接拿定义域端点采样，点全落在视野左侧，会被画到绘图区外面。
        val result = plot(
            listOf(PlotFn(1, "sin(x)", 1L, domain = Domain(0.0, 10.0))),
            xCenter = 30.0,
            xSpan = 20.0,
        )

        assertTrue(
            "视野与定义域不相交时应当没有采样点",
            result!!.series.first().segments.isEmpty(),
        )
    }

    @Test
    fun `单边定义域落在视野外时不再采样`() {
        // 只设了左端点 x ≥ 0，视野拖到 [-40,-20]，同样是空交集
        val result = plot(
            listOf(PlotFn(1, "sin(x)", 1L, domain = Domain(0.0, null))),
            xCenter = -30.0,
            xSpan = 20.0,
        )

        assertTrue(result!!.series.first().segments.isEmpty())
    }

    @Test
    fun `定义域与视野部分重叠时只采样重叠段`() {
        // 定义域 [0,10]，视野 [5,25]：只画 [5,10]
        val result = plot(
            listOf(PlotFn(1, "x", 1L, domain = Domain(0.0, 10.0))),
            xCenter = 15.0,
            xSpan = 20.0,
        )

        val points = result!!.series.first().segments.flatten()
        assertTrue(points.isNotEmpty())
        assertTrue("采样点不应越过定义域", points.all { it.first in 0.0..10.0 })
        assertTrue("采样点不应落在视野外", points.all { it.first in 5.0..25.0 })
        assertEquals(5.0, points.minOf { it.first }, 1e-9)
        assertEquals(10.0, points.maxOf { it.first }, 1e-9)
    }

    @Test
    fun `定义域的采样点永远不超出视野`() {
        // 无论怎么平移，采样范围都必须同时属于定义域和视野——
        // 坐标落在视野外就意味着曲线被画到了绘图区外面。
        val fn = PlotFn(1, "sin(x)", 1L, domain = Domain(-2.0, 3.0))
        for (center in listOf(-30.0, -2.5, 0.0, 0.5, 3.0, 12.0)) {
            val result = plot(listOf(fn), xCenter = center, xSpan = 8.0)
            val xMin = center - 4.0 - 1e-9
            val xMax = center + 4.0 + 1e-9
            val points = result!!.series.first().segments.flatten()
            assertTrue(
                "center=$center 时出现了视野外的采样点：${points.filter { it.first !in xMin..xMax }.take(3)}",
                points.all { it.first in xMin..xMax && it.first in -2.0 - 1e-9..3.0 + 1e-9 },
            )
        }
    }

    @Test
    fun `视野在定义域外时隐式方程也不生成线段`() {
        val result = plot(
            listOf(
                PlotFn(1, "x^2+y^2=25", 1L, mode = FnMode.IMPLICIT, domain = Domain(0.0, 10.0)),
            ),
            xCenter = 40.0,
            xSpan = 20.0,
        )

        assertTrue(result!!.series.first().segments.isEmpty())
    }

    @Test
    fun `定义域也会裁剪隐式方程的网格`() {
        val full = plot(listOf(PlotFn(1, "x^2+y^2=25", 1L, mode = FnMode.IMPLICIT)), xSpan = 20.0)
        val half = plot(
            listOf(
                PlotFn(1, "x^2+y^2=25", 1L, mode = FnMode.IMPLICIT, domain = Domain(0.0, null)),
            ),
            xSpan = 20.0,
        )

        val fullPoints = full!!.series.first().segments.flatten()
        val halfPoints = half!!.series.first().segments.flatten()
        assertTrue("全圆应当覆盖左右两侧", fullPoints.any { it.first < -2 })
        assertTrue("裁剪后不应再出现负 x 的点", halfPoints.all { it.first >= -1e-6 })
        assertTrue("右半边仍应有足够多的点", halfPoints.size > 100)
    }

    /* ---------------- 隐函数 ---------------- */

    @Test
    fun `圆方程能画出闭合曲线`() {
        val result = plot(
            listOf(PlotFn(1, "x^2+y^2=25", 1L, mode = FnMode.IMPLICIT)),
            xSpan = 20.0,
        )

        assertNotNull(result)
        val points = result!!.series.first().segments.flatten()
        assertTrue("圆应该有足够多的采样点，实际 ${points.size}", points.size > 200)

        // 每个点都应落在半径 5 的圆周上（网格离散化允许少量误差）
        val maxError = points.maxOf { (x, y) -> abs(hypot(x, y) - 5.0) }
        assertTrue("点应贴近半径 5 的圆周，最大偏差 $maxError", maxError < 0.15)

        // 四个象限都要有点，否则说明只画了半圆
        assertTrue(points.any { it.first > 2 && it.second > 2 })
        assertTrue(points.any { it.first < -2 && it.second < -2 })
    }

    @Test
    fun `椭圆的半轴长度正确`() {
        // x^2/16 + y^2/4 = 1 → 半轴 4 与 2
        val result = plot(
            listOf(PlotFn(1, "x^2/16+y^2/4=1", 1L, mode = FnMode.IMPLICIT)),
            xSpan = 20.0,
        )

        val points = result!!.series.first().segments.flatten()
        assertEquals(4.0, points.maxOf { it.first }, 0.15)
        assertEquals(2.0, points.maxOf { it.second }, 0.15)
    }

    @Test
    fun `隐函数纵轴跟随绘图区宽高比`() {
        val result = plot(
            listOf(PlotFn(1, "x^2+y^2=25", 1L, mode = FnMode.IMPLICIT)),
            xSpan = 20.0,
            aspect = 0.6,
        )

        assertEquals(-6.0, result!!.yMin, 1e-9)
        assertEquals(6.0, result.yMax, 1e-9)
    }

    @Test
    fun `y 等于 sin x 仍按显式处理`() {
        val def = parseCurve(FnMode.EXPLICIT, "y=sin(x)")
        assertTrue("带 y= 前缀应走显式路径以保留渐近线处理", def is CurveDef.Explicit)

        val result = plot(listOf(PlotFn(1, "y=sin(x)", 1L)), xSpan = 7.0)
        assertTrue(result!!.yMax > 0.9)
    }

    @Test
    fun `显式模式下的表达式按显式绘制`() {
        val result = plot(listOf(PlotFn(1, "sin(x)", 1L, mode = FnMode.EXPLICIT)), xSpan = 7.0)
        assertEquals(1, result!!.series.size)
        assertTrue(result.series.first().segments.isNotEmpty())
    }

    @Test
    fun `显式与隐式可以同图共存`() {
        val result = plot(
            listOf(
                PlotFn(1, "sin(x)", 1L),
                PlotFn(2, "x^2+y^2=25", 2L, mode = FnMode.IMPLICIT),
            ),
            xSpan = 20.0,
            aspect = 0.6,
        )

        assertEquals(2, result!!.series.size)
        // 有隐函数时纵轴由宽高比决定，而不是由 sin 的幅值决定
        assertEquals(6.0, result.yMax, 1e-9)
    }

    @Test
    fun `同一条表达式在两种模式下结果不同`() {
        // 显式 sin(x) 是正弦曲线；隐式 sin(x)=0 是一组竖线
        val explicit = plot(listOf(PlotFn(1, "sin(x)", 1L)), xSpan = 7.0)!!
        val implicit = plot(
            listOf(PlotFn(1, "sin(x)", 1L, mode = FnMode.IMPLICIT)),
            xSpan = 7.0,
        )!!

        val explicitPoints = explicit.series.first().segments.flatten()
        assertTrue("显式应当是一条有波峰的曲线", explicitPoints.any { it.second > 0.9 })

        val implicitPoints = implicit.series.first().segments.flatten()
        assertTrue("隐式曲线应当有采样点", implicitPoints.isNotEmpty())
        assertTrue(
            "隐式 sin(x)=0 的曲线应该贴着竖直线 x=0",
            implicitPoints.any { abs(it.first) < 0.1 },
        )
        assertTrue(
            "隐式曲线的 y 分布应当覆盖很宽（竖线），而不是正弦波",
            implicitPoints.maxOf { it.second } - implicitPoints.minOf { it.second } > 3.0,
        )
    }

    /* ---------------- 交点坐标 ---------------- */

    private fun intersect(
        curves: List<PlotFn>,
        xSpan: Double = 10.0,
        ySpanAspect: Double = 0.62,
        options: PlotOptions = PlotOptions(
            widthPx = 1200,
            heightPx = 740,
            showIntersections = true,
        ),
    ) = composePlot(
        curves = curves,
        xCenter = 0.0,
        xSpan = xSpan,
        yCenter = 0.0,
        params = emptyMap(),
        aspect = ySpanAspect,
        options = options,
    )!!

    @Test
    fun `sin 与 cos 的交点落在四分之派`() {
        val result = intersect(
            listOf(
                PlotFn(1, "sin(x)", 1L),
                PlotFn(2, "cos(x)", 2L),
            ),
        )

        // 默认视野 [-5,5] 里有三个交点：π/4 + kπ（−3π/4、π/4、5π/4）
        assertEquals(3, result.intersections.size)
        val near = result.intersections.minByOrNull { abs(it.x - 0.7854) }!!
        assertEquals(0.7854, near.x, 0.01)
        assertEquals(0.7071, near.y, 0.01)
        assertTrue(result.intersections.any { it.x < 0 })
    }

    @Test
    fun `直线与圆的交点两两对称`() {
        val result = intersect(
            listOf(
                PlotFn(1, "x", 1L),
                PlotFn(2, "x^2+y^2=25", 2L, mode = FnMode.IMPLICIT),
            ),
            xSpan = 12.0,
            ySpanAspect = 1.0,
        )

        assertEquals(2, result.intersections.size)
        val expected = sqrt(12.5)
        val xs = result.intersections.map { it.x }.sorted()
        assertEquals(-expected, xs[0], 0.05)
        assertEquals(expected, xs[1], 0.05)
        result.intersections.forEach { assertEquals(it.x, it.y, 0.05) }
    }

    @Test
    fun `关掉交点后不再计算`() {
        val result = intersect(
            listOf(
                PlotFn(1, "sin(x)", 1L),
                PlotFn(2, "cos(x)", 2L),
            ),
            options = PlotOptions(widthPx = 1200, heightPx = 740, showIntersections = false),
        )

        assertTrue(result.intersections.isEmpty())
    }

    /* ---------------- 坐标轴交点 ---------------- */

    @Test
    fun `坐标轴交点默认不标注`() {
        val result = intersect(listOf(PlotFn(1, "sin(x)", 1L)))

        assertTrue(result.axisIntersections.isEmpty())
    }

    @Test
    fun `开启后标出 sin 与坐标轴的交点`() {
        val result = intersect(
            listOf(PlotFn(1, "sin(x)", 1L)),
            options = PlotOptions(
                widthPx = 1200,
                heightPx = 740,
                showIntersections = true,
                showAxisIntersections = true,
            ),
        )

        // 视野 [-5,5] 内 x 轴截距 −π、0、π；(0,0) 同时是纵轴截距，只算一个点
        assertEquals(3, result.axisIntersections.size)
        val xs = result.axisIntersections.map { it.x }.sorted()
        assertEquals(-Math.PI, xs[0], 0.01)
        assertEquals(0.0, xs[1], 0.01)
        assertEquals(Math.PI, xs[2], 0.01)
        result.axisIntersections.forEach { assertEquals(0.0, it.y, 1e-6) }
    }

    @Test
    fun `圆与坐标轴交于四个顶点`() {
        val result = intersect(
            listOf(PlotFn(1, "x^2+y^2=25", 1L, mode = FnMode.IMPLICIT)),
            xSpan = 20.0,
            ySpanAspect = 1.0,
            options = PlotOptions(
                widthPx = 1200,
                heightPx = 740,
                showIntersections = true,
                showAxisIntersections = true,
            ),
        )

        assertEquals(4, result.axisIntersections.size)
        assertEquals(5.0, result.axisIntersections.maxOf { it.x }, 0.01)
        assertEquals(-5.0, result.axisIntersections.minOf { it.x }, 0.01)
        assertEquals(5.0, result.axisIntersections.maxOf { it.y }, 0.01)
        assertEquals(-5.0, result.axisIntersections.minOf { it.y }, 0.01)
        result.axisIntersections.forEach {
            assertTrue(
                "圆上的轴交点应落在坐标轴上，实际 ($it.x, $it.y)",
                abs(it.x) < 0.01 || abs(it.y) < 0.01,
            )
        }
    }

    @Test
    fun `贴着坐标轴的曲线不会沿轴标出一排点`() {
        // y=0 与 x 轴重合；x 轴方向的“交点”有无穷多个，不应标满屏幕
        val result = intersect(
            listOf(PlotFn(1, "x*0", 1L)),
            options = PlotOptions(
                widthPx = 1200,
                heightPx = 740,
                showIntersections = true,
                showAxisIntersections = true,
            ),
        )

        assertTrue("只应有纵轴截距 (0,0)，实际 ${result.axisIntersections.size} 个", result.axisIntersections.size <= 1)
    }

    @Test
    fun `关掉交点坐标后坐标轴交点也不标注`() {
        val result = intersect(
            listOf(PlotFn(1, "sin(x)", 1L)),
            options = PlotOptions(
                widthPx = 1200,
                heightPx = 740,
                showIntersections = false,
                showAxisIntersections = true,
            ),
        )

        assertTrue(result.axisIntersections.isEmpty())
    }

    /* ---------------- 极端情况 ---------------- */

    @Test
    fun `sin 乘 y 这种密集隐函数仍能画出线并受线段上限约束`() {
        val result = intersect(
            listOf(PlotFn(1, "sin(x*y)", 1L, mode = FnMode.IMPLICIT)),
            xSpan = 20.0,
            ySpanAspect = 0.62,
            options = PlotOptions(widthPx = 1200, heightPx = 740),
        )

        val segments = result.series.first().segments
        assertTrue("密集曲线也要有线段，实际 ${segments.size}", segments.isNotEmpty())
        assertTrue(
            "线段数应被限制在 $MAX_IMPLICIT_SEGMENTS 以内，实际 ${segments.size}",
            segments.size <= MAX_IMPLICIT_SEGMENTS,
        )
    }

    @Test
    fun `高频隐式曲线只保留通过原方程校验的线段`() {
        val fn = { x: Double, y: Double -> kotlin.math.sin(x * y) }
        val segments = sampleImplicit(
            f = fn,
            xMin = -81.73,
            xMax = 90.16,
            yMin = -60.95,
            yMax = 70.61,
            cols = 120,
            rows = 90,
            maxSegments = 60_000,
            refineDepth = 3,
        )

        assertTrue("细分后仍应保留可辨识的曲线", segments.size > 1_000)
        assertTrue("线段数应受预算约束", segments.size <= 60_000)
        segments.forEach { segment ->
            val (a, b) = segment[0] to segment[1]
            val error = abs(fn((a.first + b.first) / 2, (a.second + b.second) / 2))
            assertTrue("不应绘制偏离 sin(x*y)=0 的假线段，中点误差 $error", error <= 0.080_001)
        }
    }

    @Test
    fun `超密视野下的 sin x y 不再出现假闭环且每个点都在原曲线上`() {
        val result = composePlot(
            curves = listOf(PlotFn(1, "sin(x*y)", 1L, mode = FnMode.IMPLICIT)),
            xCenter = 4.215,
            xSpan = 171.89,
            yCenter = 4.83,
            params = emptyMap(),
            aspect = 131.56 / 171.89,
            options = PlotOptions(widthPx = 1200, heightPx = 740),
        )!!
        val series = result.series.single()

        // 像素级过密：必须进入「零点 + 覆盖」模式，而不是把交点硬连成折线
        assertTrue("过密区域应有覆盖块，实际 ${series.coverage.size}", series.coverage.isNotEmpty())
        // 每段第二个点只是把圆头线帽拉成 0.4px 的小点，真正落在曲线上的是第一个点
        val dots = series.segments.map { it.first() }
        assertTrue("仍应保留可分辨的零点，实际 ${dots.size}", dots.size > 100)
        assertTrue("点数应受预算约束，实际 ${dots.size}", dots.size <= 120_000)
        val maxResidual = dots.maxOf { (x, y) -> abs(kotlin.math.sin(x * y)) }
        assertTrue("每个被绘制的点都应落在 sin(x*y)=0 上，最大残差 $maxResidual", maxResidual < 1e-6)
        // 覆盖块之间会共享边，但不应彼此交叉重叠出更深的方块
        series.coverage.forEach { rect ->
            assertTrue(rect.xMax > rect.xMin && rect.yMax > rect.yMin)
            assertTrue(rect.alpha in 0f..0.22f)
        }
    }

    @Test
    fun `高频但处处不为零的方程不会被着色成一片`() {
        val result = composePlot(
            curves = listOf(PlotFn(1, "sin(x*y)+2", 1L, mode = FnMode.IMPLICIT)),
            xCenter = 4.215,
            xSpan = 171.89,
            yCenter = 4.83,
            params = emptyMap(),
            aspect = 131.56 / 171.89,
            options = PlotOptions(widthPx = 1200, heightPx = 740),
        )!!
        val series = result.series.single()
        assertTrue("没有零线就不该有着色，实际 ${series.coverage.size}", series.coverage.isEmpty())
        assertTrue("没有零线就不该有点", series.segments.flatten().isEmpty())
    }

    @Test
    fun `缩到最小视野且远离原点时仍能画线`() {
        // x^2 在 y≈100 附近：旧实现按 |y| > 50×视野高度 判断「太远」，
        // 会把视野里的点全部丢掉，整条曲线空白。
        // 视野中心移到 (10,100)，宽度收到 UI 允许的最小 0.05
        val zoomed = composePlot(
            curves = listOf(PlotFn(1, "x^2", 1L)),
            xCenter = 10.0,
            xSpan = MIN_X_SPAN,
            yCenter = 100.0,
            params = emptyMap(),
            aspect = 0.62,
            options = PlotOptions(widthPx = 1200, heightPx = 740),
        )!!

        val points = zoomed.series.first().segments.flatten()
        assertTrue("缩到最小视野后仍应有采样点", points.isNotEmpty())
        assertTrue("采样点应贴着当前视野", points.all { abs(it.first - 10.0) < MIN_X_SPAN })
        assertTrue("y 应在视野附近", points.all { abs(it.second - 100.0) < 1.0 })
    }

    /* ---------------- 刻度文字 ---------------- */

    @Test
    fun `大范围时刻度与范围文字仍可读`() {
        // 可视宽度放到 50000：刻度是 40000 这种整数，不再拖 ".00"
        assertEquals("40000", formatAxisTick(40000.0, 5000.0))
        assertEquals("5000", formatAxisTick(5000.0, 5000.0))
        assertEquals("25000", formatRangeValue(25000.0, MAX_X_SPAN))
        assertEquals("25000", formatRangeValue(-25000.0, MAX_X_SPAN).substring(1))

        // 默认视野仍保留两位小数
        assertEquals("-10.00", formatRangeValue(-10.0, 20.0))
    }
}
