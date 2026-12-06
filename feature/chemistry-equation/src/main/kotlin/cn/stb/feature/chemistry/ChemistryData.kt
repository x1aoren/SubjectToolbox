package cn.stb.feature.chemistry

import cn.stb.core.data.AssetReader
import org.json.JSONArray
import kotlin.math.abs
import kotlin.math.roundToInt

data class ChemEquation(
    val reactants: List<String>,
    val products: List<String>,
    val condition: String,
    val type: String,
    val note: String,
    val reversible: Boolean = false,
) {
    val reactantText: String get() = reactants.joinToString(" + ")
    val productText: String get() = products.joinToString(" + ")

    /**
     * 方程式用的连接符号：
     * - 有机反应用箭头
     * - 可逆反应用可逆号
     * - 其余（无机方程式）按中学书写习惯用等号
     */
    val arrow: String
        get() = when {
            type.startsWith("有机") -> "→"
            reversible -> "⇌"
            else -> "="
        }
}

class ChemistryRepository(private val assets: AssetReader) {

    private var cached: List<ChemEquation>? = null

    fun equations(): List<ChemEquation> = cached ?: load().also { cached = it }

    fun types(): List<String> = equations().map { it.type }.distinct()

    private fun load(): List<ChemEquation> {
        val root = assets.jsonObject("content/chemistry/equations.json")
        val array = root.optJSONArray("equations") ?: JSONArray()
        return buildList {
            for (i in 0 until array.length()) {
                val o = array.getJSONObject(i)
                add(
                    ChemEquation(
                        reactants = o.optJSONArray("r").toStringList(),
                        products = o.optJSONArray("p").toStringList(),
                        condition = o.optString("c"),
                        type = o.optString("t"),
                        note = o.optString("n"),
                        reversible = o.optInt("rv") == 1,
                    )
                )
            }
        }
    }
}

private fun JSONArray?.toStringList(): List<String> {
    if (this == null) return emptyList()
    return buildList { for (i in 0 until length()) add(getString(i)) }
}

/* ------------------------------------------------------------------
 * 检索
 * ---------------------------------------------------------------- */

/**
 * 把搜索框里的一句话切成关键词。
 *
 * 空格、加号、逗号都当分隔：查产物时习惯写「Cl2 H2O」或「Cl2 + H2O」，
 * 早先是拿整串去和反应物、生成物文本比对，多敲一个空格就一条都匹配不上。
 * 切开后每个关键词单独去找，几个关键词全都在同一条式子里出现才算命中。
 */
internal fun searchTokens(query: String): List<String> =
    query.replace('＋', '+')
        .replace('\u3000', ' ')
        .split(' ', '\n', '\t', '+', '，', ',', '、', '；', ';', '＝', '=')
        .mapNotNull(::normalizeSearchToken)
        .distinct()

/** 下标数字、全角数字在输入法里都可能出现，统一成数据里的半角写法再比。 */
private fun normalizeSearchToken(raw: String): String? {
    val text = buildString {
        for (c in raw) {
            when {
                c in SUBSCRIPT_DIGITS -> append(SUBSCRIPT_DIGITS.getValue(c))
                c in '０'..'９' -> append('0' + (c - '０'))
                c == '↑' || c == '↓' -> Unit
                else -> append(c)
            }
        }
    }.trim().lowercase()
    return text.takeIf { it.any(Char::isLetterOrDigit) }
}

/** 关键词在任一字段里出现就算命中。 */
internal fun ChemEquation.matchesToken(token: String): Boolean =
    listOf(reactantText, productText, condition, note, type)
        .any { it.contains(token, ignoreCase = true) }

/* ------------------------------------------------------------------
 * 化学式解析与配平
 * ---------------------------------------------------------------- */

/** 把 Ca(OH)2 解析成 {Ca:1, O:2, H:2}。 */
fun parseFormula(formula: String): Map<String, Int> {
    val stack = ArrayDeque<MutableMap<String, Int>>()
    stack.addLast(mutableMapOf())
    var i = 0

    fun readCount(from: Int): Pair<Int, Int> {
        var j = from
        while (j < formula.length && formula[j].isDigit()) j++
        val number = if (j == from) 1 else formula.substring(from, j).toIntOrNull() ?: 1
        return number to j
    }

    while (i < formula.length) {
        val c = formula[i]
        when {
            c == '(' -> {
                stack.addLast(mutableMapOf())
                i++
            }
            c == ')' -> {
                i++
                val (multiplier, next) = readCount(i)
                i = next
                if (stack.size > 1) {
                    val group = stack.removeLast()
                    val top = stack.last()
                    group.forEach { (element, count) -> top[element] = (top[element] ?: 0) + count * multiplier }
                }
            }
            c.isUpperCase() -> {
                var j = i + 1
                while (j < formula.length && formula[j].isLowerCase()) j++
                val element = formula.substring(i, j)
                val (count, next) = readCount(j)
                val top = stack.last()
                top[element] = (top[element] ?: 0) + count
                i = next
            }
            else -> i++
        }
    }
    return stack.last()
}

