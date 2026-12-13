package cn.stb.feature.formula

import android.content.Context
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.webkit.JavascriptInterface
import android.webkit.WebSettings
import java.io.ByteArrayInputStream
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.expandHorizontally
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkHorizontally
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.VerticalDivider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import cn.stb.core.data.AssetReader
import cn.stb.core.designsystem.SearchField
import cn.stb.core.model.AppGraph
import cn.stb.core.model.ContentWeb
import cn.stb.core.model.SubjectId
import cn.stb.core.model.ToolIcon
import cn.stb.core.model.ToolId
import cn.stb.core.model.ToolSpec
import cn.stb.core.registry.ToolHost
import cn.stb.core.registry.ToolProvider
import kotlinx.coroutines.delay
import org.json.JSONObject
import java.util.Locale

class FormulaToolProvider : ToolProvider {
    override val spec = ToolSpec(
        id = ToolId("other.formula"),
        subjectId = SubjectId("other"),
        title = "公式大全",
        summary = "数理化生与地理 · 按知识点查找 · 变量说明",
        glyph = "公",
        icon = ToolIcon.SIGMA,
        keywords = listOf("公式", "数学", "物理", "化学", "初中", "高中", "速查", "定理", "知识点"),
    )

    @Composable
    override fun Content(host: ToolHost) {
        FormulaScreen(onBack = host::close)
    }
}

private val formulaSubjects = listOf("数学", "物理", "化学", "生物", "地理")

private val subjectAccents = mapOf(
    "数学" to 0xFF34558B,
    "物理" to 0xFF1F6F78,
    "化学" to 0xFF6B4A8F,
    "生物" to 0xFF3D7A46,
    "地理" to 0xFF9A6A22,
)

/**
 * 隐藏哪些学科是「这台设备上的显示偏好」，不跟着云端走，也不进学习统计，
 * 所以直接放本机 SharedPreferences，不往 Settings 里加字段。
 */
private const val FORMULA_PREFS = "formula_prefs"
private const val KEY_HIDDEN_SUBJECTS = "hidden_subjects"

private fun loadHiddenSubjects(context: Context): Set<String> =
    context.getSharedPreferences(FORMULA_PREFS, Context.MODE_PRIVATE)
        .getStringSet(KEY_HIDDEN_SUBJECTS, emptySet())
        ?.toSet()
        .orEmpty()

