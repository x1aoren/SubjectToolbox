package cn.stb.core.designsystem

import android.annotation.SuppressLint
import android.os.Build
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import cn.stb.core.model.ContentWeb
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import cn.stb.core.model.CloudDiagram
import java.io.ByteArrayInputStream
import java.io.InputStream

/**
 * 一张交互图。内容本体是离线 HTML，列表只保存标题、摘要和搜索词。
 *
 * [contentPath] 是内容路径（如 `content/biology/cell-division.html`），不是直接可用的 URL：
 * 云端更新过的图会落在覆盖层里，加载前必须经 `ContentRepository.localUrl()` 解析一次，
 * 才能决定读 `files/content/` 还是回落到 APK 的 assets。
 *
 * [managedId] 是后台「工具开关」里的固定 id（见 `ManagedToolIds`）；
 * 填了它，这张卡片就跟随云端单设备/全局停用状态显示置灰与原因弹窗。
 */
data class DiagramEntry(
    val id: String,
    val title: String,
    val summary: String,
    val glyph: String,
    val contentPath: String,
    val tag: String = "",
    val keywords: List<String> = emptyList(),
    val managedId: String = "",
    /** 由云端下发（而不是 APK 内置），用于在卡片上标一个「云端」小标。 */
    val fromCloud: Boolean = false,
    /** `html` = 可交互页面；`image` = 静态图片，打开时套一层看图壳。 */
    val kind: String = CloudDiagram.KIND_HTML,
) {
    val isImage: Boolean get() = kind == CloudDiagram.KIND_IMAGE

    fun matches(query: String): Boolean {
        val key = query.trim().lowercase()
        if (key.isEmpty()) return true
        return title.lowercase().contains(key) ||
            summary.lowercase().contains(key) ||
            tag.lowercase().contains(key) ||
            keywords.any { it.lowercase().contains(key) }
    }
}

/**
 * 把云端下发的示意图并进索引页。
 *
 * 云端条目和 APK 内置条目走同一套 UI，唯一区别是 [DiagramEntry.fromCloud] 为 true；
 * 如果云端用了与内置条目相同的 id，则以云端为准（允许后台修正内置图的标题或 HTML）。
 */
fun mergeDiagrams(
    builtIn: List<DiagramEntry>,
    cloud: List<CloudDiagram>,
    parentId: String,
): List<DiagramEntry> {
    val builtInById = builtIn.associateBy { it.id }
    val remote = cloud.filter { it.parentId == parentId }.map { item ->
        DiagramEntry(
            id = item.id,
            title = item.title,
            summary = item.summary,
            glyph = item.glyph,
            contentPath = item.path,
            tag = item.tag,
            keywords = item.keywords,
            // 云端用相同 id 覆盖内置图时沿用内置的固定开关；
            // 其余云端图用 content.diagram.<id>，与后台生成的开关 id 保持一致
            managedId = item.managedId.ifBlank {
                builtInById[item.id]?.managedId?.takeIf { it.isNotBlank() }
                    ?: "content.diagram.${item.id}"
            },
            fromCloud = true,
            kind = item.kind,
        )
    }
    if (remote.isEmpty()) return builtIn
    val remoteIds = remote.map { it.id }.toSet()
    return builtIn.filter { it.id !in remoteIds } + remote
}

