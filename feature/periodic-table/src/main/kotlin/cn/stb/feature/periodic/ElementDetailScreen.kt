package cn.stb.feature.periodic

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.BaselineShift
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import cn.stb.core.model.ChemEquation

/** 化学的学科色，和方程式工具保持一致。 */
private val PeriodicAccent = Color(0xFF6B4A8F)

private val ELEMENT_SYMBOL = Regex("[A-Z][a-z]?")

/**
 * 元素档案：物理性质、化学性质，以及含该元素的常见方程式。
 *
 * 方程式只取前几条做预览，看全部要跳到方程式工具——那边有完整排版和配平结果，
 * 这里再复制一套列表既占地方，也容易和方程式库的筛选结果对不上。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ElementDetailScreen(
    element: ChemElement,
    relatedEquations: List<ChemEquation>,
    onBack: () -> Unit,
    onOpenEquations: () -> Unit,
) {
    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text("元素档案")
                        Text(
                            text = "${element.zh} · ${element.symbol} · ${element.z} 号元素",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "返回周期表")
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
            Column(
                modifier = Modifier
                    .widthIn(max = 1080.dp)
                    .fillMaxHeight()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 20.dp, vertical = 12.dp),
            ) {
                ElementHero(element)
                Spacer(Modifier.height(16.dp))

                BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
                    if (maxWidth >= 840.dp) {
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(16.dp),
                            verticalAlignment = Alignment.Top,
                        ) {
                            Column(
                                modifier = Modifier.weight(1f),
                                verticalArrangement = Arrangement.spacedBy(16.dp),
                            ) {
                                BasicSection(element)
                                PhysicalSection(element)
                            }
                            Column(
                                modifier = Modifier.weight(1.1f),
                                verticalArrangement = Arrangement.spacedBy(16.dp),
                            ) {
                                ChemistrySection(element)
                                EquationSection(relatedEquations, onOpenEquations)
                            }
                        }
                    } else {
                        Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
                            BasicSection(element)
                            PhysicalSection(element)
                            ChemistrySection(element)
                            EquationSection(relatedEquations, onOpenEquations)
                        }
                    }
                }

                Spacer(Modifier.height(20.dp))
                Text(
                    text = "物理数据为常见参考值；超重元素的化学性质多为理论预测，仅供了解。",
                    fontSize = 10.sp,
                    lineHeight = 14.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.75f),
                )
                Spacer(Modifier.height(20.dp))
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ElementHero(element: ChemElement) {
    Surface(
        shape = RoundedCornerShape(20.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(
                modifier = Modifier
                    .size(108.dp)
                    .clip(RoundedCornerShape(18.dp))
                    .background(categoryColor(element.cat)),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center,
            ) {
                Text(
                    text = element.z.toString(),
                    fontSize = 11.sp,
                    color = Color(0xFF5A4A3A),
                    lineHeight = 13.sp,
                )
                Text(
                    text = element.symbol,
                    fontSize = 40.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = Color(0xFF2B2B26),
                    lineHeight = 44.sp,
                )
                Text(
                    text = element.zh,
                    fontSize = 14.sp,
                    color = Color(0xFF4A4238),
                    lineHeight = 17.sp,
                )
            }
            Spacer(Modifier.width(18.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "${element.zh}（${element.symbol}）",
                    style = MaterialTheme.typography.headlineSmall,
                )
                Spacer(Modifier.height(3.dp))
                Text(
                    text = "${element.en} · 相对原子质量 ${element.mass}",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(10.dp))
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    InfoBadge(categoryLabel(element.cat), highlight = true)
                    element.period?.let { InfoBadge("第 $it 周期") }
                    element.group?.let { InfoBadge(groupLabel(it)) }
                    if (element.phase.isNotBlank()) InfoBadge("常温${element.phase}")
                }
            }
        }
    }
}

@Composable
private fun InfoBadge(text: String, highlight: Boolean = false) {
    Surface(
        shape = RoundedCornerShape(7.dp),
        color = if (highlight) {
            PeriodicAccent.copy(alpha = 0.12f)
        } else {
            MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f)
        },
    ) {
        Text(
            text = text,
            fontSize = 11.sp,
            lineHeight = 14.sp,
            color = if (highlight) PeriodicAccent else MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
        )
    }
}

@Composable
private fun BasicSection(element: ChemElement) {
    DetailSection(title = "基本资料") {
        element.period?.let { PropertyRow("周期", "第 $it 周期") }
        element.group?.let { PropertyRow("族", groupLabel(it)) }
        PropertyRow("分类", categoryLabel(element.cat))
        PropertyRow("相对原子质量", element.mass)
        if (element.config.isNotBlank()) {
            PropertyRow("核外电子排布", element.config)
        }
    }
}

@Composable
private fun PhysicalSection(element: ChemElement) {
    DetailSection(title = "物理性质") {
        PropertyRow("常温物态", element.phase.ifBlank { "—" })
        if (element.appearance.isNotBlank()) PropertyRow("外观", element.appearance)
        element.melt?.let { PropertyRow("熔点", "$it ℃") }
        element.boil?.let { PropertyRow("沸点", "$it ℃") }
        element.density?.let { PropertyRow("密度", "$it g/cm³") }
        element.electronegativity?.let { PropertyRow("电负性", it.toString()) }
        element.radius?.let { PropertyRow("原子半径", "$it pm") }
        element.ionization?.let { PropertyRow("第一电离能", "$it kJ/mol") }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ChemistrySection(element: ChemElement) {
    val valences = valencesOf(element)
    DetailSection(title = "化学性质") {
        Row(verticalAlignment = Alignment.Top) {
            Text(
                text = "常见化合价",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.width(96.dp).padding(top = 3.dp),
            )
            if (valences.isEmpty()) {
                Text(
                    text = "暂无可靠数据",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            } else {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                    modifier = Modifier.weight(1f),
                ) {
                    valences.forEach { valence -> ValenceChip(valence) }
                }
            }
        }
        Spacer(Modifier.height(10.dp))
        Text(
            text = natureOf(element),
            style = MaterialTheme.typography.bodyMedium,
            lineHeight = 21.sp,
        )
        if (element.compounds.isNotBlank()) {
            Spacer(Modifier.height(10.dp))
            PropertyRow("重要化合物", element.compounds)
        }
    }
}

@Composable
private fun ValenceChip(value: String) {
    Surface(
        shape = RoundedCornerShape(7.dp),
        color = PeriodicAccent.copy(alpha = 0.10f),
    ) {
        Text(
            text = value,
            fontSize = 12.sp,
            fontWeight = FontWeight.Medium,
            color = PeriodicAccent,
            modifier = Modifier.padding(horizontal = 9.dp, vertical = 3.dp),
        )
    }
}

@Composable
private fun EquationSection(
    equations: List<ChemEquation>,
    onOpenEquations: () -> Unit,
) {
    DetailSection(title = "常见方程式") {
        if (equations.isEmpty()) {
            Text(
                text = "方程式库里暂时没有含该元素的反应。",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            return@DetailSection
        }

        Text(
            text = "方程式库共收录 ${equations.size} 条含该元素的反应，下面是前 ${minOf(4, equations.size)} 条。",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(8.dp))
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            equations.take(4).forEach { equation ->
                EquationPreview(eq = equation, onClick = onOpenEquations)
            }
        }
        Spacer(Modifier.height(6.dp))
        TextButton(onClick = onOpenEquations) {
            Text(
                text = if (equations.size > 4) {
                    "在方程式中查看全部 ${equations.size} 条 →"
                } else {
                    "在方程式中打开 →"
                },
                fontSize = 12.sp,
            )
        }
    }
}

@Composable
private fun EquationPreview(eq: ChemEquation, onClick: () -> Unit) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f),
    ) {
        Column(modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 9.dp)) {
            val meta = buildString {
                append(eq.type)
                if (eq.condition.isNotBlank()) append(" · ").append(eq.condition)
            }
            if (meta.isNotBlank()) {
                Text(
                    text = meta,
                    fontSize = 10.sp,
                    lineHeight = 13.sp,
                    color = PeriodicAccent,
                )
                Spacer(Modifier.height(3.dp))
            }
            Text(
                text = equationText(eq),
                style = MaterialTheme.typography.bodyLarge.copy(fontFamily = FontFamily.Serif),
                lineHeight = 24.sp,
            )
            if (eq.note.isNotBlank()) {
                Spacer(Modifier.height(3.dp))
                Text(
                    text = eq.note,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@Composable
private fun DetailSection(title: String, content: @Composable () -> Unit) {
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
    ) {
        Column(modifier = Modifier.fillMaxWidth().padding(16.dp)) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleSmall,
                color = PeriodicAccent,
            )
            Spacer(Modifier.height(10.dp))
            content()
        }
    }
}

@Composable
private fun PropertyRow(label: String, value: String) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(vertical = 3.dp),
        verticalAlignment = Alignment.Top,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.width(96.dp),
        )
        Text(
            text = value,
            style = MaterialTheme.typography.bodyMedium,
            modifier = Modifier.weight(1f),
        )
    }
}

/* ------------------------------------------------------------------
 * 方程式预览排版：数字沉到右下角，末尾电荷抬到右上角
 * ---------------------------------------------------------------- */

