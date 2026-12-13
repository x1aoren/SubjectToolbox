package cn.stb.feature.biology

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

class BiologyDiagramToolProvider : ToolProvider {
    override val spec = ToolSpec(
        id = ToolId("biology.diagram"),
        subjectId = SubjectId("biology"),
        title = "交互示意图",
        summary = "细胞结构 · 分化 · 胃 · ATP · 基因表达",
        glyph = "图",
        icon = ToolIcon.MICROSCOPE,
        keywords = listOf(
            "生物", "细胞", "细胞分裂", "有丝分裂", "减数分裂", "染色体",
            "细胞器", "ATP", "光合作用", "呼吸作用", "DNA", "转录", "翻译", "示意图",
            "细胞分化", "基因的选择性表达", "全能性", "干细胞", "胃", "消化", "胃液",
        ),
    )

    @Composable
    override fun Content(host: ToolHost) {
        BiologyDiagramScreen(onBack = host::close)
    }
}

/** 生物示意图清单。内置图写在这里；云端追加的图会在运行时并进来（见 [mergeDiagrams]）。 */
private val BIOLOGY_DIAGRAMS = listOf(
    DiagramEntry(
        id = "cell-division",
        title = "细胞分裂交互图",
        summary = "有丝分裂 / 减数分裂动画，染色体、染色单体与 DNA 数目实时统计",
        glyph = "裂",
        tag = "必修一",
        contentPath = "content/biology/cell-division.html",
        // 2D canvas 画的，没有渲染档位可调
        webgl = false,
        keywords = listOf(
            "细胞", "细胞分裂", "有丝分裂", "减数分裂", "染色体", "染色单体",
            "DNA", "配子", "交叉互换", "动物细胞", "植物细胞",
        ),
        managedId = ManagedToolIds.BIOLOGY_CELL_DIVISION,
    ),
    DiagramEntry(
        id = "cell-3d",
        title = "细胞三维结构",
        summary = "三维剖视动物细胞、植物细胞与细菌，逐层拆解细胞核、线粒体、叶绿体、内质网与高尔基体",
        glyph = "胞",
        tag = "必修一",
        contentPath = "content/biology/cell/index.html",
        keywords = listOf(
            "细胞", "细胞结构", "细胞器", "细胞核", "线粒体", "叶绿体", "内质网",
            "高尔基体", "核糖体", "液泡", "溶酶体", "动物细胞", "植物细胞", "细菌", "原核", "真核",
        ),
        managedId = ManagedToolIds.BIOLOGY_CELL_3D,
    ),
    DiagramEntry(
        id = "atp",
        title = "细胞的能量货币",
        summary = "光反应与卡尔文循环、糖酵解、三羧酸循环和氧化磷酸化中的物质与能量转化",
        glyph = "能",
        tag = "必修一",
        contentPath = "content/biology/atp/index.html",
        keywords = listOf(
            "ATP", "能量", "光合作用", "光反应", "暗反应", "卡尔文循环", "细胞呼吸",
            "糖酵解", "三羧酸循环", "氧化磷酸化", "ATP 合成酶", "类囊体", "线粒体",
        ),
        managedId = ManagedToolIds.BIOLOGY_ATP,
    ),
    DiagramEntry(
        id = "dna",
        title = "DNA 与基因表达",
        summary = "DNA 双螺旋结构、半保留复制、转录与翻译，以及基因突变对多肽链的影响",
        glyph = "链",
        tag = "必修二",
        contentPath = "content/biology/dna/index.html",
        keywords = listOf(
            "DNA", "双螺旋", "基因", "基因表达", "中心法则", "复制", "转录", "翻译",
            "RNA", "密码子", "核糖体", "氨基酸", "基因突变", "多肽",
        ),
        managedId = ManagedToolIds.BIOLOGY_DNA,
    ),
    DiagramEntry(
        id = "stem",
        title = "细胞的分化",
        summary = "分子杂交证明 DNA 相同、mRNA 不同；胡萝卜组织培养、体细胞核移植与干细胞命运",
        glyph = "分",
        tag = "必修一",
        contentPath = "content/biology/stem/index.html",
        keywords = listOf(
            "细胞分化", "分化", "基因的选择性表达", "管家基因", "分子杂交", "DNA 探针",
            "mRNA", "细胞的全能性", "脱分化", "愈伤组织", "再分化", "组织培养",
            "体细胞核移植", "克隆羊", "多莉", "干细胞", "胚胎干细胞", "成体干细胞",
            "iPS", "诱导多能干细胞", "沃丁顿",
        ),
        managedId = ManagedToolIds.BIOLOGY_STEM,
    ),
    DiagramEntry(
        id = "stomach",
        title = "胃的结构与功能",
        summary = "胃壁分层与胃腺、胃液分泌、蠕动排空，以及胃在消化与防御中的作用",
        glyph = "胃",
        tag = "拓展",
        contentPath = "content/biology/stomach/index.html",
        keywords = listOf(
            "胃", "胃壁", "黏膜", "胃腺", "胃液", "盐酸", "胃蛋白酶", "内因子",
            "蠕动", "排空", "食糜", "幽门", "贲门", "消化", "吸收", "胃酸",
        ),
        managedId = ManagedToolIds.BIOLOGY_STOMACH,
    ),
)

private const val PARENT_ID = "biology.diagram"

@Composable
fun BiologyDiagramScreen(onBack: () -> Unit) {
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
        mergeDiagrams(BIOLOGY_DIAGRAMS, cloudDiagrams, PARENT_ID)
    }
    val opened = entries.firstOrNull { it.id == openedId }

    // 打开某张图时上报一次：后台按 managedId 统计每张图的打开次数。
    // 父工具 biology.diagram 的 tool_open 只说明「进了示意图列表」，看不到具体是哪张图。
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
            title = "生物 · 交互示意图",
            subtitle = "共 ${entries.size} 张交互图",
            accent = Color(0xFF2E7D32),
            entries = entries,
            searchHint = "搜索示意图，如「细胞」「分裂」",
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
            pageBackground = if (dark) Color(0xFF07090A) else Color(0xFFF6F4EF),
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
