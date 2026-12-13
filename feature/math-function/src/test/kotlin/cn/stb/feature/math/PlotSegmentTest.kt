package cn.stb.feature.math

import androidx.compose.runtime.saveable.SaverScope
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 点之间的连线：解析、端点增删之后的收拾、以及保存格式。
 *
 * 连线本身没有坐标，全靠端点；所以这里重点盯「端点变了之后线还在不在、还对不对」。
 */
class PlotSegmentTest {

    private fun free(id: Int, label: String, x: Double, y: Double) =
        GraphPoint(id = id, label = label, kind = PointKind.FREE, x = x, y = y)

    private fun resolve(points: List<GraphPoint>) = resolveGraphPoints(
        points = points,
        curves = emptyList(),
        params = emptyMap(),
        xMin = -20.0,
        xMax = 20.0,
        yMin = -20.0,
        yMax = 20.0,
    )

    @Test
    fun `折线顶点按连线顺序取端点坐标`() {
        val a = free(1, "A", 0.0, 0.0)
        val b = free(2, "B", 2.0, 3.0)
        val c = free(3, "C", 4.0, 0.0)
        val segment = GraphSegment(id = 1, pointIds = listOf(3, 1, 2))

        val resolved = resolveSegments(listOf(segment), resolve(listOf(a, b, c))).single()
        assertTrue(resolved.drawable)
        assertEquals(listOf(4.0 to 0.0, 0.0 to 0.0, 2.0 to 3.0), resolved.vertices)
        assertEquals(listOf("C", "A", "B"), resolved.labels)
    }

    @Test
    fun `拖点之后折线跟着走`() {
        val a = free(1, "A", 0.0, 0.0)
        val b = free(2, "B", 2.0, 0.0)
        val segment = GraphSegment(id = 1, pointIds = listOf(1, 2))

        val before = resolveSegments(listOf(segment), resolve(listOf(a, b))).single()
        assertEquals(listOf(0.0 to 0.0, 2.0 to 0.0), before.vertices)

        val after = resolveSegments(listOf(segment), resolve(listOf(a, b.copy(x = 2.0, y = 5.0)))).single()
        assertEquals(listOf(0.0 to 0.0, 2.0 to 5.0), after.vertices)
    }

    @Test
    fun `有一个端点不可见时剩下的点仍然连成线`() {
        val a = free(1, "A", 0.0, 0.0)
        val b = free(2, "B", 1.0, 1.0)
        val c = free(3, "C", 2.0, 0.0)
        val segment = GraphSegment(id = 1, pointIds = listOf(1, 2, 3))
        val hidden = listOf(a, b.copy(visible = false), c)

        val resolved = resolveSegments(listOf(segment), resolve(hidden)).single()
        assertTrue(resolved.drawable)
        assertEquals(listOf(0.0 to 0.0, 2.0 to 0.0), resolved.vertices)
        assertNotNull(resolved.problem)
        assertTrue(resolved.problem!!.contains("不可见"))
    }

    @Test
    fun `只剩一个端点时整条线画不出来`() {
        val a = free(1, "A", 0.0, 0.0)
        val segment = GraphSegment(id = 1, pointIds = listOf(1, 9))
        val resolved = resolveSegments(listOf(segment), resolve(listOf(a))).single()
        assertFalse(resolved.drawable)
        assertTrue(resolved.problem!!.contains("已删除"))
    }

    @Test
    fun `删除点会把连线里的端点一并去掉`() {
        val segments = listOf(
            GraphSegment(id = 1, pointIds = listOf(1, 2, 3)),
            GraphSegment(id = 2, pointIds = listOf(3, 4)),
        )
        // 删掉 3：第一条剩 1、2，第二条剩 4 一个点，整条去掉
        val pruned = pruneSegments(segments, setOf(3))
        assertEquals(1, pruned.size)
        assertEquals(listOf(1, 2), pruned.single().pointIds)
    }

