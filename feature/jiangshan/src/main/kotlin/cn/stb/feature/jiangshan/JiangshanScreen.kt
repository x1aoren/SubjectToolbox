package cn.stb.feature.jiangshan

import android.annotation.SuppressLint
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import android.view.ViewGroup
import android.webkit.JavascriptInterface
import android.webkit.RenderProcessGoneDetail
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import cn.stb.core.designsystem.LocalIsDarkTheme
import cn.stb.core.model.AppGraph
import cn.stb.core.model.ContentWeb
import kotlinx.coroutines.delay
import java.io.ByteArrayInputStream
import java.util.concurrent.atomic.AtomicLong

private const val CONTENT_PATH = "content/jiangshan/index.html"
private const val BRIDGE = "StbJiangshan"
private const val TAG = "STBJiangshan"
private const val READY_TIMEOUT_MS = 25_000L
private const val SLOW_HINT_MS = 6_000L

/**
 * 离线历史地图容器。
 *
 * 页面资源全部来自 `content/jiangshan/`（APK assets），经虚拟源 content.stb.local 注入；
 * 这里只放行这个源的请求，任何外站子资源都返回空响应，主框架导航一律拦截并提示。
 * 由于地图本体（SVG、地形瓦片、JS）是给桌面浏览器写的，缩放交给页面自己的相机系统，
 * WebView 只负责喂资源和接住返回键。
 */
