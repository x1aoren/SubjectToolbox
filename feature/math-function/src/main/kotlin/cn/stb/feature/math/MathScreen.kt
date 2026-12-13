package cn.stb.feature.math

import android.graphics.Paint
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.drag
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.selection.LocalTextSelectionColors
import androidx.compose.foundation.text.selection.TextSelectionColors
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.VerticalDivider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Fill
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChanged
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.isActive
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt
import cn.stb.core.model.SubjectId
import cn.stb.core.model.ToolIcon
import cn.stb.core.model.ToolId
import cn.stb.core.model.ToolSpec
import cn.stb.core.model.niceStep
import cn.stb.core.registry.ToolHost
import cn.stb.core.registry.ToolProvider
import kotlin.math.abs
import kotlin.math.ceil

class MathToolProvider : ToolProvider {
    override val spec = ToolSpec(
        id = ToolId("math.function"),
        subjectId = SubjectId("math"),
        title = "函数编辑器",
        summary = "多曲线 · 显隐式切换 · 滑块与定义域",
        glyph = "函",
        icon = ToolIcon.FUNCTION,
        keywords = listOf(
            "函数", "图像", "绘图", "表达式", "坐标", "曲线", "圆", "方程", "隐函数", "开方",
            "滑块", "定义域", "交点", "网格", "描点", "动点", "切线", "作图",
        ),
    )

    @Composable
    override fun Content(host: ToolHost) {
        MathScreen(onBack = host::close)
    }
}

/** 顶部子页签：函数编辑与作图工具分开，窄屏时互不挤占空间。 */
private enum class MathTab { FUNCTIONS, DRAWING }