/**
 * 交互示意图的索引页：顶部搜索，下面是可点的图卡。
 * 生物、地理共用这一套，后续加图只需要往各自清单里补一条 [DiagramEntry]。
 *
 * [disabledReasonFor] / [disabledSourceFor] 按 [DiagramEntry.managedId] 取云端停用状态：
 * 返回非 null 即视为停用，卡片置灰 + 「已停用」徽章，点击弹原因而不是打开 HTML。
 * 用回调而不是直接传 CloudSnapshot，避免 designsystem 依赖云端实现细节。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DiagramGalleryScreen(
    title: String,
    subtitle: String,
    accent: Color,
    entries: List<DiagramEntry>,
    searchHint: String,
    onOpen: (DiagramEntry) -> Unit,
    onBack: () -> Unit,
    disabledReasonFor: (String) -> String? = { null },
    disabledSourceFor: (String) -> String? = { null },
) {
    var query by rememberSaveable { mutableStateOf("") }
    val shown = remember(entries, query) { entries.filter { it.matches(query) } }
    var disabledNotice by remember { mutableStateOf<DisabledDiagramNotice?>(null) }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text(title)
                        Text(
                            text = subtitle,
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
        // 索引页在图变多之后是一列很长的卡片，平板上横着空、竖着长；
        // 改成按宽度自适应的多列（1097dp 下两列），一屏能看到更多张图。
        LazyVerticalGrid(
            columns = GridCells.Adaptive(minSize = 340.dp),
            modifier = Modifier.fillMaxSize().padding(padding),
            contentPadding = PaddingValues(horizontal = pageGutter(), vertical = Spacing.Lg),
            horizontalArrangement = Arrangement.spacedBy(Spacing.Md),
            verticalArrangement = Arrangement.spacedBy(Spacing.Md),
        ) {
            item(span = { GridItemSpan(maxLineSpan) }) {
                Column {
                    SearchField(
                        value = query,
                        onValueChange = { query = it },
                        placeholder = searchHint,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Spacer(Modifier.height(Spacing.Xl))
                }
            }

            if (shown.isEmpty()) {
                item(span = { GridItemSpan(maxLineSpan) }) {
                    EmptyState(
                        glyph = "搜",
                        title = "没有找到这张示意图",
                        description = "换个关键词试试，或者清空搜索查看全部。",
                    )
                }
            } else {
                items(shown, key = { it.id }) { entry ->
                    // 停用只影响「能否打开」：卡片照常显示、照常参与搜索，点击改为弹原因。
                    val reason = if (entry.managedId.isBlank()) null else disabledReasonFor(entry.managedId)
                    DiagramCard(
                        entry = entry,
                        accent = accent,
                        enabled = reason == null,
                        onClick = {
                            if (reason == null) {
                                onOpen(entry)
                            } else {
                                disabledNotice = DisabledDiagramNotice(
                                    title = entry.title,
                                    reason = reason,
                                    source = disabledSourceFor(entry.managedId),
                                )
                            }
                        },
                    )
                }

                item(span = { GridItemSpan(maxLineSpan) }) {
                    Column {
                        Spacer(Modifier.height(Spacing.Sm))
                        Text(
                            text = "点卡片进入交互图。新图做好后会继续出现在这里，搜索框也能直接找到。",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Spacer(Modifier.height(Spacing.Md))
                    }
                }
            }
        }
    }

    disabledNotice?.let { notice ->
        ToolDisabledDialog(
            title = notice.title,
            reason = notice.reason,
            source = notice.source,
            onDismiss = { disabledNotice = null },
        )
    }
}

/** 示意图停用弹窗的一次性状态，避免把三个字段拆成三个 remember。 */
private data class DisabledDiagramNotice(
    val title: String,
    val reason: String,
    val source: String?,
)

@Composable
private fun DiagramCard(
    entry: DiagramEntry,
    accent: Color,
    enabled: Boolean = true,
    onClick: () -> Unit,
) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(18.dp),
        color = cardContainerColor(),
        border = BorderStroke(1.dp, cardBorderColor()),
        shadowElevation = cardElevation(),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .alpha(if (enabled) 1f else DISABLED_CARD_ALPHA)
                .padding(start = 14.dp, end = 10.dp, top = 14.dp, bottom = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            GlyphBadge(glyph = entry.glyph, accent = accent, size = 46.dp)
            Spacer(Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = entry.title,
                        style = MaterialTheme.typography.titleMedium,
                        color = if (enabled) {
                            MaterialTheme.colorScheme.onSurface
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        },
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    if (entry.tag.isNotEmpty()) {
                        Spacer(Modifier.width(8.dp))
                        EntryTag(text = entry.tag, accent = accent)
                    }
                    if (entry.fromCloud) {
                        Spacer(Modifier.width(6.dp))
                        EntryTag(text = "云端", accent = accent)
                    }
                    if (!enabled) {
                        Spacer(Modifier.width(8.dp))
                        DisabledBadge()
                    }
                }
                Spacer(Modifier.height(3.dp))
                Text(
                    text = entry.summary,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Icon(
                Icons.AutoMirrored.Filled.KeyboardArrowRight,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(22.dp),
            )
        }
    }
}

@Composable
private fun EntryTag(text: String, accent: Color) {
    val tint = accent.accentOnSurface()
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(999.dp))
            .background(tint.copy(alpha = 0.12f))
            .padding(horizontal = 8.dp, vertical = 2.dp),
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelSmall,
            color = tint,
        )
    }
}

private const val ZOOM_STEP = 20
private const val MIN_PAGE_ZOOM = 50
private const val MAX_PAGE_ZOOM = 300

/**
 * WebView 自带的 zoomOut 在 useWideViewPort 下最低只能回到初始比例（通常是 100%），
 * 这里直接改根元素的 CSS zoom，既能缩到 100% 以下，百分比也能由脚本准确回传。
 */
private fun WebView.stepPageZoom(direction: Int, onPercent: (Int) -> Unit) {
    val script = """
        (function (dir) {
          var root = document.documentElement;
          var raw = root.style.zoom || '';
          var current = raw.indexOf('%') >= 0 ? parseInt(raw, 10) : 100;
          if (!current) current = 100;
          var next = Math.max($MIN_PAGE_ZOOM, Math.min($MAX_PAGE_ZOOM, current + dir * $ZOOM_STEP));
          root.style.zoom = next + '%';
          return String(next);
        })($direction)
    """.trimIndent()
    evaluateJavascript(script) { result ->
        result?.trim('"')?.toIntOrNull()?.let(onPercent)
    }
}

