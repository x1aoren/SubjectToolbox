package cn.stb.feature.math

import android.content.Context
import androidx.compose.runtime.saveable.SaverScope

/* ------------------------------------------------------------------
 * 函数编辑器状态持久化
 *
 * 工具页里的状态原本只靠 rememberSaveable：旋转、进程重建能保住，
 * 但「退出工具 → 再次进入」时 composable 整个销毁，状态全部回到初始。
 * 这里把「意图」落到 SharedPreferences：函数、点、滑块、视图与开关。
 *
 * 只存「用户做出来的东西」和「偏好」，不存播放中的瞬时状态——
 * 动点/滑块每帧都在变，存进去既涨文件又在下次进来时莫名其妙地在动。
 * 列表项之间用 \u0002 分隔：字段内部已经有 \u0001，且表达式不可能打出 \u0002。
 * ---------------------------------------------------------------- */

private const val PREFS_NAME = "math_editor_state"
private const val SCHEMA_VERSION = 1
private const val LIST_SEP = "\u0002"

/** 退出工具后需要原样恢复的全部状态。 */
internal data class MathSavedState(
    val functions: List<PlotFn> = listOf(PlotFn(1, "sin(x)", curvePalette[0])),
    val selectedId: Int = 1,
    val points: List<GraphPoint> = emptyList(),
    /** 点之间的连线；端点只有 id，坐标仍取 points。 */
    val segments: List<GraphSegment> = emptyList(),
    val selectedPointId: Int = 0,
    val params: List<ParamDef> = emptyList(),
    val dismissedVarsRaw: String = "",
    val xCenter: Double = 0.0,
    val xSpan: Double = 20.0,
    val yCenter: Double = 0.0,
    val aspect: Float = 0.62f,
    val showGrid: Boolean = true,
    val showIntersections: Boolean = true,
    val showAxisIntersections: Boolean = false,
    val showPointCoords: Boolean = true,
    val enableSnap: Boolean = true,
    val drawingTab: Boolean = false,
    val pointToolName: String = "SELECT",
)

/** SharedPreferences 读写，逻辑很薄，方便在 MathScreen 里直接调用。 */
internal class MathStateStore(context: Context) {
    private val prefs = context.applicationContext
        .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    /** 没有存过、或 schema 不认识时返回 null，调用方回退到默认值。 */
    fun load(): MathSavedState? {
        if (prefs.getInt(KEY_SCHEMA, 0) != SCHEMA_VERSION) return null
        val functions = loadFunctions(prefs.getString(KEY_FUNCTIONS, null))
        val points = loadPoints(prefs.getString(KEY_POINTS, null))
        val segments = loadSegments(prefs.getString(KEY_SEGMENTS, null))
        val params = loadParams(prefs.getString(KEY_PARAMS, null))
        // 函数列表被清空 / 数据损坏时不要恢复出一个空图：交给默认值重新播种
        if (functions.isEmpty()) return null
        val toolName = prefs.getString(KEY_TOOL, PointTool.SELECT.name) ?: PointTool.SELECT.name
        val tool = runCatching { PointTool.valueOf(toolName) }
            .getOrDefault(PointTool.SELECT)
        return MathSavedState(
            functions = functions,
            selectedId = prefs.getInt(KEY_SELECTED_ID, functions.first().id)
                .takeIf { id -> functions.any { it.id == id } }
                ?: functions.first().id,
            points = points,
            // 端点已经被删掉的线段在读取时就按现有的点修剪，免得进来看到一条画不出的空线
            segments = pruneSegments(
                segments,
                segments.flatMap { it.pointIds }.filter { id -> points.none { it.id == id } }.toSet(),
            ),
            selectedPointId = prefs.getInt(KEY_SELECTED_POINT, 0)
                .takeIf { id -> points.any { it.id == id } } ?: 0,
            params = params,
            dismissedVarsRaw = prefs.getString(KEY_DISMISSED, "").orEmpty(),
            xCenter = prefs.getFloat(KEY_X_CENTER, 0f).toDouble(),
            xSpan = prefs.getFloat(KEY_X_SPAN, 20f).toDouble()
                .takeIf { it.isFinite() && it > 0 } ?: 20.0,
            yCenter = prefs.getFloat(KEY_Y_CENTER, 0f).toDouble(),
            aspect = prefs.getFloat(KEY_ASPECT, 0.62f)
                .takeIf { it.isFinite() && it > 0 } ?: 0.62f,
            showGrid = prefs.getBoolean(KEY_SHOW_GRID, true),
            showIntersections = prefs.getBoolean(KEY_SHOW_INTERSECTIONS, true),
            showAxisIntersections = prefs.getBoolean(KEY_SHOW_AXIS_INTERSECTIONS, false),
            showPointCoords = prefs.getBoolean(KEY_SHOW_POINT_COORDS, true),
            enableSnap = prefs.getBoolean(KEY_ENABLE_SNAP, true),
            drawingTab = prefs.getBoolean(KEY_DRAWING_TAB, false),
            pointToolName = tool.name,
        )
    }