sealed interface BalanceResult {
    data class Success(
        val coefficients: List<Int>,
        val reactants: List<String>,
        val products: List<String>,
        /** 与 reactants + products 一一对应的净电荷；全是 0 表示分子方程式。 */
        val charges: List<Int> = emptyList(),
    ) : BalanceResult {
        /** 带电荷的物种要多解一行电荷守恒。 */
        val ionic: Boolean get() = charges.any { it != 0 }
    }

    data class Failure(val message: String) : BalanceResult
}

/**
 * 一个物种（反应物或生成物）：化学式加净电荷。
 *
 * 电子单独标记，而不是当成一种元素去数：它没有原子，只参加电荷守恒，
 * 混进元素行会把氧化还原半反应算成「两边电子数必须相等」。
 */
internal data class ChemSpecies(
    val formula: String,
    val charge: Int = 0,
    val isElectron: Boolean = false,
)

object Balancer {

    fun balance(input: String): BalanceResult {
        val sides = normalize(input).split("->")
        if (sides.size != 2) {
            return BalanceResult.Failure("请用 -> 或 → 分隔反应物和生成物，例如：H2 + O2 -> H2O")
        }
        val reactants = splitTerms(sides[0])
        val products = splitTerms(sides[1])
        if (reactants.isEmpty() || products.isEmpty()) {
            return BalanceResult.Failure("反应物和生成物都不能为空")
        }

        val species = mutableListOf<ChemSpecies>()
        for (raw in reactants + products) {
            species += parseSpecies(raw) ?: return BalanceResult.Failure(
                "「$raw」读不懂：元素符号注意大小写，离子电荷写成 SO4^2- 或 SO42-，电子写成 e-"
            )
        }
        val atoms = species.map { if (it.isElectron) emptyMap() else parseFormula(it.formula) }

        val signs = List(reactants.size) { -1.0 } + List(products.size) { 1.0 }
        val rows = mutableListOf<DoubleArray>()
        atoms.flatMap { it.keys }.distinct().sorted().forEach { element ->
            rows += DoubleArray(species.size) { index -> (atoms[index][element] ?: 0) * signs[index] }
        }
        val ionic = species.any { it.charge != 0 }
        if (ionic) {
            // 电荷守恒当成「多出一种元素」再解同一套线性方程组，离子方程式不用另写一遍算法
            rows += DoubleArray(species.size) { index -> species[index].charge * signs[index] }
        }
        if (rows.isEmpty()) {
            return BalanceResult.Failure("两边没有可比的元素或电荷，配平无从下手")
        }

        val space = nullSpace(rows.toTypedArray())
        val vector = space.vector ?: return BalanceResult.Failure(
            when {
                space.freeCount > 1 ->
                    "这个方程式有多组配平方案：两边都出现的离子属于旁观离子，删掉它们只留参加反应的离子再试"

                ionic -> "原子守恒与电荷守恒联立不出解，检查离子电荷是否写全（如 SO4^2-）、电子有没有漏"

                else -> "这个反应配不平：可能方程式写错了，或需要拆成离子方程式"
            }
        )

        if (vector.any { it <= 1e-9 }) {
            return BalanceResult.Failure("解出来的系数不是全正数，检查反应物与生成物是否写反")
        }

        val integers = toSmallestIntegers(vector)
            ?: return BalanceResult.Failure("系数无法化为整数，检查是否漏写了生成物")

        return BalanceResult.Success(
            coefficients = integers,
            reactants = species.take(reactants.size).map { it.formula },
            products = species.drop(reactants.size).map { it.formula },
            charges = species.map { it.charge },
        )
    }

    /** 箭头有十来种写法，全归一成 ->，后面只按这一种切。 */
    private val ARROWS = listOf(
        "<=>", "<->", "-->", "⟶", "➝", "→", "⇌", "⇋", "⇄", "⇆", "—",
    )

    /**
     * 等号单独处理：只有整句里没有箭头时，才把 = 当分隔符。
     * 有机式里的双键也写作 =（CH2=CH2），一律替换会把一个方程式拆成三截，配平直接失败。
     */
    private val EQUALS = listOf("＝", "=")

    private fun normalize(raw: String): String {
        var text = normalizeScripts(raw)
            .replace('＋', '+')
            .replace('－', '-')
            .replace('−', '-')
            .replace('（', '(')
            .replace('）', ')')
        ARROWS.forEach { text = text.replace(it, "->") }
        if (!text.contains("->")) {
            EQUALS.forEach { text = text.replace(it, "->") }
        }
        return text
    }