/** 一条曲线画出来的结果：颜色 + 若干段折线。 */
// Series / PlotData / PlotPoint 定义在 PlotSampling.kt（纯计算，ViewModel 与单测共用）

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MathScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    // 持久化：退出工具后函数、点、滑块、视图与开关都还要在，所以初值取自上次退出时存的快照。
    // store 整个组合期只建一次；快照只在首帧读一次，之后由下面各个 LaunchedEffect 负责写回。
    val store = remember(context) { MathStateStore(context) }
    val saved = remember(store) { store.load() ?: MathSavedState() }

    var functions by rememberSaveable(stateSaver = FnListSaver) {
        mutableStateOf(saved.functions)
    }
    var selectedId by rememberSaveable { mutableIntStateOf(saved.selectedId) }

    // 输入框此刻是否持有焦点；切换曲线时据此决定要不要把焦点交给新曲线的输入框，
    // 否则一切换光标就「消失」，得再点一下才能继续拖。
    var editorFocused by remember { mutableStateOf(false) }
    var focusOnSwitch by remember { mutableStateOf(false) }

    var xCenter by rememberSaveable { mutableStateOf(saved.xCenter) }
    var xSpan by rememberSaveable { mutableStateOf(saved.xSpan) }
    var yCenter by rememberSaveable { mutableStateOf(saved.yCenter) }
    var aspect by rememberSaveable { mutableStateOf(saved.aspect) }

    // 绘图设置：网格、曲线交点与坐标轴交点都能单独关掉，和缩放一样跟着屏幕旋转保留
    var showGrid by rememberSaveable { mutableStateOf(saved.showGrid) }
    var showIntersections by rememberSaveable { mutableStateOf(saved.showIntersections) }
    var showAxisIntersections by rememberSaveable { mutableStateOf(saved.showAxisIntersections) }
    var showPlotSettings by remember { mutableStateOf(false) }

    // 顶部子页签与作图工具：点、当前工具都跨旋转保存
    var activeTab by rememberSaveable {
        mutableStateOf(if (saved.drawingTab) MathTab.DRAWING else MathTab.FUNCTIONS)
    }
    var pointTool by rememberSaveable {
        mutableStateOf(
            runCatching { PointTool.valueOf(saved.pointToolName) }.getOrDefault(PointTool.SELECT),
        )
    }
    var points by rememberSaveable(stateSaver = PointListSaver) {
        mutableStateOf(saved.points)
    }
    // 点之间的连线：只存端点 id，坐标永远跟着点走
    var segments by rememberSaveable(stateSaver = SegmentListSaver) {
        mutableStateOf(saved.segments)
    }
    var selectedSegmentId by rememberSaveable { mutableIntStateOf(0) }
    // 正在连的那条线的端点（按点击顺序）：连着的时候画一条跟随手指的虚线
    var linkingIds by remember { mutableStateOf(emptyList<Int>()) }
    var selectedPointId by rememberSaveable { mutableIntStateOf(saved.selectedPointId) }
    // 正在演示的点：允许多个点同时动，所以是一组 id 而不是单个。
    // 「谁在动」是瞬时状态，不持久化——否则下次进来点会莫名其妙自己跑。
    var playingPointIds by remember { mutableStateOf(emptySet<Int>()) }
    var showPointCoords by rememberSaveable { mutableStateOf(saved.showPointCoords) }
    var enableSnap by rememberSaveable { mutableStateOf(saved.enableSnap) }
    var toolHint by remember { mutableStateOf<String?>(null) }
    val density = LocalDensity.current

    // 画布实际像素尺寸：采样密度按它算（宽屏多采点，才不会把曲线拉成折线）
    var canvasSize by remember { mutableStateOf(IntSize.Zero) }
    // 正在拖动/缩放：这期间用低密度采样保证跟手，停手 200ms 后再算一次细的
    var interacting by remember { mutableStateOf(false) }
    var gestureStamp by remember { mutableIntStateOf(0) }

    LaunchedEffect(gestureStamp) {
        if (gestureStamp > 0) {
            delay(350)
            interacting = false
        }
    }

    fun markGesture() {
        if (!interacting) interacting = true
        gestureStamp++
    }

    // 滑块与「用户主动删掉的变量」都跨旋转保存
    var params by rememberSaveable(stateSaver = ParamListSaver) { mutableStateOf(saved.params) }
    var dismissedVarsRaw by rememberSaveable { mutableStateOf(saved.dismissedVarsRaw) }
    // 正在自动滚动的滑块（一组，可多个同时滚）；瞬时状态，不持久化
    var playingParams by remember { mutableStateOf(emptySet<String>()) }
    val dismissedVars = remember(dismissedVarsRaw) {
        dismissedVarsRaw.split(',').filter { it.isNotBlank() }.toSet()
    }

    var domainDialogFor by remember { mutableStateOf<Int?>(null) }
    var pendingParamDelete by remember { mutableStateOf<ParamDef?>(null) }

    /**
     * 把当前状态打包成可落盘的快照。
     *
     * 只在值变化后延迟一点再写：动点演示与滑块自动滚动每帧都在改 points / params，
     * 逐帧落盘既白费 IO，也会让 SharedPreferences 一直在排队。
     */
    fun snapshotOf() = MathSavedState(
        functions = functions,
        selectedId = selectedId,
        points = points,
        segments = segments,
        selectedPointId = selectedPointId,
        params = params,
        dismissedVarsRaw = dismissedVarsRaw,
        xCenter = xCenter,
        xSpan = xSpan,
        yCenter = yCenter,
        aspect = aspect,
        showGrid = showGrid,
        showIntersections = showIntersections,
        showAxisIntersections = showAxisIntersections,
        showPointCoords = showPointCoords,
        enableSnap = enableSnap,
        drawingTab = activeTab == MathTab.DRAWING,
        pointToolName = pointTool.name,
    )
    // onDispose 里读的必须是最新那份
    val latestSnapshot by rememberUpdatedState(snapshotOf())
    LaunchedEffect(Unit) {
        // collectLatest 自带「新值来了就打断上一次」的语义，等价于防抖：
        // 连续拖动、逐帧动画只会写停手之后的那一份
        snapshotFlow { snapshotOf() }.collectLatest { state ->
            delay(400)
            store.save(state)
        }
    }
    // 退出工具时组合直接销毁，在 onDispose 里补最后一份
    DisposableEffect(Unit) {
        onDispose { store.save(latestSnapshot) }
    }

    val selected = functions.firstOrNull { it.id == selectedId } ?: functions.first()
    val selectedIndex = functions.indexOfFirst { it.id == selected.id }

    // 输入框自己持有光标位置；切到另一条曲线时重新装载
    var editor by remember(selected.id) {
        // 表达式里若还带着 {…}（老状态或粘贴进来的），这里先摘掉：定义域单独用尾部小字显示
        val base = DomainSuffix.strip(selected.expr)
        mutableStateOf(TextFieldValue(base, TextRange(base.length)))
    }

    fun update(id: Int, transform: (PlotFn) -> PlotFn) {
        functions = functions.map { if (it.id == id) transform(it) else it }
    }

    /**
     * 写入某条曲线的表达式。
     *
     * [id] 是「这个输入框创建时属于哪条曲线」，必须显式带上：切换曲线的那一刻，
     * 旧输入框还可能回调一次（点击、松开手柄都会触发），只认当前 selectedId 的话，
     * 就会把上一条曲线的文字写进新选中的曲线——看起来就像「函数被换成了另一个函数」。
     */
    fun applyEditor(id: Int, value: TextFieldValue) {
        if (id != selectedId) return
        editor = value
        // 只是挪光标、文字没变时不要动模型：否则每拖一下光标都要重算整张图。
        // 这里读 functions 里的当前值（而不是本次组合捕获的 selected），不会因为回调晚到而误判。
        val current = functions.firstOrNull { it.id == id } ?: return
        // 在末尾写完 {0,10} 就当场「提交」：从正文里摘掉，存进 domain，用尾部小字显示。
        // 留在正文里会有两个毛病：公式里夹着一串花括号，退格时还容易连带删掉。
        val suffix = DomainSuffix.parse(value.text)
        if (suffix.domain != null && !suffix.domain.isAll && value.selection.end == value.text.length) {
            editor = TextFieldValue(suffix.expr, TextRange(suffix.expr.length))
            update(id) { it.copy(expr = suffix.expr, domain = suffix.domain) }
            return
        }
        if (current.expr != value.text) {
            update(id) { it.copy(expr = value.text) }
        }
    }

    fun applyEdit(edit: MathEdit.Edit) = applyEditor(selected.id, edit.toTextFieldValue())

    /** 切换曲线：记住「刚才是不是正在输入」，新曲线的输入框据此决定要不要接住焦点。 */
    fun selectFunction(id: Int) {
        if (id == selectedId) return
        focusOnSwitch = editorFocused
        selectedId = id
    }

    fun deleteParam(def: ParamDef) {
        params = params.filterNot { it.name == def.name }
        if (def.name in playingParams) playingParams = playingParams - def.name
        dismissedVarsRaw = (dismissedVars + def.name).joinToString(",")
    }

    fun requestDeleteParam(def: ParamDef) {
        val used = functions.any { fn ->
            runCatching { parseCurve(fn.mode, fn.expr) }.getOrNull()
                ?.variables()?.contains(def.name) == true
        }
        if (used) pendingParamDelete = def else deleteParam(def)
    }

    fun addParam(def: ParamDef) {
        if (params.size >= MAX_SLIDERS || params.any { it.name == def.name }) return
        params = params + def
        dismissedVarsRaw = (dismissedVars - def.name).joinToString(",")
    }

    fun updateParam(def: ParamDef) {
        params = params.map { if (it.name == def.name) def else it }
    }

    // 表达式里新出现的自由变量自动生成滑块；用户删过的变量不再自动塞回来。
    // 反过来，自动滑块对应的字母已经从所有可见曲线里消失时也一并销毁。
    // 判断用原始文本而不是解析结果：输入到一半的「a*」解析会失败，但字母 a 还在，
    // 这时不能把滑块删掉，否则重新输入完整表达式后滑块的取值和范围全丢了。
    // 手动添加的滑块不动，它们可能是为还没输完的表达式预留的。
    val paramsMap = remember(params) { params.associate { it.name to it.value } }

    /**
     * 点与函数一起解析。
     *
     * 由点决定的曲线要读点的坐标，点又可能描在这条曲线上，两者互相依赖；
     * 所以在一趟后台任务里解两遍（见 [resolvePointState]），
     * 结果同时给出「本次真正要画的函数」和「解析后的点」。
     */
    val pointScene by produceState<ResolvedScene?>(
        initialValue = null,
        points, functions, paramsMap, xCenter, xSpan, yCenter, aspect,
    ) {
        val xMin = xCenter - xSpan / 2
        val xMax = xCenter + xSpan / 2
        val yHalf = (xSpan * aspect / 2).coerceAtLeast(1e-6)
        value = withContext(Dispatchers.Default) {
            resolvePointState(
                functions = functions,
                points = points,
                params = paramsMap,
                xMin = xMin,
                xMax = xMax,
                yMin = yCenter - yHalf,
                yMax = yCenter + yHalf,
            )
        }
    }
    // 由点决定的曲线：表达式已经按当前的点坐标算好了，下面所有采样、吸附都拿这份
    val liveFunctions = pointScene?.functions ?: functions
    val resolvedPoints = pointScene?.points ?: emptyList()

    val activeCurves = remember(liveFunctions) {
        liveFunctions.filter { it.visible }.mapNotNull { fn ->
            runCatching { parseCurve(fn.mode, fn.expr) }.getOrNull()?.let { fn to it }
        }
    }
    val freeVars = remember(activeCurves) {
        activeCurves.flatMap { it.second.variables() }.filter { it != "x" && it != "y" }.distinct()
    }
    val visibleExprs = remember(liveFunctions) {
        liveFunctions.filter { it.visible }.map { DomainSuffix.strip(it.expr) }
    }
    LaunchedEffect(freeVars, visibleExprs, dismissedVars, params.size) {
        val kept = params.filterNot { param ->
            param.auto && visibleExprs.none { expr -> expressionContainsIdentifier(expr, param.name) }
        }
        val missing = freeVars.filter { name ->
            kept.none { it.name == name } && name !in dismissedVars && validateParamName(name, kept) == null
        }
        val room = MAX_SLIDERS - kept.size
        val added = if (missing.isNotEmpty() && room > 0) {
            missing.take(room).map { ParamDef(name = it, value = 1.0, auto = true) }
        } else {
            emptyList()
        }
        val next = kept + added
        if (next != params) params = next
    }

    val legend = remember(liveFunctions) {
        liveFunctions.mapIndexedNotNull { index, fn ->
            if (!fn.visible) return@mapIndexedNotNull null
            if (runCatching { parseCurve(fn.mode, fn.expr) }.isFailure) return@mapIndexedNotNull null
            LegendItem(
                colorArgb = fn.colorArgb,
                expr = DomainSuffix.strip(fn.expr),
                number = index + 1,
                mode = fn.mode,
                domain = fn.effectiveDomain(),
                linkNote = fn.link?.let { link -> "过 ${link.pointIds.size} 点" },
            )
        }
    }

    // 采样和建路径都放在后台线程：隐式方程（尤其是 sin(x*y) 这类线条极密的）一次要算十几万个点，
    // 留在组合里会把每帧的主线程占满。手势变化时旧计算会被取消，画布继续显示上一帧结果。
    val scene by produceState<PlotScene?>(
        initialValue = null,
        liveFunctions, xCenter, xSpan, yCenter, paramsMap, aspect, canvasSize, interacting,
        showIntersections, showAxisIntersections, activeTab,
    ) {
        val options = PlotOptions(
            widthPx = canvasSize.width,
            heightPx = canvasSize.height,
            interactive = interacting,
            showIntersections = showIntersections,
            // 作图页签需要交点当吸附目标，即使标注关着也要算
            collectIntersections = activeTab == MathTab.DRAWING,
            showAxisIntersections = showAxisIntersections,
            isActive = { isActive },
        )
        // 手指底下正在动的那条曲线，先按低密度算一帧：拖动点时曲线要跟手，不能等停手才动
        val curvesNow = liveFunctions
        value = withContext(Dispatchers.Default) {
            composePlot(
                curves = curvesNow,
                xCenter = xCenter,
                xSpan = xSpan,
                yCenter = yCenter,
                params = paramsMap,
                aspect = aspect.toDouble(),
                options = options,
            )?.let { plot ->
                // 路径坐标是像素，必须和采样用的画布尺寸一致；DrawScope 里的实际尺寸与此相等
                PlotScene(
                    plot = plot,
                    paths = buildSeriesPaths(plot, options.widthPx, options.heightPx),
                    fills = buildCoveragePaths(plot, options.widthPx, options.heightPx),
                    widthPx = options.widthPx,
                    heightPx = options.heightPx,
                )
            }
        }
    }

    // 折线解析：端点坐标取上面已经解析好的点，所以拖点时线跟着走
    val resolvedSegments = remember(segments, resolvedPoints) {
        resolveSegments(segments, resolvedPoints)
    }

    // 作图面板里的曲线选项：看得见、能解析的曲线，编号跟函数列表一致
    val pointCurveOptions = remember(liveFunctions, activeCurves) {
        liveFunctions.mapIndexedNotNull { index, fn ->
            if (activeCurves.none { it.first.id == fn.id }) return@mapIndexedNotNull null
            PointCurve(fn, fnLabel(index, fn.mode).substringBefore("("))
        }
    }
    val pointCurveLabels = remember(pointCurveOptions) {
        pointCurveOptions.associate { it.fn.id to it.label }
    }
    // 由点决定的函数当前的状态（正常 / 为什么画不出），面板与函数行都用这份
    val linkProblems = remember(functions, resolvedPoints, points) {
        functions.mapNotNull { fn ->
            val link = fn.link ?: return@mapNotNull null
            val curve = resolveLinkedCurve(link, resolvedPoints, points)
            (fn.id to curve).takeIf { curve.problem != null }
        }.toMap()
    }
    val linkedCurveInfo = remember(functions, resolvedPoints, points) {
        functions.mapNotNull { fn ->
            val link = fn.link ?: return@mapNotNull null
            fn.id to resolveLinkedCurve(link, resolvedPoints, points)
        }.toMap()
    }

    fun deletePoint(id: Int) {
        points = points.filterNot { it.id == id }
        if (selectedPointId == id) selectedPointId = 0
        if (id in playingPointIds) playingPointIds = playingPointIds - id
        // 端点被删的折线一并收拾：剩不到两个点就整条去掉
        segments = pruneSegments(segments, setOf(id))
        if (segments.none { it.id == selectedSegmentId }) selectedSegmentId = 0
        // 依赖这个点的函数点不动了：直接解除跟随，留一个正常函数，学生还能自己改。
        // 定格的是 liveFunctions 里的当下表达式——模型里的 expr 还是上一次拖点之前的值，
        // 拿它定格会让曲线在删点瞬间跳回去。
        val unlinked = mutableListOf<Int>()
        functions = functions.map { fn ->
            val link = fn.link ?: return@map fn
            if (id !in link.pointIds) return@map fn
            val frozen = liveFunctions.firstOrNull { it.id == fn.id }?.expr ?: fn.expr
            unlinked += fn.id
            fn.copy(expr = frozen, link = null)
        }
        if (unlinked.isNotEmpty()) {
            // 说清楚它没有消失，只是不再跟着点了，免得学生以为连点带线一起被删了
            val names = unlinked.joinToString("、") { "f$it" }
            toolHint = "已删除该点，$names 不再跟着点动，保留为普通函数"
        }
    }

    fun addGraphPoint(result: SnapResult) {
        if (points.size >= MAX_POINTS) {
            toolHint = "最多标 $MAX_POINTS 个点"
            return
        }
        val range = if (result.kind == PointKind.ON_CURVE) {
            functions.firstOrNull { it.id == result.curveId }?.let(::defaultSliderRange)
                ?: (-10.0 to 10.0)
        } else {
            -10.0 to 10.0
        }
        val label = nextPointLabel(points)
        val id = (points.maxOfOrNull { it.id } ?: 0) + 1
        points = points + GraphPoint(
            id = id,
            label = label,
            kind = result.kind,
            x = if (result.kind == PointKind.ON_CURVE) {
                result.x.coerceIn(range.first, range.second)
            } else {
                result.x
            },
            y = result.y,
            curveId = result.curveId,
            curveBId = result.curveBId,
            sliderMin = range.first,
            sliderMax = range.second,
        )
        selectedPointId = id
        toolHint = when (result.kind) {
            PointKind.INTERSECTION -> "已标出交点 $label"
            PointKind.ON_CURVE -> "点 $label 已吸附到曲线上"
            PointKind.FREE -> "已添加点 $label"
        }
    }

    fun createPointAt(dataX: Double, dataY: Double) {
        val plot = scene?.plot
        if (plot == null) {
            toolHint = "先输入一条能画的函数，再来描点"
            return
        }
        val widthPx = canvasSize.width.takeIf { it > 0 } ?: 1000
        val heightPx = canvasSize.height.takeIf { it > 0 } ?: 600
        val ySpanView = (xSpan * aspect).coerceAtLeast(1e-6)
        val yHalf = ySpanView / 2
        // 这里现算曲线列表与参数：手势回调可能还留在旧组合里，读外面缓存好的
        // activeCurves 会拿到已删掉的曲线，点就会被吸到不存在的曲线上。
        // 用 liveFunctions 而不是 functions：由点决定的曲线按当前点坐标解出的表达式才算得对。
        val curves = liveFunctions
            .filter { it.visible }
            .mapNotNull { fn ->
                runCatching { parseCurve(fn.mode, fn.expr) }.getOrNull()?.let { fn to it }
            }
        val paramsNow = params.associate { it.name to it.value }
        // 场景可能比 functions 慢一拍，序列数量对不上时宁可不吸附曲线，也不乱认曲线
        val series = if (plot.series.size == curves.size) plot.series else emptyList()
        fun dpToPx(value: Int): Double = with(density) { value.dp.toPx().toDouble() }
        val result = snapTap(
            tapX = dataX,
            tapY = dataY,
            tool = pointTool,
            snapping = enableSnap,
            curves = curves,
            series = series,
            intersections = plot.intersections,
            params = paramsNow,
            xMin = xCenter - xSpan / 2,
            xMax = xCenter + xSpan / 2,
            yMin = yCenter - yHalf,
            yMax = yCenter + yHalf,
            pxPerUnitX = widthPx / xSpan,
            pxPerUnitY = heightPx / ySpanView,
            intersectionRadiusPx = dpToPx(22),
            curveRadiusPx = dpToPx(26),
            axisRadiusPx = dpToPx(12),
            gridRadiusPx = dpToPx(8),
            gridStepX = niceStep(xSpan, 10),
            gridStepY = niceStep(ySpanView, 8),
        )
        if (result == null) {
            toolHint = "附近没有交点，放大或平移后再试"
            return
        }
        addGraphPoint(result)
    }

    fun dragPoint(id: Int, dataX: Double, dataY: Double) {
        points = points.map { point ->
            if (point.id != id) return@map point
            when (point.kind) {
                PointKind.FREE -> point.copy(x = dataX, y = dataY)
                PointKind.ON_CURVE -> {
                    // 显式曲线上只改 x，y 由 f(x) 重算；滑块范围要跟着走，否则滑块会指到范围外
                    val explicit = functions.firstOrNull { it.id == point.curveId }?.mode == FnMode.EXPLICIT
                    if (explicit) {
                        point.copy(
                            x = dataX.coerceIn(point.sliderMin, point.sliderMax),
                            y = dataY,
                        )
                    } else {
                        point.copy(x = dataX, y = dataY)
                    }
                }
                PointKind.INTERSECTION -> point
            }
        }
    }

    fun updatePointSlider(id: Int, value: Double) {
        points = points.map { if (it.id == id) it.copy(x = value) else it }
    }

    fun updatePointRange(id: Int, min: Double, max: Double, step: Double) {
        points = points.map {
            if (it.id != id) {
                it
            } else {
                it.copy(
                    sliderMin = min,
                    sliderMax = max,
                    sliderStep = step,
                    x = it.x.coerceIn(min, max),
                )
            }
        }
    }

    fun togglePointTangent(id: Int) {
        points = points.map { if (it.id == id) it.copy(showTangent = !it.showTangent) else it }
    }

    fun addPrecisePoint(curveId: Int, x: Double, y: Double) {
        val fn = liveFunctions.firstOrNull { it.id == curveId } ?: return
        val def = runCatching { parseCurve(fn.mode, fn.expr) }.getOrNull() ?: return
        // 显式函数的 y 以当前参数重新算一遍；隐式用对话框里选中的那个 y
        val pointY = when (def) {
            is CurveDef.Explicit -> def.f.eval(x, paramsMap)
            is CurveDef.Implicit -> y
        }
        if (!pointY.isFinite()) {
            toolHint = "这个 x 处没有定义"
            return
        }
        addGraphPoint(SnapResult(x, pointY, PointKind.ON_CURVE, curveId = curveId))
    }

    /* ---------------- 连线 ---------------- */

    /**
     * 收尾：把攒下来的端点存成一条折线。
     *
     * 不足两个点时只清空状态，不报错——学生常常点了「连线」又反悔，
     * 这时弹一句「至少要两个点」纯属噪音。
     */
    fun finishLinking(ids: List<Int> = linkingIds) {
        linkingIds = emptyList()
        if (ids.size < 2) {
            toolHint = null
            return
        }
        if (segments.size >= MAX_SEGMENTS) {
            toolHint = "最多连 $MAX_SEGMENTS 条线，先删掉用不上的"
            return
        }
        val id = nextSegmentId(segments)
        segments = segments + GraphSegment(id = id, pointIds = ids)
        selectedSegmentId = id
        val labels = ids.mapNotNull { pointId -> points.firstOrNull { it.id == pointId }?.label }
        toolHint = "已连成一条折线（${labels.joinToString("、")}）"
    }

    /** 点一下已有点：把它接到正在连的那条线尾巴上；再点同一个点就收工。 */
    fun linkTapPoint(id: Int) {
        if (id in linkingIds) {
            finishLinking(linkingIds.takeWhile { it != id })
            return
        }
        if (linkingIds.size >= MAX_SEGMENT_VERTICES) {
            toolHint = "一条线最多连 $MAX_SEGMENT_VERTICES 个点"
            return
        }
        linkingIds = linkingIds + id
        val label = points.firstOrNull { it.id == id }?.label ?: "点"
        toolHint = if (linkingIds.size < 2) {
            "已选 $label，再点一个点连成线段"
        } else {
            "已选 ${linkingIds.size} 个点，继续点可以连成折线"
        }
    }

    /** 撤销最后选中的一个端点。 */
    fun undoLinkPoint() {
        if (linkingIds.isEmpty()) return
        linkingIds = linkingIds.dropLast(1)
        toolHint = if (linkingIds.isEmpty()) null else "还剩 ${linkingIds.size} 个点"
    }

    fun deleteSegment(id: Int) {
        segments = segments.filterNot { it.id == id }
        if (selectedSegmentId == id) selectedSegmentId = 0
    }

    /** 由点定函数：把选中的点交给一条新曲线，它会跟着这些点动。 */
    fun createLinkedFunction(kind: LinkKind, pointIds: List<Int>) {
        val picked = pointIds.distinct()
        if (picked.size != kind.pointCount) {
            toolHint = "「${kind.label}」需要${kind.requirement}，现在选了 ${picked.size} 个"
            return
        }
        if (functions.size >= MAX_CURVES) {
            toolHint = "最多 $MAX_CURVES 条曲线，先删掉用不上的"
            return
        }
        val link = FnLink(kind, picked)
        val solved = resolveLinkedCurve(link, resolvedPoints, points)
        val id = (functions.maxOfOrNull { it.id } ?: 0) + 1
        // 优先挑一个还没用过的颜色，和「添加函数」一致
        val usedColors = functions.map { it.colorArgb }.toSet()
        val color = curvePalette.firstOrNull { it !in usedColors }
            ?: curvePalette[functions.size.coerceAtMost(curvePalette.lastIndex)]
        val labels = picked.mapNotNull { pid -> points.firstOrNull { it.id == pid }?.label }
        functions = functions + PlotFn(
            id = id,
            // 暂时解不出来就先留空串：函数行会标红并说明原因，等点补齐再自动出现
            expr = solved.expr,
            colorArgb = color,
            mode = FnMode.EXPLICIT,
            link = link,
        )
        selectedId = id
        focusOnSwitch = false
        toolHint = if (solved.problem == null) {
            "已添加${kind.label}（过 ${labels.joinToString("、")}），拖动这些点它就会跟着动"
        } else {
            "已添加${kind.label}，但${solved.problem}，调整点之后才会显示"
        }
    }

    /** 解除跟随：把当下这条曲线「定格」成普通函数，之后编辑它就等于编辑一个普通表达式。 */
    fun unlinkFunction(id: Int) {
        val fn = functions.firstOrNull { it.id == id } ?: return
        val frozen = liveFunctions.firstOrNull { it.id == id }?.expr ?: fn.expr
        functions = functions.map { if (it.id == id) it.copy(expr = frozen, link = null) else it }
        if (id == selectedId) {
            val base = DomainSuffix.strip(frozen)
            editor = TextFieldValue(base, TextRange(base.length))
        }
        toolHint = "已解除跟随，这条函数现在可以自由编辑"
    }

    // 动点演示：每个正在演示的点在各自的滑块范围里来回走，可以多个同时动。
    // 每帧从 rememberUpdatedState 拿当前值，不会因为点列表每帧更新而重启。
    // 切到「函数」页签也继续走（画布还在旁边显示），只有退出工具才停。
    val latestPoints by rememberUpdatedState(points)
    LaunchedEffect(playingPointIds) {
        if (playingPointIds.isEmpty()) return@LaunchedEffect
        // 每个点各自记方向和上一个进度值，互不干扰
        val direction = HashMap<Int, Double>()
        val current = HashMap<Int, Double>()
        playingPointIds.forEach { id ->
            direction[id] = 1.0
            latestPoints.firstOrNull { it.id == id }?.let { current[id] = it.x }
        }
        var lastFrame = withFrameNanos { it }
        while (true) {
            val now = withFrameNanos { it }
            val seconds = ((now - lastFrame) / 1_000_000_000.0).coerceIn(0.0, 0.1)
            lastFrame = now
            var changed = false
            val next = points.map { point ->
                if (point.id !in playingPointIds || point.kind != PointKind.ON_CURVE) {
                    return@map point
                }
                val lo = point.sliderMin
                val hi = point.sliderMax
                if (hi <= lo) return@map point
                var value = current[point.id] ?: point.x
                // 用户刚拖过滑块：新位置优先，接着从那里走
                if (abs(point.x - value) > (hi - lo) * 0.25) value = point.x
                var dir = direction[point.id] ?: 1.0
                value += dir * (hi - lo) / 6.0 * seconds
                if (value >= hi) { value = hi; dir = -1.0 }
                if (value <= lo) { value = lo; dir = 1.0 }
                current[point.id] = value
                direction[point.id] = dir
                changed = true
                point.copy(x = value)
            }
            if (!changed) break
            points = next
        }
    }

    // 滑块自动滚动：同样在 [min, max] 内往返匀速，单程 6 秒，与动点一致。
    LaunchedEffect(playingParams) {
        if (playingParams.isEmpty()) return@LaunchedEffect
        val direction = HashMap<String, Double>()
        val current = HashMap<String, Double>()
        playingParams.forEach { name ->
            direction[name] = 1.0
            params.firstOrNull { it.name == name }?.let { current[name] = it.value }
        }
        var lastFrame = withFrameNanos { it }
        while (true) {
            val now = withFrameNanos { it }
            val seconds = ((now - lastFrame) / 1_000_000_000.0).coerceIn(0.0, 0.1)
            lastFrame = now
            val next = params.map { param ->
                if (param.name !in playingParams) return@map param
                val lo = param.min
                val hi = param.max
                if (hi <= lo) return@map param
                var value = current[param.name] ?: param.value
                // 用户刚拖过滑块：新位置优先
                if (abs(param.value - value) > (hi - lo) * 0.25) value = param.value
                var dir = direction[param.name] ?: 1.0
                value += dir * (hi - lo) / 6.0 * seconds
                if (value >= hi) { value = hi; dir = -1.0 }
                if (value <= lo) { value = lo; dir = 1.0 }
                current[param.name] = value
                direction[param.name] = dir
                param.copy(value = value)
            }
            params = next
        }
    }
    // 滑块或点被删掉后，把播放集合里的僵尸项清掉（上面的循环在全都消失时会自行结束）

    fun addFunction() {
        if (functions.size >= MAX_CURVES) return
        // 用现有最大 id + 1：nextId 只活在内存里，进程被回收后从 0 重来，
        // 会和恢复出来的曲线撞 id，撞了就会「改一条、两条一起变」。
        val id = (functions.maxOfOrNull { it.id } ?: 0) + 1
        // 优先挑一个还没用过的颜色，删改之后也不会两条曲线撞色
        val usedColors = functions.map { it.colorArgb }.toSet()
        val color = curvePalette.firstOrNull { it !in usedColors }
            ?: curvePalette[functions.size.coerceAtMost(curvePalette.lastIndex)]
        val seed = when (functions.size) {
            1 -> PlotFn(id, "cos(x)", color)
            2 -> PlotFn(id, "x^2", color)
            3 -> PlotFn(id, "x^2+y^2=25", color, mode = FnMode.IMPLICIT)
            else -> PlotFn(id, "x", color)
        }
        functions = functions + seed
        selectFunction(id)
    }

    fun removeFunction(id: Int) {
        if (functions.size <= 1) return
        val remaining = functions.filterNot { it.id == id }
        functions = remaining
        // 依附在这条曲线上的点一起删掉，否则会变成永远「未定义」的孤儿
        val removedPointIds = points
            .filter { it.curveId == id || it.curveBId == id }
            .mapTo(HashSet()) { it.id }
        if (removedPointIds.isNotEmpty()) {
            points = points.filterNot { it.id in removedPointIds }
            if (selectedPointId in removedPointIds) selectedPointId = 0
            if (playingPointIds.any { it in removedPointIds }) {
                playingPointIds = playingPointIds - removedPointIds
            }
        }
        if (selectedId == id) selectFunction(remaining.first().id)
    }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text("函数编辑器", maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(
                            text = if (functions.size > 1) {
                                "${functions.size} 条曲线 · 同一坐标系"
                            } else {
                                "支持方程与开方，点 f(x) 可切换显隐式"
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "返回")
                    }
                },
                // 子页签挪到设置左侧，按内容取宽；右边仍是绘图设置
                actions = {
                    EditorTabs(
                        selected = activeTab,
                        pointCount = points.size,
                        onSelect = { tab ->
                            activeTab = tab
                            toolHint = null
                        },
                    )
                    IconButton(onClick = { showPlotSettings = true }) {
                        Icon(Icons.Filled.Settings, contentDescription = "绘图设置")
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.background,
                ),
            )
        },
    ) { padding ->
        val focusManager = LocalFocusManager.current
        BoxWithConstraints(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                // 点空白处（图像区、面板空地）就退出编辑：光标和手柄一起收起来。
                // 键盘、胶囊、滑块这些可点组件会消费事件，所以不会误触发。
                .pointerInput(Unit) {
                    detectTapGestures(onTap = {
                        focusManager.clearFocus()
                        editorFocused = false
                    })
                },
        ) {
            val wide = maxWidth >= 720.dp
            val panelWidth = if (maxWidth >= 1160.dp) 468.dp else 412.dp

            val editorPanel: @Composable (Modifier) -> Unit = { panelModifier ->
                EditorPanel(
                    // 列表要显示当下算出来的表达式：跟随型函数模型里存的是上一次的式子，
                    // 直接给 functions 会让列表和画布图例对不上（拖点后一个变、一个不变）
                    functions = liveFunctions,
                    selected = selected,
                    selectedIndex = selectedIndex,
                    editor = editor,
                    params = params,
                    points = points,
                    editing = editorFocused,
                    autoFocus = focusOnSwitch,
                    onEditorChange = { value -> applyEditor(selected.id, value) },
                    onEditingChange = { editorFocused = it },
                    onSelect = ::selectFunction,
                    onToggleVisible = { id -> update(id) { fn -> fn.copy(visible = !fn.visible) } },
                    onToggleMode = { id -> update(id) { fn -> fn.copy(mode = fn.mode.toggled()) } },
                    onDelete = ::removeFunction,
                    onAdd = ::addFunction,
                    onOpenDomain = { domainDialogFor = selected.id },
                    onShowPoints = { fnId ->
                        // 从函数列表直接跳到作图页签，选中依附在这条曲线上的第一个点
                        val first = points.firstOrNull { it.curveId == fnId || it.curveBId == fnId }
                        if (first != null) {
                            selectedPointId = first.id
                            activeTab = MathTab.DRAWING
                            toolHint = null
                        }
                    },
                    onChar = { token -> applyEdit(MathEdit.insert(editor.text, editor.selection, token)) },
                    onOperator = { op -> applyEdit(MathEdit.insertOperator(editor.text, editor.selection, op)) },
                    onFunction = { name -> applyEdit(MathEdit.insertFunction(editor.text, editor.selection, name)) },
                    onPower = { applyEdit(MathEdit.insertPower(editor.text, editor.selection)) },
                    onBackspace = { applyEdit(MathEdit.backspace(editor.text, editor.selection)) },
                    onClear = { applyEditor(selected.id, TextFieldValue("", TextRange(0))) },
                    onParamAdd = ::addParam,
                    // 拖动滑块也按「交互中」处理：先粗算保证跟手，停手后再补细的
                    onParamUpdate = { def -> updateParam(def); markGesture() },
                    onParamDelete = ::requestDeleteParam,
                    playingParams = playingParams,
                    onToggleParamPlay = { name ->
                        playingParams = if (name in playingParams) {
                            playingParams - name
                        } else {
                            playingParams + name
                        }
                    },
                    // 由点决定的曲线：实际表达式、依赖的点、以及为什么暂时画不出来
                    linkedCurve = selected.link?.let { link ->
                        val info = linkedCurveInfo[selected.id]
                        LinkedCurvePanel(
                            expr = info?.expr.orEmpty(),
                            pointLabels = link.pointIds.mapNotNull { pid ->
                                points.firstOrNull { it.id == pid }?.label
                            },
                            kindLabel = link.kind.label,
                            problem = info?.problem,
                        )
                    },
                    onUnlink = { unlinkFunction(selected.id) },
                    onShowLinkedPoints = {
                        val first = selected.link?.pointIds?.firstOrNull()
                        if (first != null) {
                            selectedPointId = first
                            activeTab = MathTab.DRAWING
                            toolHint = null
                        }
                    },
                    segments = segments,
                    resolvedSegments = resolvedSegments,
                    selectedSegmentId = selectedSegmentId,
                    onSelectSegment = { id ->
                        // 选中一条线就切到作图页签：连线只能在画布上改端点，列表里改不了
                        selectedSegmentId = id
                        activeTab = MathTab.DRAWING
                        pointTool = PointTool.SEGMENT
                        toolHint = null
                    },
                    onDeleteSegment = ::deleteSegment,
                    onShowSegmentPoints = { id ->
                        val first = segments.firstOrNull { it.id == id }?.pointIds?.firstOrNull()
                        if (first != null) {
                            selectedSegmentId = id
                            selectedPointId = first
                            activeTab = MathTab.DRAWING
                            toolHint = null
                        }
                    },
                    modifier = panelModifier,
                )
            }

            val plotPane: @Composable (Modifier) -> Unit = { plotModifier ->
                PlotPane(
                    scene = scene,
                    legend = legend,
                    showGrid = showGrid,
                    showIntersections = showIntersections,
                    points = resolvedPoints,
                    selectedPointId = selectedPointId,
                    showPointCoords = showPointCoords,
                    drawingMode = activeTab == MathTab.DRAWING,
                    tool = pointTool,
                    segments = resolvedSegments,
                    selectedSegmentId = selectedSegmentId,
                    linkingIds = linkingIds,
                    onTapPoint = { id ->
                        // 连线工具下点已有点就是「接上去」，不切换选中的点
                        if (pointTool == PointTool.SEGMENT) {
                            linkTapPoint(id)
                        } else {
                            selectedPointId = id
                            toolHint = null
                        }
                    },
                    onTapCanvas = { x, y ->
                        when (pointTool) {
                            PointTool.SELECT -> Unit
                            PointTool.SEGMENT -> {
                                // 连线工具点空白处 = 收工：已经连了两个点以上就先存成一条折线
                                finishLinking()
                            }
                            else -> createPointAt(x, y)
                        }
                    },
                    onDragPoint = ::dragPoint,
                    onPan = { dx, dy, w, h ->
                        xCenter -= dx / w * xSpan
                        yCenter += dy / h * (xSpan * aspect)
                        markGesture()
                    },
                    onZoom = { zoom ->
                        xSpan = (xSpan / zoom).coerceIn(MIN_X_SPAN, MAX_X_SPAN)
                        markGesture()
                    },
                    onReset = { xCenter = 0.0; xSpan = 20.0; yCenter = 0.0 },
                    onAspect = { newAspect ->
                        if (abs(newAspect - aspect) > 0.01f) aspect = newAspect
                    },
                    onCanvasSize = { size -> if (size != canvasSize) canvasSize = size },
                    modifier = plotModifier,
                )
            }

            val pointPanel: @Composable (Modifier) -> Unit = { panelModifier ->
                PointPanel(
                    tool = pointTool,
                    onToolChange = { newTool ->
                        pointTool = newTool
                        toolHint = null
                        // 换工具就把没连完的那条线收掉，免得切回来时手感错乱
                        linkingIds = emptyList()
                    },
                    points = points,
                    resolved = resolvedPoints,
                    curves = pointCurveOptions,
                    curveLabels = pointCurveLabels,
                    selectedId = selectedPointId,
                    playingIds = playingPointIds,
                    coordinateSpan = minOf(xSpan, xSpan * aspect),
                    params = paramsMap,
                    yMin = yCenter - xSpan * aspect / 2,
                    yMax = yCenter + xSpan * aspect / 2,
                    hint = toolHint,
                    segments = segments,
                    resolvedSegments = resolvedSegments,
                    selectedSegmentId = selectedSegmentId,
                    linkingIds = linkingIds,
                    functions = functions,
                    linkProblems = linkProblems,
                    onSelect = { selectedPointId = it },
                    onToggleVisible = { id ->
                        points = points.map {
                            if (it.id == id) it.copy(visible = !it.visible) else it
                        }
                    },
                    onDelete = ::deletePoint,
                    onSlider = ::updatePointSlider,
                    onRange = ::updatePointRange,
                    onToggleTangent = ::togglePointTangent,
                    onTogglePlay = { id ->
                        playingPointIds = if (id in playingPointIds) {
                            playingPointIds - id
                        } else {
                            playingPointIds + id
                        }
                    },
                    onPrecisePoint = ::addPrecisePoint,
                    onSelectSegment = { selectedSegmentId = it },
                    onDeleteSegment = ::deleteSegment,
                    onUndoLinkPoint = ::undoLinkPoint,
                    onFinishLinking = { finishLinking() },
                    onCreateLinked = ::createLinkedFunction,
                    onUnlink = ::unlinkFunction,
                    onShowFunction = { fnId ->
                        selectedId = fnId
                        activeTab = MathTab.FUNCTIONS
                        toolHint = null
                    },
                    modifier = panelModifier,
                )
            }

            if (wide) {
                Row(modifier = Modifier.fillMaxSize()) {
                    if (activeTab == MathTab.FUNCTIONS) {
                        editorPanel(Modifier.width(panelWidth).fillMaxHeight())
                    } else {
                        pointPanel(Modifier.width(panelWidth).fillMaxHeight())
                    }
                    VerticalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    // 画布留 12dp 内边距：贴边时最外侧的刻度文字会被屏幕边缘裁掉半截
                    plotPane(Modifier.weight(1f).fillMaxHeight().padding(12.dp))
                }
            } else {
                Column(modifier = Modifier.fillMaxSize()) {
                    if (activeTab == MathTab.FUNCTIONS) {
                        plotPane(Modifier.fillMaxWidth().height(240.dp).padding(12.dp))
                        editorPanel(Modifier.fillMaxWidth().weight(1f))
                    } else {
                        // 作图时画布优先：面板限高，剩下全给图像
                        plotPane(Modifier.fillMaxWidth().weight(1f).padding(12.dp))
                        pointPanel(Modifier.fillMaxWidth().heightIn(max = 300.dp))
                    }
                }
            }
        }
    }

    // 绘图设置：网格与交点坐标
    if (showPlotSettings) {
        AlertDialog(
            onDismissRequest = { showPlotSettings = false },
            title = { Text("绘图设置") },
            text = {
                Column {
                    PlotToggleRow(
                        title = "显示网格",
                        subtitle = "坐标轴旁的分格线与刻度数字",
                        checked = showGrid,
                        onCheckedChange = { showGrid = it },
                    )
                    Spacer(Modifier.height(10.dp))
                    PlotToggleRow(
                        title = "显示交点坐标",
                        subtitle = "标出同一坐标系里两条曲线的交点，最多 16 个",
                        checked = showIntersections,
                        onCheckedChange = { showIntersections = it },
                    )
                    PlotToggleRow(
                        title = "同时标出与坐标轴的交点",
                        subtitle = "曲线在 x 轴、y 轴上的截距",
                        checked = showAxisIntersections,
                        onCheckedChange = { showAxisIntersections = it },
                        enabled = showIntersections,
                        nested = true,
                    )
                    Spacer(Modifier.height(10.dp))
                    PlotToggleRow(
                        title = "显示点的坐标",
                        subtitle = "作图页签里标出的点，坐标直接写在图像上",
                        checked = showPointCoords,
                        onCheckedChange = { showPointCoords = it },
                    )
                    Spacer(Modifier.height(10.dp))
                    PlotToggleRow(
                        title = "自动吸附",
                        subtitle = "描点时自动贴到交点、曲线与网格刻度",
                        checked = enableSnap,
                        onCheckedChange = { enableSnap = it },
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = { showPlotSettings = false }) { Text("完成") }
            },
        )
    }

    // 定义域对话框
    domainDialogFor?.let { fnId ->
        val fn = functions.firstOrNull { it.id == fnId }
        if (fn != null) {
            DomainDialog(
                initial = fn.effectiveDomain(),
                onDismiss = { domainDialogFor = null },
                onConfirm = { domain ->
                    // 定义域只是模型里的一个字段，不再写进表达式正文（正文里保持干净公式）
                    val newExpr = DomainSuffix.strip(fn.expr)
                    update(fnId) { it.copy(expr = newExpr, domain = domain) }
                    // 正在编辑的就是这条曲线：把输入框里的文字一起换掉，否则下次敲键盘会用旧文字覆盖
                    if (fnId == selectedId) {
                        editor = TextFieldValue(newExpr, TextRange(newExpr.length))
                    }
                    domainDialogFor = null
                },
            )
        }
    }

    // 删除仍被表达式使用的滑块前先确认
    pendingParamDelete?.let { def ->
        AlertDialog(
            onDismissRequest = { pendingParamDelete = null },
            title = { Text("删除滑块？") },
            text = {
                Text("「${def.name}」仍出现在表达式里，删除后相关曲线暂时画不出来，可以随时再加回来。")
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        deleteParam(def)
                        pendingParamDelete = null
                    },
                ) { Text("仍要删除") }
            },
            dismissButton = {
                TextButton(onClick = { pendingParamDelete = null }) { Text("取消") }
            },
        )
    }
}

