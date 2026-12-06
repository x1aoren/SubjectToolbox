package cn.stb.core.model

/**
 * 一条化学方程式。
 *
 * 放在 core:model 而不是 chemistry 模块里，是因为元素周期表的元素档案也要读同一份数据：
 * 点元素能看到「含该元素的常见方程式」，不必让两个 feature 互相依赖。
 */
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

/**
 * 化学式里是否出现某个元素。
 *
 * 不能用文本包含来判断：搜 "C" 时 "Cl2"、"CaO" 都会命中。
 * 这里和配平器共用 [parseFormula]，只认真正的元素符号。
 */
fun ChemEquation.containsElement(symbol: String): Boolean =
    (reactants + products).any { parseFormula(it).containsKey(symbol) }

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
