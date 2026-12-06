package cn.stb.feature.periodic

import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import cn.stb.core.data.AssetReader
import cn.stb.core.designsystem.Spacing
import org.json.JSONArray

/** 一个元素格子需要的数据。 */
data class ChemElement(
    val z: Int,
    val symbol: String,
    val zh: String,
    val en: String,
    val mass: String,
    val cat: String,
    val group: Int?,
    val period: Int?,
    val x: Int,
    val y: Int,
    val phase: String,
    val melt: Double?,
    val boil: Double?,
    val density: Double?,
    val config: String,
    /** 常见化合价；空表示数据暂缺（多为人工合成的超重元素）。 */
    val valences: List<String> = emptyList(),
    val electronegativity: Double? = null,
    /** 原子半径，pm。 */
    val radius: Int? = null,
    /** 第一电离能，kJ/mol。 */
    val ionization: Int? = null,
    val appearance: String = "",
    /** 化学性质概述；空字符串时按分类给出概括。 */
    val nature: String = "",
    /** 重要化合物示例。 */
    val compounds: String = "",
)

/** 从 assets 读 118 个元素，解析一次后缓存。 */
class ElementRepository(private val assets: AssetReader) {
    private var cached: List<ChemElement>? = null

    fun elements(): List<ChemElement> = cached ?: load().also { cached = it }

    private fun load(): List<ChemElement> = buildList {
        val array = assets.jsonObject("content/chemistry/elements.json").getJSONArray("elements")
        for (i in 0 until array.length()) {
            val o = array.getJSONObject(i)
            add(
                ChemElement(
                    z = o.getInt("z"),
                    symbol = o.getString("symbol"),
                    zh = o.getString("zh"),
                    en = o.getString("en"),
                    mass = o.getString("mass"),
                    cat = o.getString("cat"),
                    group = if (o.isNull("group")) null else o.getInt("group"),
                    period = if (o.isNull("period")) null else o.getInt("period"),
                    x = o.getInt("x"),
                    y = o.getInt("y"),
                    phase = o.optString("phase"),
                    melt = if (o.isNull("melt")) null else o.getDouble("melt"),
                    boil = if (o.isNull("boil")) null else o.getDouble("boil"),
                    density = if (o.isNull("density")) null else o.getDouble("density"),
                    config = o.optString("config"),
                    valences = o.optJSONArray("valences").toStringList(),
                    electronegativity = o.optDouble("electronegativity").takeIf { !it.isNaN() },
                    radius = o.optInt("radius", 0).takeIf { it > 0 },
                    ionization = o.optInt("ionization", 0).takeIf { it > 0 },
                    appearance = o.optString("appearance"),
                    nature = o.optString("nature"),
                    compounds = o.optString("compounds"),
                )
            )
        }
    }
}

private fun JSONArray?.toStringList(): List<String> {
    if (this == null) return emptyList()
    return buildList { for (i in 0 until length()) add(optString(i)) }
}

/** 分类配色：全部用浅色底 + 深色字，避免在浅色主题下出现低对比度。 */
internal fun categoryColor(cat: String): Color = when (cat) {
    "alkali" -> Color(0xFFE9C4A8)
    "alkaline" -> Color(0xFFEEDCB4)
    "transition" -> Color(0xFFB0C6DF)
    "post" -> Color(0xFFBACCAE)
    "metalloid" -> Color(0xFFCDCFB0)
    "nonmetal" -> Color(0xFFABD4C1)
    "noble" -> Color(0xFFD6C4E0)
    "lanthanide" -> Color(0xFFE7C6D0)
    "actinide" -> Color(0xFFDFCDC5)
    else -> Color(0xFFDADADA)
}

internal fun categoryLabel(cat: String): String = when (cat) {
    "alkali" -> "碱金属"
    "alkaline" -> "碱土金属"
    "transition" -> "过渡金属"
    "post" -> "主族金属"
    "metalloid" -> "类金属"
    "nonmetal" -> "非金属"
    "noble" -> "稀有气体"
    "lanthanide" -> "镧系"
    "actinide" -> "锕系"
    else -> "未知性质"
}