    fun save(state: MathSavedState) {
        prefs.edit()
            .putInt(KEY_SCHEMA, SCHEMA_VERSION)
            .putString(KEY_FUNCTIONS, saveFunctions(state.functions))
            .putInt(KEY_SELECTED_ID, state.selectedId)
            .putString(KEY_POINTS, savePoints(state.points))
            .putString(KEY_SEGMENTS, saveSegments(state.segments))
            .putInt(KEY_SELECTED_POINT, state.selectedPointId)
            .putString(KEY_PARAMS, saveParams(state.params))
            .putString(KEY_DISMISSED, state.dismissedVarsRaw)
            .putFloat(KEY_X_CENTER, state.xCenter.toFloat())
            .putFloat(KEY_X_SPAN, state.xSpan.toFloat())
            .putFloat(KEY_Y_CENTER, state.yCenter.toFloat())
            .putFloat(KEY_ASPECT, state.aspect)
            .putBoolean(KEY_SHOW_GRID, state.showGrid)
            .putBoolean(KEY_SHOW_INTERSECTIONS, state.showIntersections)
            .putBoolean(KEY_SHOW_AXIS_INTERSECTIONS, state.showAxisIntersections)
            .putBoolean(KEY_SHOW_POINT_COORDS, state.showPointCoords)
            .putBoolean(KEY_ENABLE_SNAP, state.enableSnap)
            .putBoolean(KEY_DRAWING_TAB, state.drawingTab)
            .putString(KEY_TOOL, state.pointToolName)
            .apply()
    }

    /** Saver.save 是需要 SaverScope 的扩展函数，这里永远允许保存。 */
    private val saveScope = object : SaverScope {
        override fun canBeSaved(value: Any): Boolean = true
    }

    private fun split(raw: String?): List<String>? =
        raw?.takeIf { it.isNotEmpty() }?.split(LIST_SEP)

    // 三个列表各自存取。刻意不抽成泛型：Saver.save 是带接收者的扩展函数，
    // 泛型版本在类型推断阶段会被 Kotlin 判成歧义（详见 Saver.kt 的签名）。
    private fun saveFunctions(list: List<PlotFn>): String =
        with(FnListSaver) { saveScope.save(list) }?.joinToString(LIST_SEP).orEmpty()

    private fun loadFunctions(raw: String?): List<PlotFn> {
        val payload = split(raw) ?: return emptyList()
        return FnListSaver.restore(payload) ?: emptyList()
    }

    private fun savePoints(list: List<GraphPoint>): String =
        with(PointListSaver) { saveScope.save(list) }?.joinToString(LIST_SEP).orEmpty()

    private fun loadPoints(raw: String?): List<GraphPoint> {
        val payload = split(raw) ?: return emptyList()
        return PointListSaver.restore(payload) ?: emptyList()
    }

    private fun saveParams(list: List<ParamDef>): String =
        with(ParamListSaver) { saveScope.save(list) }?.joinToString(LIST_SEP).orEmpty()

    private fun loadSegments(raw: String?): List<GraphSegment> {
        val payload = split(raw) ?: return emptyList()
        return SegmentListSaver.restore(payload) ?: emptyList()
    }

    private fun saveSegments(list: List<GraphSegment>): String =
        with(SegmentListSaver) { saveScope.save(list) }?.joinToString(LIST_SEP).orEmpty()

    private fun loadParams(raw: String?): List<ParamDef> {
        val payload = split(raw) ?: return emptyList()
        return ParamListSaver.restore(payload) ?: emptyList()
    }

    private companion object {
        const val KEY_SCHEMA = "schema"
        const val KEY_FUNCTIONS = "functions"
        const val KEY_SELECTED_ID = "selected_id"
        const val KEY_POINTS = "points"
        const val KEY_SEGMENTS = "segments"
        const val KEY_SELECTED_POINT = "selected_point"
        const val KEY_PARAMS = "params"
        const val KEY_DISMISSED = "dismissed_vars"
        const val KEY_X_CENTER = "x_center"
        const val KEY_X_SPAN = "x_span"
        const val KEY_Y_CENTER = "y_center"
        const val KEY_ASPECT = "aspect"
        const val KEY_SHOW_GRID = "show_grid"
        const val KEY_SHOW_INTERSECTIONS = "show_intersections"
        const val KEY_SHOW_AXIS_INTERSECTIONS = "show_axis_intersections"
        const val KEY_SHOW_POINT_COORDS = "show_point_coords"
        const val KEY_ENABLE_SNAP = "enable_snap"
        const val KEY_DRAWING_TAB = "drawing_tab"
        const val KEY_TOOL = "point_tool"
    }
}