@Composable
private fun EditorPanel(
    functions: List<PlotFn>,
    selected: PlotFn,
    selectedIndex: Int,
    editor: TextFieldValue,
    params: List<ParamDef>,
    points: List<GraphPoint>,
    editing: Boolean,
    autoFocus: Boolean,
    onEditorChange: (TextFieldValue) -> Unit,
    onEditingChange: (Boolean) -> Unit,
    onSelect: (Int) -> Unit,
    onToggleVisible: (Int) -> Unit,
    onToggleMode: (Int) -> Unit,
    onDelete: (Int) -> Unit,
    onAdd: () -> Unit,
    onOpenDomain: () -> Unit,
    onShowPoints: (Int) -> Unit,
    onChar: (String) -> Unit,
    onOperator: (String) -> Unit,
    onFunction: (String) -> Unit,
    onPower: () -> Unit,
    onBackspace: () -> Unit,
    onClear: () -> Unit,
    onParamAdd: (ParamDef) -> Unit,
    onParamUpdate: (ParamDef) -> Unit,
    onParamDelete: (ParamDef) -> Unit,
    playingParams: Set<String>,
    onToggleParamPlay: (String) -> Unit,
    /** 非空表示当前选中的是由点决定的曲线：这时不给键盘，改成只读卡片 + 解除跟随。 */
    linkedCurve: LinkedCurvePanel?,
    onUnlink: () -> Unit,
    onShowLinkedPoints: () -> Unit,
    /** 连线也进函数列表：它们同样是一眼能读的「式子」，只是由端点决定。 */
    segments: List<GraphSegment>,
    resolvedSegments: List<ResolvedSegment>,
    selectedSegmentId: Int,
    onSelectSegment: (Int) -> Unit,
    onDeleteSegment: (Int) -> Unit,
    onShowSegmentPoints: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    val error = if (linkedCurve != null) {
        // 跟随型曲线的表达式是算出来的，不该报「解析失败」；它画不出来的原因单独说
        null
    } else if (editor.text.isBlank()) {
        null
    } else {
        runCatching { parseCurve(selected.mode, editor.text) }.exceptionOrNull()?.message
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            // 整块面板可滚动：曲线多了、窗口矮了都能滑到底，键盘不会被裁掉
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 12.dp, vertical = 6.dp),
    ) {
        // 函数列表：和 1.0.0 一样竖着排，一条曲线一行
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = "函数列表",
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.weight(1f))
            Text(
                // 曲线与连线分开报数：连线不占 6 条曲线的额度，混在一起会对不上
                text = if (segments.isEmpty()) {
                    "${functions.size}/$MAX_CURVES"
                } else {
                    "${functions.size}/$MAX_CURVES + ${segments.size} 条线"
                },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }

        Spacer(Modifier.height(2.dp))

        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            functions.forEachIndexed { index, fn ->
                val linked = linkedCurve?.takeIf { selected.id == fn.id }
                FunctionRow(
                    fn = fn,
                    index = index,
                    selected = fn.id == selected.id,
                    hasError = if (fn.link != null) {
                        // 跟随型曲线画不出来不算「表达式写错」，用另一套提示
                        linked?.problem != null
                    } else {
                        fn.expr.isNotBlank() && runCatching { parseCurve(fn.mode, fn.expr) }.isFailure
                    },
                    linkedLabel = fn.link?.let { link ->
                        if (linked?.problem != null) "${link.kind.label} · 画不出" else link.kind.label
                    },
                    canDelete = functions.size > 1,
                    attachedPoints = points.filter { it.curveId == fn.id || it.curveBId == fn.id },
                    onSelect = { onSelect(fn.id) },
                    onToggleVisible = { onToggleVisible(fn.id) },
                    onShowPoints = { onShowPoints(fn.id) },
                    onDelete = { onDelete(fn.id) },
                )
            }

            // 连线跟在曲线后面单独一段：标号用 A—B 这样的点标签，不占用 f1/f2 的编号。
            // 它不是 y=f(x)——竖直、来回折都可能——所以显示的「定义域」是它的 x 投影区间。
            segments.forEach { segment ->
                val resolved = resolvedSegments.firstOrNull { it.id == segment.id }
                SegmentFnRow(
                    segment = segment,
                    resolved = resolved,
                    pointLabels = segment.pointIds.map { pid ->
                        points.firstOrNull { it.id == pid }?.label ?: "?"
                    },
                    selected = segment.id == selectedSegmentId,
                    onSelect = { onSelectSegment(segment.id) },
                    onShowPoints = { onShowSegmentPoints(segment.id) },
                    onDelete = { onDeleteSegment(segment.id) },
                )
            }
        }

        Spacer(Modifier.height(2.dp))

        OutlinedButton(
            onClick = onAdd,
            enabled = functions.size < MAX_CURVES,
            modifier = Modifier.fillMaxWidth().height(34.dp),
            shape = RoundedCornerShape(10.dp),
        ) {
            Icon(Icons.Filled.Add, contentDescription = null, modifier = Modifier.size(16.dp))
            Spacer(Modifier.width(6.dp))
            Text(
                text = if (functions.size < MAX_CURVES) "添加函数" else "最多 $MAX_CURVES 条曲线",
                style = MaterialTheme.typography.labelLarge,
            )
        }

        Spacer(Modifier.height(8.dp))

        // 当前曲线的编辑卡：模式/定义域/显隐/删除 + 输入框 + 固定报错栏
        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(16.dp),
            color = MaterialTheme.colorScheme.surface,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        ) {
            Column(modifier = Modifier.padding(6.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (linkedCurve == null) {
                        ModeChip(
                            mode = selected.mode,
                            index = selectedIndex,
                            onClick = { onToggleMode(selected.id) },
                        )
                    } else {
                        // 跟随型曲线固定是显式函数：它是从点的坐标解出来的，切模式没有意义
                        Surface(
                            shape = RoundedCornerShape(8.dp),
                            color = MaterialTheme.colorScheme.tertiaryContainer,
                        ) {
                            Text(
                                text = "由点决定",
                                style = MaterialTheme.typography.labelMedium.copy(
                                    fontFamily = FontFamily.Monospace,
                                ),
                                color = MaterialTheme.colorScheme.onTertiaryContainer,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                            )
                        }
                    }
                    Spacer(Modifier.width(6.dp))
                    DomainChip(domain = selected.effectiveDomain(), onClick = onOpenDomain)
                    Spacer(Modifier.weight(1f))
                    TextButton(
                        onClick = { onToggleVisible(selected.id) },
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                        modifier = Modifier.height(26.dp),
                    ) {
                        Text(
                            text = if (selected.visible) "隐藏" else "显示",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    IconButton(
                        onClick = { onDelete(selected.id) },
                        enabled = functions.size > 1,
                        modifier = Modifier.size(26.dp),
                    ) {
                        Icon(
                            Icons.Filled.Delete,
                            contentDescription = "删除 ${fnLabel(selectedIndex, selected.mode)}",
                            modifier = Modifier.size(15.dp),
                            tint = if (functions.size > 1) {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.3f)
                            },
                        )
                    }
                }

                Spacer(Modifier.height(2.dp))

                if (linkedCurve != null) {
                    // 只读卡片：表达式是算出来的，输入框会让人以为能改；直接列出依赖的点与当前式子
                    LinkedCurveCard(
                        panel = linkedCurve,
                        color = Color(selected.colorArgb),
                        onShowPoints = onShowLinkedPoints,
                        onUnlink = onUnlink,
                    )
                } else {
                    KeyedExpressionField(
                        fnId = selected.id,
                        value = editor,
                        onValueChange = onEditorChange,
                        label = if (selected.mode == FnMode.EXPLICIT) {
                            "f${selectedIndex + 1}(x) ="
                        } else {
                            "F${selectedIndex + 1}(x,y):"
                        },
                        // 尾部装饰：定义域不是全体实数时，在输入框右端显示 {0,10} 这样的标记。
                        // （正文里不再夹着花括号，公式保持干净，定义域也不会被误删改）
                        suffix = selected.effectiveDomain()
                            .takeIf { !it.isAll }
                            ?.let { DomainSuffix.label(it) },
                        isError = error != null,
                        editing = editing,
                        autoFocus = autoFocus,
                        onEditingChange = onEditingChange,
                    )

                    // 报错栏固定占位：出错时只换内容，不改变下方键盘的位置
                    ErrorBar(message = error, mode = selected.mode)
                }
            }
        }

        Spacer(Modifier.height(6.dp))

        // 键盘和 1.0.0 一样直接铺在面板上，不塞进卡片里。
        // 跟随型曲线没有可编辑的表达式，这时整块键盘只会误导，收起来。
        if (linkedCurve == null) {
            MathKeypad(
                onChar = onChar,
                onOperator = onOperator,
                onFunction = onFunction,
                onPower = onPower,
                onBackspace = onBackspace,
                onClear = onClear,
                modifier = Modifier.fillMaxWidth(),
            )
        }

        Spacer(Modifier.height(10.dp))

        ParamPanel(
            params = params,
            onAdd = onParamAdd,
            onUpdate = onParamUpdate,
            onDelete = onParamDelete,
            playingNames = playingParams,
            onTogglePlay = onToggleParamPlay,
            modifier = Modifier.fillMaxWidth(),
        )

        Spacer(Modifier.height(10.dp))
    }
}