/**
 * 族号的课本写法。
 *
 * 数据里存的是 IUPAC 的 1–18 列号，显示时换成中学课本的叫法：
 * 主族用 A、副族用 B，中间第 8–10 列合称第 VIII 族，最后一列是 0 族。
 */
internal fun groupLabel(group: Int): String = when (group) {
    1 -> "第 IA 族"
    2 -> "第 IIA 族"
    3 -> "第 IIIB 族"
    4 -> "第 IVB 族"
    5 -> "第 VB 族"
    6 -> "第 VIB 族"
    7 -> "第 VIIB 族"
    8, 9, 10 -> "第 VIII 族"
    11 -> "第 IB 族"
    12 -> "第 IIB 族"
    13 -> "第 IIIA 族"
    14 -> "第 IVA 族"
    15 -> "第 VA 族"
    16 -> "第 VIA 族"
    17 -> "第 VIIA 族"
    18 -> "0 族"
    else -> "第 $group 族"
}

/**
 * 常见化合价。
 *
 * 数据文件里已经逐条写好的直接用；没有写的按族补一个保守值。
 * 超重元素（104 号起）连稳定同位素都没有，宁可不写也不给出不可靠的数字。
 */
internal fun valencesOf(element: ChemElement): List<String> {
    if (element.valences.isNotEmpty()) return element.valences
    if (element.z >= 104) return emptyList()
    return when (element.cat) {
        "alkali" -> listOf("+1")
        "alkaline" -> listOf("+2")
        "noble" -> listOf("0")
        "lanthanide", "actinide" -> listOf("+3")
        else -> when (element.group) {
            13 -> listOf("+3")
            14 -> listOf("+4", "-4")
            15 -> listOf("-3", "+3", "+5")
            16 -> listOf("-2", "+4", "+6")
            17 -> listOf("-1", "+1", "+3", "+5", "+7")
            else -> emptyList()
        }
    }
}

/**
 * 化学性质概述。
 *
 * 常见元素有单独撰写的段落；其余按族/分类给一段通用描述——
 * 这对碱金属、稀有气体这类同族性质高度相似的元素是准确的，也不至于让页面空着。
 */
internal fun natureOf(element: ChemElement): String = element.nature.ifBlank {
    if (element.z >= 104) {
        "人工合成的超重元素，半衰期极短，化学性质主要来自理论预测，教材中不作要求。"
    } else {
        when (element.cat) {
            "alkali" -> "碱金属，最外层只有 1 个电子，容易失去形成 +1 价离子；化学性质活泼，能与水、氧气反应。"
            "alkaline" -> "碱土金属，最外层有 2 个电子，化学性质较活泼，能与水、酸反应放出氢气。"
            "transition" -> "过渡金属，价电子包括 (n−1)d 和 ns 电子，常见多种化合价，离子通常带有颜色。"
            "post" -> "主族金属，金属性比同周期碱金属弱，能与酸反应；铝、锡、铅的氧化物和氢氧化物具有两性。"
            "metalloid" -> "类金属，性质介于金属和非金属之间，常用于半导体材料。"
            "nonmetal" -> "非金属，容易获得电子形成阴离子，能与金属、氢气等发生反应。"
            "noble" -> "稀有气体，最外层达到稳定结构，化学性质极不活泼，通常以单质形式存在。"
            "lanthanide" -> "镧系元素，化学性质活泼，常见 +3 价，彼此性质十分相似。"
            "actinide" -> "锕系元素，均具有放射性，常见 +3 至 +6 价。"
            else -> "化学性质数据暂未收录。"
        }
    }
}

private val CELL_W = 56.dp
private val CELL_H = 62.dp
internal const val COLS = 18
internal const val ROWS = 10
private const val LANTHANIDE_ROW = 9
private const val ACTINIDE_ROW = 10

/** 单列在表格下方的两个系列：主表第 6/7 周期第 3 族留出对应占位格。 */
private data class Series(val row: Int, val label: String, val range: String, val cat: String)

private val LANTHANIDE = Series(LANTHANIDE_ROW, "镧系", "57–71", "lanthanide")
private val ACTINIDE = Series(ACTINIDE_ROW, "锕系", "89–103", "actinide")

