package cn.stb.feature.math

import androidx.compose.runtime.saveable.SaverScope
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs
import kotlin.math.hypot

class PlotPointTest {

    private fun explicit(expr: String): CurveDef = parseCurve(FnMode.EXPLICIT, expr)

    private fun implicit(expr: String): CurveDef = parseCurve(FnMode.IMPLICIT, expr)

    private fun polyline(colorArgb: Long, f: (Double) -> Double): Series =
        Series(
            colorArgb = colorArgb,
            segments = listOf(
                (0..40).map { index -> -10.0 + index * 0.5 }
                    .map { x -> x to f(x) },
            ),
        )

    /* ---------------- 曲线上的点 ---------------- */

    @Test
    fun `显式曲线上的点跟着 x 与参数走`() {
        val curve = PlotFn(1, "a*x", 1L)
        val point = GraphPoint(1, "A", PointKind.ON_CURVE, x = 2.0, y = 0.0, curveId = 1)

        val first = resolveGraphPoints(
            points = listOf(point),
            curves = listOf(curve),
            params = mapOf("a" to 3.0),
            xMin = -10.0,
            xMax = 10.0,
            yMin = -6.0,
            yMax = 6.0,
        ).single()
        assertTrue(first.defined)
        assertEquals(2.0, first.x, 1e-9)
        assertEquals(6.0, first.y, 1e-9)

        // 参数滑块一动，同一个点自动贴到新曲线上
        val second = resolveGraphPoints(
            points = listOf(point),
            curves = listOf(curve),
            params = mapOf("a" to 1.5),
            xMin = -10.0,
            xMax = 10.0,
            yMin = -6.0,
            yMax = 6.0,
        ).single()
        assertEquals(3.0, second.y, 1e-9)
    }

    @Test
    fun `定义域外的点标记为未定义`() {
        val curve = PlotFn(1, "x", 1L, domain = Domain(0.0, 1.0))
        val point = GraphPoint(1, "A", PointKind.ON_CURVE, x = 2.0, y = 2.0, curveId = 1)

        val resolved = resolveGraphPoints(
            points = listOf(point),
            curves = listOf(curve),
            params = emptyMap(),
            xMin = -10.0,
            xMax = 10.0,
            yMin = -6.0,
            yMax = 6.0,
        ).single()

        assertTrue("超出定义域不应画在错误的位置", !resolved.defined)
    }

    @Test
    fun `隐式曲线上的种子点会投影回曲线`() {
        val curve = PlotFn(1, "x^2+y^2=25", 1L, mode = FnMode.IMPLICIT)
        val point = GraphPoint(1, "A", PointKind.ON_CURVE, x = 3.6, y = 3.6, curveId = 1)

        val resolved = resolveGraphPoints(
            points = listOf(point),
            curves = listOf(curve),
            params = emptyMap(),
            xMin = -10.0,
            xMax = 10.0,
            yMin = -6.0,
            yMax = 6.0,
        ).single()

        assertTrue(resolved.defined)
        assertEquals(5.0, hypot(resolved.x, resolved.y), 1e-5)
    }

    /* ---------------- 交点 ---------------- */

    @Test
    fun `交点会从种子精化并跟随参数变化`() {
        val curves = listOf(
            PlotFn(1, "x", 1L),
            PlotFn(2, "k*x+2", 2L),
        )
        val point = GraphPoint(1, "A", PointKind.INTERSECTION, x = -1.2, y = -0.9, curveId = 1, curveBId = 2)

        val first = resolveGraphPoints(
            points = listOf(point),
            curves = curves,
            params = mapOf("k" to 3.0),
            xMin = -10.0,
            xMax = 10.0,
            yMin = -6.0,
            yMax = 6.0,
        ).single()
        assertTrue(first.defined)
        assertEquals(-1.0, first.x, 1e-6)
        assertEquals(-1.0, first.y, 1e-6)

        // k 变成 0：交点应该平移到 (2, 2)
        val second = resolveGraphPoints(
            points = listOf(point),
            curves = curves,
            params = mapOf("k" to 0.0),
            xMin = -10.0,
            xMax = 10.0,
            yMin = -6.0,
            yMax = 6.0,
        ).single()
        assertTrue(second.defined)
        assertEquals(2.0, second.x, 1e-5)
        assertEquals(2.0, second.y, 1e-5)
    }

