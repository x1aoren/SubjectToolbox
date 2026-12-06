package cn.stb.feature.chemistry

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * 配平器的化学键盘。
 *
 * 键位按「手写方程式时的顺序」排：数字 → 常见元素 → 常见离子 → 连接符。
 * 键面上用 Unicode 上下标（SO₄²⁻）和课本一致，按下去插入的却是 SO4^2- 这样的 ASCII，
 * 输入框里改起来方便，配平器也只认这一种。
 *
 * 每个键只说明「按下去插什么」，插入规则在 [ChemEdit] 里，键盘本身不碰文本。
 */
@Composable
internal fun ChemistryKeypad(
    onText: (token: String, spaced: Boolean) -> Unit,
    onBackspace: () -> Unit,
    onClear: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val dispatch: (ChemAction) -> Unit = { action ->
        when (action) {
            is ChemAction.Text -> onText(action.insert, action.spaced)
            ChemAction.Backspace -> onBackspace()
            ChemAction.Clear -> onClear()
        }
    }

    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(8.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            KeyRow(DIGIT_ROW, dispatch)
            ELEMENT_ROWS.forEach { row -> KeyRow(row, dispatch) }
            KeyRow(ION_ROW, dispatch)
            KeyRow(CONNECT_ROW, dispatch)
        }
    }
}

/** 数字、括号与退格：13 列。 */
private val DIGIT_ROW: List<ChemKey> =
    (1..9).map { ChemKey("$it", ChemAction.Text("$it")) } + listOf(
        ChemKey("0", ChemAction.Text("0")),
        ChemKey("(", ChemAction.Text("("), description = "左括号"),
        ChemKey(")", ChemAction.Text(")"), description = "右括号"),
        ChemKey("⌫", ChemAction.Backspace, description = "退格"),
    )

/** 高中出现频率最高的元素，两行各 8 个。 */
private val ELEMENT_ROWS: List<List<ChemKey>> = listOf(
    listOf("H", "C", "N", "O", "S", "Na", "K", "Cl"),
    listOf("Ca", "Mg", "Al", "Fe", "Cu", "Zn", "Ag", "Ba"),
).map { row -> row.map { ChemKey(it, ChemAction.Text(it), accent = true) } }

/** 常见离子与电子：一个键顶五个字符，省得每次都打 ^。 */
private val ION_ROW: List<ChemKey> = listOf(
    ChemKey("H⁺", ChemAction.Text("H+"), accent = true, description = "氢离子"),
    ChemKey("OH⁻", ChemAction.Text("OH-"), accent = true, description = "氢氧根离子"),
    ChemKey("NO₃⁻", ChemAction.Text("NO3-"), accent = true, description = "硝酸根离子"),
    ChemKey("SO₄²⁻", ChemAction.Text("SO4^2-"), accent = true, description = "硫酸根离子"),
    ChemKey("CO₃²⁻", ChemAction.Text("CO3^2-"), accent = true, description = "碳酸根离子"),
    ChemKey("HCO₃⁻", ChemAction.Text("HCO3-"), accent = true, description = "碳酸氢根离子"),
    ChemKey("NH₄⁺", ChemAction.Text("NH4+"), accent = true, description = "铵根离子"),
    ChemKey("Cl⁻", ChemAction.Text("Cl-"), accent = true, description = "氯离子"),
    ChemKey("MnO₄⁻", ChemAction.Text("MnO4-"), accent = true, description = "高锰酸根离子"),
    ChemKey("Fe³⁺", ChemAction.Text("Fe^3+"), accent = true, description = "铁离子"),
    ChemKey("Cu²⁺", ChemAction.Text("Cu^2+"), accent = true, description = "铜离子"),
    ChemKey("e⁻", ChemAction.Text("e-"), accent = true, description = "电子"),
)

/**
 * 连接符、电荷、水的写法、沉淀气体符号与清空。
 *
 * 加号和电荷分两个键：加号两侧补空格（H2 + O2），电荷紧贴化学式末尾（Fe3+）。
 * 合成一个键没法两全——Fe3 后面按加号，到底是电荷还是下一项，键盘分不出来。
 */
private val CONNECT_ROW: List<ChemKey> = listOf(
    ChemKey("+", ChemAction.Text("+", spaced = true), description = "加号"),
    ChemKey("→", ChemAction.Text("→", spaced = true), description = "箭头"),
    ChemKey("⇌", ChemAction.Text("⇌", spaced = true), description = "可逆号"),
    ChemKey("⁺", ChemAction.Text("+"), accent = true, description = "正电荷"),
    ChemKey("⁻", ChemAction.Text("-"), accent = true, description = "负电荷"),
    ChemKey("H₂O", ChemAction.Text("H2O"), description = "水"),
    ChemKey("↑", ChemAction.Text("↑"), description = "气体符号"),
    ChemKey("↓", ChemAction.Text("↓"), description = "沉淀符号"),
    ChemKey("清空", ChemAction.Clear),
)

