package cn.stb.feature.geography

import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import cn.stb.core.designsystem.DiagramEntry
import cn.stb.core.designsystem.DiagramGalleryScreen
import cn.stb.core.designsystem.HtmlDiagramScreen
import cn.stb.core.designsystem.ImageDiagramScreen
import cn.stb.core.designsystem.mergeDiagrams
import cn.stb.core.model.AppGraph
import cn.stb.core.model.ManagedToolIds
import cn.stb.core.model.SubjectId
import cn.stb.core.model.ToolIcon
import cn.stb.core.model.ToolId
import cn.stb.core.model.ToolSpec
import cn.stb.core.registry.ToolHost
import cn.stb.core.registry.ToolProvider

class GeographyDiagramToolProvider : ToolProvider {
    override val spec = ToolSpec(
        id = ToolId("geography.diagram"),
        subjectId = SubjectId("geography"),
        title = "交互示意图",
        summary = "地球运动 · 昼夜四季与太阳高度",
        glyph = "图",
        icon = ToolIcon.ORBIT,
        keywords = listOf(
            "地理", "地球", "自转", "公转", "地轴", "黄赤交角", "晨昏线",
            "昼夜交替", "昼夜长短", "太阳直射点", "正午太阳高度", "四季", "示意图",
        ),
    )

    @Composable
    override fun Content(host: ToolHost) {
        GeographyDiagramScreen(onBack = host::close)
    }
}

/** 地理示意图清单。内置图写在这里；云端追加的图会在运行时并进来（见 [mergeDiagrams]）。 */
private val GEOGRAPHY_DIAGRAMS = listOf(
    DiagramEntry(
        id = "earth-motion",
        title = "地球运动交互图",
        summary = "自转与晨昏线、公转与黄赤交角、太阳直射点移动、昼夜长短、正午太阳高度与四季更替",
        glyph = "运",
        tag = "必修一",
        contentPath = "content/geography/earth-motion/index.html",
        keywords = listOf(
            "地球运动", "地球自转", "地球公转", "地轴", "黄赤交角", "23.5", "晨昏线",
            "昼夜交替", "昼夜半球", "昼夜长短", "太阳直射点", "回归线", "正午太阳高度",
            "四季", "节气", "线速度", "角速度", "自转周期",
        ),
        managedId = ManagedToolIds.GEOGRAPHY_EARTH_ROTATION,
    ),
)

private const val PARENT_ID = "geography.diagram"

@Composable
fun GeographyDiagramScreen(onBack: () -> Unit) {
    var openedId by rememberSaveable { mutableStateOf<String?>(null) }
    // 停用状态来自云端快照（含离线缓存）；这里只做展示，不额外发请求
    val cloud by AppGraph.cloud.snapshot.collectAsState()
    // 云端追加的示意图；内容更新落地后 StateFlow 变化，列表自动刷新
    val cloudDiagrams by AppGraph.content.diagrams.collectAsState()
    val entries = remember(cloudDiagrams) {
        mergeDiagrams(GEOGRAPHY_DIAGRAMS, cloudDiagrams, PARENT_ID)
    }
    val opened = entries.firstOrNull { it.id == openedId }

    if (opened == null) {
        DiagramGalleryScreen(
            title = "地理 · 交互示意图",
            subtitle = "共 ${entries.size} 张交互图",
            accent = Color(0xFF9A6B1F),
            entries = entries,
            searchHint = "搜索示意图，如「地球」「自转」",
            onOpen = { openedId = it.id },
            onBack = onBack,
            disabledReasonFor = { managedId ->
                cloud.disabledReasonFor(managedId).takeIf { it.isNotBlank() }
            },
            disabledSourceFor = { managedId -> cloud.disabledSourceFor(managedId) },
        )
    } else if (opened.isImage) {
        // 图片示意图走原生看图页：WebView 套 <img> 在真机上会白屏
        ImageDiagramScreen(
            contentPath = opened.contentPath,
            title = opened.title,
            subtitle = opened.summary,
            pageBackground = Color(0xFFF6F7F9),
            onBack = { openedId = null },
            openContent = { path -> AppGraph.content.openStream(path) },
        )
    } else {
        HtmlDiagramScreen(
            url = AppGraph.content.localUrl(opened.contentPath),
            openContent = { path -> AppGraph.content.openStream(path) },
            title = opened.title,
            subtitle = opened.summary,
            pageBackground = Color(0xFF050B16),
            onBack = { openedId = null },
        )
    }
}