/** 光标手柄的命中半径：比画出来的水滴（5dp）稍大一点，手指按住不容易滑掉。 */
private val handleHitRadius = 12.dp

/**
 * 选中一条由点决定的曲线时，编辑面板需要的信息。
 *
 * [liveExpr] 是这一次真正拿去采样的表达式（随点动而变）；
 * [problem] 非空表示它暂时画不出来，卡片上要如实说明原因。
 */
private data class LinkedCurvePanel(
    /** 当前真正生效的表达式；解不出来时是空串。 */
    val expr: String,
    val pointLabels: List<String>,
    val kindLabel: String,
    val problem: String?,
)

/**
 * 由点决定的曲线的只读卡片。
 *
 * 这里刻意不给输入框：表达式是算出来的，能改的只有「点」和「要不要跟随」。
 * 想自己写式子，先点「解除跟随」拿到一个普通函数，再编辑。
 */
@Composable
private fun LinkedCurveCard(
    panel: LinkedCurvePanel,
    color: Color,
    onShowPoints: () -> Unit,
    onUnlink: () -> Unit,
) {
    Column(modifier = Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 6.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = panel.kindLabel,
                style = MaterialTheme.typography.labelLarge,
                color = color,
            )
            Spacer(Modifier.width(6.dp))
            Text(
                text = if (panel.pointLabels.isEmpty()) {
                    "依赖的点已删除"
                } else {
                    "过 ${panel.pointLabels.joinToString("、")}"
                },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.weight(1f))
            TextButton(
                onClick = onShowPoints,
                enabled = panel.pointLabels.isNotEmpty(),
                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                modifier = Modifier.height(26.dp),
            ) {
                Text("看这些点", style = MaterialTheme.typography.labelSmall)
            }
        }

        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(10.dp),
            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f),
        ) {
            Text(
                text = mathAnnotated(panel.expr.ifBlank { "—" }),
                style = MaterialTheme.typography.titleMedium.copy(fontFamily = FontFamily.Monospace),
                color = if (panel.problem != null) {
                    MaterialTheme.colorScheme.onSurfaceVariant
                } else {
                    MaterialTheme.colorScheme.onSurface
                },
                modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
            )
        }

        if (panel.problem != null) {
            Spacer(Modifier.height(4.dp))
            Text(
                text = panel.problem,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.error,
            )
        } else {
            Spacer(Modifier.height(4.dp))
            Text(
                text = "拖动这几个点，函数会跟着变；系数与表达式都是当场算的。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }

        Spacer(Modifier.height(4.dp))
        TextButton(
            onClick = onUnlink,
            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
            modifier = Modifier.height(28.dp),
        ) {
            Text(
                text = "解除跟随，改为手动编辑",
                style = MaterialTheme.typography.labelMedium,
            )
        }
    }
}