@OptIn(ExperimentalMaterial3Api::class)
@SuppressLint("SetJavaScriptEnabled")
@Composable
fun JiangshanScreen(onBack: () -> Unit) {
    BackHandler(onBack = onBack)

    val context = LocalContext.current
    val dark = LocalIsDarkTheme.current
    // WebViewClient 的闭包只创建一次；用 rememberUpdatedState 让 onPageFinished 总能拿到
    // 当前主题，而不是创建 WebView 时的那一帧。
    val darkState = rememberUpdatedState(dark)
    val mainHandler = remember { Handler(Looper.getMainLooper()) }
    val lastToastAt = remember { AtomicLong(0L) }

    var ready by remember { mutableStateOf(false) }
    var failure by remember { mutableStateOf<String?>(null) }
    var slow by remember { mutableStateOf(false) }
    var attempt by remember { mutableIntStateOf(0) }
    // App 顶栏的缩放只缩网页：70%–160%，10% 一档，默认 100%。
    var pageZoom by rememberSaveable { mutableIntStateOf(100) }
    val zoomState = rememberUpdatedState(pageZoom)

    val loadingBackground = if (dark) Color(0xFF141610) else Color(0xFFF3EEE4)
    // 地图本体始终是浅色羊皮纸；这里只决定加载遮罩和 WebView 空白期的底色。
    val mapBackground = Color(0xFFF3EEE4)

    fun toastBlocked() {
        val now = SystemClock.elapsedRealtime()
        val last = lastToastAt.get()
        if (now - last < 1600L) return
        if (lastToastAt.compareAndSet(last, now)) {
            Toast.makeText(context.applicationContext, "已禁止跳转到外部网页", Toast.LENGTH_SHORT).show()
        }
    }

    val pageUrl = remember(attempt) {
        val theme = if (dark) "dark" else "light"
        AppGraph.content.localUrl(CONTENT_PATH) + "?theme=" + theme + "&v=1"
    }

    val webView = remember(pageUrl) {
        val bridge = JiangshanBridge(
            onReady = { mainHandler.post { ready = true } },
            onBlocked = { mainHandler.post { toastBlocked() } },
        )
        WebView(context).apply {
            setBackgroundColor(mapBackground.toArgb())
            settings.javaScriptEnabled = true
            settings.domStorageEnabled = true
            settings.allowFileAccess = false
            settings.allowContentAccess = false
            settings.javaScriptCanOpenWindowsAutomatically = false
            settings.setSupportMultipleWindows(false)
            settings.setSupportZoom(false)
            settings.builtInZoomControls = false
            settings.displayZoomControls = false
            settings.useWideViewPort = true
            settings.loadWithOverviewMode = true
            settings.textZoom = 100
            settings.mediaPlaybackRequiresUserGesture = true
            settings.mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
            settings.cacheMode = WebSettings.LOAD_DEFAULT
            // 地图是浅色羊皮纸；关掉 WebView 的系统级强制深色，避免把舆图配色反过来。
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                @Suppress("DEPRECATION")
                settings.forceDark = WebSettings.FORCE_DARK_OFF
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                settings.setAlgorithmicDarkeningAllowed(false)
            }

            addJavascriptInterface(bridge, BRIDGE)
            webChromeClient = object : WebChromeClient() {
                override fun onCreateWindow(
                    view: WebView?,
                    isDialog: Boolean,
                    isUserGesture: Boolean,
                    resultMsg: android.os.Message?,
                ): Boolean = false
            }
            webViewClient = object : WebViewClient() {
                override fun onPageFinished(view: WebView?, url: String?) {
                    // 页面脚本会自己把 _bootDone 报上来；这里再兜一次主题，防止 session 恢复时
                    // HTML 的初始 data-theme 与实际主题不一致。
                    view?.evaluateJavascript(
                        "window.__stbSetPageZoom && window.__stbSetPageZoom(${zoomState.value});" +
                            "window.__stbFitHeight && window.__stbFitHeight();" +
                            "window.__stbSetTheme && window.__stbSetTheme(${darkState.value});",
                        null,
                    )
                }

                override fun shouldOverrideUrlLoading(
                    view: WebView?,
                    request: WebResourceRequest?,
                ): Boolean {
                    val target = request?.url ?: return true
                    if (target.scheme == "https" && target.host == ContentWeb.HOST) return false
                    if (target.scheme == "about") return false
                    mainHandler.post { toastBlocked() }
                    return true
                }

                override fun shouldInterceptRequest(
                    view: WebView?,
                    request: WebResourceRequest?,
                ): WebResourceResponse? {
                    val spec = request ?: return null
                    val url = spec.url
                    if (url.scheme == "data" || url.scheme == "blob" || url.scheme == "about") {
                        return null
                    }
                    if (url.scheme != "https" || url.host != ContentWeb.HOST) {
                        // 外站字体、统计、跳转目标：不联网，直接 404。
                        return notFound()
                    }
                    val path = ContentWeb.pathOf(url.toString()) ?: return notFound()
                    val stream = runCatching { AppGraph.content.openStream(path) }.getOrNull()
                        ?: return notFound()
                    val response = WebResourceResponse(
                        mimeOf(path),
                        encodingOf(path),
                        stream,
                    )
                    response.setResponseHeaders(
                        mapOf("Cache-Control" to "no-store, no-cache, must-revalidate"),
                    )
                    return response
                }

                override fun onReceivedError(
                    view: WebView?,
                    request: WebResourceRequest?,
                    error: WebResourceError?,
                ) {
                    if (request?.isForMainFrame != true) return
                    val reason = error?.description?.toString().orEmpty()
                    mainHandler.post {
                        failure = "页面没能加载：$reason"
                    }
                    Log.w(TAG, "load failed: $reason ${request.url}")
                }

                override fun onRenderProcessGone(
                    view: WebView?,
                    detail: RenderProcessGoneDetail?,
                ): Boolean {
                    view?.detachAndDestroy()
                    mainHandler.post {
                        failure = "页面渲染进程被系统回收（设备内存不足时常见），可以重新加载。"
                    }
                    Log.w(TAG, "render process gone, didCrash=${detail?.didCrash()}")
                    return true
                }
            }
            loadUrl(pageUrl)
        }
    }

    LaunchedEffect(pageUrl) {
        ready = false
        failure = null
        slow = false
        delay(SLOW_HINT_MS)
        slow = true
        if (ready || failure != null) return@LaunchedEffect
        delay(READY_TIMEOUT_MS - SLOW_HINT_MS)
        if (ready || failure != null) return@LaunchedEffect
        failure = "地图 25 秒内没有加载完成，可能是设备较慢或页面资源缺失。"
    }

    // 主题切换不重载页面：页面里的 CSS 变量和站内守卫会即时换色。
    LaunchedEffect(dark) {
        webView.evaluateJavascript(
            "window.__stbSetTheme && window.__stbSetTheme($dark);",
            null,
        )
    }

    // 缩放只作用于整张网页（#atlas-shell 的 CSS zoom），地图相机保持不动。
    // 50%–200%：和交互示意图的缩放档位同一量级，覆盖“看全图”和“看大字”两端。
    LaunchedEffect(pageZoom) {
        webView.evaluateJavascript(
            "window.__stbSetPageZoom && window.__stbSetPageZoom($pageZoom);",
            null,
        )
    }

    fun changePageZoom(delta: Int) {
        val next = (pageZoom + delta).coerceIn(50, 200)
        if (next == pageZoom) return
        pageZoom = next
    }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text("江山时序")
                        Text(
                            text = "中国历史地图 · 战国至今",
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
                    TextButton(
                        onClick = { changePageZoom(-10) },
                        contentPadding = PaddingValues(horizontal = 8.dp),
                    ) {
                        Text("－", style = MaterialTheme.typography.titleMedium)
                    }
                    Text(
                        text = "$pageZoom%",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    TextButton(
                        onClick = { changePageZoom(10) },
                        contentPadding = PaddingValues(horizontal = 8.dp),
                    ) {
                        Text("＋", style = MaterialTheme.typography.titleMedium)
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.background,
                ),
            )
        },
    ) { padding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .background(loadingBackground),
        ) {
            key(pageUrl) {
                DisposableEffect(webView) {
                    onDispose { webView.detachAndDestroy() }
                }
                AndroidView(
                    factory = { webView },
                    modifier = Modifier.fillMaxSize(),
                )
            }

            if (!ready && failure == null) {
                LoadingPane(background = loadingBackground, slow = slow)
            }
            failure?.let { reason ->
                FailurePane(
                    reason = reason,
                    onRetry = {
                        failure = null
                        ready = false
                        attempt += 1
                    },
                    onBack = onBack,
                )
            }
        }
    }
}

