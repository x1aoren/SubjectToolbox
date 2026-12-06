package cn.stb.feature.chemistry

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalMinimumInteractiveComponentSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.AlignmentLine
import androidx.compose.ui.layout.FirstBaseline
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.OffsetMapping
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.input.TransformedText
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.BaselineShift
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import cn.stb.core.data.AssetReader
import cn.stb.core.data.ChemistryRepository
import cn.stb.core.designsystem.SearchField
import cn.stb.core.model.ChemEquation
import cn.stb.core.model.SubjectId
import cn.stb.core.model.ToolIcon
import cn.stb.core.model.ToolId
import cn.stb.core.model.ToolSpec
import cn.stb.core.model.containsElement
import cn.stb.core.registry.ToolHost
import cn.stb.core.registry.ToolProvider
import kotlin.math.abs

class ChemistryToolProvider : ToolProvider {
    override val spec = ToolSpec(
        id = ToolId("chemistry.equation"),
        subjectId = SubjectId("chemistry"),
        title = "化学方程式",
        summary = "536 条方程式 · 检索 · 配平（含离子）",
        glyph = "式",
        icon = ToolIcon.ATOM,
        keywords = listOf("化学", "方程式", "配平", "离子", "反应", "氧化"),
    )

    @Composable
    override fun Content(host: ToolHost) {
        ChemistryScreen(onBack = host::close, initialElement = host.entry["element"])
    }
}

private val ChemAccent = Color(0xFF6B4A8F)

/**
 * 导航参数里的元素符号只做形状校验（1～2 个字母、首字母大写）。
 *
 * 参数来自别的工具，不能直接当查询条件信任；形状不对就当作没带参数，
 * 免得搜索框里冒出一段莫名其妙的文字。
 */