/**
 * 一条曲线占一行：颜色点（点一下切换显隐）+ 编号 + 表达式预览 + 定义域小字 + 错误标记
 * + 依附点标记（点一下跳到作图页签）+ 删除。
 */
@Composable
private fun FunctionRow(
    fn: PlotFn,
    index: Int,
    selected: Boolean,
    hasError: Boolean,
    linkedLabel: String?,
    canDelete: Boolean,
    attachedPoints: List<GraphPoint>,
    onSelect: () -> Unit,
    onToggleVisible: () -> Unit,
    onShowPoints: () -> Unit,
    onDelete: () -> Unit,
) {
    val color = Color(fn.colorArgb)
    Surface(
        onClick = onSelect,
        shape = RoundedCornerShape(12.dp),
        color = if (selected) color.copy(alpha = 0.10f) else Color.Transparent,
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 6.dp, end = 10.dp, top = 2.dp, bottom = 2.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                modifier = Modifier
                    .size(28.dp)
                    .clickable(
                        onClickLabel = if (fn.visible) "隐藏该曲线" else "显示该曲线",
                        onClick = onToggleVisible,
                    ),
                contentAlignment = Alignment.Center,
            ) {
                Box(
                    modifier = Modifier
                        .size(12.dp)
                        .clip(CircleShape)
                        .background(if (fn.visible) color else Color.Transparent)
                        .border(1.5.dp, if (fn.visible) color else color.copy(alpha = 0.45f), CircleShape),
                )
            }
            Text(
                text = fnLabel(index, fn.mode),
                style = MaterialTheme.typography.labelMedium.copy(fontFamily = FontFamily.Monospace),
                color = if (selected) color else MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                modifier = Modifier.widthIn(min = 52.dp),
            )
            Spacer(Modifier.width(6.dp))
            Text(
                text = mathAnnotated(
                    when {
                        fn.expr.isNotBlank() -> DomainSuffix.strip(fn.expr)
                        // 跟随型函数解不出式子时不要写「（空）」，那看起来像学生漏填了
                        fn.link != null -> "暂时画不出"
                        else -> "（空）"
                    },
                ),
                style = MaterialTheme.typography.bodyMedium.copy(fontFamily = FontFamily.Monospace),
                color = if (fn.visible) {
                    MaterialTheme.colorScheme.onSurface
                } else {
                    MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.45f)
                },
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            // 由点决定的曲线：一行小小的「直线 / 抛物线」，让人一眼看出它不是手打的式子
            if (linkedLabel != null) {
                Spacer(Modifier.width(4.dp))
                Surface(
                    shape = RoundedCornerShape(6.dp),
                    color = color.copy(alpha = 0.16f),
                ) {
                    Text(
                        text = linkedLabel,
                        style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
                        color = if (selected) color else MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp),
                    )
                }
            }
            // 定义域不是全体实数时，跟在表达式后面用 {…} 标出来（对话框设的、自己输入的都算）
            if (!fn.effectiveDomain().isAll) {
                Spacer(Modifier.width(4.dp))
                Text(
                    text = DomainSuffix.label(fn.effectiveDomain()),
                    style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                )
            }
            if (hasError) {
                Spacer(Modifier.width(4.dp))
                Icon(
                    Icons.Filled.Warning,
                    contentDescription = "表达式有错误",
                    tint = MaterialTheme.colorScheme.error,
                    modifier = Modifier.size(14.dp),
                )
            }
            // 依附在这条曲线上的点：点一下直接跳到作图页签并选中，联动关系一眼可见
            if (attachedPoints.isNotEmpty()) {
                Spacer(Modifier.width(4.dp))
                val labelText = attachedPoints.take(3).joinToString("·") { it.label } +
                    if (attachedPoints.size > 3) "+${attachedPoints.size - 3}" else ""
                Surface(
                    onClick = onShowPoints,
                    shape = RoundedCornerShape(6.dp),
                    color = color.copy(alpha = 0.14f),
                    modifier = Modifier.semantics {
                        contentDescription = "查看依附在 ${fnLabel(index, fn.mode)} 上的 ${attachedPoints.size} 个点"
                    },
                ) {
                    Text(
                        text = "点 $labelText",
                        style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
                        color = if (selected) color else MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp),
                    )
                }
            }
            IconButton(
                onClick = onDelete,
                enabled = canDelete,
                modifier = Modifier.size(28.dp),
            ) {
                Icon(
                    Icons.Filled.Delete,
                    contentDescription = "删除 ${fnLabel(index, fn.mode)}",
                    modifier = Modifier.size(15.dp),
                    tint = if (canDelete) {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.3f)
                    },
                )
            }
        }
    }
}

/**
 * 函数列表里的「连线」行。
 *
 * 连线不是 y=f(x)：它按端点连成折线，竖直、来回折都可能。所以这一行
 * 沿用 [FunctionRow] 的排布（色点 / 标签 / 式子 / 定义域 / 点标 / 删除），
 * 但「式子」位置写的是端点的串联，定义域位置写的是它在 x 轴上的投影区间
 * ——学生要的正是「这条线横跨多宽」。
 *
 * 点这一行不算切换选中函数（它不是函数），而是切到作图页签并选中这条线，
 * 这样在列表里点一下就能回到画布上改它。
 */
@Composable
private fun SegmentFnRow(
    segment: GraphSegment,
    resolved: ResolvedSegment?,
    pointLabels: List<String>,
    selected: Boolean,
    onSelect: () -> Unit,
    onShowPoints: () -> Unit,
    onDelete: () -> Unit,
) {
    // 画布上连线统一用中性色，这里保持同一个颜色，两处能对上号
    val color = MaterialTheme.colorScheme.onSurfaceVariant
    val span = resolved?.let { segmentSpan(it) }
    val shape = pointLabels.joinToString("—")
    Surface(
        onClick = onSelect,
        shape = RoundedCornerShape(12.dp),
        color = if (selected) color.copy(alpha = 0.10f) else Color.Transparent,
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 6.dp, end = 10.dp, top = 2.dp, bottom = 2.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            // 和曲线行同一个位置放一个空心点：连线没有独立显隐（跟着端点走），
            // 用空心表示「不可单独关掉」，也比留白更容易对齐视线
            Box(
                modifier = Modifier.size(28.dp),
                contentAlignment = Alignment.Center,
            ) {
                Box(
                    modifier = Modifier
                        .size(12.dp)
                        .border(1.5.dp, color.copy(alpha = 0.45f), CircleShape),
                )
            }
            Text(
                text = "线",
                style = MaterialTheme.typography.labelMedium.copy(fontFamily = FontFamily.Monospace),
                color = if (selected) color else MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                modifier = Modifier.widthIn(min = 52.dp),
            )
            Spacer(Modifier.width(6.dp))
            Text(
                text = mathAnnotated(shape),
                style = MaterialTheme.typography.bodyMedium.copy(fontFamily = FontFamily.Monospace),
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            // 端点不够（被删 / 不可见）时如实说明，别显示一个空的定义域
            if (resolved != null && resolutionNote(resolved) != null) {
                Spacer(Modifier.width(4.dp))
                Icon(
                    Icons.Filled.Warning,
                    contentDescription = resolutionNote(resolved),
                    tint = MaterialTheme.colorScheme.error,
                    modifier = Modifier.size(14.dp),
                )
            }
            if (span != null) {
                Spacer(Modifier.width(4.dp))
                Text(
                    text = span.label(),
                    style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                )
            }
            Spacer(Modifier.width(4.dp))
            Surface(
                onClick = onShowPoints,
                shape = RoundedCornerShape(6.dp),
                color = color.copy(alpha = 0.14f),
                modifier = Modifier.semantics {
                    contentDescription = "查看这条连线的 ${pointLabels.size} 个端点"
                },
            ) {
                Text(
                    text = "点 ${pointLabels.take(3).joinToString("·")}" +
                        if (pointLabels.size > 3) "+${pointLabels.size - 3}" else "",
                    style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp),
                )
            }
            IconButton(
                onClick = onDelete,
                modifier = Modifier.size(28.dp),
            ) {
                Icon(
                    Icons.Filled.Delete,
                    contentDescription = "删除连线 $shape",
                    modifier = Modifier.size(15.dp),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

/** 连线的端点缺失说明；正常时返回 null。 */
private fun resolutionNote(resolved: ResolvedSegment): String? = resolved.problem

/** 显式/隐式切换胶囊：点一下就在 f(x) 与 F(x,y) 之间切换。 */
@Composable
private fun ModeChip(
    mode: FnMode,
    index: Int,
    onClick: () -> Unit,
) {
    val label = fnLabel(index, mode)
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(9.dp),
        color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.35f)),
        modifier = Modifier.semantics {
            contentDescription = if (mode == FnMode.EXPLICIT) {
                "当前是显式函数，点击切换为隐式方程"
            } else {
                "当前是隐式方程，点击切换为显式函数"
            }
        },
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 9.dp, vertical = 5.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelLarge.copy(fontFamily = FontFamily.Monospace),
                color = MaterialTheme.colorScheme.onPrimaryContainer,
            )
            Spacer(Modifier.width(4.dp))
            Text(
                text = "⇄",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.primary,
            )
        }
    }
}

/** 定义域入口：平时显示「全体实数」，设置过之后显示具体区间。 */
@Composable
private fun DomainChip(domain: Domain, onClick: () -> Unit) {
    val accent = if (domain.isAll) {
        MaterialTheme.colorScheme.onSurfaceVariant
    } else {
        MaterialTheme.colorScheme.primary
    }
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(9.dp),
        color = Color.Transparent,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = Modifier.semantics { contentDescription = "设置函数定义域" },
    ) {
        Text(
            text = "定义域：${formatDomainLabel(domain)}",
            style = MaterialTheme.typography.labelMedium,
            color = accent,
            modifier = Modifier.padding(horizontal = 9.dp, vertical = 6.dp),
        )
    }
}

/**
 * 给输入框套一层 [key]：换曲线就整块重建。
 *
 * BasicTextField 内部还存着一份自己的文本、光标、输入法会话和手势节点，光把外面的
 * TextFieldValue 换掉是换不干净的：切换曲线后旧的光标位置、旧的手势回调会留下来，
 * 表现就是「切完曲线，点输入框光标不动，还会把另一条曲线的表达式写坏」。
 * 按曲线 id 重建是最省事也最彻底的做法——新曲线永远是一个干净的输入框。
 */
@Composable
private fun KeyedExpressionField(
    fnId: Int,
    value: TextFieldValue,
    onValueChange: (TextFieldValue) -> Unit,
    label: String,
    suffix: String?,
    isError: Boolean,
    editing: Boolean,
    autoFocus: Boolean,
    onEditingChange: (Boolean) -> Unit,
) {
    key(fnId) {
        // 把系统原生的选区高亮和光标手柄设成透明：它们比自绘的大一圈，
        // 会盖住角标/根号，圆点还会伸出输入框边框。拖动光标统一用自绘的那个。
        CompositionLocalProvider(
            LocalTextSelectionColors provides TextSelectionColors(
                handleColor = Color.Transparent,
                backgroundColor = Color.Transparent,
            ),
        ) {
            ExpressionField(
                value = value,
                onValueChange = onValueChange,
                label = label,
                suffix = suffix,
                isError = isError,
                editing = editing,
                autoFocus = autoFocus,
                onEditingChange = onEditingChange,
            )
        }
    }
}

/**
 * 表达式输入框：所见即所得的数学排版（上标、根号横线）都在显示层完成，
 * 这里只负责把光标位置、聚焦状态和画好的装饰对齐。
 */