private fun saveHiddenSubjects(context: Context, hidden: Set<String>) {
    context.getSharedPreferences(FORMULA_PREFS, Context.MODE_PRIVATE)
        .edit()
        .putStringSet(KEY_HIDDEN_SUBJECTS, hidden)
        .apply()
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FormulaScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val repository = remember { FormulaRepository(AssetReader(context)) }
    val rawJson = remember { repository.rawJson() }
    val orderJson = remember { repository.chapterOrderJson() }
    val fullNav = remember { repository.nav() }

    var hiddenSubjects by remember { mutableStateOf(loadHiddenSubjects(context)) }
    var settingsOpen by remember { mutableStateOf(false) }
    // 至少留一个学科可见：全都隐藏时退回完整列表，免得进到一个空页面
    val visibleSubjects = remember(hiddenSubjects) {
        formulaSubjects.filter { it !in hiddenSubjects }.ifEmpty { formulaSubjects }
    }

    val visibleNav = remember(fullNav, visibleSubjects) {
        fullNav.filter { it.subject in visibleSubjects }
    }
    val total = remember(visibleNav) { visibleNav.sumOf { it.count } }
    val topicTotal = remember(visibleNav) {
        visibleNav.sumOf { entry -> entry.chapters.sumOf { board -> board.topics.size } }
    }

    var query by rememberSaveable { mutableStateOf("") }
    var subject by rememberSaveable { mutableStateOf(formulaSubjects.first()) }
    var chapter by rememberSaveable { mutableStateOf("") }
    var topic by rememberSaveable { mutableStateOf("") }
    // 左栏展开的是哪个板块，和当前筛选分开记：筛选到某个板块后仍然可以把它折起来
    var expandedChapter by rememberSaveable { mutableStateOf("") }
    var indexCollapsed by rememberSaveable { mutableStateOf(false) }
    // 窄屏没有并排空间：先看目录，选中后再进列表
    var narrowListed by rememberSaveable { mutableStateOf(false) }

    val searching = query.isNotBlank()
    // 有搜索词时导航树跟着结果一起收窄；没搜索就复用已建好的完整目录，别白重建一遍。
    // 隐藏的学科在搜索里也一并排除，否则会出现「搜到 N 条、点进去却看不到」。
    val nav = remember(query, visibleSubjects) {
        (if (query.isBlank()) fullNav else repository.nav(query))
            .filter { it.subject in visibleSubjects }
    }
    val currentNav = nav.firstOrNull { it.subject == subject }
    val otherSubjectHits = if (searching) {
        nav.filter { it.subject != subject }.sumOf { it.count }
    } else {
        0
    }

    // 当前学科被隐藏时，自动切到第一个可见学科
    LaunchedEffect(visibleSubjects, subject) {
        if (visibleSubjects.isNotEmpty() && subject !in visibleSubjects) {
            subject = visibleSubjects.first()
            chapter = ""
            topic = ""
            expandedChapter = ""
        }
    }

    val select: (String, String) -> Unit = { nextChapter, nextTopic ->
        chapter = nextChapter
        topic = nextTopic
        expandedChapter = nextChapter
        narrowListed = true
    }

    val onSubjectChange: (String) -> Unit = { next ->
        if (next != subject) {
            subject = next
            chapter = ""
            topic = ""
            expandedChapter = ""
        }
    }

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val wide = maxWidth >= 760.dp

        Scaffold(
            containerColor = MaterialTheme.colorScheme.background,
            topBar = {
                TopAppBar(
                    title = {
                        Column {
                            Text("公式大全")
                            Text(
                                text = "$total 条 · $topicTotal 个知识点",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    },
                    navigationIcon = {
                        IconButton(onClick = onBack) {
                            Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "返回")
                        }
                    },
                    actions = {
                        if (wide) {
                            // 箭头自身转 180°，和左栏的展开/收起动画同步，不再硬换图标
                            val chevronRotation by animateFloatAsState(
                                targetValue = if (indexCollapsed) 180f else 0f,
                                label = "index-chevron",
                            )
                            IconButton(onClick = { indexCollapsed = !indexCollapsed }) {
                                Icon(
                                    imageVector = Icons.AutoMirrored.Filled.KeyboardArrowLeft,
                                    contentDescription = if (indexCollapsed) "展开分类" else "收起分类",
                                    modifier = Modifier.rotate(chevronRotation),
                                )
                            }
                        }
                        IconButton(onClick = { settingsOpen = true }) {
                            Icon(Icons.Filled.Settings, contentDescription = "公式设置")
                        }
                    },
                    colors = TopAppBarDefaults.topAppBarColors(
                        containerColor = MaterialTheme.colorScheme.background,
                    ),
                )
            },
        ) { padding ->
            Row(modifier = Modifier.fillMaxSize().padding(padding)) {
                AnimatedVisibility(
                    visible = wide && !indexCollapsed,
                    enter = fadeIn() + expandHorizontally(),
                    exit = fadeOut() + shrinkHorizontally(),
                ) {
                    Row(modifier = Modifier.fillMaxHeight().clipToBounds()) {
                        FormulaIndex(
                            subject = subject,
                            subjects = visibleSubjects,
                            current = currentNav,
                            searching = searching,
                            otherSubjectHits = otherSubjectHits,
                            chapter = chapter,
                            topic = topic,
                            expandedChapter = expandedChapter,
                            onSubjectChange = onSubjectChange,
                            onAll = {
                                expandedChapter = ""
                                select("", "")
                            },
                            onChapter = { name ->
                                if (searching) {
                                    select(name, "")
                                } else if (expandedChapter == name) {
                                    expandedChapter = ""
                                } else {
                                    select(name, "")
                                }
                            },
                            onTopic = { name, knowledge -> select(name, knowledge) },
                            modifier = Modifier.width(300.dp).fillMaxHeight(),
                        )
                        VerticalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    }
                }

                if (!wide && !narrowListed) {
                    FormulaIndex(
                        subject = subject,
                        subjects = visibleSubjects,
                        current = currentNav,
                        searching = searching,
                        otherSubjectHits = otherSubjectHits,
                        chapter = chapter,
                        topic = topic,
                        expandedChapter = expandedChapter,
                        onSubjectChange = onSubjectChange,
                        onAll = {
                            expandedChapter = ""
                            select("", "")
                        },
                        onChapter = { name ->
                            if (searching) {
                                select(name, "")
                            } else if (expandedChapter == name) {
                                expandedChapter = ""
                            } else {
                                select(name, "")
                            }
                        },
                        onTopic = { name, knowledge -> select(name, knowledge) },
                        modifier = Modifier.fillMaxSize(),
                    )
                } else {
                    Column(modifier = Modifier.weight(1f).fillMaxHeight()) {
                        if (!wide) {
                            TextButton(
                                onClick = { narrowListed = false },
                                modifier = Modifier.padding(start = 6.dp),
                            ) {
                                Text("← 返回分类")
                            }
                        }
                        FormulaListPane(
                            rawJson = rawJson,
                            orderJson = orderJson,
                            subject = subject,
                            chapter = chapter,
                            topic = topic,
                            query = query,
                            onQueryChange = { query = it },
                            onFilterChange = { nextSubject, nextChapter, nextTopic ->
                                if (nextSubject.isNotEmpty()) subject = nextSubject
                                chapter = nextChapter
                                topic = nextTopic
                                expandedChapter = nextChapter
                                query = ""
                            },
                            modifier = Modifier.weight(1f).fillMaxWidth(),
                        )
                    }
                }
            }
        }

        // 学科显示设置：勾掉即隐藏，写本机 SharedPreferences，下次打开仍然生效
        if (settingsOpen) {
            SubjectVisibilityDialog(
                hidden = hiddenSubjects,
                onToggle = { name, shown ->
                    hiddenSubjects = if (shown) hiddenSubjects - name else hiddenSubjects + name
                    saveHiddenSubjects(context, hiddenSubjects)
                },
                onDismiss = { settingsOpen = false },
            )
        }
    }
}