/** 一个键：键面文字与按下后的动作。 */
private data class ChemKey(
    val label: String,
    val action: ChemAction,
    val accent: Boolean = false,
    val description: String? = null,
)

private sealed interface ChemAction {
    /** [spaced] 为真时两侧补空格（加号、箭头），免得写成 H2+O2。 */
    data class Text(val insert: String, val spaced: Boolean = false) : ChemAction
    data object Backspace : ChemAction
    data object Clear : ChemAction
}

@Composable
private fun KeyRow(keys: List<ChemKey>, dispatch: (ChemAction) -> Unit) {
    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        keys.forEach { key ->
            ChemKeyButton(
                key = key,
                modifier = Modifier.weight(1f),
                onClick = { dispatch(key.action) },
            )
        }
    }
}

@Composable
private fun ChemKeyButton(
    key: ChemKey,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    val contentColor = if (key.accent) {
        MaterialTheme.colorScheme.onSecondaryContainer
    } else {
        MaterialTheme.colorScheme.onSurfaceVariant
    }
    Surface(
        onClick = onClick,
        modifier = modifier
            .height(34.dp)
            .then(
                if (key.description != null) {
                    Modifier.semantics { contentDescription = key.description }
                } else {
                    Modifier
                },
            ),
        shape = RoundedCornerShape(9.dp),
        color = if (key.accent) {
            MaterialTheme.colorScheme.secondaryContainer
        } else {
            MaterialTheme.colorScheme.surfaceVariant
        },
    ) {
        Box(contentAlignment = Alignment.Center) {
            Text(
                text = key.label,
                style = if (key.label.length <= 2) {
                    MaterialTheme.typography.bodyLarge.copy(fontFamily = FontFamily.Monospace)
                } else {
                    MaterialTheme.typography.labelMedium.copy(fontSize = 11.sp)
                },
                color = contentColor,
                maxLines = 1,
                textAlign = TextAlign.Center,
            )
        }
    }
}

/**
 * 化学键盘的插入规则。全部是纯函数：给定「文本 + 选区」算出新的「文本 + 选区」，方便单测。
 */
internal object ChemEdit {

    data class Edit(val text: String, val caret: Int) {
        fun toTextFieldValue(): TextFieldValue = TextFieldValue(text, TextRange(caret))
    }

    private fun normalize(selection: TextRange, length: Int): IntRange {
        val a = selection.min.coerceIn(0, length)
        val b = selection.max.coerceIn(0, length)
        return a..b
    }

    /** 普通插入：有选区就替换，光标落在插入内容之后。 */
    fun insert(text: String, selection: TextRange, token: String, spaced: Boolean = false): Edit {
        val range = normalize(selection, text.length)
        val before = text.substring(0, range.first)
        val after = text.substring(range.last)

        // 左括号成对补上、光标落在里面：Ca(OH)2 只要按「( O H ) 2」四下，不会漏右括号
        if (!spaced && token == "(") {
            val inner = text.substring(range.first, range.last)
            val newText = before + "(" + inner + ")" + after
            return Edit(newText, if (inner.isEmpty()) range.first + 1 else range.last + 2)
        }
        // 右括号键再按一次是「跳过」已经补好的那个，而不是又插一个
        if (!spaced && token == ")" && range.first == range.last &&
            range.first < text.length && text[range.first] == ')'
        ) {
            return Edit(text, range.first + 1)
        }

        // 加号与箭头两侧留空格：H2+O2 这种挤在一起的式子容易看漏，电荷也更好认
        val lead = if (spaced && before.isNotEmpty() && !before.last().isWhitespace()) " " else ""
        val tail = if (spaced && (after.isEmpty() || !after.first().isWhitespace())) " " else ""
        val chunk = lead + token + tail
        return Edit(before + chunk + after, range.first + chunk.length)
    }

    /** 退格：有选区删选区，否则删前一个字符。 */
    fun backspace(text: String, selection: TextRange): Edit {
        val range = normalize(selection, text.length)
        if (range.first != range.last) {
            return Edit(text.substring(0, range.first) + text.substring(range.last), range.first)
        }
        val caret = range.first
        if (caret <= 0) return Edit(text, 0)
        return Edit(text.removeRange(caret - 1, caret), caret - 1)
    }
}