@Composable
private fun ExpressionField(
    value: TextFieldValue,
    onValueChange: (TextFieldValue) -> Unit,
    label: String,
    suffix: String?,
    isError: Boolean,
    editing: Boolean,
    autoFocus: Boolean,
    onEditingChange: (Boolean) -> Unit,
) {
    val transformation = remember { MathVisualTransformation() }
    var textLayout by remember { mutableStateOf<TextLayoutResult?>(null) }
    val density = LocalDensity.current

    // 双击输入框 = 唤起系统键盘（粘贴、输入键位上没有的符号）；点空白处退出编辑时一并收回。
    // 平时字段是禁用的（原生光标手柄/放大镜/工具条都不出现），只有 IME 模式才临时启用它。
    var imeMode by remember { mutableStateOf(false) }
    var lastTapAt by remember { mutableStateOf(0L) }
    var lastTapPos by remember { mutableStateOf(Offset.Zero) }
    val focusRequester = remember { FocusRequester() }
    val keyboard = LocalSoftwareKeyboardController.current

    LaunchedEffect(imeMode) {
        if (imeMode) {
            withFrameNanos { }
            runCatching { focusRequester.requestFocus() }
            keyboard?.show()
        }
    }

    // 退出编辑（点空白、切走）时把系统键盘一并收回
    LaunchedEffect(editing) {
        if (!editing && imeMode) {
            imeMode = false
            keyboard?.hide()
        }
    }

    // 切换曲线时输入框是新建的，编辑状态本来会掉；等这一帧排完版再接回来，
    // 光标就一直停在正在编辑的那条曲线上，不用每次切换都点一下输入框。
    LaunchedEffect(Unit) {
        if (autoFocus) {
            withFrameNanos { }
            onEditingChange(true)
        }
    }

    // 拖动光标手柄时，手势协程运行期间值会不断变化，用 rememberUpdatedState 保证读到最新状态
    val latestValue by rememberUpdatedState(value)
    val latestLayout by rememberUpdatedState(textLayout)
    val latestEditing by rememberUpdatedState(editing)
    val latestOnValueChange by rememberUpdatedState(onValueChange)

    /**
     * 光标手柄圆心（输入框坐标系），与 drawMathCaretHandle 画圆用的坐标保持一致：
     * 光标 x、行底 + 10dp。手势命中判定以此为中心，热区半径取 handleTouchSize 的一半。
     *
     * 读的是 rememberUpdatedState 的最新值：pointerInput(Unit) 的协程不会随重组重启，
     * 直接捕获 composed 的 value / focused / textLayout 会一直停在首帧。
     * 没聚焦、有选区、还没排版时返回 null。
     */
    fun currentHandleCenter(): Offset? {
        if (!latestEditing || !latestValue.selection.collapsed) return null
        val layout = latestLayout ?: return null
        val display = transformation.display ?: return null
        val textLength = layout.layoutInput.text.length
        if (layout.lineCount <= 0) return null
        val transformed = display.originalToTransformed(latestValue.selection.end)
            .coerceIn(0, textLength)
        val line = layout.getLineForOffset(transformed.coerceIn(0, (textLength - 1).coerceAtLeast(0)))
        return Offset(
            x = layout.getHorizontalPosition(transformed, usePrimaryDirection = true),
            y = layout.getLineBottom(line) + with(density) { 10.dp.toPx() },
        )
    }

    // 原生光标整行高，会在角标/根号里显得太长；隐藏它，改用自绘光标（高度跟着编辑区走）
    val caretTransition = rememberInfiniteTransition(label = "caret")
    val caretAlpha by caretTransition.animateFloat(
        initialValue = 1f,
        targetValue = 0.1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 500, easing = LinearEasing),
            repeatMode = RepeatMode.Reverse,
        ),
        label = "caretAlpha",
    )

    // 四个编辑区各一套颜色：光标、手柄、区域高亮都用同一色，看到颜色就知道在哪一层。
    // 基线用中性色（和正文同色，最不抢眼），上标用 tertiary、根号内用 primary、绝对值用 secondary。
    val caretColor = MaterialTheme.colorScheme.onSurface
    val scriptColor = MaterialTheme.colorScheme.tertiary
    val radicalColor = MaterialTheme.colorScheme.primary
    val absColor = MaterialTheme.colorScheme.secondary
    val labelSurface = MaterialTheme.colorScheme.surface
    val labelMeasurer = rememberTextMeasurer()

    // 是否正在按住手柄拖动：只在拖动时浮出「基线 / 上标 / 根号内 / 绝对值」提示
    var draggingHandle by remember { mutableStateOf(false) }

    val borderColor = when {
        isError -> MaterialTheme.colorScheme.error
        editing -> MaterialTheme.colorScheme.primary
        else -> MaterialTheme.colorScheme.outline
    }
    val lineColor = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.85f)
    val slotColor = MaterialTheme.colorScheme.outline

    // 这里故意不用 Surface：Surface 会按圆角把内容裁掉，光标手柄就只能憋在框里、
    // 被输入框的高度牵着走。改成手动画一圈边框，内容不裁剪——手柄可以「浮」在框外，
    // 大小和位置只由文字行高决定。
    Box(
        modifier = Modifier
            .fillMaxWidth()
            // 边框自己画，不用 Modifier.border：那是画在内容「之上」的，
            // 手柄探出框外时会被这条线横切一刀。
            .drawBehind {
                drawRoundRect(
                    color = borderColor,
                    cornerRadius = CornerRadius(14.dp.toPx()),
                    style = Stroke(width = 1.dp.toPx()),
                )
            },
    ) {
        Row(
            // 上下留白对称：上面 11dp、下面 11dp + 2dp，公式在框里垂直居中
            modifier = Modifier.padding(start = 12.dp, end = 12.dp, top = 11.dp, bottom = 2.dp),
            verticalAlignment = Alignment.Top,
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.bodyLarge.copy(fontFamily = FontFamily.Monospace),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.width(5.dp))
            Box(
                modifier = Modifier
                    .weight(1f)
                    .pointerInput(Unit) {
                        // 输入框自己接管全部触摸：文本字段收不到手势，就不会长按选词、弹系统放大镜和
                        // 浮动工具条（在数学排版里它们只会盖住角标和根号）。点哪里就把光标放哪里。
                        awaitEachGesture {
                            val down = awaitFirstDown(requireUnconsumed = false)
                            down.consume()
                            onEditingChange(true)

                            val handle = currentHandleCenter()
                            val onHandle = handle != null &&
                                (down.position - handle).getDistance() <= handleHitRadius.toPx()
                            draggingHandle = onHandle
                            // 双击（不要按在手柄上）= 唤起/收回系统键盘
                            if (!onHandle) {
                                val now = System.currentTimeMillis()
                                if (now - lastTapAt < 400 && (down.position - lastTapPos).getDistance() <= 40.dp.toPx()) {
                                    imeMode = !imeMode
                                    if (!imeMode) keyboard?.hide()
                                }
                                lastTapAt = now
                                lastTapPos = down.position
                            }

                            fun moveCaretTo(position: Offset) {
                                val layout = latestLayout ?: return
                                val display = transformation.display ?: return
                                val transformed = layout.getOffsetForPosition(position)
                                val original = display.mapping.transformedToOriginal(transformed)
                                    .coerceIn(0, latestValue.text.length)
                                latestOnValueChange(latestValue.copy(selection = TextRange(original)))
                            }

                            try {
                                // 按在手柄上属于「拖光标」，不要把光标先跳到手指位置
                                if (!onHandle) moveCaretTo(down.position)
                                drag(down.id) { change ->
                                    change.consume()
                                    moveCaretTo(change.position)
                                }
                            } finally {
                                draggingHandle = false
                            }
                        }
                    }
                    .padding(bottom = 11.dp)
                    .drawBehind {
                        val display = transformation.display
                        // 没聚焦（或选了区间）时不摆出区域高亮：那是「光标在哪」的提示，没有光标就没有意义
                        val region = if (editing && value.selection.collapsed) {
                            display?.regionAt(value.selection.end) ?: MathEditRegion.BASE
                        } else {
                            MathEditRegion.BASE
                        }
                        val regionColor = when (region) {
                            MathEditRegion.BASE -> caretColor
                            MathEditRegion.SCRIPT -> scriptColor
                            MathEditRegion.RADICAL -> radicalColor
                            MathEditRegion.ABS -> absColor
                        }

                        drawMathDecorations(
                            layout = textLayout,
                            display = display,
                            caret = value.selection.end,
                            region = region,
                            regionColor = regionColor,
                            lineColor = lineColor,
                            slotColor = slotColor,
                        )
                        if (editing && value.selection.collapsed) {
                            drawMathCaret(
                                layout = textLayout,
                                display = display,
                                originalCaret = value.selection.start,
                                region = region,
                                color = regionColor,
                                alpha = caretAlpha,
                            )
                            // 手柄不跟着闪烁，始终可见、可按住拖动
                            drawMathCaretHandle(
                                layout = textLayout,
                                display = display,
                                originalCaret = value.selection.start,
                                color = regionColor.copy(alpha = 0.85f),
                            )
                        }
                    }
                    // 拖动时才浮出的「基线 / 上标 / 根号内」提示，必须画在文字上面
                    .drawWithContent {
                        drawContent()
                        if (!draggingHandle || !editing || !value.selection.collapsed) return@drawWithContent
                        val display = transformation.display ?: return@drawWithContent
                        val region = display.regionAt(value.selection.end)
                        drawMathDragLabel(
                            layout = textLayout,
                            display = display,
                            originalCaret = value.selection.start,
                            region = region,
                            color = when (region) {
                                MathEditRegion.BASE -> caretColor
                                MathEditRegion.SCRIPT -> scriptColor
                                MathEditRegion.RADICAL -> radicalColor
                                MathEditRegion.ABS -> absColor
                            },
                            surfaceColor = labelSurface,
                            measurer = labelMeasurer,
                        )
                    },
            ) {
                BasicTextField(
                    value = value,
                    // 平时字段禁用：触摸与输入全部由外层接管（数学键盘 + 自绘光标），
                    // 原生光标手柄/放大镜/浮动工具条都不会出现；
                    // 双击进入 IME 模式后才临时启用，让系统键盘能往里打字。
                    enabled = imeMode,
                    onValueChange = { newValue ->
                        // 换行会把表达式拆成两行文本，直接吞掉（软键盘已隐藏，只有实体键盘会发 Enter）
                        val text = if ('\n' in newValue.text) newValue.text.replace("\n", "") else newValue.text
                        val caret = newValue.selection.end.coerceIn(0, text.length)
                        // 关掉系统原生的选区拖动：它的高亮块和两个大圆手柄会把角标、根号盖住，
                        // 而且数学表达式里选一段再整体替换的用处不大。光标一律收成一点，
                        // 想移动就拖我们自绘的手柄。
                        onValueChange(TextFieldValue(text, TextRange(caret), newValue.composition))
                    },
                    modifier = Modifier
                    .focusRequester(focusRequester)
                    .fillMaxWidth(),
                    textStyle = MaterialTheme.typography.bodyLarge.copy(
                        fontFamily = FontFamily.Monospace,
                        color = MaterialTheme.colorScheme.onSurface,
                    ),
                    // 允许多行换行而不是横向滚动：横向滚动时上标/根号装饰会跑到视野外
                    singleLine = false,
                    minLines = 1,
                    maxLines = 3,
                    // 光标由 drawMathCaret 自绘，这里保持透明
                    cursorBrush = SolidColor(Color.Transparent),
                    visualTransformation = transformation,
                    onTextLayout = { textLayout = it },
                )

            }
            if (suffix != null) {
                Spacer(Modifier.width(6.dp))
                Text(
                    text = suffix,
                    style = MaterialTheme.typography.bodyLarge.copy(fontFamily = FontFamily.Monospace),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

/**
 * 报错栏：高度固定，出错时只替换文案。
 * 这样键盘区不会因为报错出现/消失而上下跳动，连续输入的手感才稳定。
 */
@Composable
private fun ErrorBar(message: String?, mode: FnMode) {
    val hint = when (mode) {
        FnMode.EXPLICIT -> "字母连写即相乘（2ab、πr），√ 开方、^ 乘方，双击输入框可唤起系统键盘"
        FnMode.IMPLICIT -> "隐式方程 F(x,y)=0，例如 x^2+y^2=25"
    }
    Row(
        modifier = Modifier.fillMaxWidth().height(20.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (message != null) {
            Icon(
                Icons.Filled.Warning,
                contentDescription = "错误",
                tint = MaterialTheme.colorScheme.error,
                modifier = Modifier.size(13.dp),
            )
            Spacer(Modifier.width(5.dp))
            Text(
                text = message,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.error,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        } else {
            Text(
                text = hint,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

/** 触摸位置命中的点（取最近的一个）；[includeLocked] 为 false 时跳过交点型点（它不能拖）。 */
private fun findPointAt(
    position: Offset,
    points: List<ResolvedPoint>,
    plot: PlotData,
    canvasW: Float,
    canvasH: Float,
    radiusPx: Float,
    includeLocked: Boolean,
): Int? {
    val xRange = (plot.xMax - plot.xMin).coerceAtLeast(1e-12)
    val yRange = (plot.yMax - plot.yMin).coerceAtLeast(1e-12)
    var bestId: Int? = null
    var bestDistance = Float.MAX_VALUE
    points.forEach { point ->
        if (!point.visible || !point.defined) return@forEach
        if (!includeLocked && point.kind == PointKind.INTERSECTION) return@forEach
        val px = ((point.x - plot.xMin) / xRange * canvasW).toFloat()
        val py = (canvasH - (point.y - plot.yMin) / yRange * canvasH).toFloat()
        val distance = (Offset(px, py) - position).getDistance()
        if (distance <= radiusPx && distance < bestDistance) {
            bestDistance = distance
            bestId = point.id
        }
    }
    return bestId
}

/** 画布像素坐标 → 数据坐标。 */
private fun screenToPlot(
    position: Offset,
    plot: PlotData,
    canvasW: Float,
    canvasH: Float,
): Pair<Double, Double> {
    val x = plot.xMin + position.x / canvasW * (plot.xMax - plot.xMin)
    val y = plot.yMin + (canvasH - position.y) / canvasH * (plot.yMax - plot.yMin)
    return x to y
}

/**
 * 顶部子页签：函数编辑 / 作图工具。
 *
 * 放在标题栏右侧、设置按钮左边，宽度只由文字决定：手机上不会把标题挤掉，
 * 平板上也不会拉成一条通栏横条。
 */
@Composable
private fun EditorTabs(
    selected: MathTab,
    pointCount: Int,
    onSelect: (MathTab) -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier
            .padding(end = 4.dp)
            .height(30.dp)
            .clip(RoundedCornerShape(9.dp))
            .background(MaterialTheme.colorScheme.surfaceVariant)
            .padding(2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        EditorTabButton(
            label = "函数",
            active = selected == MathTab.FUNCTIONS,
            onClick = { onSelect(MathTab.FUNCTIONS) },
        )
        EditorTabButton(
            label = if (pointCount > 0) "作图 · $pointCount" else "作图",
            active = selected == MathTab.DRAWING,
            onClick = { onSelect(MathTab.DRAWING) },
        )
    }
}

@Composable
private fun EditorTabButton(
    label: String,
    active: Boolean,
    onClick: () -> Unit,
) {
    Box(
        modifier = Modifier
            .fillMaxHeight()
            .clip(RoundedCornerShape(7.dp))
            .background(
                if (active) MaterialTheme.colorScheme.surface else Color.Transparent,
            )
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            color = if (active) {
                MaterialTheme.colorScheme.onSurface
            } else {
                MaterialTheme.colorScheme.onSurfaceVariant
            },
            maxLines = 1,
        )
    }
}

@Composable
private fun PlotPane(
    scene: PlotScene?,
    legend: List<LegendItem>,
    showGrid: Boolean,
    showIntersections: Boolean,
    points: List<ResolvedPoint>,
    selectedPointId: Int,
    showPointCoords: Boolean,
    drawingMode: Boolean,
    tool: PointTool,
    segments: List<ResolvedSegment>,
    selectedSegmentId: Int,
    linkingIds: List<Int>,
    onTapPoint: (Int) -> Unit,
    onTapCanvas: (Double, Double) -> Unit,
    onDragPoint: (Int, Double, Double) -> Unit,
    onPan: (Float, Float, Float, Float) -> Unit,
    onZoom: (Float) -> Unit,
    onReset: () -> Unit,
    onAspect: (Float) -> Unit,
    onCanvasSize: (IntSize) -> Unit,
    modifier: Modifier = Modifier,
) {
    val gridColor = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f)
    val axisColor = MaterialTheme.colorScheme.outline
    val labelColor = MaterialTheme.colorScheme.onSurfaceVariant
    val surfaceColor = MaterialTheme.colorScheme.surface
    val freePointColor = MaterialTheme.colorScheme.primary
    val pointHitRadius = with(LocalDensity.current) { 18.dp.toPx() }
    val segmentColor = MaterialTheme.colorScheme.onSurfaceVariant
    // 正在连的线的顶点：只取还画得出来的点，未定义的点会让虚线错位
    val linkingVertices = linkingIds.mapNotNull { id ->
        points.firstOrNull { it.id == id && it.defined }?.let { it.x to it.y }
    }

    // 手势协程只启动一次，读最新状态必须走 rememberUpdatedState。
    // 回调也要一起包住：内部「描点」用的是当前曲线列表，闭包留在旧组合里就会
    // 拿已删除的曲线去吸附，点会被记到不存在的曲线上，或者干脆落成自由点。
    val latestScene by rememberUpdatedState(scene)
    val latestPoints by rememberUpdatedState(points)
    val latestDrawing by rememberUpdatedState(drawingMode)
    val latestTool by rememberUpdatedState(tool)
    val latestTapPoint by rememberUpdatedState(onTapPoint)
    val latestTapCanvas by rememberUpdatedState(onTapCanvas)
    val latestDragPoint by rememberUpdatedState(onDragPoint)
    val latestPan by rememberUpdatedState(onPan)
    val latestZoom by rememberUpdatedState(onZoom)

    Box(modifier = modifier.background(surfaceColor)) {
        Canvas(
            modifier = Modifier
                .fillMaxSize()
                .padding(12.dp)
                // 画布自己裁剪：曲线超出 y 范围（tan、1/x 这类）时坐标会跑到画布外，
                // 不裁剪就会盖上顶部标题栏、编辑面板（分屏、平板布局里尤其明显）。
                .clipToBounds()
                .onSizeChanged { size ->
                    if (size.width > 0) {
                        onCanvasSize(size)
                        onAspect(size.height.toFloat() / size.width.toFloat())
                    }
                }
                .pointerInput(Unit) {
                    awaitEachGesture {
                        val down = awaitFirstDown(requireUnconsumed = false)
                        val width = size.width.toFloat()
                        val height = size.height.toFloat()
                        val startPlot = latestScene?.plot

                        // 只有作图页签的「拖动」工具能抓住点，函数页签保持原来的纯平移缩放
                        var dragId = if (
                            latestDrawing && latestTool == PointTool.SELECT && startPlot != null
                        ) {
                            findPointAt(
                                position = down.position,
                                points = latestPoints,
                                plot = startPlot,
                                canvasW = width,
                                canvasH = height,
                                radiusPx = pointHitRadius,
                                includeLocked = false,
                            )
                        } else {
                            null
                        }
                        if (dragId != null) down.consume()

                        var pastSlop = false
                        var multiTouch = false
                        var travelled = 0f
                        var previous = down.position
                        while (true) {
                            val event = awaitPointerEvent()
                            val pressed = event.changes.filter { it.pressed }
                            if (pressed.isEmpty()) break
                            if (pressed.size > 1) {
                                // 第二根手指落下：放弃拖点，切回双指平移缩放
                                multiTouch = true
                                dragId = null
                                val zoom = event.calculateZoom()
                                val pan = event.calculatePan()
                                if (zoom != 1f) latestZoom(zoom)
                                if (pan.x != 0f || pan.y != 0f) latestPan(pan.x, pan.y, width, height)
                                event.changes.forEach { if (it.positionChanged()) it.consume() }
                                continue
                            }
                            val change = pressed.first()
                            travelled += (change.position - previous).getDistance()
                            previous = change.position
                            if (!pastSlop && travelled > viewConfiguration.touchSlop) pastSlop = true
                            if (pastSlop) {
                                val plot = latestScene?.plot
                                if (dragId != null && plot != null) {
                                    val (dataX, dataY) = screenToPlot(change.position, plot, width, height)
                                    latestDragPoint(dragId, dataX, dataY)
                                } else {
                                    latestPan(
                                        change.position.x - change.previousPosition.x,
                                        change.position.y - change.previousPosition.y,
                                        width,
                                        height,
                                    )
                                }
                                change.consume()
                            }
                        }

                        // 没动过就是点击：先认已有点，再交给当前工具
                        if (!pastSlop && !multiTouch && latestDrawing) {
                            val plot = latestScene?.plot
                            if (plot != null) {
                                val hit = findPointAt(
                                    position = down.position,
                                    points = latestPoints,
                                    plot = plot,
                                    canvasW = width,
                                    canvasH = height,
                                    radiusPx = pointHitRadius,
                                    includeLocked = true,
                                )
                                if (hit != null) {
                                    latestTapPoint(hit)
                                } else {
                                    val (dataX, dataY) = screenToPlot(down.position, plot, width, height)
                                    latestTapCanvas(dataX, dataY)
                                }
                            }
                        }
                    }
                },
        ) {
            if (scene == null) return@Canvas
            drawPlot(
                scene = scene,
                gridColor = gridColor,
                axisColor = axisColor,
                labelColor = labelColor,
                surfaceColor = surfaceColor,
                showGrid = showGrid,
                showIntersections = showIntersections,
                points = points,
                selectedPointId = selectedPointId,
                showPointCoords = showPointCoords,
                freePointColor = freePointColor,
                segments = segments,
                selectedSegmentId = selectedSegmentId,
                // 正在连的那条线只画到最后一个已选端点，靠点选中的高亮提示「接下去」
                linkingVertices = linkingVertices,
                segmentColor = segmentColor,
            )
        }

        // 只有「一条能画的都没有」时才提示；后台采样中的那一两帧留空白，避免文案闪烁
        if (scene == null && legend.isEmpty()) {
            Text(
                text = "没有可绘制的函数",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.align(Alignment.Center),
            )
        }

        // 图例：只列当前可见且能解析的曲线
        if (legend.isNotEmpty()) {
            Surface(
                modifier = Modifier.align(Alignment.TopStart).padding(10.dp),
                shape = RoundedCornerShape(10.dp),
                color = MaterialTheme.colorScheme.surface.copy(alpha = 0.88f),
            ) {
                Column(modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp)) {
                    legend.forEachIndexed { index, item ->
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Box(
                                Modifier
                                    .size(9.dp)
                                    .clip(CircleShape)
                                    .background(Color(item.colorArgb)),
                            )
                            Spacer(Modifier.width(6.dp))
                            val prefix = if (item.mode == FnMode.EXPLICIT) {
                                "f${item.number}"
                            } else {
                                "F${item.number}"
                            }
                            Text(
                                text = mathAnnotated("$prefix = ${item.expr.ifBlank { "—" }}"),
                                style = MaterialTheme.typography.bodySmall.copy(
                                    fontFamily = FontFamily.Monospace,
                                ),
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            // 定义域跟着函数一起显示，和函数列表、输入框里的 {…} 是同一份信息
                            if (!item.domain.isAll) {
                                Spacer(Modifier.width(4.dp))
                                Text(
                                    text = DomainSuffix.label(item.domain),
                                    style = MaterialTheme.typography.labelSmall.copy(
                                        fontFamily = FontFamily.Monospace,
                                    ),
                                    color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.8f),
                                    maxLines = 1,
                                )
                            }
                        }
                        if (index != legend.lastIndex) Spacer(Modifier.height(3.dp))
                    }
                }
            }
        }

        Surface(
            onClick = onReset,
            modifier = Modifier.align(Alignment.TopEnd).padding(10.dp),
            shape = RoundedCornerShape(10.dp),
            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.85f),
        ) {
            Icon(
                Icons.Filled.Refresh,
                contentDescription = "复位视图",
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(8.dp).size(18.dp),
            )
        }

        if (scene != null) {
            val plot = scene.plot
            val spanX = plot.xMax - plot.xMin
            val spanY = plot.yMax - plot.yMin
            if (plot.series.any { it.coverage.isNotEmpty() }) {
                // 等值线密到小于线宽时已无法逐条描画；说明这是简化显示，而不是曲线丢了
                Surface(
                    // 放在范围文字上方：范围数值很长时会一直延伸到右下角，不能和它并排
                    modifier = Modifier.align(Alignment.BottomStart).padding(start = 10.dp, bottom = 40.dp),
                    shape = RoundedCornerShape(8.dp),
                    color = MaterialTheme.colorScheme.surface.copy(alpha = 0.88f),
                ) {
                    Text(
                        text = "线条过密，已简化显示 · 放大可看细节",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                    )
                }
            }

            // 垫一层半透明底：坐标轴移出视野时刻度数字贴到画布底边，会和这行范围文字叠在一起
            Surface(
                modifier = Modifier.align(Alignment.BottomStart).padding(10.dp),
                shape = RoundedCornerShape(8.dp),
                color = MaterialTheme.colorScheme.surface.copy(alpha = 0.88f),
            ) {
                Text(
                    text = "x ∈ [${formatRangeValue(plot.xMin, spanX)}, ${formatRangeValue(plot.xMax, spanX)}]" +
                        "　y ∈ [${formatRangeValue(plot.yMin, spanY)}, ${formatRangeValue(plot.yMax, spanY)}]",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                )
            }
        }
    }
}

/**
 * 设置弹窗里的一行开关：标题 + 说明 + 右侧 Switch，整行可点。
 *
 * [nested] 用于子设置：缩进一级、标题小一号；[enabled] 为 false 时整行变淡且点不动
 * （父开关关掉后，子开关保留自己的状态但不生效）。
 */
@Composable
private fun PlotToggleRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    enabled: Boolean = true,
    nested: Boolean = false,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .clickable(enabled = enabled) { onCheckedChange(!checked) }
            .padding(
                start = if (nested) 20.dp else 0.dp,
                top = 6.dp,
                bottom = 6.dp,
            ),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = if (nested) {
                    MaterialTheme.typography.bodyMedium
                } else {
                    MaterialTheme.typography.bodyLarge
                },
                color = MaterialTheme.colorScheme.onSurface.copy(alpha = if (enabled) 1f else 0.44f),
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant.copy(
                    alpha = if (enabled) 1f else 0.44f,
                ),
            )
        }
        Spacer(Modifier.width(12.dp))
        Switch(checked = checked, onCheckedChange = onCheckedChange, enabled = enabled)
    }
}