/**
 * 「显示哪些学科」对话框。
 *
 * 不允许把最后一个学科也关掉：至少留一个，否则左栏会空成一片、用户还得再找回来。
 */
@Composable
private fun SubjectVisibilityDialog(
    hidden: Set<String>,
    onToggle: (name: String, shown: Boolean) -> Unit,
    onDismiss: () -> Unit,
) {
    val visibleCount = formulaSubjects.count { it !in hidden }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("显示哪些学科") },
        text = {
            Column {
                Text(
                    text = "关掉的学科不会出现在左侧分类里，也不参与搜索；随时可以再打开。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(10.dp))
                formulaSubjects.forEach { name ->
                    val shown = name !in hidden
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(vertical = 1.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(text = name, modifier = Modifier.weight(1f))
                        Switch(
                            checked = shown,
                            enabled = shown || visibleCount > 1,
                            onCheckedChange = { next -> onToggle(name, next) },
                        )
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text("完成") }
        },
    )
}

/**
 * 左侧分类：学科 → 板块 → 知识点。
 *
 * 板块用手风琴：选中的板块才展开它的知识点，再点一次收起。
 * 搜索时改成「只列命中的板块与知识点」并全部铺开，条数也换成命中数。
 */
@Composable
private fun FormulaIndex(
    subject: String,
    subjects: List<String>,
    current: FormulaSubjectNav?,
    searching: Boolean,
    otherSubjectHits: Int,
    chapter: String,
    topic: String,
    expandedChapter: String,
    onSubjectChange: (String) -> Unit,
    onAll: () -> Unit,
    onChapter: (String) -> Unit,
    onTopic: (chapter: String, topic: String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val chapters = current?.chapters.orEmpty()
    val nothingHere = searching && chapters.isEmpty()

    Column(modifier = modifier) {
        SubjectSwitch(
            subjects = subjects,
            selected = subject,
            onSelect = onSubjectChange,
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp),
        )

        if (nothingHere) {
            Column(modifier = Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 16.dp)) {
                Text(
                    text = "$subject 没有匹配的公式",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                if (otherSubjectHits > 0) {
                    Spacer(Modifier.height(6.dp))
                    Text(
                        text = "其他学科还有 $otherSubjectHits 条匹配",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.8f),
                    )
                }
            }
            return@Column
        }

        LazyColumn(
            contentPadding = PaddingValues(start = 10.dp, end = 10.dp, bottom = 20.dp),
        ) {
            if (!searching) {
                item(key = "all") {
                    IndexRow(
                        label = "全部公式",
                        count = current?.count ?: 0,
                        active = chapter.isEmpty(),
                        onClick = onAll,
                    )
                }
            }

            chapters.forEach { board ->
                item(key = "chapter-${board.name}") {
                    IndexRow(
                        label = board.name,
                        count = board.count,
                        // 搜索时左栏选中项仍然标出来，列表就是「关键词 ∩ 该板块」
                        active = chapter == board.name && topic.isEmpty(),
                        chevron = !searching,
                        expanded = searching || expandedChapter == board.name,
                        strong = true,
                        onClick = { onChapter(board.name) },
                    )
                }

                val opened = searching || expandedChapter == board.name
                if (opened) {
                    items(board.topics, key = { "topic-${board.name}-${it.name}" }) { knowledge ->
                        IndexRow(
                            label = knowledge.name,
                            count = knowledge.count,
                            active = chapter == board.name && topic == knowledge.name,
                            indented = true,
                            onClick = { onTopic(board.name, knowledge.name) },
                        )
                    }
                }
            }
        }
    }
}