    /**
     * 按加号拆项。难点在离子的电荷也写成 +（Ag+）：紧贴化学式、后面就断开的那个是电荷，
     * 「 + 」这种两侧留空的、以及后面紧跟下一个化学式的（H2+O2）才是加号。
     */
    private fun splitTerms(side: String): List<String> {
        val terms = mutableListOf<String>()
        val buffer = StringBuilder()
        side.forEachIndexed { index, c ->
            if (c == '+' && isSeparatorPlus(side, index)) {
                terms += buffer.toString()
                buffer.clear()
            } else {
                buffer.append(c)
            }
        }
        terms += buffer.toString()
        return terms.map { it.trim().stripCoefficient() }.filter { it.isNotEmpty() }
    }

    private fun isSeparatorPlus(text: String, index: Int): Boolean {
        val prev = text.getOrNull(index - 1)
        val next = text.getOrNull(index + 1)
        if (prev == null || prev.isWhitespace()) return true
        if (prev == '+' || prev == '-') return true
        if (next == null || next.isWhitespace()) return false
        if (next == '+' || next == '-' || next in "=＝→⇌⟶>") return false
        return true
    }

    /**
     * 去掉手写的计量数（"2Fe2O3" -> "Fe2O3"）。
     *
     * 必须在解析前剥掉：配平器自己算系数，如果输入里残留计量数，
     * 结果又会把算出的系数拼到前面，一点配平计量数就翻倍累加。
     */
    private fun String.stripCoefficient(): String {
        var i = 0
        while (i < length && (this[i].isDigit() || this[i] == ' ')) i++
        val stripped = substring(i).trim()
        return if (stripped.isEmpty()) this.trim() else stripped
    }

    /** 零空间：自由变量个数，以及只有 1 个自由变量时的那组解。 */
    private class NullSpace(val freeCount: Int, val vector: DoubleArray?)

    /** 高斯消元求零空间；只有唯一一组独立解时才给出向量。 */
    private fun nullSpace(source: Array<DoubleArray>): NullSpace {
        val a = Array(source.size) { source[it].copyOf() }
        val rows = a.size
        val cols = if (rows == 0) 0 else a[0].size
        val pivots = mutableListOf<Int>()
        var lead = 0
        var row = 0

        while (row < rows && lead < cols) {
            var pivot = row
            while (pivot < rows && abs(a[pivot][lead]) < 1e-9) pivot++
            if (pivot == rows) {
                lead++
                continue
            }
            val tmp = a[pivot]; a[pivot] = a[row]; a[row] = tmp
            val divisor = a[row][lead]
            for (j in 0 until cols) a[row][j] /= divisor
            for (k in 0 until rows) {
                if (k != row) {
                    val factor = a[k][lead]
                    if (abs(factor) > 1e-12) {
                        for (j in 0 until cols) a[k][j] -= factor * a[row][j]
                    }
                }
            }
            pivots += lead
            row++
            lead++
        }

        val free = (0 until cols).filter { it !in pivots }
        if (free.size != 1) return NullSpace(free.size, null)

        val freeCol = free.first()
        val x = DoubleArray(cols)
        x[freeCol] = 1.0
        pivots.forEachIndexed { index, col -> x[col] = -a[index][freeCol] }

        val vector = if (x.all { it <= 1e-9 }) x.map { -it }.toDoubleArray() else x
        return NullSpace(1, vector)
    }

    private fun toSmallestIntegers(vector: DoubleArray): List<Int>? {
        val min = vector.minOrNull() ?: return null
        if (abs(min) < 1e-9) return null
        val normalized = vector.map { it / min }

        for (multiplier in 1..60) {
            val scaled = normalized.map { it * multiplier }
            if (scaled.all { abs(it - it.roundToInt()) < 1e-5 }) {
                val ints = scaled.map { it.roundToInt() }
                if (ints.all { it > 0 }) return ints
            }
        }
        return null
    }
}

/* ------------------------------------------------------------------
 * 物种（化学式 + 电荷）解析
 * ---------------------------------------------------------------- */

private val ELEMENT_SYMBOL = Regex("[A-Z][a-z]?")

/** 沉淀、气体、状态这些符号只影响阅读，配平时先摘掉。 */
private val STATE_SUFFIXES = listOf("↑↓", "↓", "↑", "(aq)", "(s)", "(l)", "(g)")

private val SUBSCRIPT_DIGITS = mapOf(
    '₀' to '0', '₁' to '1', '₂' to '2', '₃' to '3', '₄' to '4',
    '₅' to '5', '₆' to '6', '₇' to '7', '₈' to '8', '₉' to '9',
)