/**
 * 横轴刻度间隔：在 1-2-5 序列里挑一个「标签摆得下」的最小间隔。
 *
 * 深度放大后人眼看到的是 0.0005 这种六七个字符的标签，固定取 10 格会挤成一片；
 * 这里按实测字宽逐档增加间隔，直到相邻标签之间留得下空隙。
 */
private fun chooseAxisStep(range: Double, pixels: Float, labelPx: Float, targetTicks: Int): Double {
    var step = niceStep(range, targetTicks)
    var target = targetTicks
    while (target > 3) {
        step = niceStep(range, target)
        val labels = (ceil(range / step).toInt() + 1).coerceAtLeast(2)
        val chars = formatAxisTick(0.0, step).length + 1
        val labelWidth = chars * labelPx * 0.8f + labelPx
        if (labels * labelWidth <= pixels * 0.95f) return step
        target--
    }
    return step
}

/**
 * 一帧要画的场景：数据 + 已经按像素坐标建好的路径。
 *
 * 路径在采样线程里一起建好，主线程每帧只做 drawPath；画布尺寸变了才退回就地重建。
 */
private data class PlotScene(
    val plot: PlotData,
    val paths: List<Path>,
    /** 每条曲线的密集区覆盖：同不透明度的矩形合成一个 Path，整块填充。 */
    val fills: List<List<Pair<Path, Float>>>,
    val widthPx: Int,
    val heightPx: Int,
)

/** 把过密区域的覆盖块按不透明度分桶，投影成像素坐标的填充 Path（后台线程调用）。 */
private fun buildCoveragePaths(plot: PlotData, widthPx: Int, heightPx: Int): List<List<Pair<Path, Float>>> {
    val w = widthPx.toFloat().coerceAtLeast(1f)
    val h = heightPx.toFloat().coerceAtLeast(1f)
    val xRange = (plot.xMax - plot.xMin).coerceAtLeast(1e-12)
    val yRange = (plot.yMax - plot.yMin).coerceAtLeast(1e-12)
    fun px(x: Double) = ((x - plot.xMin) / xRange * w).toFloat()
    fun py(y: Double) = (h - (y - plot.yMin) / yRange * h).toFloat()
    return plot.series.map { series ->
        series.coverage
            .groupBy { rect -> ceil(rect.alpha / 0.05f).toInt() }
            .map { (bucket, rects) ->
                val path = Path()
                rects.forEach { rect ->
                    val left = px(rect.xMin)
                    val right = px(rect.xMax)
                    val top = py(rect.yMax)
                    val bottom = py(rect.yMin)
                    path.addRect(Rect(left, top, right, bottom))
                }
                path to bucket * 0.05f
            }
    }
}

/** 把数据坐标的折线投影成像素坐标的 Path（每条曲线一条，后台线程调用）。 */
private fun buildSeriesPaths(plot: PlotData, widthPx: Int, heightPx: Int): List<Path> {
    val w = widthPx.toFloat().coerceAtLeast(1f)
    val h = heightPx.toFloat().coerceAtLeast(1f)
    val xRange = (plot.xMax - plot.xMin).coerceAtLeast(1e-12)
    val yRange = (plot.yMax - plot.yMin).coerceAtLeast(1e-12)
    return plot.series.map { series ->
        val path = Path()
        series.segments.forEach { segment ->
            if (segment.size < 2) return@forEach
            val points = segment.map { (x, y) ->
                Offset(
                    ((x - plot.xMin) / xRange * w).toFloat().coerceIn(-w * 2f, w * 3f),
                    (h - (y - plot.yMin) / yRange * h).toFloat().coerceIn(-h * 2f, h * 3f),
                )
            }
            path.moveTo(points[0].x, points[0].y)
            if (series.smooth && points.size > 24) {
                // 用「以折线中点为端点的二次贝塞尔」把 marching squares 的直角台阶磨圆：
                // 几何偏差小于半个格子，但肉眼看到的是平滑曲线而不是阶梯。
                for (index in 1 until points.lastIndex) {
                    val midX = (points[index].x + points[index + 1].x) / 2
                    val midY = (points[index].y + points[index + 1].y) / 2
                    path.quadraticTo(points[index].x, points[index].y, midX, midY)
                }
                path.lineTo(points.last().x, points.last().y)
            } else {
                points.drop(1).forEach { path.lineTo(it.x, it.y) }
            }
        }
        path
    }
}

/**
 * 画一张图：网格 / 坐标轴 / 曲线 / 交点标注。
 *
 * 每条曲线合成一条 Path 再一次性 drawPath（原来是每小段一个 Path，密集曲线每帧要
 * 建上万个 Path、调用上万次 drawPath，这正是卡顿的主要来源）。像素坐标先夹到画布
 * 外一圈再入路径，避免 1e9 这种极端值把 GPU 路径撑爆。
 */
