package cn.stb.feature.biology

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

class BiologyDiagramToolProvider : ToolProvider {
    override val spec = ToolSpec(
        id = ToolId("biology.diagram"),
        subjectId = SubjectId("biology"),
        title = "交互示意图",
        summary = "细胞分裂等交互动画",
        glyph = "图",
        icon = ToolIcon.MICROSCOPE,
        keywords = listOf("生物", "细胞", "细胞分裂", "有丝分裂", "减数分裂", "染色体", "示意图"),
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
        keywords = listOf(
            "细胞", "细胞分裂", "有丝分裂", "减数分裂", "染色体", "染色单体",
            "DNA", "配子", "交叉互换", "动物细胞", "植物细胞",
        ),
        managedId = ManagedToolIds.BIOLOGY_CELL_DIVISION,
    ),
)

private const val PARENT_ID = "biology.diagram"

@Composable
fun BiologyDiagramScreen(onBack: () -> Unit) {
    var openedId by rememberSaveable { mutableStateOf<String?>(null) }
    // 停用状态来自云端快照（含离线缓存）；这里只做展示，不额外发请求
    val cloud by AppGraph.cloud.snapshot.collectAsState()
    // 云端追加的示意图；内容更新落地后 StateFlow 变化，列表自动刷新
    val cloudDiagrams by AppGraph.content.diagrams.collectAsState()
    val entries = remember(cloudDiagrams) {
        mergeDiagrams(BIOLOGY_DIAGRAMS, cloudDiagrams, PARENT_ID)
    }
    val opened = entries.firstOrNull { it.id == openedId }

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
            pageBackground = Color(0xFFEEF2F7),
            onBack = { openedId = null },
        )
    }
}