@Composable
private fun LoadingPane(background: Color, slow: Boolean) {
    Box(
        modifier = Modifier.fillMaxSize().background(background),
        contentAlignment = Alignment.Center,
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            CircularProgressIndicator(
                color = MaterialTheme.colorScheme.primary,
                strokeWidth = 3.dp,
                modifier = Modifier.size(34.dp),
            )
            Spacer(Modifier.height(14.dp))
            Text(
                text = if (slow) "还在展开舆图，设备较慢…" else "正在展开舆图…",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun FailurePane(reason: String, onRetry: () -> Unit, onBack: () -> Unit) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .padding(28.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(
            text = "江山时序没能打开",
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onSurface,
        )
        Spacer(Modifier.height(10.dp))
        Text(
            text = reason,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(18.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Button(onClick = onRetry) { Text("重新加载") }
            TextButton(onClick = onBack) { Text("返回") }
        }
    }
}

/**
 * 页面回调原生侧的两个信号。
 *
 * 用 addJavascriptInterface 而不是轮询：地图初始化在 2~3 秒内完成，轮询会白白跨进程调用。
 * 页面内容全部来自本机 assets，不存在注入第三方脚本的通道。
 */
internal class JiangshanBridge(
    private val onReady: () -> Unit,
    private val onBlocked: () -> Unit,
) {
    @JavascriptInterface
    fun ready() = onReady()

    @JavascriptInterface
    fun blocked(url: String) = onBlocked()
}

private fun notFound(): WebResourceResponse = WebResourceResponse(
    "text/plain",
    "utf-8",
    404,
    "Not Found",
    mapOf("Cache-Control" to "no-store"),
    ByteArrayInputStream(ByteArray(0)),
)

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

private fun encodingOf(path: String): String? {
    val clean = path.substringBefore('?').substringBefore('#')
    return when (clean.substringAfterLast('.', "").lowercase()) {
        "html", "htm", "js", "mjs", "css", "json", "svg", "txt", "md" -> "utf-8"
        else -> null
    }
}

private fun WebView.detachAndDestroy() {
    runCatching { stopLoading() }
    runCatching { onPause() }
    (parent as? ViewGroup)?.let { parentView -> runCatching { parentView.removeView(this) } }
    runCatching { removeAllViews() }
    runCatching { destroy() }
}