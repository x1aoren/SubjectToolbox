package cn.stb.feature.geography

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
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
import cn.stb.core.model.AppSettings
import cn.stb.core.model.DarkMode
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
        summary = "地球运动 · 大气环流 · 等高线 · 流水地貌 · 海陆变迁 · 洋流",
        glyph = "图",
        icon = ToolIcon.ORBIT,
        keywords = listOf(
            "地理", "地球", "自转", "公转", "地轴", "黄赤交角", "晨昏线",
            "昼夜交替", "昼夜长短", "太阳直射点", "正午太阳高度", "四季",
            "大气环流", "季风", "等高线", "流水地貌", "示意图",
            "海陆变迁", "大陆漂移", "板块构造", "洋流", "寒流", "暖流", "季风洋流",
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
    DiagramEntry(
        id = "atmos",
        title = "大气环流与季风",
        summary = "三维地球上的三圈环流、气压带风带季节移动、东亚与南亚季风及海陆风热力环流",
        glyph = "环",
        tag = "必修一",
        contentPath = "content/geography/atmos/index.html",
        keywords = listOf(
            "大气环流", "三圈环流", "气压带", "风带", "季风", "东亚季风", "南亚季风",
            "海陆风", "热力环流", "科里奥利力", "地转偏向力", "副热带高压",
        ),
        managedId = ManagedToolIds.GEOGRAPHY_ATMOS,
    ),
    DiagramEntry(
        id = "contour",
        title = "等高线地形",
        summary = "二维等高线图与三维山体联动，支持剖面线切割、水位漫淹与山脊山谷鞍部陡崖判读",
        glyph = "山",
        tag = "必修一",
        contentPath = "content/geography/contour/index.html",
        keywords = listOf(
            "等高线", "地形图", "海拔", "相对高度", "山脊", "山谷", "鞍部", "陡崖",
            "地形剖面", "等高距", "山峰", "盆地", "坡面",
        ),
        managedId = ManagedToolIds.GEOGRAPHY_CONTOUR,
    ),
    DiagramEntry(
        id = "river",
        title = "流水地貌与水循环",
        summary = "三维沙盘还原水循环各环节，以及河流上中下游 V 形谷、冲积扇、曲流与河口三角洲",
        glyph = "流",
        tag = "必修一",
        contentPath = "content/geography/river/index.html",
        keywords = listOf(
            "流水地貌", "水循环", "河流", "侵蚀", "堆积", "V 形谷", "冲积扇",
            "曲流", "牛轭湖", "三角洲", "地表径流", "下渗", "流域", "海绵城市",
        ),
        managedId = ManagedToolIds.GEOGRAPHY_RIVER,
    ),
    DiagramEntry(
        id = "drift",
        title = "海陆的变迁",
        summary = "大陆漂移、板块构造与海底扩张；化石、冰川与古地磁证据拼合大陆",
        glyph = "陆",
        tag = "必修一",
        contentPath = "content/geography/drift/index.html",
        keywords = listOf(
            "海陆变迁", "大陆漂移", "魏格纳", "板块构造", "板块运动", "生长边界",
            "消亡边界", "海底扩张", "洋中脊", "泛大陆", "冈瓦纳", "化石",
            "冰川擦痕", "古地磁", "地震带", "火山带",
        ),
        managedId = ManagedToolIds.GEOGRAPHY_DRIFT,
    ),
    DiagramEntry(
        id = "ocean",
        title = "洋流",
        summary = "教材主洋流与寒暖流、季风洋流；可切换 3D / 2D 教学视图",
        glyph = "洋",
        tag = "必修一",
        contentPath = "content/geography/ocean/index.html",
        // 洋流页不是 WeduLab 产物：保留它自己的原始渲染精度，不套「流畅」降载
        webgl = false,
        keywords = listOf(
            "洋流", "寒流", "暖流", "季风洋流", "表层洋流", "风海流", "补偿流",
            "密度流", "墨西哥湾暖流", "北大西洋暖流", "秘鲁寒流", "西风漂流",
            "日本暖流", "加利福尼亚寒流", "全球洋流", "地球",
        ),
        managedId = ManagedToolIds.GEOGRAPHY_OCEAN,
    ),
)

private const val PARENT_ID = "geography.diagram"

@Composable
fun GeographyDiagramScreen(onBack: () -> Unit) {
    var openedId by rememberSaveable { mutableStateOf<String?>(null) }
    // 深色模式跟应用设置走；系统设置只在「跟随系统」时参与判断
    val settings by AppGraph.settings.settings.collectAsState(initial = AppSettings())
    val dark = when (settings.theme.darkMode) {
        DarkMode.FOLLOW_SYSTEM -> isSystemInDarkTheme()
        DarkMode.LIGHT -> false
        DarkMode.DARK -> true
    }
    // 停用状态来自云端快照（含离线缓存）；这里只做展示，不额外发请求
    val cloud by AppGraph.cloud.snapshot.collectAsState()
    // 云端追加的示意图；内容更新落地后 StateFlow 变化，列表自动刷新
    val cloudDiagrams by AppGraph.content.diagrams.collectAsState()
    // 内容版本作为 WebView 的 cache-buster：版本变了必须重新拉一次，否则会继续用旧 HTML / JS
    val contentVersion by AppGraph.content.version.collectAsState()
    val entries = remember(cloudDiagrams) {
        mergeDiagrams(GEOGRAPHY_DIAGRAMS, cloudDiagrams, PARENT_ID)
    }
    val opened = entries.firstOrNull { it.id == openedId }

    // 打开某张图时上报一次：后台按 managedId 统计每张图的打开次数。
    // 父工具 geography.diagram 的 tool_open 只说明「进了示意图列表」，看不到具体是哪张图。
    LaunchedEffect(opened?.id) {
        val entry = opened ?: return@LaunchedEffect
        val managedId = entry.managedId.ifBlank { "content.diagram.${entry.id}" }
        AppGraph.usage.recordOpen(managedId)
        AppGraph.cloud.recordEvent(
            "diagram_open",
            managedId,
            mapOf("parent" to PARENT_ID, "title" to entry.title),
        )
    }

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
            dark = dark,
            cacheKey = contentVersion.toString(),
            showQuality = opened.webgl,
            onIssue = { kind, message ->
                // 页面自报的帧率/绘制次数单独成一条事件，别混进错误统计里
                AppGraph.cloud.recordEvent(
                    if (kind == "perf") "diagram_perf" else "diagram_error",
                    opened.managedId.ifBlank { "content.diagram.${opened.id}" },
                    mapOf("kind" to kind, "message" to message),
                )
            },
        )
    }
}