private fun elementEntry(raw: String?): String {
    val text = raw?.trim().orEmpty()
    if (text.length !in 1..2 || !text[0].isUpperCase()) return ""
    return text.takeIf { value -> value.all(Char::isLetter) } ?: ""
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ChemistryScreen(onBack: () -> Unit, initialElement: String? = null) {
    val context = LocalContext.current
    val repository = remember { ChemistryRepository(AssetReader(context)) }
    val all = remember { repository.equations() }
    val types = remember { repository.types() }

    var tab by rememberSaveable { mutableStateOf(0) }
    var query by rememberSaveable { mutableStateOf("") }
    var type by rememberSaveable { mutableStateOf("全部") }
    // 从元素周期表跳进来时带一个元素过滤；用户清掉后不再自动恢复
    var elementFilter by rememberSaveable { mutableStateOf(elementEntry(initialElement)) }

    val filtered = remember(query, type, elementFilter) {
        val tokens = searchTokens(query)
        all.filter { eq ->
            (type == "全部" || eq.type == type) &&
                (elementFilter.isEmpty() || eq.containsElement(elementFilter)) &&
                tokens.all { token -> eq.matchesToken(token) }
        }
    }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text("化学方程式")
                        Text(
                            text = when {
                                tab == 1 -> "分子与离子方程式配平"
                                elementFilter.isEmpty() -> "${all.size} 条 · 分子与离子方程式配平"
                                else -> "含 $elementFilter 的方程式 · ${filtered.size} 条"
                            },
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
        Box(
            modifier = Modifier.fillMaxSize().padding(padding),
            contentAlignment = Alignment.TopCenter,
        ) {
            Column(modifier = Modifier.widthIn(max = 1040.dp).fillMaxHeight()) {
            TabRow(
                selectedTabIndex = tab,
                modifier = Modifier.widthIn(max = 520.dp),
                containerColor = MaterialTheme.colorScheme.background,
                contentColor = ChemAccent,
            ) {
                Tab(selected = tab == 0, onClick = { tab = 0 }, text = { Text("方程式库") })
                Tab(selected = tab == 1, onClick = { tab = 1 }, text = { Text("配平器") })
            }

            when (tab) {
                0 -> LibraryTab(
                    query = query,
                    onQueryChange = { query = it },
                    type = type,
                    onTypeChange = { type = it },
                    types = types,
                    equations = filtered,
                    element = elementFilter,
                    onClearElement = { elementFilter = "" },
                )
                else -> BalancerTab()
            }
            }
        }
    }
}

@Composable
private fun LibraryTab(
    query: String,
    onQueryChange: (String) -> Unit,
    type: String,
    onTypeChange: (String) -> Unit,
    types: List<String>,
    equations: List<ChemEquation>,
    element: String,
    onClearElement: () -> Unit,
) {
    Column(modifier = Modifier.fillMaxSize()) {
        Column(modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp)) {
            SearchField(
                value = query,
                onValueChange = onQueryChange,
                placeholder = "搜 Fe、H2O、点燃，空格分开多个关键词",
                modifier = Modifier.fillMaxWidth(),
                showClearButton = true,
                dense = true,
            )
            if (element.isNotEmpty()) {
                Spacer(Modifier.height(6.dp))
                ElementFilterBanner(element = element, count = equations.size, onClear = onClearElement)
            }
            Spacer(Modifier.height(6.dp))
            CompositionLocalProvider(LocalMinimumInteractiveComponentSize provides 0.dp) {
                LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    items(listOf("全部") + types) { t ->
                        FilterChip(
                            selected = t == type,
                            onClick = { onTypeChange(t) },
                            modifier = Modifier.height(28.dp),
                            label = { Text(t, fontSize = 11.sp) },
                        )
                    }
                }
            }
        }

        if (equations.isEmpty()) {
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text(
                    text = if (element.isEmpty()) {
                        "没有匹配的方程式"
                    } else {
                        "方程式库里没有含 $element 的反应，换个元素或清除筛选试试"
                    },
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        } else {
            LazyColumn(
                contentPadding = PaddingValues(horizontal = 20.dp, vertical = 2.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                items(equations, key = { it.reactantText + "->" + it.productText + it.condition }) { eq ->
                    EquationCard(eq)
                }
                item { Spacer(Modifier.height(20.dp)) }
            }
        }
    }
}

/** 从元素档案跳进来时的元素筛选条：说明当前只看哪一类反应，并允许就地取消。 */
@Composable
private fun ElementFilterBanner(element: String, count: Int, onClear: () -> Unit) {
    Surface(
        shape = RoundedCornerShape(10.dp),
        color = ChemAccent.copy(alpha = 0.10f),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(start = 12.dp, end = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = "只看含 $element 的方程式",
                style = MaterialTheme.typography.labelMedium,
                color = ChemAccent,
            )
            Spacer(Modifier.width(8.dp))
            Text(
                text = "$count 条",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.weight(1f))
            CompositionLocalProvider(LocalMinimumInteractiveComponentSize provides 0.dp) {
                TextButton(
                    onClick = onClear,
                    modifier = Modifier.height(28.dp),
                    contentPadding = PaddingValues(horizontal = 10.dp),
                ) { Text("清除", fontSize = 12.sp) }
            }
        }
    }
}

@Composable
private fun EquationCard(eq: ChemEquation) {
    val balanced = remember(eq) {
        Balancer.balance(eq.reactantText + " -> " + eq.productText)
    }
    val coefficients = (balanced as? BalanceResult.Success)?.coefficients

    Surface(
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
    ) {
        Column(modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 12.dp)) {
            Text(
                text = eq.type,
                style = MaterialTheme.typography.labelMedium,
                color = ChemAccent,
            )
            Spacer(Modifier.height(6.dp))
            EquationLine(eq, coefficients)
            if (eq.note.isNotBlank()) {
                Spacer(Modifier.height(6.dp))
                Text(
                    text = eq.note,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    lineHeight = 19.sp,
                )
            }
        }
    }
}

