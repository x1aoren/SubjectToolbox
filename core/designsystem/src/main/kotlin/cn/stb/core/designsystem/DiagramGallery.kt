package cn.stb.core.designsystem

import android.annotation.SuppressLint
import android.content.Context
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.view.ViewGroup
import android.webkit.JavascriptInterface
import android.webkit.RenderProcessGoneDetail
import android.webkit.WebResourceError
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
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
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
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import cn.stb.core.model.CloudDiagram
import kotlinx.coroutines.delay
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
    /**
     * 这张图是不是 WebGL/three.js 渲染的。
     *
     * 只有 3D 图才有「流畅 / 高清」这条档位：2D canvas 的图（细胞分裂）画质由画布决定，
     * 给一个点了没反应的开关只会让人困惑，所以直接从顶栏拿掉。
     */
    val webgl: Boolean = true,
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

/** 注入脚本暴露给页面的对象名；页面里通过 `window.stbDiagram` 回调原生侧。 */
private const val BRIDGE_NAME = "stbDiagram"

/** 真机渲染数据的 logcat 标签：`adb logcat -s STBPerf`。 */
private const val PERF_TAG = "STBPerf"

/** 交互图渲染档位的本机偏好：`lite`（流畅）/ `hd`（高清）。 */
private const val PREFS_DIAGRAM = "stb_diagram"
private const val KEY_QUALITY = "quality"

/**
 * 顶栏的画质开关。
 *
 * 默认「流畅」：跳过 bloom / 描边 / 调色这条后处理链、关阴影，再按真实帧时把渲染分辨率
 * 压到能维持 30fps 的水平。切「高清」就恢复页面的原样——同一个页面里直接切，
 * 不重新加载，用户能立刻看出差别。
 */
