package cn.stb.feature.math

import androidx.compose.runtime.saveable.SaverScope
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 由点决定的函数：求解、写回表达式、以及「点动函数动」的整链验证。
 *
 * 这里刻意不用 Compose：求解与表达式生成都是纯函数，
 * 真机上「拖点 → 曲线变」靠的就是这几步，先把它们钉死。
 */
class PointLinkTest {

    private fun free(id: Int, label: String, x: Double, y: Double) =
        GraphPoint(id = id, label = label, kind = PointKind.FREE, x = x, y = y)

    /** 把模型点解析成可绘制点（自由点直接用坐标，不依赖任何曲线）。 */
    private fun resolve(points: List<GraphPoint>) = resolveGraphPoints(
        points = points,
        curves = emptyList(),
        params = emptyMap(),
        xMin = -20.0,
        xMax = 20.0,
        yMin = -20.0,
        yMax = 20.0,
    )

    /* ---------------- 直线 ---------------- */

    @Test
    fun `两点定出的直线过这两个点`() {
        val a = free(1, "A", 0.0, 1.0)
        val b = free(2, "B", 2.0, 5.0)
        val solved = solveLink(LinkKind.LINE, listOf(a, b))
        assertTrue(solved.problem == null)

        val coeffs = solved.coeffs!!
        assertEquals(2.0, coeffs[0], 1e-12) // 斜率
        assertEquals(1.0, coeffs[1], 1e-12) // 截距

        // 写回的表达式必须能被自家解析器读回，并且同样过这两个点
        val def = parseCurve(FnMode.EXPLICIT, polynomialExpression(coeffs))
        assertTrue(def is CurveDef.Explicit)
        assertEquals(1.0, (def as CurveDef.Explicit).f.eval(0.0), 1e-12)
        assertEquals(5.0, def.f.eval(2.0), 1e-12)
    }

    @Test
    fun `两点 x 相同时如实说明画不出直线`() {
        val solved = solveLineThrough(1.0, 1.0, 1.0, 5.0)
        assertNull(solved.coeffs)
        assertNotNull(solved.problem)
        assertTrue(solved.problem!!.contains("竖直"))
    }

    /* ---------------- 抛物线 ---------------- */

    @Test
    fun `三点定出的抛物线过这三个点`() {
        // 取 y = x^2 - 4 上的三點
        val p1 = free(1, "A", -2.0, 0.0)
        val p2 = free(2, "B", 0.0, -4.0)
        val p3 = free(3, "C", 2.0, 0.0)

        val solved = solveLink(LinkKind.PARABOLA, listOf(p1, p2, p3))
        assertTrue(solved.problem == null)
        val coeffs = solved.coeffs!!
        assertEquals(1.0, coeffs[0], 1e-9)
        assertEquals(0.0, coeffs[1], 1e-9)
        assertEquals(-4.0, coeffs[2], 1e-9)

        val def = parseCurve(FnMode.EXPLICIT, polynomialExpression(coeffs)) as CurveDef.Explicit
        assertEquals(0.0, def.f.eval(-2.0), 1e-9)
        assertEquals(-4.0, def.f.eval(0.0), 1e-9)
        assertEquals(0.0, def.f.eval(2.0), 1e-9)
    }

    @Test
    fun `三点共线时说明退化成直线而不是画假抛物线`() {
        val solved = solveParabolaThrough(0.0, 0.0, 1.0, 1.0, 2.0, 2.0)
        assertNull(solved.coeffs)
        assertTrue(solved.problem!!.contains("直线"))
    }

    @Test
    fun `有两个点 x 相同时定不出抛物线`() {
        val solved = solveParabolaThrough(1.0, 0.0, 1.0, 2.0, 3.0, 4.0)
        assertNull(solved.coeffs)
        assertTrue(solved.problem!!.contains("x 相同"))
    }

    @Test
    fun `点数不够时说清楚还差几个`() {
        val solved = solveLink(LinkKind.PARABOLA, listOf(free(1, "A", 0.0, 0.0)))
        assertNull(solved.coeffs)
        assertTrue(solved.problem!!.contains("还需要 2 个点"))
    }

    /* ---------------- 表达式生成 ---------------- */

    @Test
    fun `多项式表达式省掉零项与多余的 1`() {
        assertEquals("x^2-4", polynomialExpression(listOf(1.0, 0.0, -4.0)))
        assertEquals("-2*x+3", polynomialExpression(listOf(-2.0, 3.0)))
        assertEquals("x", polynomialExpression(listOf(1.0, 0.0)))
        assertEquals("-x+2", polynomialExpression(listOf(-1.0, 2.0)))
        assertEquals("2*x-1", polynomialExpression(listOf(2.0, -1.0)))
        assertEquals("0", polynomialExpression(listOf(0.0, 0.0)))
    }

