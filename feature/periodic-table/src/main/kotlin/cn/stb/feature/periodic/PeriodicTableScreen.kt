package cn.stb.feature.periodic

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import cn.stb.core.data.AssetReader
import cn.stb.core.data.ChemistryRepository
import cn.stb.core.designsystem.Spacing
import cn.stb.core.model.SubjectId
import cn.stb.core.model.ToolIcon
import cn.stb.core.model.ToolId
import cn.stb.core.model.ToolSpec
import cn.stb.core.model.containsElement
import cn.stb.core.registry.ToolEntry
import cn.stb.core.registry.ToolHost
import cn.stb.core.registry.ToolProvider

class PeriodicTableToolProvider : ToolProvider {
    override val spec = ToolSpec(
        id = ToolId("chemistry.periodic"),
        subjectId = SubjectId("chemistry"),
        title = "元素周期表",
        summary = "118 种元素 · 元素档案与常见方程式",
        glyph = "表",
        icon = ToolIcon.ATOM,
        keywords = listOf("化学", "元素", "元素周期表", "周期表", "原子", "原子序数", "相对原子质量"),
    )

    @Composable
    override fun Content(host: ToolHost) {
        PeriodicTableScreen(
            onBack = host::close,
            onOpenEquations = { symbol ->
                host.openTool(ToolId("chemistry.equation"), ToolEntry.of("element" to symbol))
            },
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PeriodicTableScreen(
    onBack: () -> Unit,
    onOpenEquations: (String) -> Unit,
) {
    val context = LocalContext.current
    val repository = remember { ElementRepository(AssetReader(context)) }
    val elements = remember { repository.elements() }
    val equationRepository = remember { ChemistryRepository(AssetReader(context)) }

    // 只存原子序数：屏幕旋转或进程重建后，重新按 z 找到元素，不用把整个数据类塞进 Bundle
    var selectedZ by rememberSaveable { mutableStateOf<Int?>(null) }
    var legendCategory by rememberSaveable { mutableStateOf<String?>(null) }
    val selected = selectedZ?.let { z -> elements.firstOrNull { it.z == z } }

    // 滚动位置放在这一层：进元素档案再返回时，周期表不会跳回左上角
    val tableHorizontalScroll = rememberScrollState()
    val tableVerticalScroll = rememberScrollState()

    val relatedEquations = remember(selected?.symbol) {
        selected?.let { element ->
            equationRepository.equations().filter { it.containsElement(element.symbol) }
        }.orEmpty()
    }

    if (selected != null) {
        val element = selected
        // 系统返回键先退回周期表，而不是直接关掉整个工具
        BackHandler { selectedZ = null }
        ElementDetailScreen(
            element = element,
            relatedEquations = relatedEquations,
            onBack = { selectedZ = null },
            onOpenEquations = { onOpenEquations(element.symbol) },
        )
        return
    }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text("元素周期表")
                        Text(
                            text = "118 种元素 · 点按查看元素档案",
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
        Column(modifier = Modifier.fillMaxSize().padding(padding)) {
            PeriodicTable(
                elements = elements,
                onSelect = { selectedZ = it.z },
                modifier = Modifier.weight(1f),
                highlightedCategory = legendCategory,
                horizontalScroll = tableHorizontalScroll,
                verticalScroll = tableVerticalScroll,
            )
            CategoryLegend(
                selectedCategory = legendCategory,
                onSelectCategory = { legendCategory = it },
                modifier = Modifier.padding(horizontal = Spacing.Lg, vertical = Spacing.Sm),
            )
        }
    }
}
