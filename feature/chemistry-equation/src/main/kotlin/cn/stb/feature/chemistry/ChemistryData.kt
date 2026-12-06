package cn.stb.feature.chemistry

import cn.stb.core.model.ChemEquation
import cn.stb.core.model.parseFormula
import kotlin.math.abs
import kotlin.math.roundToInt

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
     * 按加号拆项。加号与电荷的正号分不开，规则见 [termRanges]。
     */
    private fun splitTerms(side: String): List<String> =
        termRanges(side, equalsIsArrow = false)
            .map { side.substring(it.first, it.last + 1).stripCoefficient() }
            .filter { it.isNotEmpty() }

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

private const val ARROW_CHARS = "→⇌⇋⇄⇆⟶➝"

/**
 * 这一位是不是「加号」而不是离子电荷的正号。
 *
 * 紧贴化学式、后面就断开的那个是电荷（Ag+、Fe3+）；两侧留空的（ + ）、
 * 以及后面紧跟下一个化学式的（H2+O2）才是加号。输入框排版和配平器共用这一条。
 * 数字写在符号后面也算电荷（Fe+3），只要这串数字一直到这一项结束。
 * 整句最后一个加号（哪怕前面多打了一个空格）也只能是电荷——加号后面没有东西可连。
 */
private fun isSeparatorPlus(text: String, index: Int): Boolean {
    val prev = text.getOrNull(index - 1)
    val next = text.getOrNull(index + 1)
    if (next == null) return false
    if (prev == null) return true
    if (prev.isWhitespace()) {
        // 空格 + 加号 + 空格 + 加号（Fe3 + + 3OH-）：前一个紧跟在化学式后面，是电荷
        return !followedBySeparator(text, index + 1)
    }
    if (prev == '+' || prev == '-') return true
    if (next.isWhitespace()) return false
    if (next == '+' || next == '-' || next in "=＝→⇌⟶>") return false
    if (next.isDigit() && digitsEndTerm(text, index + 1)) return false
    return true
}

/**
 * 跳过空白后，这一位马上又是加号、箭头或已经到结尾——说明刚看到的符号其实是电荷，
 * 真正的分隔符在它后面（或者这一项就这么结束了）。
 */
private fun followedBySeparator(text: String, from: Int): Boolean {
    var i = from
    while (i < text.length && text[i].isWhitespace()) i++
    if (i >= text.length) return true
    val c = text[i]
    return c == '+' || c == '=' || c == '＝' || c in ARROW_CHARS ||
        (c == '-' && text.getOrNull(i + 1) == '>')
}

/** 从 [from] 起的数字串是不是一直排到这一项结束（空白、加号、箭头都算结束）。 */
private fun digitsEndTerm(text: String, from: Int): Boolean {
    var i = from
    while (i < text.length && text[i].isDigit()) i++
    if (i >= text.length) return true
    val next = text[i]
    return next.isWhitespace() || next == '+' || next == '=' || next == '＝' ||
        next in ARROW_CHARS || (next == '-' && text.getOrNull(i + 1) == '>')
}

/** 箭头在 [index] 处的长度，0 表示这里不是箭头。-> 占两个字符，其余箭头各占一个。 */
private fun arrowLengthAt(text: String, index: Int, equalsIsArrow: Boolean): Int {
    if (text[index] == '-' && text.getOrNull(index + 1) == '>') return 2
    if (text[index] in ARROW_CHARS) return 1
    if (equalsIsArrow && (text[index] == '=' || text[index] == '＝')) return 1
    return 0
}

/**
 * 按「项」切分一段方程式，返回每一项在原文里的下标范围（已去掉两侧空白）。
 *
 * 切法与配平器完全一致，输入框的排版才有意义：屏幕上被抬到右上角的数字，
 * 正是配平器当成电荷去算的那个数字。
 *
 * 等号只有整句里没有箭头时才算分隔符——烯烃里的双键也写作 CH2=CH2。
 *
 * @param equalsIsArrow 由调用方决定等号算不算箭头：配平器已经先把箭头统一过，
 * 剩下的 = 一定是双键；输入框排版则要先看整句里有没有箭头。
 */
internal fun termRanges(
    text: String,
    equalsIsArrow: Boolean = text.indices.none { arrowLengthAt(text, it, equalsIsArrow = false) > 0 },
): List<IntRange> {
    val ranges = mutableListOf<IntRange>()

    fun addTerm(from: Int, until: Int) {
        var start = from
        var end = until - 1
        while (start <= end && text[start].isWhitespace()) start++
        while (end >= start && text[end].isWhitespace()) end--
        if (start <= end) ranges += start..end
    }

    var start = 0
    var i = 0
    while (i < text.length) {
        val arrow = arrowLengthAt(text, i, equalsIsArrow)
        when {
            arrow > 0 -> {
                addTerm(start, i)
                i += arrow
                start = i
            }

            text[i] == '+' && isSeparatorPlus(text, i) -> {
                addTerm(start, i)
                i++
                start = i
            }

            else -> i++
        }
    }
    addTerm(start, text.length)
    return ranges
}

/**
 * 一项拆出来的两段：化学式与电荷，以及电荷从第几个字符开始。
 *
 * [chargeStart] 就是输入框把字符抬到右上角的依据；没电荷时等于项长。
 * 电荷带了 ^ 写法时，[caretIndex] 指向那个 ^（排版时藏起来）。
 */
internal data class ChargeSplit(
    val formula: String,
    val charge: Int,
    val chargeStart: Int,
    val caretIndex: Int = -1,
)

/**
 * 把一项拆成化学式与电荷；电荷写法看不懂时返回 null。
 *
 * `^` 后面的内容可以还没输完（比如只按了 ^ 还没打数字），这时按「电荷为空」处理，
 * 屏幕上那个上标槽只留空位，不至于把整项排版打乱或把 ^ 露出来。
 */
internal fun splitCharge(text: String): ChargeSplit? {
    val caret = text.indexOf('^')
    if (caret >= 0) {
        val rest = text.substring(caret + 1)
        val charge = if (rest.isEmpty()) 0 else parseCharge(rest) ?: return null
        return ChargeSplit(
            formula = text.substring(0, caret),
            charge = charge,
            chargeStart = caret + 1,
            caretIndex = caret,
        )
    }

    val tail = text.lastOrNull() ?: return null
    if (tail == '+' || tail == '-') {
        val sign = if (tail == '+') 1 else -1
        // 数字和符号之间可能多打了一个空格（Fe3 +），先去掉再判断
        val body = text.dropLast(1).trimEnd()
        val (magnitude, formula) = splitChargeMagnitude(body)
        return ChargeSplit(formula, sign * magnitude, chargeStart = formula.length)
    }

    // 数字写在符号后面（Fe+3、SO4-2）也认：符号前是化学式，符号后整段都是电荷的数字
    val signIndex = text.indexOfLast { it == '+' || it == '-' }
    if (signIndex > 0) {
        val digits = text.substring(signIndex + 1)
        if (digits.length in 1..2 && digits.all { it.isDigit() }) {
            val sign = if (text[signIndex] == '+') 1 else -1
            return ChargeSplit(text.substring(0, signIndex), sign * digits.toInt(), signIndex)
        }
    }
    return ChargeSplit(text, 0, chargeStart = text.length)
}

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

    val split = splitCharge(text) ?: return null
    return makeSpecies(split.formula, split.charge)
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