    @Test
    fun `两曲线不再相交时交点标记为未定义`() {
        // y = x 与 y = x+1 永远平行；种子里记录的是它们以前的交点
        val curves = listOf(
            PlotFn(1, "x", 1L),
            PlotFn(2, "x+1", 2L),
        )
        val point = GraphPoint(1, "A", PointKind.INTERSECTION, x = 0.0, y = 0.0, curveId = 1, curveBId = 2)

        val resolved = resolveGraphPoints(
            points = listOf(point),
            curves = curves,
            params = emptyMap(),
            xMin = -10.0,
            xMax = 10.0,
            yMin = -6.0,
            yMax = 6.0,
        ).single()

        assertTrue("平行线不该硬报一个交点", !resolved.defined)
    }

    /* ---------------- 切线 ---------------- */

    @Test
    fun `显式曲线的切线斜率取自差商`() {
        val curve = PlotFn(1, "x^2", 1L)
        val point = GraphPoint(
            id = 1,
            label = "A",
            kind = PointKind.ON_CURVE,
            x = 2.0,
            y = 4.0,
            curveId = 1,
            showTangent = true,
        )

        val resolved = resolveGraphPoints(
            points = listOf(point),
            curves = listOf(curve),
            params = emptyMap(),
            xMin = -10.0,
            xMax = 10.0,
            yMin = -6.0,
            yMax = 6.0,
        ).single()

        assertEquals(4.0, resolved.tangentSlope!!, 0.01)
    }

    @Test
    fun `圆在最右端是竖直切线`() {
        val curve = PlotFn(1, "x^2+y^2=25", 1L, mode = FnMode.IMPLICIT)
        val point = GraphPoint(1, "A", PointKind.ON_CURVE, x = 5.0, y = 0.0, curveId = 1, showTangent = true)

        val resolved = resolveGraphPoints(
            points = listOf(point),
            curves = listOf(curve),
            params = emptyMap(),
            xMin = -10.0,
            xMax = 10.0,
            yMin = -6.0,
            yMax = 6.0,
        ).single()

        assertTrue("Fy=0 时应为竖直切线（NaN）", resolved.tangentSlope!!.isNaN())
    }

    /* ---------------- 点击吸附 ---------------- */

    private fun snap(
        tapX: Double,
        tapY: Double,
        tool: PointTool = PointTool.POINT,
        curves: List<Pair<PlotFn, CurveDef>> = emptyList(),
        series: List<Series> = emptyList(),
        intersections: List<PlotPoint> = emptyList(),
        snapping: Boolean = true,
    ): SnapResult? = snapTap(
        tapX = tapX,
        tapY = tapY,
        tool = tool,
        snapping = snapping,
        curves = curves,
        series = series,
        intersections = intersections,
        params = emptyMap(),
        xMin = -10.0,
        xMax = 10.0,
        yMin = -6.0,
        yMax = 6.0,
        pxPerUnitX = 60.0,
        pxPerUnitY = 60.0,
        intersectionRadiusPx = 18.0,
        curveRadiusPx = 24.0,
        axisRadiusPx = 12.0,
        gridRadiusPx = 8.0,
        gridStepX = 1.0,
        gridStepY = 1.0,
    )

    @Test
    fun `吸附优先级是交点高于曲线`() {
        val f1 = PlotFn(1, "x", 1L)
        val f2 = PlotFn(2, "2*x-1", 2L)
        val result = snap(
            tapX = 1.05,
            tapY = 1.02,
            curves = listOf(f1 to explicit("x"), f2 to explicit("2*x-1")),
            series = listOf(polyline(1L) { it }, polyline(2L) { 2 * it - 1 }),
            intersections = listOf(PlotPoint(1.0, 1.0)),
        )

        assertNotNull(result)
        assertEquals(PointKind.INTERSECTION, result!!.kind)
        assertEquals(1, result.curveId)
        assertEquals(2, result.curveBId)
        assertEquals(1.0, result.x, 1e-9)
        assertEquals(1.0, result.y, 1e-9)
    }