/**
 * 导航项。[chevron] 只在板块上用，箭头随展开状态转动；
 * [indented] 的知识点缩进并挂一条竖直引导线，一眼看得出层级。
 */
@Composable
private fun IndexRow(
    label: String,
    count: Int,
    active: Boolean,
    onClick: () -> Unit,
    strong: Boolean = false,
    chevron: Boolean = false,
    expanded: Boolean = false,
    indented: Boolean = false,
) {
    val accent = MaterialTheme.colorScheme.primary
    val guideColor = MaterialTheme.colorScheme.outlineVariant

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .then(
                if (indented) {
                    Modifier.drawBehind {
                        val x = 13.dp.toPx()
                        drawLine(
                            color = guideColor,
                            start = Offset(x, 0f),
                            end = Offset(x, size.height),
                            strokeWidth = 1.dp.toPx(),
                        )
                    }
                } else {
                    Modifier
                },
            ),
    ) {
        Surface(
            onClick = onClick,
            shape = RoundedCornerShape(9.dp),
            color = if (active) accent.copy(alpha = 0.13f) else Color.Transparent,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(
                        start = if (indented) 26.dp else 10.dp,
                        end = 12.dp,
                        top = if (indented) 6.dp else 8.dp,
                        bottom = if (indented) 6.dp else 8.dp,
                    ),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (chevron) {
                    val rotation by animateFloatAsState(
                        targetValue = if (expanded) 90f else 0f,
                        label = "chapter-chevron",
                    )
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                        contentDescription = null,
                        tint = if (active) accent else MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(16.dp).rotate(rotation),
                    )
                    Spacer(Modifier.width(3.dp))
                } else {
                    Spacer(Modifier.width(19.dp))
                }

                Text(
                    text = label,
                    style = when {
                        indented -> MaterialTheme.typography.bodySmall
                        strong -> MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold)
                        else -> MaterialTheme.typography.bodyMedium
                    },
                    color = when {
                        active -> accent
                        indented -> MaterialTheme.colorScheme.onSurfaceVariant
                        else -> MaterialTheme.colorScheme.onSurface
                    },
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    text = count.toString(),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = if (active) 0.9f else 0.6f),
                )
            }
        }
    }
}