private fun equationText(eq: ChemEquation): AnnotatedString = buildAnnotatedString {
    eq.reactants.forEachIndexed { index, formula ->
        if (index > 0) append(" + ")
        appendFormula(formula)
    }
    withStyle(SpanStyle(color = PeriodicAccent)) {
        append("  ${eq.arrow}  ")
    }
    eq.products.forEachIndexed { index, formula ->
        if (index > 0) append(" + ")
        appendFormula(formula)
    }
}

/**
 * 按课本习惯排一个化学式。
 *
 * 末尾带 +/- 时，符号前的数字按电荷处理：Fe3+ → Fe³⁺、SO42- → SO₄²⁻；
 * 电荷数字只有一位、且去掉它正好剩一个元素符号时，这一位就是电荷数（Fe3+），
 * 否则数字仍属于下标（NH4+、MnO4-）。
 */
private fun AnnotatedString.Builder.appendFormula(raw: String) {
    var index = 0
    while (index < raw.length && raw[index].isDigit()) index++
    if (index > 0) append(raw.substring(0, index))

    val body = raw.substring(index)
    if (body.isEmpty()) return

    val hasSign = body.last() == '+' || body.last() == '-'
    val sign = if (hasSign) body.last() else null
    val core = if (hasSign) body.dropLast(1) else body

    val lastNonDigit = core.indexOfLast { !it.isDigit() }
    val tailDigits = core.substring(lastNonDigit + 1)
    val (formula, chargeDigits) = if (!hasSign) {
        core to ""
    } else {
        when {
            tailDigits.isEmpty() -> core to ""
            tailDigits.length >= 2 -> core.dropLast(1) to tailDigits.takeLast(1)
            ELEMENT_SYMBOL.matches(core.dropLast(1)) -> core.dropLast(1) to tailDigits
            else -> core to ""
        }
    }

    formula.forEach { char ->
        if (char.isDigit()) {
            withStyle(SpanStyle(fontSize = 0.72.em, baselineShift = BaselineShift.Subscript)) {
                append(char)
            }
        } else {
            append(char)
        }
    }
    if (sign != null) {
        withStyle(SpanStyle(fontSize = 0.72.em, baselineShift = BaselineShift.Superscript)) {
            append(chargeDigits)
            append(sign)
        }
    }
}