/** 方程式按项排进 FlowRow，过长时整段换行，各项仍按文字基线对齐。 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun EquationLine(eq: ChemEquation, coefficients: List<Int>?) {
    val style = MaterialTheme.typography.titleMedium.copy(fontFamily = FontFamily.Serif)
    val muted = MaterialTheme.colorScheme.onSurfaceVariant

    @Composable
    fun term(index: Int, formula: String, terminalModifier: Modifier) {
        val coefficient = coefficients?.getOrNull(index) ?: 1
        Text(
            text = buildAnnotatedString {
                if (coefficient != 1) append(coefficient.toString())
                append(subscripted(formula))
            },
            style = style,
            color = MaterialTheme.colorScheme.onSurface,
            modifier = terminalModifier,
        )
    }

    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        eq.reactants.forEachIndexed { index, formula ->
            if (index > 0) {
                Text("+", style = style, color = muted, modifier = Modifier.alignByBaseline())
            }
            term(index, formula, Modifier.alignByBaseline())
        }
        ArrowWithCondition(
            condition = eq.condition,
            symbol = eq.arrow,
            modifier = Modifier.alignByBaseline(),
        )
        eq.products.forEachIndexed { index, formula ->
            if (index > 0) {
                Text("+", style = style, color = muted, modifier = Modifier.alignByBaseline())
            }
            term(eq.reactants.size + index, formula, Modifier.alignByBaseline())
        }
    }
}

/**
 * 箭头（等号、可逆号）与上方的反应条件。
 *
 * 条件换行会改变整块高度，所以不能用 Column 直接叠——那样箭头会被压到基线以下。
 * 这里自行测量两块文字，把箭头的基线报给 FlowRow，两侧化学式才能和箭头对齐。
 */
@Composable
private fun ArrowWithCondition(
    condition: String,
    symbol: String,
    modifier: Modifier = Modifier,
) {
    val arrowStyle = MaterialTheme.typography.titleMedium.copy(
        fontFamily = FontFamily.Serif,
        fontWeight = FontWeight.Medium,
    )
    if (condition.isBlank()) {
        Text(text = symbol, style = arrowStyle, color = ChemAccent, modifier = modifier)
        return
    }

    val conditionStyle = MaterialTheme.typography.labelSmall.copy(
        fontSize = 10.sp,
        lineHeight = 13.sp,
    )

    Layout(
        modifier = modifier,
        content = {
            Text(
                text = condition,
                style = conditionStyle,
                color = ChemAccent,
                textAlign = TextAlign.Center,
            )
            Text(text = symbol, style = arrowStyle, color = ChemAccent)
        },
    ) { measurables, constraints ->
        val loose = constraints.copy(minWidth = 0, minHeight = 0)
        val conditionPlaceable = measurables[0].measure(loose)
        val arrowPlaceable = measurables[1].measure(loose)
        val gap = 1.dp.roundToPx()
        val width = maxOf(conditionPlaceable.width, arrowPlaceable.width)
        val height = conditionPlaceable.height + gap + arrowPlaceable.height
        val arrowBaseline = arrowPlaceable[FirstBaseline]
            .takeIf { it != AlignmentLine.Unspecified }
            ?: arrowPlaceable.height

        layout(
            width = width,
            height = height,
            alignmentLines = mapOf(FirstBaseline to conditionPlaceable.height + gap + arrowBaseline),
        ) {
            conditionPlaceable.place((width - conditionPlaceable.width) / 2, 0)
            arrowPlaceable.place((width - arrowPlaceable.width) / 2, conditionPlaceable.height + gap)
        }
    }
}