private fun seriesOf(row: Int): Series? = when (row) {
    LANTHANIDE_ROW -> LANTHANIDE
    ACTINIDE_ROW -> ACTINIDE
    else -> null
}

/**
 * 按 x/y 坐标把元素摆进 (ROWS+1) × (COLS+1) 的网格，第 0 行/列留空。
 * 越界坐标直接忽略，脏数据不会把表格撑坏。
 */
internal fun layoutElements(elements: List<ChemElement>): List<List<ChemElement?>> =
    List(ROWS + 1) { row ->
        List(COLS + 1) { col ->
            if (row == 0 || col == 0) null else elements.firstOrNull { it.y == row && it.x == col }
        }
    }

/**
 * 元素周期表。
 *
 * 按数据的 x/y 坐标排 18 列 × 10 行：第 8 行是分隔空行，镧系（57–71）在第 9 行、
 * 锕系（89–103）在第 10 行。主表第 6/7 周期第 3 族用占位格标出这两个系列被抽走的位置，
 * 下方两行左侧再加系列名，避免「看起来少了两行」。
 * 横纵两个方向都可滚动：屏幕偏矮时最下面两行不会被裁掉。
 */
@Composable
fun PeriodicTable(
    elements: List<ChemElement>,
    onSelect: (ChemElement) -> Unit,
    modifier: Modifier = Modifier,
    highlightedCategory: String? = null,
    horizontalScroll: ScrollState = rememberScrollState(),
    verticalScroll: ScrollState = rememberScrollState(),
) {
    val grid = remember(elements) { layoutElements(elements) }

    BoxWithConstraints(modifier = modifier.fillMaxSize()) {
        // 算格子尺寸时必须把间距和内边距都扣掉，否则最后一列/最后一行会被挤出屏幕。
        // 最小 48dp：低于这个尺寸时手指点不准，宁可让表格横向滚动。
        val gap = 3.dp
        val hPadding = 16.dp
        val cellW = ((maxWidth - hPadding * 2 - gap * (COLS - 1)) / COLS).coerceAtLeast(48.dp)
        val cellH = ((maxHeight - hPadding - gap * (ROWS - 1)) / ROWS).coerceAtLeast(48.dp)

        // 横向 + 纵向都能滚：屏幕偏矮时，第 9/10 行不再被直接裁掉
        Row(modifier = Modifier.fillMaxHeight().horizontalScroll(horizontalScroll)) {
            Column(
                modifier = Modifier
                    .verticalScroll(verticalScroll)
                    .padding(start = 8.dp, end = 8.dp, top = 4.dp, bottom = 12.dp),
                verticalArrangement = Arrangement.spacedBy(gap),
            ) {
                for (row in 1..ROWS) {
                    val series = seriesOf(row)
                    Row(horizontalArrangement = Arrangement.spacedBy(gap)) {
                        // 下方两行的前两格合并成「镧系 / 锕系」标签
                        if (series != null) {
                            SeriesLabel(series, cellW * 2 + gap, cellH)
                        }
                        for (col in (if (series != null) 3 else 1)..COLS) {
                            val element = grid[row][col]
                            val marker = when {
                                row == 6 && col == 3 -> LANTHANIDE
                                row == 7 && col == 3 -> ACTINIDE
                                else -> null
                            }
                            when {
                                element != null -> ElementCell(
                                    element = element,
                                    width = cellW,
                                    height = cellH,
                                    dimmed = highlightedCategory != null && element.cat != highlightedCategory,
                                    onClick = { onSelect(element) },
                                )
                                marker != null -> SeriesMarker(marker, cellW, cellH)
                                else -> Spacer(Modifier.size(cellW, cellH))
                            }
                        }
                    }
                }
            }
        }
    }
}