    @Test
    fun `新线段的 id 不会和已恢复的撞上`() {
        assertEquals(1, nextSegmentId(emptyList()))
        assertEquals(4, nextSegmentId(listOf(GraphSegment(2, listOf(1, 2)), GraphSegment(3, listOf(2, 3)))))
    }

    @Test
    fun `连线可以保存并恢复`() {
        val segments = listOf(
            GraphSegment(id = 1, pointIds = listOf(1, 2, 3)),
            GraphSegment(id = 2, pointIds = listOf(4, 5), visible = false, closed = true),
        )
        val scope = object : SaverScope { override fun canBeSaved(value: Any) = true }
        val saved = with(SegmentListSaver) { scope.save(segments) }!!
        assertEquals(segments, SegmentListSaver.restore(saved))
    }

    @Test
    fun `坏数据不会恢复出没法画的线`() {
        // 只有一个端点、以及 id 读不出来的两条，都应当被丢掉
        val restored = SegmentListSaver.restore(listOf("1\u0001true\u0001false\u00017", "x\u0001true\u0001false\u00011,2"))
        assertTrue(restored.isNullOrEmpty())
    }

    /* ---------------- 函数列表里的「定义域」 ---------------- */

    @Test
    fun `连线的定义域取 x 的投影区间`() {
        val a = free(1, "A", -5.9, 0.37)
        val b = free(2, "B", 7.11, 0.74)
        val c = free(3, "C", 2.0, 2.56)
        val segment = GraphSegment(id = 1, pointIds = listOf(1, 2, 3))

        val resolved = resolveSegments(listOf(segment), resolve(listOf(a, b, c))).single()
        val span = segmentSpan(resolved)!!
        assertEquals(-5.9, span.start, 1e-12)
        assertEquals(7.11, span.end, 1e-12)
        assertFalse(span.isEmpty)
        // 界面上写成和曲线定义域一样的 {a,b}
        assertEquals("{-5.9,7.11}", span.label())
    }

    @Test
    fun `连线顺序不影响定义域`() {
        // 折线怎么连都横跨同一段 x；投影区间只看两端范围，与顶点顺序无关
        val a = free(1, "A", 2.0, 0.0)
        val b = free(2, "B", -3.0, 5.0)
        val c = free(3, "C", 0.0, -1.0)
        val resolvedPoints = resolve(listOf(a, b, c))
        val forward = segmentSpan(
            resolveSegments(listOf(GraphSegment(1, listOf(1, 2, 3))), resolvedPoints).single(),
        )!!
        val reversed = segmentSpan(
            resolveSegments(listOf(GraphSegment(1, listOf(3, 2, 1))), resolvedPoints).single(),
        )!!
        assertEquals(forward, reversed)
        assertEquals("{-3,2}", forward.label())
    }

    @Test
    fun `竖直折线的定义域退化成单点`() {
        val a = free(1, "A", 3.0, 0.0)
        val b = free(2, "B", 3.0, 5.0)
        val resolved = resolveSegments(
            listOf(GraphSegment(1, listOf(1, 2))),
            resolve(listOf(a, b)),
        ).single()
        val span = segmentSpan(resolved)!!
        assertEquals(3.0, span.start, 1e-12)
        assertEquals(3.0, span.end, 1e-12)
        assertEquals("{3}", span.label())
    }

    @Test
    fun `端点不足时算不出定义域`() {
        val a = free(1, "A", 3.0, 0.0)
        val resolved = resolveSegments(
            listOf(GraphSegment(1, listOf(1, 9))),
            resolve(listOf(a)),
        ).single()
        assertNull(segmentSpan(resolved))
    }

    @Test
    fun `定义域里的数字不带多余的零`() {
        val a = free(1, "A", -0.0, 0.0)
        val b = free(2, "B", 1.5, 0.0)
        val resolved = resolveSegments(
            listOf(GraphSegment(1, listOf(1, 2))),
            resolve(listOf(a, b)),
        ).single()
        // -0 / 1.50 这种都该收拾成 0 / 1.5
        assertEquals("{0,1.5}", segmentSpan(resolved)!!.label())
    }
}