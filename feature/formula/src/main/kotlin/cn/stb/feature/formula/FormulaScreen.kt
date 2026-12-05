package cn.stb.feature.formula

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
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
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
        summary = "初高中数理化 · 按知识点查找 · 变量说明",
        glyph = "公",
        icon = ToolIcon.SIGMA,
        keywords = listOf("公式", "数学", "物理", "化学", "初中", "高中", "速查", "定理", "知识点"),
    )

    @Composable
    override fun Content(host: ToolHost) {
        FormulaScreen(onBack = host::close)
    }
}

private val formulaSubjects = listOf("数学", "物理", "化学")

private val subjectAccents = mapOf(
    "数学" to 0xFF34558B,
    "物理" to 0xFF1F6F78,
    "化学" to 0xFF6B4A8F,
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FormulaScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val repository = remember { FormulaRepository(AssetReader(context)) }
    val rawJson = remember { repository.rawJson() }
    val total = remember { repository.count() }

    var subject by rememberSaveable { mutableStateOf(formulaSubjects.first()) }
    var query by rememberSaveable { mutableStateOf("") }
    // 板块与知识点由页面内的 chip 驱动，这里只保存状态，方便切换学科时把整条导航一起重置
    var chapter by rememberSaveable { mutableStateOf("") }
    var topic by rememberSaveable { mutableStateOf("") }
    val searching = query.isNotBlank()

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text("公式大全")
                        Text(
                            text = "$total 条 · 初中 / 高中",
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
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.background,
                ),
            )
        },
    ) { padding ->
        Box(
            modifier = Modifier.fillMaxSize().padding(padding),
            contentAlignment = Alignment.TopCenter,
        ) {
            Column(modifier = Modifier.widthIn(max = 1060.dp).fillMaxHeight()) {
                Column(modifier = Modifier.padding(horizontal = 20.dp)) {
                    SearchField(
                        value = query,
                        onValueChange = { query = it },
                        placeholder = "搜索公式，如「勾股」「sin」「密度」",
                        modifier = Modifier.fillMaxWidth(),
                        showClearButton = true,
                        dense = true,
                    )

                    if (searching) {
                        Spacer(Modifier.height(8.dp))
                        Text(
                            text = "在数学、物理、化学中搜索「${query.trim()}」",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    } else {
                        Spacer(Modifier.height(8.dp))
                        SubjectSwitch(
                            subjects = formulaSubjects,
                            selected = subject,
                            onSelect = {
                                if (it != subject) {
                                    subject = it
                                    chapter = ""
                                    topic = ""
                                }
                            },
                            modifier = Modifier.widthIn(max = 320.dp).fillMaxWidth(),
                        )
                    }
                }

                FormulaWebHost(
                    rawJson = rawJson,
                    subject = subject,
                    chapter = chapter,
                    topic = topic,
                    query = query,
                    onFilterChange = { nextSubject, nextChapter, nextTopic ->
                        if (nextSubject.isNotEmpty()) subject = nextSubject
                        chapter = nextChapter
                        topic = nextTopic
                        query = ""
                    },
                    modifier = Modifier.weight(1f).fillMaxWidth(),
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

/**
 * 公式排版交给页面里的 KaTeX：分式、根式、上下标都能按教材习惯显示。
 * 列表也由同一页面渲染，避免一个卡片一个 WebView 带来的滚动卡顿。
 */
@Composable
private fun FormulaWebHost(
    rawJson: String,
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

    // 页面里点知识点 chip 会换掉学科，桥接方法不在主线程，统一转回主线程再改状态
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

    LaunchedEffect(ready, rawJson) {
        if (!ready) return@LaunchedEffect
        webView?.evaluateJavascript(
            "FormulaUI.setData(JSON.parse(${JSONObject.quote(rawJson)}).formulas)",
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