private fun DrawScope.drawPlot(
    scene: PlotScene,
    gridColor: Color,
    axisColor: Color,
    labelColor: Color,
    surfaceColor: Color,
    showGrid: Boolean,
    showIntersections: Boolean,
    points: List<ResolvedPoint>,
    selectedPointId: Int,
    showPointCoords: Boolean,
    freePointColor: Color,
    segments: List<ResolvedSegment>,
    selectedSegmentId: Int,
    linkingVertices: List<Pair<Double, Double>>,
    segmentColor: Color,
) {
    val w = size.width
    val h = size.height
    if (w <= 0f || h <= 0f) return

    val plot = scene.plot
    val xRange = (plot.xMax - plot.xMin).coerceAtLeast(1e-12)
    val yRange = (plot.yMax - plot.yMin).coerceAtLeast(1e-12)

    fun px(x: Double): Float = ((x - plot.xMin) / xRange * w).toFloat()
    fun py(y: Double): Float = (h - (y - plot.yMin) / yRange * h).toFloat()

    val stepX = chooseAxisStep(xRange, w, 10.sp.toPx(), targetTicks = 10)
    val stepY = niceStep(yRange, 8)
    val gridStroke = 0.7.dp.toPx()
    val axisStroke = 1.2.dp.toPx()
    val curveStroke = 1.9.dp.toPx()

    // 网格（可以关掉）：细线仍走抗锯齿，字号放大后也不糊
    if (showGrid) {
        var gx = ceil(plot.xMin / stepX) * stepX
        while (gx <= plot.xMax) {
            val x = px(gx)
            drawLine(gridColor, Offset(x, 0f), Offset(x, h), strokeWidth = gridStroke)
            gx += stepX
        }
        var gy = ceil(plot.yMin / stepY) * stepY
        while (gy <= plot.yMax) {
            val y = py(gy)
            drawLine(gridColor, Offset(0f, y), Offset(w, y), strokeWidth = gridStroke)
            gy += stepY
        }
    }

    if (0.0 in plot.yMin..plot.yMax) {
        val y = py(0.0)
        drawLine(axisColor, Offset(0f, y), Offset(w, y), strokeWidth = axisStroke)
    }
    // 密集区覆盖画在网格之上、坐标轴和曲线之下：只表达「这里有画不清的等值线」，不抢前景
    val fills = if (scene.widthPx == size.width.roundToInt() && scene.heightPx == size.height.roundToInt()) {
        scene.fills
    } else {
        buildCoveragePaths(plot, size.width.roundToInt(), size.height.roundToInt())
    }
    fills.forEachIndexed { index, buckets ->
        val color = Color(plot.series[index].colorArgb)
        buckets.forEach { (path, alpha) ->
            drawPath(path, color.copy(alpha = color.alpha * alpha), style = Fill)
        }
    }

    if (0.0 in plot.xMin..plot.xMax) {
        val x = px(0.0)
        drawLine(axisColor, Offset(x, 0f), Offset(x, h), strokeWidth = axisStroke)
    }

    // 路径是后台线程按像素坐标建好的，这里只负责提交绘制（画布尺寸变了才就地重建）
    val paths = if (scene.widthPx == size.width.roundToInt() && scene.heightPx == size.height.roundToInt()) {
        scene.paths
    } else {
        buildSeriesPaths(plot, size.width.roundToInt(), size.height.roundToInt())
    }
    paths.forEachIndexed { index, path ->
        drawPath(
            path = path,
            color = Color(plot.series[index].colorArgb),
            style = Stroke(width = curveStroke, cap = StrokeCap.Round, join = StrokeJoin.Round),
        )
    }

    // 点之间的折线：压在曲线之上，切线之下。线宽比曲线细一档，颜色取中性色，
    // 这样它读起来是「辅助作图」而不是又一条函数。
    val segmentStroke = 1.5.dp.toPx()
    segments.filter { it.drawable }.forEach { segment ->
        val path = Path()
        val vertices = segment.vertices.map { (x, y) -> Offset(px(x), py(y)) }
        path.moveTo(vertices[0].x, vertices[0].y)
        vertices.drop(1).forEach { path.lineTo(it.x, it.y) }
        if (segment.closed && vertices.size > 2) path.close()
        val selected = segment.id == selectedSegmentId && selectedSegmentId != 0
        drawPath(
            path = path,
            color = if (selected) freePointColor else segmentColor,
            style = Stroke(
                width = if (selected) segmentStroke * 1.7f else segmentStroke,
                cap = StrokeCap.Round,
                join = StrokeJoin.Round,
            ),
        )
    }

    // 正在连的线：把已选的端点串起来，末尾加一个空心圈提示「下一个点接这里」
    if (linkingVertices.size >= 1) {
        val dash = PathEffect.dashPathEffect(floatArrayOf(7.dp.toPx(), 5.dp.toPx()))
        if (linkingVertices.size >= 2) {
            val path = Path()
            val first = Offset(px(linkingVertices[0].first), py(linkingVertices[0].second))
            path.moveTo(first.x, first.y)
            linkingVertices.drop(1).forEach { (x, y) -> path.lineTo(px(x), py(y)) }
            drawPath(
                path = path,
                color = freePointColor.copy(alpha = 0.85f),
                style = Stroke(width = segmentStroke * 1.4f, cap = StrokeCap.Round, pathEffect = dash),
            )
        }
        linkingVertices.forEach { (x, y) ->
            drawCircle(
                color = freePointColor.copy(alpha = 0.85f),
                radius = 7.dp.toPx(),
                center = Offset(px(x), py(y)),
                style = Stroke(width = 1.6.dp.toPx()),
            )
        }
    }

    // 切线：虚线，压在曲线之上、圆点之下
    val tangentPoints = points.filter {
        it.visible && it.defined && it.showTangent && it.tangentSlope != null
    }
    if (tangentPoints.isNotEmpty()) {
        val dash = PathEffect.dashPathEffect(floatArrayOf(9.dp.toPx(), 6.dp.toPx()))
        tangentPoints.forEach { point ->
            val color = (point.colorArgb?.let { Color(it) } ?: freePointColor).copy(alpha = 0.55f)
            val slope = point.tangentSlope ?: return@forEach
            when {
                slope.isNaN() -> {
                    val x = px(point.x)
                    drawLine(
                        color = color,
                        start = Offset(x, 0f),
                        end = Offset(x, h),
                        strokeWidth = 1.3.dp.toPx(),
                        pathEffect = dash,
                    )
                }

                slope.isFinite() -> {
                    val startY = point.y + slope * (plot.xMin - point.x)
                    val endY = point.y + slope * (plot.xMax - point.x)
                    drawLine(
                        color = color,
                        start = Offset(0f, py(startY).coerceIn(-h * 2f, h * 3f)),
                        end = Offset(w, py(endY).coerceIn(-h * 2f, h * 3f)),
                        strokeWidth = 1.3.dp.toPx(),
                        pathEffect = dash,
                    )
                }
            }
        }
    }

    val labelPx = 10.sp.toPx()
    val stepPx = 12.sp.toPx()
    val axisVisibleY = 0.0 in plot.yMin..plot.yMax
    val axisVisibleX = 0.0 in plot.xMin..plot.xMax

    drawIntoCanvas { canvas ->
        val paint = Paint().apply {
            isAntiAlias = true
            textSize = labelPx
            color = labelColor.toArgb()
        }

        var tx = ceil(plot.xMin / stepX) * stepX
        val baseY = if (axisVisibleY) py(0.0) + stepPx else h - 4f
        while (tx <= plot.xMax) {
            val label = formatAxisTick(tx, stepX)
            val labelWidth = paint.measureText(label)
            val x = px(tx)
            if (x >= -labelWidth && x <= w + labelWidth) {
                // 用实测宽度居中：深度放大后刻度文字变长（0.0002），固定偏移会歪
                val left = (x - labelWidth / 2).coerceIn(1f, (w - labelWidth - 1f).coerceAtLeast(1f))
                canvas.nativeCanvas.drawText(label, left, baseY.coerceIn(labelPx + 2f, h - 3f), paint)
            }
            tx += stepX
        }

        var ty = ceil(plot.yMin / stepY) * stepY
        while (ty <= plot.yMax) {
            if (abs(ty) > stepY * 1e-9) {
                val label = formatAxisTick(ty, stepY)
                val labelWidth = paint.measureText(label)
                val y = py(ty)
                val x = if (axisVisibleX) px(0.0) - labelWidth - 4f else 4f
                canvas.nativeCanvas.drawText(
                    label,
                    x.coerceIn(2f, (w - labelWidth - 2f).coerceAtLeast(2f)),
                    (y + labelPx * 0.35f).coerceIn(labelPx, h - 2f),
                    paint,
                )
            }
            ty += stepY
        }
    }

    // 交点：圆点 + 坐标小标签（各自最多 16 个，互相重叠时后来的省略）。
    // 用户点的坐标胶囊共用这份占位表，两类标签不会叠在一起
    val placed = mutableListOf<Rect>()
    val markedPoints = plot.intersections + plot.axisIntersections
    if (showIntersections && markedPoints.isNotEmpty()) {
        val dotRadius = 3.2.dp.toPx()
        val ringWidth = 1.4.dp.toPx()
        val labelTextSize = 9.5.sp.toPx()
        val padH = 4.5.dp.toPx()
        val padV = 2.2.dp.toPx()
        val offset = 7.dp.toPx()

        drawIntoCanvas { canvas ->
            val paint = Paint().apply {
                isAntiAlias = true
                this.textSize = labelTextSize
                color = labelColor.toArgb()
            }

            markedPoints.forEach { point ->
                val cx = px(point.x)
                val cy = py(point.y)
                if (cx < -dotRadius || cx > w + dotRadius || cy < -dotRadius || cy > h + dotRadius) {
                    return@forEach
                }
                // 白环把点从曲线里「抠」出来，深色浅色主题下都看得清
                drawCircle(surfaceColor, radius = dotRadius + ringWidth, center = Offset(cx, cy))
                drawCircle(axisColor, radius = dotRadius, center = Offset(cx, cy))

                // 两个坐标用同一档小数位：纵轴跨度更小，取较小的那个才不会出现 (0.0000, 0.00000)
                val pointSpan = minOf(xRange, yRange)
                val text = "(${formatRangeValue(point.x, pointSpan)}, ${formatRangeValue(point.y, pointSpan)})"
                val textWidth = paint.measureText(text)
                val boxW = textWidth + padH * 2
                val boxH = labelTextSize + padV * 2
                var left = cx + offset
                var top = cy - boxH - offset
                if (left + boxW > w - 2f) left = cx - offset - boxW
                if (top < 2f) top = cy + offset
                left = left.coerceIn(2f, (w - boxW - 2f).coerceAtLeast(2f))
                top = top.coerceIn(2f, (h - boxH - 2f).coerceAtLeast(2f))
                val box = Rect(left, top, left + boxW, top + boxH)
                if (placed.any { it.overlaps(box) }) return@forEach
                placed += box

                drawRoundRect(
                    color = surfaceColor.copy(alpha = 0.92f),
                    topLeft = Offset(left, top),
                    size = Size(boxW, boxH),
                    cornerRadius = CornerRadius(boxH / 2f),
                )
                canvas.nativeCanvas.drawText(
                    text,
                    left + padH,
                    top + padV + labelTextSize * 0.82f,
                    paint,
                )
            }
        }
    }

    // 用户点：实心圆 + 字母标签 +（可关的）坐标胶囊
    val visibleUserPoints = points.filter { it.visible && it.defined }
    if (visibleUserPoints.isNotEmpty()) {
        val dotRadius = 4.dp.toPx()
        val ringWidth = 1.6.dp.toPx()
        val labelTextSize = 11.sp.toPx()
        val coordTextSize = 9.5.sp.toPx()
        val padH = 4.5.dp.toPx()
        val padV = 2.2.dp.toPx()
        val offset = 7.dp.toPx()
        drawIntoCanvas { canvas ->
            val labelPaint = Paint().apply {
                isAntiAlias = true
                this.textSize = labelTextSize
                isFakeBoldText = true
            }
            val coordPaint = Paint().apply {
                isAntiAlias = true
                this.textSize = coordTextSize
                color = labelColor.toArgb()
            }
            visibleUserPoints.forEach { point ->
                val cx = px(point.x)
                val cy = py(point.y)
                if (cx < -dotRadius || cx > w + dotRadius || cy < -dotRadius || cy > h + dotRadius) {
                    return@forEach
                }
                val color = point.colorArgb?.let { Color(it) } ?: freePointColor
                if (point.id == selectedPointId) {
                    drawCircle(
                        color = color.copy(alpha = 0.45f),
                        radius = dotRadius + 4.dp.toPx(),
                        center = Offset(cx, cy),
                        style = Stroke(width = 1.6.dp.toPx()),
                    )
                }
                // 白环把点从曲线里「抠」出来
                drawCircle(surfaceColor, radius = dotRadius + ringWidth, center = Offset(cx, cy))
                drawCircle(color, radius = dotRadius, center = Offset(cx, cy))

                labelPaint.color = color.toArgb()
                canvas.nativeCanvas.drawText(point.label, cx + offset, cy - offset, labelPaint)

                if (showPointCoords) {
                    val pointSpan = minOf(xRange, yRange)
                    val text = "(${formatRangeValue(point.x, pointSpan)}, ${formatRangeValue(point.y, pointSpan)})"
                    val textWidth = coordPaint.measureText(text)
                    val boxW = textWidth + padH * 2
                    val boxH = coordTextSize + padV * 2
                    var left = cx + offset
                    var top = cy + offset * 0.4f
                    if (left + boxW > w - 2f) left = cx - offset - boxW
                    if (top + boxH > h - 2f) top = cy - offset - boxH
                    left = left.coerceIn(2f, (w - boxW - 2f).coerceAtLeast(2f))
                    top = top.coerceIn(2f, (h - boxH - 2f).coerceAtLeast(2f))
                    val box = Rect(left, top, left + boxW, top + boxH)
                    if (placed.any { it.overlaps(box) }) return@forEach
                    placed += box
                    drawRoundRect(
                        color = surfaceColor.copy(alpha = 0.92f),
                        topLeft = Offset(left, top),
                        size = Size(boxW, boxH),
                        cornerRadius = CornerRadius(boxH / 2f),
                    )
                    canvas.nativeCanvas.drawText(
                        text,
                        left + padH,
                        top + padV + coordTextSize * 0.82f,
                        coordPaint,
                    )
                }
            }
        }
    }
}