private val SUPERSCRIPT_DIGITS = mapOf(
    '⁰' to '0', '¹' to '1', '²' to '2', '³' to '3', '⁴' to '4',
    '⁵' to '5', '⁶' to '6', '⁷' to '7', '⁸' to '8', '⁹' to '9',
)

/**
 * 把课本排版的上下标还原成一行 ASCII：SO₄²⁻ -> SO4^2-、Fe³⁺ -> Fe^3+。
 *
 * 从课件里复制过来的式子常带这些字符，直接丢给解析器会被当成不认识的字母跳过；
 * 上标后面没有正负号时不当电荷（那不是电荷的写法），仍按普通数字处理。
 */
private fun normalizeScripts(raw: String): String {
    val out = StringBuilder()
    var i = 0
    while (i < raw.length) {
        val c = raw[i]
        val subscript = SUBSCRIPT_DIGITS[c]
        if (subscript != null) {
            out.append(subscript)
            i++
            continue
        }
        if (c in SUPERSCRIPT_DIGITS || c == '⁺' || c == '⁻') {
            var j = i
            val digits = StringBuilder()
            while (j < raw.length && raw[j] in SUPERSCRIPT_DIGITS) {
                digits.append(SUPERSCRIPT_DIGITS.getValue(raw[j]))
                j++
            }
            val sign = raw.getOrNull(j)
            if (sign == '⁺' || sign == '⁻') {
                out.append('^').append(digits).append(if (sign == '⁺') '+' else '-')
                i = j + 1
            } else {
                out.append(digits)
                i = j
            }
            continue
        }
        out.append(c)
        i++
    }
    return out.toString()
}

/**
 * 解析一个物种：化学式、净电荷、是不是电子。
 *
 * 电荷三种写法都认：显式的 SO4^2-、紧贴的 SO42-，以及只有一个电荷数字的 Fe3+。
 */
internal fun parseSpecies(raw: String): ChemSpecies? {
    var text = raw.trim()
    var stripped = true
    while (stripped) {
        stripped = false
        val suffix = STATE_SUFFIXES.firstOrNull { text.endsWith(it, ignoreCase = true) }
        if (suffix != null) {
            text = text.dropLast(suffix.length).trim()
            stripped = true
        }
    }
    if (text.isEmpty()) return null

    val caret = text.indexOf('^')
    if (caret >= 0) {
        val charge = parseCharge(text.substring(caret + 1)) ?: return null
        return makeSpecies(text.substring(0, caret), charge)
    }

    val tail = text.last()
    if (tail == '+' || tail == '-') {
        val sign = if (tail == '+') 1 else -1
        val (magnitude, body) = splitChargeMagnitude(text.dropLast(1))
        return makeSpecies(body, sign * magnitude)
    }
    return makeSpecies(text, 0)
}

/** "^" 后面的部分：2-、3+、+、-。 */
private fun parseCharge(raw: String): Int? {
    val text = raw.trim()
    if (text.isEmpty()) return null
    val sign = when (text.last()) {
        '+' -> 1
        '-' -> -1
        else -> return null
    }
    val tail = text.dropLast(1).trim()
    val magnitude = if (tail.isEmpty()) 1 else tail.toIntOrNull() ?: return null
    return sign * magnitude
}

/**
 * 拆出末尾数字里属于电荷的那一位。
 *
 * 课本把电荷写在右上角（Fe³⁺、NH₄⁺、SO₄²⁻），压成一行纯文本就分不清末尾数字是下标还是电荷：
 * - 只有一位、去掉它正好剩一个元素符号 → 这是电荷（Fe3+、O2-、Cu2+）；
 * - 连着两位以上 → 最后一位是电荷，前面的留给下标（SO42-、Cr2O72-、Fe(CN)63-）；
 * - 其余（NH4+、MnO4-、HCO3-）→ 电荷为 1，数字仍留在化学式里。
 */
private fun splitChargeMagnitude(body: String): Pair<Int, String> {
    val digits = body.substring(body.indexOfLast { !it.isDigit() } + 1)
    if (digits.isEmpty()) return 1 to body
    if (digits.length >= 2) return digits.last().digitToInt() to body.dropLast(1)
    val rest = body.dropLast(1)
    return if (ELEMENT_SYMBOL.matches(rest)) digits.toInt() to rest else 1 to body
}

private fun makeSpecies(body: String, charge: Int): ChemSpecies? {
    val formula = body.trim()
    if (formula.isEmpty()) return null
    if (formula.equals("e", ignoreCase = true)) {
        return ChemSpecies("e", if (charge == 0) -1 else charge, isElectron = true)
    }
    if (parseFormula(formula).isEmpty()) return null
    return ChemSpecies(formula, charge)
}
