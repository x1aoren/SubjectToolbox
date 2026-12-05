package cn.stb.core.designsystem

import android.graphics.BitmapFactory
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.InputStream

/**
 * 静态图片版的示意图：细胞结构、地图、气候图这类只看得用不着交互的内容。
 *
 * 为什么不用 WebView 套一层 `<img>`：WebView 对 `loadDataWithBaseURL(null, …)` 加载的页面
 * 里的跨源图片会静默失败（真机验证时是一片空白，body 背景都没渲染），
 * 而原生 Image 解码一次就能显示，缩放与拖动也能直接做在手势里，没有 WebView 的时序问题。
 *
 * 大图（超过屏幕）先等比铺满宽度、垂直可滚动；再叠一层双指缩放 / 拖动。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ImageDiagramScreen(
    contentPath: String,
    title: String,
    subtitle: String,
    pageBackground: Color,
    onBack: () -> Unit,
    openContent: ((String) -> InputStream?)?,
) {
    androidx.activity.compose.BackHandler(onBack = onBack)

    var bitmap by remember(contentPath) { mutableStateOf<android.graphics.Bitmap?>(null) }
    var failed by remember(contentPath) { mutableStateOf(false) }

    LaunchedEffect(contentPath) {
        val decoded = withContext(Dispatchers.IO) {
            runCatching {
                openContent?.invoke(contentPath)?.use { BitmapFactory.decodeStream(it) }
            }.getOrNull()
        }
        bitmap = decoded
        failed = decoded == null
    }

    var scale by remember { mutableFloatStateOf(1f) }
    var offsetX by remember { mutableFloatStateOf(0f) }
    var offsetY by remember { mutableFloatStateOf(0f) }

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
                    if (scale > 1f) {
                        Text(
                            text = "点两下复位",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(end = 8.dp),
                        )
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
                .background(pageBackground),
            contentAlignment = Alignment.Center,
        ) {
            val current = bitmap
            when {
                current != null -> {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .pointerInput(contentPath) {
                                detectTransformGestures { _, pan, zoom, _ ->
                                    scale = (scale * zoom).coerceIn(1f, 6f)
                                    // 放大状态下双指拖动；缩回 1 倍时把位移收回去，避免图飘出屏幕
                                    if (scale > 1f) {
                                        offsetX += pan.x
                                        offsetY += pan.y
                                    } else {
                                        offsetX = 0f
                                        offsetY = 0f
                                    }
                                }
                            }
                            .pointerInput(contentPath) {
                                // 双击复位，缩放卡住时有个明确的出口
                                detectTapGestures(
                                    onDoubleTap = {
                                        scale = 1f
                                        offsetX = 0f
                                        offsetY = 0f
                                    },
                                )
                            },
                        contentAlignment = Alignment.Center,
                    ) {
                        Image(
                            bitmap = current.asImageBitmap(),
                            contentDescription = title,
                            contentScale = ContentScale.Fit,
                            modifier = Modifier
                                .fillMaxSize()
                                .graphicsLayer(
                                    scaleX = scale,
                                    scaleY = scale,
                                    translationX = offsetX,
                                    translationY = offsetY,
                                ),
                        )
                    }
                }

                failed -> {
                    Column(
                        modifier = Modifier.verticalScroll(rememberScrollState()).padding(24.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Text("图片没能打开", style = MaterialTheme.typography.titleMedium)
                        Text(
                            text = "可能是内容文件缺失或格式不被支持，回到列表重新打开试试。",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }

                else -> {
                    Text(
                        text = "正在加载图片…",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
}