@Composable
private fun BalancerTab() {
    var input by rememberSaveable(stateSaver = TextFieldValue.Saver) {
        mutableStateOf(TextFieldValue(DEFAULT_EQUATION, TextRange(DEFAULT_EQUATION.length)))
    }
    var result by remember { mutableStateOf<BalanceResult?>(null) }
    val clipboard = LocalClipboardManager.current
    // 输入框按课本排版：数字沉到右下角、电荷抬到右上角。排版与配平器共用同一套拆分规则
    val scriptSize = MaterialTheme.typography.bodyLarge.fontSize * 0.72f
    val transformation = remember(scriptSize) { ChemVisualTransformation(scriptSize) }

    fun applyEdit(edit: ChemEdit.Edit) {
        input = edit.toTextFieldValue().truncateTo(MAX_EQUATION_LENGTH)
        result = null
    }

    Column(
        modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(20.dp),
    ) {
        OutlinedTextField(
            value = input,
            onValueChange = {
                input = it.normalizeSigns().truncateTo(MAX_EQUATION_LENGTH)
                result = null
            },
            modifier = Modifier.fillMaxWidth(),
            label = { Text("输入方程式，用 -> 或 → 分隔两侧") },
            placeholder = { Text("如：Fe3+ + 3OH- -> Fe(OH)3") },
            textStyle = MaterialTheme.typography.bodyLarge.copy(fontFamily = FontFamily.Monospace),
            visualTransformation = transformation,
            minLines = 2,
            shape = RoundedCornerShape(14.dp),
            supportingText = {
                Text(
                    "电荷点虚线框里的 2-、+、2+ 等键；元素、系数和下标数字直接用系统键盘打",
                    fontSize = 11.sp,
                )
            },
        )
        Spacer(Modifier.height(6.dp))
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Button(onClick = {
                val r = Balancer.balance(input.text)
                result = r
                // 配平成功后把输入规范化：统一箭头、补齐两侧空格、去掉多余空白
                if (r is BalanceResult.Success) {
                    val neat = plainBalanced(r, unicodeSubscripts = false)
                    input = TextFieldValue(neat, TextRange(neat.length))
                }
            }) { Text("配平") }
            ChemistryKeypad(
                onText = { token, spaced ->
                    applyEdit(ChemEdit.insert(input.text, input.selection, token, spaced))
                },
                modifier = Modifier.weight(1f, fill = false).widthIn(max = 440.dp),
            )
        }

        Spacer(Modifier.height(10.dp))
        CompositionLocalProvider(LocalMinimumInteractiveComponentSize provides 0.dp) {
            LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                items(BALANCE_SAMPLES) { sample ->
                    FilterChip(
                        selected = input.text == sample.text,
                        onClick = {
                            input = TextFieldValue(sample.text, TextRange(sample.text.length))
                            result = null
                        },
                        modifier = Modifier.height(28.dp),
                        label = { Text(sample.label, fontSize = 11.sp) },
                    )
                }
            }
        }

        Spacer(Modifier.height(20.dp))

        when (val r = result) {
            null -> Text(
                text = "按元素守恒列线性方程组，高斯消元求零空间，再取最小正整数解；带电荷的物种还会多解一行电荷守恒。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            is BalanceResult.Failure -> Surface(
                shape = RoundedCornerShape(14.dp),
                color = MaterialTheme.colorScheme.errorContainer,
            ) {
                Text(
                    text = r.message,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onErrorContainer,
                    modifier = Modifier.padding(16.dp),
                )
            }

            is BalanceResult.Success -> Surface(
                shape = RoundedCornerShape(16.dp),
                color = MaterialTheme.colorScheme.surface,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
            ) {
                Column(Modifier.fillMaxWidth().padding(18.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            "配平结果",
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        if (r.ionic) {
                            Spacer(Modifier.width(8.dp))
                            Text(
                                "离子方程式",
                                style = MaterialTheme.typography.labelSmall,
                                color = ChemAccent,
                            )
                        }
                        Spacer(Modifier.weight(1f))
                        OutlinedButton(
                            onClick = {
                                clipboard.setText(AnnotatedString(plainBalanced(r, unicodeSubscripts = true)))
                            },
                        ) { Text("复制结果", fontSize = 12.sp) }
                    }
                    Spacer(Modifier.height(12.dp))
                    // 逐项排版：系数与化学式绑定成一个块，空格与换行交给 FlowRow 自动处理
                    EquationFlow(r)
                    Spacer(Modifier.height(12.dp))
                    Text(
                        text = "系数：" + r.coefficients.joinToString(" : "),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    if (r.ionic) {
                        val left = sideCharge(r, 0, r.reactants.size)
                        val right = sideCharge(r, r.reactants.size, r.coefficients.size)
                        Text(
                            text = "电荷：左边 ${signedCharge(left)}，右边 ${signedCharge(right)}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }

        Spacer(Modifier.height(28.dp))
        Text(
            text = "电荷用键盘上带虚线框的那几个键：按一下就把电荷插到光标处、显示在右上角，要改就删掉重按。" +
                "两边都出现的离子属于旁观离子，留着会让方程组出现多组解，删掉后再配平。",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.75f),
        )
    }
}

/** 示例横排：分子方程式与离子方程式各给几个。 */
private data class BalanceSample(val label: String, val text: String)

private val BALANCE_SAMPLES = listOf(
    BalanceSample("H₂ + O₂", "H2 + O2 -> H2O"),
    BalanceSample("Fe + O₂", "Fe + O2 -> Fe3O4"),
    BalanceSample("Fe³⁺ + OH⁻", "Fe3+ + 3OH- -> Fe(OH)3"),
    BalanceSample("Ba²⁺ + SO₄²⁻", "Ba2+ + SO42- -> BaSO4↓"),
    BalanceSample("MnO₄⁻ + Fe²⁺", "MnO4- + Fe2+ + H+ -> Mn2+ + Fe3+ + H2O"),
    BalanceSample("Cl₂ + OH⁻", "Cl2 + OH- -> Cl- + ClO- + H2O"),
)

private const val DEFAULT_EQUATION = "Fe + O2 -> Fe3O4"

/** 配平器的输入上限：一条式子几十个字符，几百字足够，再长基本是整段课件误粘。 */
private const val MAX_EQUATION_LENGTH = 300

/**
 * 粘贴几十万字的长文本时截断到 [max]。
 *
 * 不截的话，文本排版会算出超出 Compose 约束上限的高度直接崩；
 * 输入框状态跟着 Activity 存进 Bundle，还会超过 Binder 的传输上限。
 */
private fun TextFieldValue.truncateTo(max: Int): TextFieldValue {
    if (text.length <= max) return this
    val kept = text.take(max)
    return TextFieldValue(kept, TextRange(selection.start.coerceIn(0, kept.length)))
}

/**
 * 中文输入法经常把 + − 打成全角的 ＋ － 或数学减号 −；统一换成 ASCII 的 + -。
 *
 * 一个字符换一个字符，光标位置不受影响。不换的话屏幕上认不出这是电荷，
 * 只有配平器在内部规范化时才认得，看到的和算出来的就对不上了。
 */
private fun TextFieldValue.normalizeSigns(): TextFieldValue {
    if (text.none { it == '＋' || it == '－' || it == '−' }) return this
    val replaced = buildString {
        text.forEach { c ->
            append(
                when (c) {
                    '＋' -> '+'
                    '－', '−' -> '-'
                    else -> c
                }
            )
        }
    }
    return TextFieldValue(replaced, selection, composition)
}

/** 单侧的总电荷（系数乘净电荷）。 */
private fun sideCharge(result: BalanceResult.Success, from: Int, until: Int): Int =
    (from until until).sumOf { index ->
        (result.charges.getOrNull(index) ?: 0) * result.coefficients[index]
    }

private fun signedCharge(value: Int): String = if (value > 0) "+$value" else value.toString()

/** 把配平结果排成会自动换行的方程式，+ 与 → 两侧的空格由布局统一处理。 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun EquationFlow(result: BalanceResult.Success) {
    val style = MaterialTheme.typography.titleLarge.copy(fontFamily = FontFamily.Serif)

    @Composable
    fun term(index: Int, formula: String) {
        val coefficient = result.coefficients.getOrNull(index) ?: 1
        Text(
            text = buildAnnotatedString {
                if (coefficient != 1) append(coefficient.toString())
                append(subscripted(formula))
                appendCharge(result.charges.getOrNull(index) ?: 0)
            },
            style = style,
            color = MaterialTheme.colorScheme.onSurface,
            lineHeight = 32.sp,
        )
    }

    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        result.reactants.forEachIndexed { index, formula ->
            if (index > 0) Text("+", style = style, color = MaterialTheme.colorScheme.onSurfaceVariant)
            term(index, formula)
        }
        Text("→", style = style, color = ChemAccent)
        result.products.forEachIndexed { index, formula ->
            if (index > 0) Text("+", style = style, color = MaterialTheme.colorScheme.onSurfaceVariant)
            term(result.reactants.size + index, formula)
        }
    }
}

/** 纯文本版本：unicodeSubscripts=true 时上下标都换成 Unicode 字符，适合粘到聊天/文档里。 */
private fun plainBalanced(result: BalanceResult.Success, unicodeSubscripts: Boolean): String = buildString {
    fun chargeText(index: Int): String {
        val value = result.charges.getOrNull(index) ?: 0
        if (value == 0) return ""
        val magnitude = if (abs(value) == 1) "" else abs(value).toString()
        val sign = if (value > 0) "+" else "-"
        return if (unicodeSubscripts) {
            magnitude.map { UNICODE_SUPERSCRIPTS[it.digitToInt()] }.joinToString("") +
                if (value > 0) "⁺" else "⁻"
        } else {
            // 写回输入框的显式写法：^ 在屏幕上不显示，只决定后面哪几个字符抬到右上角
            "^" + magnitude + sign
        }
    }

    fun side(formulas: List<String>, offset: Int) {
        formulas.forEachIndexed { index, formula ->
            if (index > 0) append(" + ")
            val coefficient = result.coefficients.getOrNull(offset + index) ?: 1
            if (coefficient != 1) append(coefficient)
            append(if (unicodeSubscripts) toUnicodeSubscripts(formula) else formula)
            append(chargeText(offset + index))
        }
    }
    side(result.reactants, 0)
    append(" → ")
    side(result.products, result.reactants.size)
}

private const val UNICODE_SUBSCRIPTS = "₀₁₂₃₄₅₆₇₈₉"
private const val UNICODE_SUPERSCRIPTS = "⁰¹²³⁴⁵⁶⁷⁸⁹"

private fun toUnicodeSubscripts(formula: String): String = buildString {
    formula.forEach { c ->
        append(if (c.isDigit()) UNICODE_SUBSCRIPTS[c.digitToInt()] else c)
    }
}

/** 电荷排在右上角：Fe 后面跟一个上标的 3+，下标不受影响。 */
private fun AnnotatedString.Builder.appendCharge(charge: Int) {
    if (charge == 0) return
    val magnitude = if (abs(charge) == 1) "" else abs(charge).toString()
    withStyle(SpanStyle(baselineShift = BaselineShift.Superscript)) {
        append(magnitude)
        append(if (charge > 0) "+" else "-")
    }
}

/* ------------------------------------------------------------------
 * 排版：化学式里的数字要变成下标，否则 H2O 会被读成 H 二 O
 * ---------------------------------------------------------------- */

private fun subscripted(formula: String): AnnotatedString = buildAnnotatedString {
    var i = 0
    while (i < formula.length) {
        val c = formula[i]
        if (c.isDigit()) {
            var j = i
            while (j < formula.length && formula[j].isDigit()) j++
            withStyle(SpanStyle(baselineShift = BaselineShift.Subscript)) {
                append(formula.substring(i, j))
            }
            i = j
        } else {
            append(c)
            i++
        }
    }
}

/* ------------------------------------------------------------------
 * 输入框排版：和课本一样，电荷在右上角、数字在右下角
 * ---------------------------------------------------------------- */

/**
 * 输入框的所见即所得。
 *
 * 底层文本仍是 ASCII（Fe3+、SO42-），显示时把电荷抬到右上角、把下标沉到右下角。
 * 哪几个字符算电荷由 [splitCharge] 判定，和配平器读的是同一套规则——屏幕上看着在上标的
 * 数字，就是配平时当成电荷去算的那个数字。显式写法的 `^` 只做标记，屏幕上藏掉。
 */
private class ChemVisualTransformation(private val scriptSize: TextUnit) : VisualTransformation {
    override fun filter(text: AnnotatedString): TransformedText {
        val raw = text.text
        val hidden = BooleanArray(raw.length)
        val subscripts = mutableListOf<IntRange>()
        val superscripts = mutableListOf<IntRange>()

        for (range in termRanges(raw)) {
            val term = raw.substring(range.first, range.last + 1)
            // 开头的计量数先剥掉：配平器也是先剥再解析，不然 2Fe3+ 会被读成 2Fe₃⁺
            var coefficient = 0
            while (coefficient < term.length && term[coefficient].isDigit()) coefficient++
            val body = term.substring(coefficient)
            val base = range.first + coefficient

            // 手按出来的上标槽优先：^ 后面的内容一律算电荷，还没输完也照样抬上去
            val caretInBody = body.indexOf('^')
            val split = if (caretInBody < 0) splitCharge(body) else null
            if (caretInBody < 0 && split == null) continue
            val formulaEnd = if (caretInBody >= 0) caretInBody else split!!.formula.length
            val chargeStart = if (caretInBody >= 0) caretInBody + 1 else split!!.chargeStart
            // ^ 本身从不显示，多按了几次也一样藏掉
            body.indices.forEach { if (body[it] == '^') hidden[base + it] = true }

            // 化学式里的数字都在右下角
            var index = 0
            while (index < formulaEnd) {
                if (!body[index].isDigit()) {
                    index++
                    continue
                }
                var end = index
                while (end < formulaEnd && body[end].isDigit()) end++
                subscripts += (base + index)..(base + end - 1)
                index = end
            }
            // 电荷一直排到这一项的末尾
            if (chargeStart < body.length) {
                superscripts += (base + chargeStart)..range.last
            }
        }

        // 藏掉 ^ 以后长度会变，光标位置得跟着换算
        val plain = StringBuilder()
        val toPlain = IntArray(raw.length + 1)
        for (i in raw.indices) {
            toPlain[i] = plain.length
            if (!hidden[i]) plain.append(raw[i])
        }
        toPlain[raw.length] = plain.length

        val toOriginal = IntArray(plain.length + 1) { raw.length }
        for (i in 0..raw.length) toOriginal[toPlain[i]] = i

        val styled = buildAnnotatedString {
            append(plain)
            subscripts.forEach { range ->
                val start = toPlain[range.first]
                val end = toPlain[range.last + 1]
                if (start < end) {
                    addStyle(
                        SpanStyle(fontSize = scriptSize, baselineShift = BaselineShift.Subscript),
                        start,
                        end,
                    )
                }
            }
            superscripts.forEach { range ->
                val start = toPlain[range.first]
                val end = toPlain[range.last + 1]
                if (start < end) {
                    addStyle(
                        SpanStyle(fontSize = scriptSize, baselineShift = BaselineShift.Superscript),
                        start,
                        end,
                    )
                }
            }
        }

        return TransformedText(
            styled,
            object : OffsetMapping {
                override fun originalToTransformed(offset: Int): Int =
                    toPlain[offset.coerceIn(0, raw.length)]

                override fun transformedToOriginal(offset: Int): Int =
                    toOriginal[offset.coerceIn(0, plain.length)]
            },
        )
    }
}