/**
 * 学科切换：三格等宽，比 Material 的 TabRow 矮一截，给下面的列表多留一行公式的位置。
 */
@Composable
private fun SubjectSwitch(
    subjects: List<String>,
    selected: String,
    onSelect: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier
            .height(32.dp)
            .clip(RoundedCornerShape(10.dp))
            .background(MaterialTheme.colorScheme.surfaceVariant)
            .padding(3.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        subjects.forEach { name ->
            val active = name == selected
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight()
                    .clip(RoundedCornerShape(8.dp))
                    .background(if (active) MaterialTheme.colorScheme.surface else Color.Transparent)
                    .clickable { onSelect(name) },
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = name,
                    style = MaterialTheme.typography.labelMedium,
                    color = if (active) {
                        MaterialTheme.colorScheme.onSurface
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    },
                )
            }
        }
    }
}

/** 右侧：搜索框 + 公式列表，公式排版与分节都在页面里做。 */
@Composable
private fun FormulaListPane(
    rawJson: String,
    orderJson: String,
    subject: String,
    chapter: String,
    topic: String,
    query: String,
    onQueryChange: (String) -> Unit,
    onFilterChange: (String, String, String) -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(modifier = modifier) {
        SearchField(
            value = query,
            onValueChange = onQueryChange,
            placeholder = "搜索公式，如「勾股」「sin」「密度」",
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
            showClearButton = true,
            dense = true,
        )
        FormulaWebHost(
            rawJson = rawJson,
            orderJson = orderJson,
            subject = subject,
            chapter = chapter,
            topic = topic,
            query = query,
            onFilterChange = onFilterChange,
            modifier = Modifier.weight(1f).fillMaxWidth(),
        )
    }
}

/**
 * 公式排版交给页面里的 KaTeX：分式、根式、上下标都能按教材习惯显示。
 * 列表也由同一页面渲染，避免一个卡片一个 WebView 带来的滚动卡顿。
 */