/** 页面加载完后把当前缩放比例重新贴上去，避免换图后显示与实际不一致。 */
private fun WebView.syncPageZoom(percent: Int, onPercent: (Int) -> Unit) {
    val script = """
        (function (value) {
          document.documentElement.style.zoom = value + '%';
          return String(value);
        })($percent)
    """.trimIndent()
    evaluateJavascript(script) { result ->
        result?.trim('"')?.toIntOrNull()?.let(onPercent)
    }
}

/**
 * 离线 HTML 交互图的容器：只负责 WebView、缩放和返回，
 * 页面内部的动画与交互都写在 HTML 里。
 *
 * [url] 是 [ContentWeb.ORIGIN] 下的虚拟地址；[openContent] 负责在应用进程里把内容读出来
 * 交给 WebView。**不能用 `file://`**：渲染进程是沙箱化的，读不到应用私有目录，
 * 页面会白屏（1.1.1 真机联调时踩到过）。
 */
@OptIn(ExperimentalMaterial3Api::class)
@SuppressLint("SetJavaScriptEnabled")
@Composable
fun HtmlDiagramScreen(
    url: String,
    title: String,
    subtitle: String,
    pageBackground: Color,
    onBack: () -> Unit,
    openContent: ((String) -> InputStream?)? = null,
    dark: Boolean = false,
) {
    BackHandler(onBack = onBack)

    val context = LocalContext.current
    var zoomPercent by remember { mutableIntStateOf(100) }
    val pageUrl = remember(url, dark) {
        val joiner = if ('?' in url) '&' else '?'
        "$url${joiner}theme=${if (dark) "dark" else "light"}"
    }

    val webView = remember(pageUrl) {
        WebView(context).apply {
            setBackgroundColor(pageBackground.toArgb())
            settings.javaScriptEnabled = true
            // 页面内容全部由 shouldInterceptRequest 提供，不需要放开 file://
            settings.allowFileAccess = false
            settings.allowContentAccess = false
            settings.domStorageEnabled = false
            // 原生缩放关掉，统一走 CSS zoom；否则 pinch 与顶栏百分比会对不上
            settings.setSupportZoom(false)
            settings.builtInZoomControls = false
            settings.displayZoomControls = false
            settings.useWideViewPort = true
            settings.loadWithOverviewMode = true
            settings.textZoom = 100
            // 内容可能被云端覆盖，但路径不变；走缓存会继续显示旧 HTML / JS
            settings.cacheMode = WebSettings.LOAD_NO_CACHE
            @Suppress("DEPRECATION")
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                settings.forceDark = WebSettings.FORCE_DARK_OFF
            }
            webViewClient = object : WebViewClient() {
                override fun onPageFinished(view: WebView?, url: String?) {
                    view?.syncPageZoom(zoomPercent) { zoomPercent = it }
                }

                /**
                 * 把虚拟源映射到覆盖层 / assets。
                 *
                 * 返回 null 会让 WebView 去走真实网络（这里没有真实域名），所以文件缺失时
                 * 也要返回一个空响应，而不是 null。
                 */
                override fun shouldInterceptRequest(
                    view: WebView?,
                    request: WebResourceRequest?,
                ): WebResourceResponse? {
                    val path = request?.url?.toString()?.let(ContentWeb::pathOf) ?: return null
                    val stream = openContent?.invoke(path)
                        ?: return WebResourceResponse("text/plain", "utf-8", ByteArrayInputStream(ByteArray(0)))
                    return WebResourceResponse(mimeOf(path), null, stream)
                }
            }
            loadUrl(pageUrl)
        }
    }

    DisposableEffect(webView) {
        onDispose {
            webView.stopLoading()
            webView.destroy()
        }
    }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text(title)
                        Text(
                            text = subtitle,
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
                actions = {
                    ZoomStepper(
                        percent = zoomPercent,
                        onZoomOut = { webView.stepPageZoom(-1) { zoomPercent = it } },
                        onZoomIn = { webView.stepPageZoom(1) { zoomPercent = it } },
                    )
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.background,
                ),
            )
        },
    ) { padding ->
        AndroidView(
            factory = { webView },
            modifier = Modifier.fillMaxSize().padding(padding),
        )
    }
}

/** 内容文件的 MIME；字体必须给对，否则 WebView 会拒绝加载 woff2。 */
private fun mimeOf(path: String): String {
    val clean = path.substringBefore('?').substringBefore('#')
    return when (clean.substringAfterLast('.', "").lowercase()) {
        "html", "htm" -> "text/html"
        "js", "mjs" -> "application/javascript"
        "css" -> "text/css"
        "json" -> "application/json"
        "svg" -> "image/svg+xml"
        "png" -> "image/png"
        "jpg", "jpeg" -> "image/jpeg"
        "webp" -> "image/webp"
        "gif" -> "image/gif"
        "woff2" -> "font/woff2"
        "woff" -> "font/woff"
        "ttf" -> "font/ttf"
        "otf" -> "font/otf"
        "txt", "md" -> "text/plain"
        else -> "application/octet-stream"
    }
}
