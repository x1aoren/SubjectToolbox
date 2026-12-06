package cn.stb.feature.chemistry

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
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
 * 两行：数字，以及箭头与电荷槽。电荷键画成虚线小方框——虚线框表示
 * 「这个字会填进右上角的槽里」，和输入框里排出来的位置对应。
 *
 * 电荷键写进去的是 `^2-` 这样的显式上标（`^` 在屏幕上不显示），
 * 所以 `+` 不会再和项之间的加号混淆，什么时候都不会认错。
 * 跟别的键一样只往光标处插，不动已有的内容。
 */
@Composable
internal fun ChemistryKeypad(
    onText: (token: String, spaced: Boolean) -> Unit,
    modifier: Modifier = Modifier,
) {
    Surface(
        modifier = modifier.height(74.dp),
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
    ) {
        Column(
            modifier = Modifier.fillMaxSize().padding(3.dp),
            verticalArrangement = Arrangement.spacedBy(3.dp),
        ) {
            KeyRow(DIGIT_ROW, onText, Modifier.weight(1f))
            KeyRow(CHARGE_ROW, onText, Modifier.weight(1f))
        }
    }
}

/** 一个键：虚线槽里的电荷，或者普通字符。 */
private data class ChemKey(
    val label: String,
    /** 按下去插到光标处的文本。电荷键是 `^2-` 这种显式上标写法。 */
    val insert: String = "",
    val spaced: Boolean = false,
    /** 键面画成虚线槽。 */
    val slot: Boolean = false,
    val description: String? = null,
)

private val DIGIT_ROW: List<ChemKey> =
    (1..9).map { ChemKey("$it", insert = "$it") } + ChemKey("0", insert = "0")

private val CHARGE_ROW: List<ChemKey> = listOf(
    ChemKey("→", insert = "→", spaced = true, description = "箭头"),
    ChemKey("⇌", insert = "⇌", spaced = true, description = "可逆号"),
    ChemKey("2-", insert = "^2-", slot = true, description = "电荷 2 负"),
    ChemKey("-", insert = "^-", slot = true, description = "电荷 1 负"),
    ChemKey("3-", insert = "^3-", slot = true, description = "电荷 3 负"),
    ChemKey("+", insert = "^+", slot = true, description = "电荷 1 正"),
    ChemKey("2+", insert = "^2+", slot = true, description = "电荷 2 正"),
    ChemKey("3+", insert = "^3+", slot = true, description = "电荷 3 正"),
    ChemKey("x", insert = "^", slot = true, description = "空的上标槽"),
)

@Composable
private fun KeyRow(
    keys: List<ChemKey>,
    onText: (token: String, spaced: Boolean) -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(3.dp),
    ) {
        keys.forEach { key ->
            KeyButton(
                key = key,
                modifier = Modifier.weight(1f),
                onClick = { onText(key.insert, key.spaced) },
            )
        }
    }
}

@Composable
private fun KeyButton(
    key: ChemKey,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    val contentColor = MaterialTheme.colorScheme.onSurfaceVariant
    Surface(
        onClick = onClick,
        modifier = modifier
            .fillMaxSize()
            .then(
                if (key.description != null) {
                    Modifier.semantics { contentDescription = key.description }
                } else {
                    Modifier
                },
            ),
        shape = RoundedCornerShape(7.dp),
        color = MaterialTheme.colorScheme.surfaceVariant,
    ) {
        Box(contentAlignment = Alignment.Center) {
            if (key.slot) {
                SlotLabel(text = key.label, color = contentColor.copy(alpha = 0.85f))
            } else {
                Text(
                    text = key.label,
                    style = MaterialTheme.typography.bodyLarge.copy(fontFamily = FontFamily.Monospace),
                    color = contentColor,
                    maxLines = 1,
                    textAlign = TextAlign.Center,
                )
            }
        }
    }
}

/**
 * 虚线槽：一个贴着字的小虚线方框，居中放在键里。
 * 和输入框里右上角那个上标是同一个形象——虚线框只是提示「这个字会填进槽里」。
 */
@Composable
private fun SlotLabel(text: String, color: Color) {
    Box(
        modifier = Modifier
            .height(24.dp)
            .widthIn(min = 26.dp)
            .drawBehind {
                drawRoundRect(
                    color = color,
                    cornerRadius = CornerRadius(4.dp.toPx()),
                    style = Stroke(
                        width = 1.dp.toPx(),
                        pathEffect = PathEffect.dashPathEffect(
                            floatArrayOf(2.5.dp.toPx(), 2.dp.toPx()),
                        ),
                    ),
                )
            }
            .padding(horizontal = 6.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelMedium.copy(
                fontFamily = FontFamily.Monospace,
                fontSize = 12.sp,
            ),
            color = color,
            maxLines = 1,
            textAlign = TextAlign.Center,
        )
    }
}

/**
 * 化学键盘的插入规则。纯函数：给定「文本 + 选区」算出新的「文本 + 选区」，方便单测。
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

    /** 有选区就替换选区，光标落在插入内容之后。电荷键和普通键走同一条路，只是插入的是 `^2-`。 */
    fun insert(text: String, selection: TextRange, token: String, spaced: Boolean): Edit {
        val range = normalize(selection, text.length)
        val before = text.substring(0, range.first)
        val after = text.substring(range.last)

        // 箭头两侧留空格，黏在一起读不出这是反应方向；电荷必须紧贴化学式，否则会被当成加号
        val lead = if (spaced && before.isNotEmpty() && !before.last().isWhitespace()) " " else ""
        val tail = if (spaced && (after.isEmpty() || !after.first().isWhitespace())) " " else ""
        val chunk = lead + token + tail
        return Edit(before + chunk + after, range.first + chunk.length)
    }
}