@Composable
private fun QualityToggle(quality: String, perfText: String, onToggle: () -> Unit) {
    val hd = quality == "hd"
    // 帧率在左、档位在右，外面套一圈描边：看上去是"可以点的按钮"，不像一行状态文字。
    Surface(
        onClick = onToggle,
        shape = RoundedCornerShape(50),
        color = Color.Transparent,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = Modifier.height(34.dp),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (perfText.isNotBlank()) {
                Text(
                    text = "${perfText}fps",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.width(6.dp))
            }
            Text(
                text = if (hd) "高清" else "流畅",
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurface,
            )
            Spacer(Modifier.width(3.dp))
            Text(
                text = "▾",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

/**
 * 多少毫秒还没拿到 ready 就判定失败。
 *
 * 平板解压 assets、解析 1 MB 脚本、编译着色器都慢，ATP 这类重页面在开发机上
 * 首帧就要 4 秒，平板按 1/4 算留给它 25 秒；超过就不要再让用户对着黑屏猜。
 */
private const val READY_TIMEOUT_MS = 25_000L

/** 加载超过这个时长就补一句「设备较慢」的说明，避免用户以为卡死。 */
private const val SLOW_HINT_MS = 6_000L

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
 * 每个交互图页面注入到 `<head>` 里的补丁。
 *
 * 四件事，都是「只有真机才暴露」的坑：
 * 1. **关掉毛玻璃**。HUD 面板用的是 `backdrop-filter: blur(10px)`，压在 WebGL canvas 上；
 *    Android WebView 没有合成器级支持，只能每帧把 canvas 回读出来再高斯模糊——这是
 *    六张图在地球运动这类轻页面上也只有 20fps 的主因。面板本身底色已有 78%~92% 不透明度，
 *    换成实色后观感几乎不变。
 * 2. **渲染治理**（见下方 `__stbRig` 段）。这几张图是给桌面显卡写的：每帧几百次 draw、
 *    半浮点 RT 上跑 bloom/描边/调色、按 dpr 1.25~2 渲染。产物里改不动的部分，
 *    在这里按设备真实帧时决定：流畅档跳过 composer 直出、关阴影，并把渲染分辨率
 *    在 0.55~1.0 之间动态调整，目标是一帧 33ms 以内。
 * 3. **错误回传**。页面里的异常原来只能进 `console`，真机上没人看得见，黑屏现场就没有任何线索。
 *    这里统一转给原生侧记入匿名统计。
 * 4. **ready 通知**。原生侧用 `body.ready` 或「canvas 出现」判断页面真的出图了，
 *    不再拿固定延时猜，加载遮罩才不会盖住已就绪的页面。
 *
 * [quality] 是首次进入时的档位（`lite` / `hd`），由用户在图表页顶栏选择；
 * 运行中切换走 `window.__stbQuality()`，不重新加载页面。
 */
private fun injectedHead(quality: String): String {
    val mode = if (quality == "hd") "hd" else "lite"
    return """
<style id="stb-perf">
  *{-webkit-backdrop-filter:none!important;backdrop-filter:none!important}
  /* 平板没有悬浮滚动条，省掉它的合成层 */
  ::-webkit-scrollbar{width:0;height:0}
  /* 离线课堂版统一去掉第三方站点的品牌、返回跳转、语言切换、课堂模式与反馈入口。
     图本身的标题在 App 顶栏，页内不再重复。 */
  #top .back,.topl .back,.brand .back,a.back{display:none!important}
  #top .brand,.topl .brand,.brand{display:none!important}
  #bClassroom,#bFull,.cbtn,.tlink#bClassroom{display:none!important}
  .language-switcher,.language-menu{display:none!important}
  .feedback-trigger,.feedback-dialog,.wl-status__link,.wl-dock,.wl-quality-notice{display:none!important}
</style>
<script>
  /* 当前档位先告诉页面：降载脚本要在第一帧之前就知道自己是 lite 还是 hd，
     不能等 __stbQuality() 被点一次才发现。 */
  window.__stbInitialQuality = "$mode";
</script>
<script>
(function () {
  // 默认中文：页面里的语言切换已隐藏，导航器语言也固定成简体中文。
  try {
    Object.defineProperty(navigator, "language", { get: function () { return "zh-CN"; } });
    Object.defineProperty(navigator, "languages", { get: function () { return ["zh-CN"]; } });
  } catch (e) {}
  // 旧的课堂模式偏好可能还留在 localStorage 里，先清掉，避免页面一进来就被放大。
  try { localStorage.removeItem("wedulab:classroom"); } catch (e) {}
  function tidy() {
    try { document.body.classList.remove("classroom"); } catch (e) {}
    var drop = document.querySelectorAll(".back,.brand,#bClassroom,#bFull,.language-switcher,.language-menu");
    for (var i = 0; i < drop.length; i++) {
      if (drop[i].style) drop[i].style.display = "none";
    }
  }
  document.addEventListener("DOMContentLoaded", tidy);
  try {
    new MutationObserver(tidy).observe(document.documentElement, { childList: true, subtree: true });
  } catch (e) {}
})();
</script>
<script src="/content/wedulab/assets/stb-lite.js"></script>
<script>
(function () {
  var B = window.$BRIDGE_NAME;
  var reported = 0;
  function report(kind, message) {
    // 同一页面最多回传 8 条，避免一个死循环把遥测队列刷满
    if (reported >= 8 || !B) return;
    reported += 1;
    try { console.log("STBERR " + kind + ": " + String(message).slice(0, 300)); } catch (e) {}
    try { B.report(kind, String(message).slice(0, 300)); } catch (e) {}
  }
  window.addEventListener("error", function (e) {
    report("error", (e.message || "error") + " @" + (e.filename || "") + ":" + (e.lineno || 0));
  });
  window.addEventListener("unhandledrejection", function (e) {
    var r = e.reason;
    report("reject", (r && (r.stack || r.message)) || String(r));
  });
  var sent = false;
  function ready() { if (sent) return; sent = true; try { B && B.ready(); } catch (e) {} }
  var started = Date.now();
  var timer = setInterval(function () {
    if (document.body && document.body.classList.contains("ready")) {
      clearInterval(timer); ready();
    } else if (document.querySelector("canvas") && Date.now() - started > 1200) {
      // 地球运动、等高线这几页没有 body.ready，看到 canvas 出现就算出图
      clearInterval(timer); ready();
    } else if (Date.now() - started > 20000) {
      clearInterval(timer); report("timeout", "页面 20 秒内没有出图");
    }
  }, 200);
})();
</script>
<script>
(function () {
  // 洋流等非 WeduLab 页面保留自己的原始画质，不进入降载 / 动态分辨率逻辑。
  if (window.__stbNoLite) return;
  // 页面的渲染器 / 场景 / composer 由 patch_wedulab.py 挂在 window.__stbRig 上。
  // 拿不到就什么都不做——地球运动等页面本来就不重，让它按原样跑。
  var B = window.$BRIDGE_NAME;
  var S = {
    mode: "$mode",
    scale: 1,
    t0: 0, acc: 0, n: 0, tick: 0, sent: 0,
    floor: 0.55
  };
  // 流畅档从基准（1.0，等于 CSS 像素 1:1）起步，再由 loop 按实测帧时往下调；
  // 合批与关透射之后每帧的活少了一大半，开局就再砍 20% 分辨率没有意义。
  if (S.mode !== "hd") S.scale = 1.0;

  function rig() { return window.__stbRig || null; }

  // stage 会按课次换世界：RenderPass.scene 才是当前真正渲染的那个
  function sceneOf(R) {
    if (R.rp && R.rp.scene) return R.rp.scene;
    return R.scene || null;
  }

  /**
   * 流畅档：跳过整条后处理链，直接渲染到画布。
   *
   * composer 这条链在平板上的代价是「每帧一次 HalfFloat RT 写入 + bloom 的 5 级降采样
   * + 描边 + 调色」，而它换来的只是辉光、暗角和颗粒。直出后这些都没有，
   * 但 three 自己会在着色器里做色调映射与 sRGB 输出，颜色不会错。
   */
  /**
   * 摘掉场景的环境贴图（IBL）。
   *
   * stage 的两张图（ATP / DNA）用 PMREMGenerator 生成立方体环境贴图，这个离屏 RT 在
   * 平板 GPU 上拿到的是坏纹理：真机上表现为
   * `bound texture is not a shared image` + `THREE.WebGLProgram: VALIDATE_STATUS false`，
   * 于是每一个 PBR 程序都 `program not valid`、drawElements 全部
   * `INVALID_FRAMEBUFFER_OPERATION`，整页一次都画不出来（黑屏、闪、又卡）。
   *
   * 摘掉之后场景仍有太阳光/点光/半球光，只是少了环境反射——这是「能看」和「一片黑」
   * 的区别。只在 stage 页（有 RenderPass）上做：流水与细胞的环境贴图在真机上是好的。
   */
  function stripEnv(R) {
    if (!R.rp) return;
    // 必须等页面初始化完成再换材质：初始化期间强制重编译会让 cs() 卡住，整页停在加载态。
    if (!document.body.classList.contains("ready")) return;
    var sc = sceneOf(R);
    if (!sc || !sc.environment) return;
    sc.environment = null;
    // 只把 material.envMap 置空是不够的：阶段图大多只靠 scene.environment 提供 IBL，
    // 材质本身没有显式 envMap。程序已经按「有环境贴图」编译过了，纹理一空就
    // validate 失败、整帧画不出来。所以必须让所有材质重编译一次。
    sc.traverse(function (o) {
      var m = o.material;
      if (!m) return;
      var list = m.length ? m : [m];
      for (var i = 0; i < list.length; i++) {
        var mat = list[i];
        if (!mat) continue;
        if (mat.envMap) mat.envMap = null;
        mat.needsUpdate = true;
      }
    });
    try { console.log("STBFIX env strip"); } catch (e) {}
  }

  function lite(R) {
    try { R.r.shadowMap.enabled = false; } catch (e) {}
    stripEnv(R);
    if (R.comp && !R.comp.__stbBypass) {
      R.comp.__stbRaw = R.comp.render;
      R.comp.__stbBypass = true;
      R.comp.render = function () {
        var sc = sceneOf(R);
        if (sc && R.cam) R.r.render(sc, R.cam);
        else R.comp.__stbRaw.call(R.comp);
      };
    }
  }

  function hd(R) {
    try { R.r.shadowMap.enabled = true; } catch (e) {}
    if (R.comp && R.comp.__stbBypass) {
      R.comp.render = R.comp.__stbRaw;
      R.comp.__stbBypass = false;
    }
  }

  function applyPR(R) {
    var dpr = window.devicePixelRatio || 1;
    // 基准就是页面原本的上限：平板 dpr 2~3，取 1.25 已经是「按 CSS 像素的 1.25 倍」。
    // 流畅档再压到 1.0（等于 CSS 像素 1:1）：这三张图都是大块渐变色，1.0 和 1.25
    // 在平板上看不出差别，像素数却少 36%，弱 GPU 上这是最直接的一笔。
    var cap = Math.min(dpr, S.mode === "hd" ? 1.25 : 1.0);
    var target = Math.max(cap * S.floor, Math.min(cap, cap * S.scale));
    var now = 1;
    try { now = R.r.getPixelRatio(); } catch (e) {}
    if (Math.abs(now - target) < 0.02) return;
    try { R.r.setPixelRatio(target); } catch (e) {}
  }

  function gpuName(R) {
    try {
      var gl = R.r.getContext();
      var ext = gl.getExtension("WEBGL_debug_renderer_info");
      if (ext) return String(gl.getParameter(ext.UNMASKED_RENDERER_WEBGL));
    } catch (e) {}
    return "";
  }

  function reportPerf(R, avg) {
    if (!B || S.sent >= 12) return;
    S.sent += 1;
    var calls = 0;
    try { calls = R.r.info.render.calls || 0; } catch (e) {}
    var tris = 0;
    try { tris = R.r.info.render.triangles || 0; } catch (e) {}
    var fps = avg > 0 ? Math.round(1000 / avg) : 0;
    var scale = Math.round(S.scale * 100) / 100;
    if (!S.gpu) S.gpu = gpuName(R);
    var lost = 0, bypass = 0, pr = 0;
    try { lost = R.r.getContext().isContextLost() ? 1 : 0; } catch (e) {}
    try { bypass = R.comp && R.comp.__stbBypass ? 1 : 0; } catch (e) {}
    try { pr = Math.round(R.r.getPixelRatio() * 100) / 100; } catch (e) {}
    try {
      console.log("STBPERF fps=" + fps + " calls=" + calls + " tris=" + tris + " scale=" + scale + " pr=" + pr + " bypass=" + bypass + " lost=" + lost);
    } catch (e) {}
    try {
      if (B.perf) B.perf(fps, calls, tris, scale, S.mode, S.gpu || "");
      else B.report("perf", "fps=" + fps + " calls=" + calls + " tris=" + tris + " scale=" + scale + " pr=" + pr + " bypass=" + bypass + " lost=" + lost);
    } catch (e) {}
  }

  function loop() {
    var R = rig();
    if (!R) {
      // 拿不到就不必一直等：地球运动这类页面没有钩子，按原样跑
      S.waits = (S.waits || 0) + 1;
      if (S.waits < 40) window.setTimeout(loop, 300);
      return;
    }
    if (S.mode === "lite") lite(R); else hd(R);
    // 只有流畅档做动态分辨率：高清档承诺的是「页面原生画质」，不再偷偷降
    if (S.mode === "lite" && S.n >= 6) {
      var avg = S.acc / S.n;
      S.acc = 0; S.n = 0; S.tick += 1;
      // 目标 30fps：慢就降分辨率，快到 50fps 以上再慢慢加回来
      if (avg > 34 && S.scale > 0.5) S.scale = Math.max(0.5, S.scale * 0.85);
      else if (avg < 19 && S.scale < 1) S.scale = Math.min(1, S.scale * 1.06);
      if (S.tick % 2 === 0) reportPerf(R, avg);
    }
    applyPR(R);
    window.setTimeout(loop, 1200);
  }

  function sample(t) {
    if (S.t0) {
      var d = t - S.t0;
      if (d > 0 && d < 400) { S.acc += d; S.n += 1; }
    }
    S.t0 = t;
    window.requestAnimationFrame(sample);
  }

  window.__stbQuality = function (mode) {
    S.mode = mode === "hd" ? "hd" : "lite";
    S.scale = 1;
    S.acc = 0; S.n = 0;
    var R = rig();
    if (R) { if (S.mode === "lite") lite(R); else hd(R); applyPR(R); }
    return S.mode;
  };

  window.__stbPerf = function () {
    var R = rig(), calls = 0;
    try { calls = R.r.info.render.calls; } catch (e) {}
    return { mode: S.mode, scale: Math.round(S.scale * 100) / 100, calls: calls };
  };

  window.requestAnimationFrame(sample);
  window.setTimeout(loop, 400);
})();
</script>
"""
}

/**
 * 页面回调原生侧的两个信号。
 *
 * 用 `addJavascriptInterface` 而不是轮询 `evaluateJavascript`：轮询要不停地跨进程调用，
 * 反而拖慢首帧。内容全部来自本机 assets / 覆盖层，不存在第三方脚本注入的风险。
 *
 * 必须是 `internal`（JVM 上是 public）：`private` 顶层类在字节码里是包私有，
 * WebView 用反射调用 `@JavascriptInterface` 方法时可能拿不到访问权限。
 */
internal class DiagramBridge(
    private val onReady: () -> Unit,
    private val onIssue: (String, String) -> Unit,
    private val onPerf: (fps: Int, calls: Int, triangles: Int, scale: String, mode: String, gpu: String) -> Unit = { _, _, _, _, _, _ -> },
) {
    @JavascriptInterface
    fun ready() = onReady()

    @JavascriptInterface
    fun report(kind: String, message: String) = onIssue(kind, message)

    /**
     * 真机渲染数据。
     *
     * `calls` 是 `renderer.info.render.calls`——每帧的绘制次数，这个数与 GPU 强弱无关，
     * 是判断「卡在 CPU 提交还是卡在填充率」的关键：帧率低而 calls 高，就是场景结构问题，
     * 调分辨率没用；calls 低还卡，才是填充率。
     */
    @JavascriptInterface
    fun perf(fps: Int, calls: Int, triangles: Int, scale: String, mode: String, gpu: String) =
        onPerf(fps, calls, triangles, scale, mode, gpu)
}

/**
 * 彻底断开并销毁一个 WebView。
 *
 * 顺序很重要：`destroy()` 前必须先从父容器移除，否则 Compose 可能在下一次
 * measure/draw 时碰到已销毁的 WebView。
 * 不调用 `pauseTimers()`：它是**进程级**的，会把其它 WebView 的定时器一起停掉。
 */
private fun WebView.detachAndDestroy() {
    runCatching { stopLoading() }
    runCatching { onPause() }
    (parent as? ViewGroup)?.let { parentView -> runCatching { parentView.removeView(this) } }
    runCatching { removeAllViews() }
    runCatching { destroy() }
}

/**
 * 把注入补丁塞进页面 `<head>`。
 *
 * 在 `shouldInterceptRequest` 里对主文档做一次字符串替换，而不是改 assets 里的 HTML：
 * 这样云端下发的新版页面同样能吃到补丁，不必等发版。
 * 页面本身只有 2~4 KB，读进内存的代价可以忽略。
 */
private fun injectIntoHtml(stream: InputStream, quality: String): InputStream {
    val html = runCatching { stream.use { it.readBytes().toString(Charsets.UTF_8) } }.getOrNull()
        ?: return ByteArrayInputStream(ByteArray(0))
    val head = injectedHead(quality)
    val headEnd = html.indexOf("</head>", ignoreCase = true)
    val patched = when {
        headEnd >= 0 -> html.substring(0, headEnd) + head + html.substring(headEnd)
        else -> head + html
    }
    return ByteArrayInputStream(patched.toByteArray(Charsets.UTF_8))
}

/**
 * 离线 HTML 交互图的容器。
 *
 * [url] 是 [ContentWeb.ORIGIN] 下的虚拟地址；[openContent] 负责在应用进程里把内容读出来
 * 交给 WebView。**不能用 `file://`**：渲染进程是沙箱化的，读不到应用私有目录，
 * 页面会白屏（1.1.1 真机联调时踩到过）。
 *
 * [cacheKey] 是内容版本号：拼进 URL 让 WebView 在内容更新后重新取，而不是继续用旧 HTML / JS。
 * [onIssue] 把页面内的异常与超时回传给调用方记入匿名统计——黑屏现场没有它就只能靠猜。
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
    cacheKey: String = "",
    /** 只有 WebGL 图才显示「流畅 / 高清」与帧率。 */
    showQuality: Boolean = true,
    onIssue: (String, String) -> Unit = { _, _ -> },
) {
    BackHandler(onBack = onBack)

    val context = LocalContext.current
    val mainHandler = remember { Handler(Looper.getMainLooper()) }
    var zoomPercent by remember { mutableIntStateOf(100) }
    // 画质偏好存在本机：教室平板统一用「流畅」，演示机可以切「高清」
    val prefs = remember(context) {
        context.getSharedPreferences(PREFS_DIAGRAM, Context.MODE_PRIVATE)
    }
    var quality by remember {
        mutableStateOf(if (prefs.getString(KEY_QUALITY, "lite") == "hd") "hd" else "lite")
    }
    // 页面自报的实时帧率，显示在画质按钮上：这是判断「还卡在哪」最直接的一眼
    var perfText by remember { mutableStateOf("") }
    // 重试计数进 URL，既能让 WebView 重新走一次加载，也能让 Compose 重建这个子树
    var attempt by remember { mutableIntStateOf(0) }
    var ready by remember { mutableStateOf(false) }
    var failure by remember { mutableStateOf<String?>(null) }
    var slow by remember { mutableStateOf(false) }

    val pageUrl = remember(url, dark, cacheKey, attempt) {
        val separator = if ('?' in url) '&' else '?'
        buildString {
            append(url)
            append(separator).append("theme=").append(if (dark) "dark" else "light")
            if (cacheKey.isNotBlank()) append("&v=").append(cacheKey)
            if (attempt > 0) append("&r=").append(attempt)
        }
    }

    // 换页/重试/换主题都要把状态清零，否则遮罩会带着上一张图的状态
    LaunchedEffect(pageUrl) {
        ready = false
        failure = null
        slow = false
        perfText = ""
    }

    val webView = remember(pageUrl) {
        val missingReported = mutableSetOf<String>()
        WebView(context).apply {
            setBackgroundColor(pageBackground.toArgb())
            settings.javaScriptEnabled = true
            // 页面内容全部由 shouldInterceptRequest 提供，不需要放开 file://
            settings.allowFileAccess = false
            settings.allowContentAccess = false
            // 页面会用 localStorage 存语言、云量、课堂模式等偏好；关掉会让它抛 SecurityError。
            // 内容全部在本机，不开任何网络能力，开启没有隐私风险。
            settings.domStorageEnabled = true
            settings.javaScriptCanOpenWindowsAutomatically = false
            settings.setSupportMultipleWindows(false)
            // 原生缩放关掉，统一走 CSS zoom；否则 pinch 与顶栏百分比会对不上
            settings.setSupportZoom(false)
            settings.builtInZoomControls = false
            settings.displayZoomControls = false
            settings.useWideViewPort = true
            settings.loadWithOverviewMode = true
            settings.textZoom = 100
            // 走正常缓存（版本号已经拼在 URL 上）：每次进入都重新解压 1 MB 脚本
            // 会让「打开图」永远慢一拍，这是 1.2.0 里卡顿之外的另一半原因
            settings.cacheMode = WebSettings.LOAD_DEFAULT
            @Suppress("DEPRECATION")
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                settings.forceDark = WebSettings.FORCE_DARK_OFF
            }
            addJavascriptInterface(
                DiagramBridge(
                    onReady = { mainHandler.post { ready = true } },
                    onIssue = { kind, message -> mainHandler.post { onIssue(kind, message) } },
                    onPerf = { fps, calls, triangles, scale, mode, gpu ->
                        // 真机上唯一的性能真相来源：接 adb 就能 `adb logcat -s STBPerf`
                        Log.d(PERF_TAG, "fps=$fps calls=$calls tris=$triangles scale=$scale mode=$mode gpu=$gpu")
                        mainHandler.post { perfText = "$fps" }
                        if (mode == "lite") {
                            // JSI 线程回调，落库要走主线程，和 report 一致
                            mainHandler.post {
                                onIssue(
                                    "perf",
                                    "fps=$fps calls=$calls tris=$triangles scale=$scale gpu=$gpu",
                                )
                            }
                        }
                    },
                ),
                BRIDGE_NAME,
            )
            webViewClient = object : WebViewClient() {
                override fun onPageFinished(view: WebView?, url: String?) {
                    view?.syncPageZoom(zoomPercent) { zoomPercent = it }
                    // 页面没有 ready 信号的老图（等高线、地球运动）也能正常收尾
                    mainHandler.postDelayed({ ready = true }, 400)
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
                        onIssue("load", "$reason ${request.url}")
                    }
                }

                /**
                 * 渲染进程被系统回收（内存不足、GPU 进程崩溃）时必须接住。
                 *
                 * 不覆写的话 WebView 默认抛异常让应用崩溃——这就是「用久了闪退」的来源。
                 * 返回 true 表示已自行处理，同时这个 WebView 已经不可再用，必须销毁。
                 */
                override fun onRenderProcessGone(
                    view: WebView?,
                    detail: RenderProcessGoneDetail?,
                ): Boolean {
                    view?.detachAndDestroy()
                    mainHandler.post {
                        failure = "页面渲染进程被系统回收（设备内存不足时常见），可以重新加载。"
                        onIssue("crash", "render process gone, didCrash=${detail?.didCrash()}")
                    }
                    return true
                }

                /**
                 * 把虚拟源映射到覆盖层 / assets。
                 *
                 * 返回 null 会让 WebView 去走真实网络（这里没有真实域名），所以文件缺失时
                 * 也要返回一个空响应，而不是 null；同时把缺失的 js/css/html 记一条，
                 * 这三种文件缺了就是黑屏，原来被静默吞掉。
                 */
                override fun shouldInterceptRequest(
                    view: WebView?,
                    request: WebResourceRequest?,
                ): WebResourceResponse? {
                    val spec = request ?: return null
                    val path = ContentWeb.pathOf(spec.url.toString()) ?: return null
                    val stream = openContent?.invoke(path)
                    if (stream == null) {
                        val reportable = path.endsWith(".js") || path.endsWith(".css") ||
                            path.endsWith(".html") || path.endsWith(".htm")
                        if (reportable && missingReported.add(path)) {
                            mainHandler.post { onIssue("missing", path) }
                        }
                        return WebResourceResponse(
                            "text/plain",
                            "utf-8",
                            ByteArrayInputStream(ByteArray(0)),
                        )
                    }
                    // 主文档注入补丁；其余资源原样喂给 WebView
                    if (spec.isForMainFrame && (path.endsWith(".html") || path.endsWith(".htm"))) {
                        return WebResourceResponse(
                            "text/html",
                            "utf-8",
                            injectIntoHtml(stream, quality),
                        ).apply { setNoStore() }
                    }
                    return WebResourceResponse(mimeOf(path), encodingOf(path), stream)
                        .apply { setNoStore() }
                }
            }
            loadUrl(pageUrl)
        }
    }

    // 超时就给一个明确的失败页，而不是让用户对着黑屏等
    LaunchedEffect(pageUrl) {
        delay(SLOW_HINT_MS)
        slow = true
        if (ready || failure != null) return@LaunchedEffect
        delay(READY_TIMEOUT_MS - SLOW_HINT_MS)
        if (ready || failure != null) return@LaunchedEffect
        failure = "页面 25 秒内没有出图，可能是设备较慢或这张图在 WebView 里跑不起来。"
        onIssue("timeout", "ready timeout: $pageUrl")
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
                    if (failure == null) {
                        if (showQuality) {
                            QualityToggle(
                                quality = quality,
                                perfText = perfText,
                                onToggle = {
                                    val next = if (quality == "hd") "lite" else "hd"
                                    quality = next
                                    prefs.edit().putString(KEY_QUALITY, next).apply()
                                    webView.evaluateJavascript(
                                        "window.__stbQuality && window.__stbQuality('$next')",
                                        null,
                                    )
                                },
                            )
                        }
                        ZoomStepper(
                            percent = zoomPercent,
                            onZoomOut = { webView.stepPageZoom(-1) { zoomPercent = it } },
                            onZoomIn = { webView.stepPageZoom(1) { zoomPercent = it } },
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
        ) {
            val reason = failure
            if (reason == null) {
                // key(pageUrl)：页面地址变了就整棵子树重建。
                // 只 remember 一个 WebView 而 AndroidView 的 factory 不会重跑的话，
                // 屏幕上是旧 WebView、onDispose 却把它 destroy 掉——换主题时黑屏就是这么来的。
                key(pageUrl) {
                    DisposableEffect(webView) {
                        onDispose { webView.detachAndDestroy() }
                    }
                    AndroidView(
                        factory = { webView },
                        modifier = Modifier.fillMaxSize(),
                    )
                }
                if (!ready) {
                    DiagramLoadingPane(pageBackground = pageBackground, slow = slow)
                }
            } else {
                DiagramFailurePane(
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

/**
 * 加载遮罩：盖住页面直到真的出图。
 *
 * 没有它的话，用户看到的是 WebView 的底色闪一下、再变成页面自己的深色背景、
 * 中间还夹着一段纯黑——「闪屏」在观感上就是这三段跳色。
 */
@Composable
private fun DiagramLoadingPane(pageBackground: Color, slow: Boolean) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(pageBackground),
        contentAlignment = Alignment.Center,
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            CircularProgressIndicator(
                color = MaterialTheme.colorScheme.primary,
                strokeWidth = 3.dp,
                modifier = Modifier.size(34.dp),
            )
            Spacer(Modifier.height(Spacing.Md))
            Text(
                text = if (slow) "还在加载，这张图比较吃设备…" else "正在加载交互图…",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

/** 失败页：说清楚发生了什么，给「重新加载」和「返回」两个出口。 */
@Composable
private fun DiagramFailurePane(
    reason: String,
    onRetry: () -> Unit,
    onBack: () -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = pageGutter(), vertical = Spacing.Lg),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(
            text = "这张交互图没能打开",
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onSurface,
        )
        Spacer(Modifier.height(Spacing.Sm))
        Text(
            text = reason,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(Spacing.Lg))
        Row(horizontalArrangement = Arrangement.spacedBy(Spacing.Md)) {
            Button(onClick = onRetry) { Text("重新加载") }
            TextButton(onClick = onBack) { Text("返回列表") }
        }
    }
}

/** 内容文件的 MIME；字体必须给对，否则 WebView 会拒绝加载 woff2。 */
/**
 * 拦截器返回的响应一律不准缓存。
 *
 * 页面里的模块是 `assets/Page-xxxx.js` 这种**不带版本号**的 URL，只有 index.html 带 `?v=`。
 * 一旦让 WebView 按启发式规则缓存，换了内容（甚至换了 APK）它仍会跑旧的 JS——
 * 表现就是「补丁打了、行为没变」，非常难查。内容本来就在本地，关掉缓存没有代价。
 */
private fun WebResourceResponse.setNoStore() {
    setResponseHeaders(mapOf("Cache-Control" to "no-store, no-cache, must-revalidate"))
}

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

/**
 * 文本类资源的编码。
 *
 * 传 null 时由 WebView 自己猜：CSS / JS 里带中文（`content:"…"`、界面文案）的页面
 * 在个别 WebView 版本上会被按 Latin-1 解，出现乱码。这几类明确给 utf-8。
 */
private fun encodingOf(path: String): String? {
    val clean = path.substringBefore('?').substringBefore('#')
    return when (clean.substringAfterLast('.', "").lowercase()) {
        "html", "htm", "js", "mjs", "css", "json", "svg", "txt", "md" -> "utf-8"
        else -> null
    }
}