/** 主表第 6/7 周期第 3 族的占位格：说明这一段被抽到表格下方，并指向对应行。 */
@Composable
private fun SeriesMarker(series: Series, width: Dp, height: Dp) {
    Surface(
        modifier = Modifier.size(width, height),
        shape = RoundedCornerShape(6.dp),
        color = categoryColor(series.cat).copy(alpha = 0.55f),
        tonalElevation = 0.dp,
    ) {
        Column(
            modifier = Modifier.fillMaxSize().padding(2.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            Text(
                text = series.range,
                fontSize = 10.sp,
                fontWeight = FontWeight.SemiBold,
                color = Color(0xFF2B2B26),
                textAlign = TextAlign.Center,
                lineHeight = 13.sp,
            )
            Text(
                text = "${series.label} ↓",
                fontSize = 10.sp,
                color = Color(0xFF4A4238),
                textAlign = TextAlign.Center,
                lineHeight = 13.sp,
            )
        }
    }
}

/** 下方两行左侧的系列名标签，占前两列。 */
@Composable
private fun SeriesLabel(series: Series, width: Dp, height: Dp) {
    Surface(
        modifier = Modifier.size(width, height),
        shape = RoundedCornerShape(6.dp),
        color = categoryColor(series.cat),
        tonalElevation = 0.dp,
    ) {
        Column(
            modifier = Modifier.fillMaxSize().padding(horizontal = 4.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            Text(
                text = series.label,
                fontSize = 14.sp,
                fontWeight = FontWeight.SemiBold,
                color = Color(0xFF2B2B26),
                textAlign = TextAlign.Center,
                lineHeight = 18.sp,
            )
            Text(
                text = series.range,
                fontSize = 10.sp,
                color = Color(0xFF4A4238),
                textAlign = TextAlign.Center,
                lineHeight = 13.sp,
            )
        }
    }
}

@Composable
private fun ElementCell(
    element: ChemElement,
    width: Dp,
    height: Dp,
    dimmed: Boolean = false,
    onClick: () -> Unit,
) {
    Surface(
        onClick = onClick,
        modifier = Modifier
            .size(width, height)
            .alpha(if (dimmed) 0.28f else 1f),
        shape = RoundedCornerShape(6.dp),
        color = categoryColor(element.cat),
        tonalElevation = 0.dp,
    ) {
        Column(
            modifier = Modifier.fillMaxSize().padding(horizontal = 3.dp, vertical = 2.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(
                text = element.z.toString(),
                fontSize = 8.sp,
                color = Color(0xFF5A4A3A),
                modifier = Modifier.align(Alignment.Start),
                lineHeight = 10.sp,
            )
            Spacer(Modifier.weight(1f))
            Text(
                text = element.symbol,
                fontSize = 17.sp,
                fontWeight = FontWeight.SemiBold,
                color = Color(0xFF2B2B26),
                lineHeight = 20.sp,
            )
            Text(
                text = element.zh,
                fontSize = 10.sp,
                color = Color(0xFF4A4238),
                lineHeight = 12.sp,
            )
            Spacer(Modifier.height(1.dp))
        }
    }
}

/**
 * 底部的分类图例。
 *
 * 原先是 10sp 文字 + 9dp 色块，既看不清也点不到；改成带色块的可筛选 chip：
 * 点一次只高亮这类元素，再点一次取消。筛选状态由调用方保存，旋屏后不丢。
 */
@Composable
fun CategoryLegend(
    selectedCategory: String?,
    onSelectCategory: (String?) -> Unit,
    modifier: Modifier = Modifier,
) {
    val cats = listOf("nonmetal", "noble", "alkali", "alkaline", "metalloid", "transition", "post", "lanthanide", "actinide")
    Column(modifier = modifier) {
        cats.chunked(5).forEach { row ->
            Row(
                horizontalArrangement = Arrangement.spacedBy(Spacing.Sm),
                modifier = Modifier.padding(vertical = Spacing.Xs),
            ) {
                row.forEach { cat ->
                    FilterChip(
                        selected = selectedCategory == cat,
                        onClick = { onSelectCategory(if (selectedCategory == cat) null else cat) },
                        label = {
                            Text(
                                categoryLabel(cat),
                                style = MaterialTheme.typography.bodySmall,
                            )
                        },
                        leadingIcon = {
                            Box(
                                Modifier
                                    .size(12.dp)
                                    .background(categoryColor(cat), RoundedCornerShape(3.dp)),
                            )
                        },
                    )
                }
            }
        }
        Text(
            text = "点图例可按类别筛选，再点一次取消。第 6、7 周期第 IIIB 族的 57–71（镧系）与 89–103（锕系）已单独列在表格下方两行。",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(top = Spacing.Xs),
        )
    }
}