@Composable
private fun FormulaWebHost(
    rawJson: String,
    orderJson: String,
    subject: String,
    chapter: String,
    topic: String,
    query: String,
    onFilterChange: (String, String, String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val colors = MaterialTheme.colorScheme
    val dark = colors.background.luminance() < 0.5f
    val fontScale = (MaterialTheme.typography.bodyMedium.fontSize.value / 14f)
        .coerceIn(0.8f, 1.6f)

    val themeJson = remember(colors, dark, fontScale) { buildThemeJson(colors, dark, fontScale) }
    val viewJson = remember(subject, chapter, topic, query) {
        JSONObject()
            .put("subject", subject)
            .put("chapter", chapter)
            .put("topic", topic)
            .put("query", query)
            .toString()
    }
    val backgroundArgb = colors.background.toArgb()

    var webView by remember { mutableStateOf<WebView?>(null) }
    var ready by remember { mutableStateOf(false) }

    // 页面里点知识点标签会换掉学科，桥接方法不在主线程，统一转回主线程再改状态
    val mainHandler = remember { Handler(Looper.getMainLooper()) }
    val bridge = remember {
        FormulaBridge { json ->
            mainHandler.post {
                onFilterChange(
                    json.optString("subject"),
                    json.optString("chapter"),
                    json.optString("topic"),
                )
            }
        }
    }

    AndroidView(
        modifier = modifier,
        factory = { ctx ->
            WebView(ctx).apply {
                setBackgroundColor(backgroundArgb)
                settings.javaScriptEnabled = true
                // 页面与它的 katex.min.js / fonts 都由 ContentWeb 拦截提供，不需要 file://
                settings.allowFileAccess = false
                settings.allowContentAccess = false
                settings.domStorageEnabled = false
                settings.setSupportZoom(false)
                settings.builtInZoomControls = false
                settings.displayZoomControls = false
                settings.textZoom = 100
                @Suppress("DEPRECATION")
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    settings.forceDark = WebSettings.FORCE_DARK_OFF
                }
                addJavascriptInterface(bridge, "Android")
                webViewClient = object : WebViewClient() {
                    override fun onPageFinished(view: WebView?, url: String?) {
                        ready = true
                    }

                    /** 虚拟源 → 覆盖层 / assets，逐文件回落，KaTeX 的字体与脚本也走这里。 */
                    override fun shouldInterceptRequest(
                        view: WebView?,
                        request: WebResourceRequest?,
                    ): WebResourceResponse? {
                        val path = request?.url?.toString()?.let(ContentWeb::pathOf) ?: return null
                        val stream = AppGraph.content.openStream(path)
                            ?: return WebResourceResponse(
                                "text/plain",
                                "utf-8",
                                ByteArrayInputStream(ByteArray(0)),
                            )
                        return WebResourceResponse(formulaMimeOf(path), null, stream)
                    }
                }
                loadUrl(AppGraph.content.localUrl("content/formula/index.html"))
            }.also { webView = it }
        },
        update = { it.setBackgroundColor(backgroundArgb) },
    )

    DisposableEffect(Unit) {
        onDispose {
            webView?.stopLoading()
            webView?.destroy()
            webView = null
        }
    }

    LaunchedEffect(ready, themeJson) {
        if (!ready) return@LaunchedEffect
        webView?.evaluateJavascript("FormulaUI.setTheme($themeJson)", null)
    }

    LaunchedEffect(ready, rawJson, orderJson) {
        if (!ready) return@LaunchedEffect
        webView?.evaluateJavascript(
            "FormulaUI.setData(JSON.parse(${JSONObject.quote(rawJson)}).formulas, $orderJson)",
            null,
        )
    }

    LaunchedEffect(ready, viewJson) {
        if (!ready) return@LaunchedEffect
        if (query.isNotBlank()) delay(140)
        webView?.evaluateJavascript("FormulaUI.setView($viewJson)", null)
    }
}

/** 页面把筛选状态回传给宿主，只读三个字段，不碰其它能力。 */
private class FormulaBridge(private val onFilter: (JSONObject) -> Unit) {
    @JavascriptInterface
    fun onFilter(json: String) {
        val parsed = runCatching { JSONObject(json) }.getOrNull() ?: return
        onFilter(parsed)
    }
}

private fun buildThemeJson(colors: ColorScheme, dark: Boolean, scale: Float): String {
    val accents = JSONObject()
    subjectAccents.forEach { (name, argb) ->
        val base = Color(argb)
        val shown = if (dark) lerp(base, Color.White, 0.42f) else base
        accents.put(name, shown.hex())
    }

    return JSONObject()
        .put("bg", colors.background.hex())
        .put("surface", colors.surface.hex())
        .put("surfaceVariant", colors.surfaceVariant.hex())
        .put("onSurface", colors.onSurface.hex())
        .put("onSurfaceVariant", colors.onSurfaceVariant.hex())
        .put("outline", colors.outlineVariant.hex())
        .put("primary", colors.primary.hex())
        .put("scale", scale.toDouble())
        .put("accents", accents)
        .toString()
}

private fun Color.hex(): String = String.format(Locale.US, "#%06X", toArgb() and 0xFFFFFF)

/** 公式页只用到这几类资源，够用即可。 */
private fun formulaMimeOf(path: String): String =
    when (path.substringAfterLast('.', "").lowercase()) {
        "html", "htm" -> "text/html"
        "js", "mjs" -> "application/javascript"
        "css" -> "text/css"
        "woff2" -> "font/woff2"
        "woff" -> "font/woff"
        "json" -> "application/json"
        else -> "application/octet-stream"
    }