    @Test
    fun `表达式能原样被解析器读回`() {
        val samples = listOf(
            listOf(1.0, 0.0, -4.0),
            listOf(0.5, -1.5, 2.25),
            listOf(-0.25, 0.0, 0.0),
            listOf(3.0, 0.0),
        )
        samples.forEach { coeffs ->
            val text = polynomialExpression(coeffs)
            val def = parseCurve(FnMode.EXPLICIT, text)
            assertTrue("$text 应该解析成显式函数", def is CurveDef.Explicit)
            // 取三个 x 校验值一致（表达式与系数两条路径算出来的应是同一条曲线）
            listOf(-2.0, 0.0, 1.5).forEach { x ->
                val expected = coeffs.foldRightIndexed(0.0) { index, c, acc ->
                    val power = coeffs.lastIndex - index
                    acc + c * Math.pow(x, power.toDouble())
                }
                assertEquals(text, expected, (def as CurveDef.Explicit).f.eval(x), 1e-9)
            }
        }
    }

    /* ---------------- 跟随关系 ---------------- */

    @Test
    fun `拖点之后表达式与曲线都跟着变`() {
        val a = free(1, "A", 0.0, 0.0)
        val b = free(2, "B", 1.0, 1.0)
        val fn = PlotFn(id = 9, expr = "", colorArgb = curvePalette[0], link = FnLink(LinkKind.LINE, listOf(1, 2)))

        val first = resolveLinkedFunctions(listOf(fn), resolve(listOf(a, b)), listOf(a, b)).single()
        assertEquals("x", first.expr)

        // 把 B 拖到 (1,3)：斜率从 1 变成 3
        val b2 = b.copy(y = 3.0)
        val second = resolveLinkedFunctions(listOf(fn), resolve(listOf(a, b2)), listOf(a, b2)).single()
        assertEquals("3*x", second.expr)

        val def = parseCurve(FnMode.EXPLICIT, second.expr) as CurveDef.Explicit
        assertEquals(3.0, def.f.eval(1.0), 1e-9)
    }

    @Test
    fun `依赖的点没有坐标时曲线被标成画不出`() {
        val a = free(1, "A", 0.0, 0.0)
        // 定义域外、未定义的曲线上点
        val ghost = GraphPoint(
            id = 2, label = "B", kind = PointKind.ON_CURVE, x = 100.0, y = 0.0, curveId = 77,
        )
        val link = FnLink(LinkKind.LINE, listOf(1, 2))
        val resolved = resolve(listOf(a, ghost))
        assertTrue("缺失曲线的点应解析成未定义", resolved.none { it.id == 2 && it.defined })

        val curve = resolveLinkedCurve(link, resolved, listOf(a, ghost))
        assertTrue(curve.expr.isEmpty())
        assertTrue(curve.problem!!.contains("B"))
    }

    @Test
    fun `依赖的点被删掉时给出说明`() {
        val a = free(1, "A", 0.0, 0.0)
        val link = FnLink(LinkKind.LINE, listOf(1, 2))
        val curve = resolveLinkedCurve(link, resolve(listOf(a)), listOf(a))
        assertTrue(curve.expr.isEmpty())
        assertTrue(curve.problem!!.contains("已被删除"))
    }

    /* ---------------- 保存与恢复 ---------------- */

    @Test
    fun `跟随关系可以保存并恢复`() {
        val link = FnLink(LinkKind.PARABOLA, listOf(3, 1, 2))
        assertEquals(link, decodeFnLink(link.encode()))

        val scope = object : SaverScope { override fun canBeSaved(value: Any) = true }
        val fn = PlotFn(1, "x^2", curvePalette[0], link = link)
        val saved = with(FnListSaver) { scope.save(listOf(fn)) }!!
        val restored = FnListSaver.restore(saved)!!.single()
        assertEquals(link, restored.link)
        assertEquals("x^2", restored.expr)
    }

    @Test
    fun `老快照没有跟随字段时按普通函数恢复`() {
        // 1.3.0 及之前存的是 7 段，末段是表达式
        val legacy = listOf("1\u0001${curvePalette[0]}\u0001true\u0001EXPLICIT\u0001\u0001\u0001sin(x)")
        val restored = FnListSaver.restore(legacy)!!.single()
        assertNull(restored.link)
        assertEquals("sin(x)", restored.expr)
    }

    /* ---------------- 两趟解析 ---------------- */

    @Test
    fun `描在跟随曲线上的点能拿到跟随后的表达式`() {
        val a = free(1, "A", 0.0, 0.0)
        val b = free(2, "B", 1.0, 2.0)
        val fn = PlotFn(id = 9, expr = "", colorArgb = curvePalette[0], link = FnLink(LinkKind.LINE, listOf(1, 2)))
        // 点 C 描在 f9 上，x = 3：这条曲线是算出来的，第一趟还读不到
        val c = GraphPoint(3, "C", PointKind.ON_CURVE, x = 3.0, y = 0.0, curveId = 9)

        val scene = resolvePointState(
            functions = listOf(fn),
            points = listOf(a, b, c),
            params = emptyMap(),
            xMin = -10.0,
            xMax = 10.0,
            yMin = -10.0,
            yMax = 10.0,
        )
        assertEquals("2*x", scene.functions.single().expr)
        val pointC = scene.points.first { it.id == 3 }
        assertTrue(pointC.defined)
        assertEquals(6.0, pointC.y, 1e-9)
    }
}