    @Test
    fun `靠近曲线时落点取曲线上的坐标`() {
        val f1 = PlotFn(1, "x", 1L)
        val result = snap(
            tapX = 2.0,
            tapY = 2.05,
            curves = listOf(f1 to explicit("x")),
            series = listOf(polyline(1L) { it }),
        )

        assertNotNull(result)
        assertEquals(PointKind.ON_CURVE, result!!.kind)
        assertEquals(1, result.curveId)
        assertEquals(2.0, result.x, 1e-9)
        assertEquals(2.0, result.y, 1e-9)
    }

    @Test
    fun `空白处吸附到网格刻度`() {
        val result = snap(tapX = 1.03, tapY = 2.06)

        assertNotNull(result)
        assertEquals(PointKind.FREE, result!!.kind)
        assertEquals(1.0, result.x, 1e-9)
        assertEquals(2.0, result.y, 1e-9)
    }

    @Test
    fun `靠近坐标轴时吸到轴上`() {
        val result = snap(tapX = 0.1, tapY = 0.05)

        assertNotNull(result)
        assertEquals(PointKind.FREE, result!!.kind)
        assertEquals(0.0, result.x, 1e-9)
        assertEquals(0.0, result.y, 1e-9)
    }

    @Test
    fun `关掉吸附后保留点击位置`() {
        val result = snap(tapX = 1.234, tapY = -2.345, snapping = false)

        assertNotNull(result)
        assertEquals(1.234, result!!.x, 1e-9)
        assertEquals(-2.345, result.y, 1e-9)
    }

    @Test
    fun `交点工具附近没有交点时返回空`() {
        val result = snap(tapX = 5.0, tapY = 5.0, tool = PointTool.INTERSECTION)

        assertNull(result)
    }

    /* ---------------- 标签与保存 ---------------- */

    @Test
    fun `点标签按字母顺序分配且不重复`() {
        assertEquals("A", nextPointLabel(emptyList()))
        assertEquals(
            "C",
            nextPointLabel(
                listOf(
                    GraphPoint(1, "A", PointKind.FREE, 0.0, 0.0),
                    GraphPoint(2, "B", PointKind.FREE, 1.0, 1.0),
                ),
            ),
        )
    }

    private object AlwaysSaveable : SaverScope {
        override fun canBeSaved(value: Any): Boolean = true
    }

    @Test
    fun `点列表可以保存并恢复`() {
        val original = listOf(
            GraphPoint(
                id = 1,
                label = "A",
                kind = PointKind.ON_CURVE,
                x = 1.5,
                y = 2.25,
                curveId = 3,
                sliderMin = -2.0,
                sliderMax = 4.0,
                sliderStep = 0.05,
                showTangent = true,
            ),
            GraphPoint(
                id = 2,
                label = "B",
                kind = PointKind.INTERSECTION,
                x = -1.0,
                y = 0.0,
                curveId = 1,
                curveBId = 2,
                visible = false,
            ),
        )

        val saved = with(PointListSaver) { AlwaysSaveable.save(original) }
        assertNotNull(saved)
        assertEquals(original, PointListSaver.restore(saved!!))
    }

    @Test
    fun `默认滑块范围取定义域`() {
        val bounded = PlotFn(1, "sin(x)", 1L, domain = Domain(-2.0, 3.0))
        assertEquals(-2.0, defaultSliderRange(bounded).first, 1e-9)
        assertEquals(3.0, defaultSliderRange(bounded).second, 1e-9)

        val unbounded = PlotFn(1, "sin(x)", 1L)
        assertEquals(-10.0, defaultSliderRange(unbounded).first, 1e-9)
        assertEquals(10.0, defaultSliderRange(unbounded).second, 1e-9)
    }
}
