package cn.stb.feature.math

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.log10
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.math.tan

/**
 * 表达式 AST。
 *
 * 解析器是手写的递归下降：相比引入第三方求值库，手写能精确控制错误位置，
 * 也能让「隐式乘号」(2x、3(x+1)) 这种学生最常写的输入直接成立。
 */
sealed interface Expr {
    data class Num(val value: Double) : Expr
    data class Var(val name: String) : Expr
    data class Unary(val op: Char, val operand: Expr) : Expr
    data class Binary(val op: Char, val left: Expr, val right: Expr) : Expr
    data class Call(val name: String, val args: List<Expr>) : Expr
}

class ParseException(message: String, val position: Int) : Exception(message)

private sealed interface Token {
    data class Num(val value: Double) : Token
    data class Ident(val name: String) : Token
    data class Op(val symbol: Char) : Token
    data object LParen : Token
    data object RParen : Token
    data object Comma : Token
}

/** 解析器认识的函数名。滑块变量名也会拿它做保留字检查，所以不能是 private。 */
internal val FUNCTION_NAMES = setOf("sin", "cos", "tan", "ln", "lg", "log", "sqrt", "abs", "exp")

/**
 * 字母串的切分规则：函数名与常数优先（最长匹配），剩下的每个字母都是一个独立变量。
 *
 * 学生写 `2ab`、`πr`、`3xy` 时不该被逼着再按一次 ×，所以字母连写一律按相乘处理；
 * 只有整段恰好是 `sin`、`log`、`pi` 这类名字时才保持整体。解析器与显示层共用这一条规则，
 * 避免 `xsqrt(x)` 这种写法两边理解不一致。
 */
private val MULTI_CHAR_IDENTIFIERS: List<String> =
    (FUNCTION_NAMES + "pi").sortedByDescending { it.length }

internal fun splitIdentifierRun(run: String): List<String> {
    val out = ArrayList<String>(run.length)
    var i = 0
    while (i < run.length) {
        val named = MULTI_CHAR_IDENTIFIERS.firstOrNull { run.startsWith(it, i) }
        if (named != null) {
            out += named
            i += named.length
        } else {
            out += run[i].toString()
            i += 1
        }
    }
    return out
}

private fun tokenize(input: String): List<Token> {
    val out = mutableListOf<Token>()
    var i = 0
    while (i < input.length) {
        val c = input[i]
        when {
            c.isWhitespace() -> i++

            c.isDigit() || c == '.' -> {
                val start = i
                while (i < input.length && (input[i].isDigit() || input[i] == '.')) i++
                val text = input.substring(start, i)
                val value = text.toDoubleOrNull()
                    ?: throw ParseException("数字写错了：$text", start)
                out += Token.Num(value)
            }

            c.isLetter() -> {
                val start = i
                while (i < input.length && input[i].isLetter()) i++
                // 字母连写：函数名 / 常数之外逐字母拆成相乘的变量（2ab 就是 2*a*b）
                splitIdentifierRun(input.substring(start, i)).forEach { out += Token.Ident(it) }
            }

            c in "+-*/^" -> { out += Token.Op(c); i++ }
            c == '×' || c == '·' -> { out += Token.Op('*'); i++ }
            c == '÷' -> { out += Token.Op('/'); i++ }
            c == '−' -> { out += Token.Op('-'); i++ }
            c == '(' -> { out += Token.LParen; i++ }
            c == ')' -> { out += Token.RParen; i++ }
            c == ',' -> { out += Token.Comma; i++ }

            else -> throw ParseException("看不懂这个符号：$c", i)
        }
    }
    return out
}

private class Parser(private val tokens: List<Token>) {
    private var pos = 0

    fun parse(): Expr {
        if (tokens.isEmpty()) throw ParseException("还没有输入表达式", 0)
        val result = expression()
        if (pos < tokens.size) throw ParseException("多余的内容", pos)
        return result
    }

    private fun peek(): Token? = tokens.getOrNull(pos)

    private fun expression(): Expr {
        var left = term()
        while (true) {
            val t = peek()
            if (t is Token.Op && (t.symbol == '+' || t.symbol == '-')) {
                pos++
                left = Expr.Binary(t.symbol, left, term())
            } else return left
        }
    }

    private fun term(): Expr {
        var left = unary()
        while (true) {
            val t = peek()
            when {
                t is Token.Op && (t.symbol == '*' || t.symbol == '/') -> {
                    pos++
                    left = Expr.Binary(t.symbol, left, unary())
                }
                // 隐式乘号：2x、3(x+1)、x sin(x)
                t is Token.Num || t is Token.Ident || t is Token.LParen -> {
                    left = Expr.Binary('*', left, unary())
                }
                else -> return left
            }
        }
    }

    private fun unary(): Expr {
        val t = peek()
        if (t is Token.Op && (t.symbol == '-' || t.symbol == '+')) {
            pos++
            return Expr.Unary(t.symbol, unary())
        }
        return power()
    }

    private fun power(): Expr {
        val base = primary()
        val t = peek()
        if (t is Token.Op && t.symbol == '^') {
            pos++
            // 右结合，且 -x^2 解析为 -(x^2)
            return Expr.Binary('^', base, unary())
        }
        return base
    }

    private fun primary(): Expr {
        val t = peek() ?: throw ParseException("表达式不完整", pos)
        return when (t) {
            is Token.Num -> { pos++; Expr.Num(t.value) }

            is Token.Ident -> {
                pos++
                val name = t.name
                if (peek() is Token.LParen && name in FUNCTION_NAMES) {
                    pos++
                    val args = mutableListOf<Expr>()
                    if (peek() !is Token.RParen) {
                        args += expression()
                        while (peek() is Token.Comma) { pos++; args += expression() }
                    }
                    if (peek() !is Token.RParen) throw ParseException("括号没有闭合", pos)
                    pos++
                    Expr.Call(name, args)
                } else if (name in FUNCTION_NAMES) {
                    // 字母连写会把 sinx 拆成 sin、x；这时与其悄悄算出一个 NaN，
                    // 不如直接告诉学生函数名后面要跟括号。
                    throw ParseException("$name 是函数，后面要跟括号，例如 ${name}(x)", pos)
                } else {
                    when (name) {
                        "pi", "π" -> Expr.Num(PI)
                        "e" -> Expr.Num(kotlin.math.E)
                        else -> Expr.Var(name)
                    }
                }
            }

            is Token.LParen -> {
                pos++
                val inner = expression()
                if (peek() !is Token.RParen) throw ParseException("括号没有闭合", pos)
                pos++
                inner
            }

            else -> throw ParseException("这里应该是一个数字或变量", pos)
        }
    }
}

fun parseExpression(input: String): Expr = Parser(tokenize(input.replace(" ", ""))).parse()

/**
 * [index] 处的字母解析成的标识符，用来判断 `sqrt(`、`abs(` 是不是一个函数调用的开头。
 * 必须和 [splitIdentifierRun] 用同一套规则：`xsqrt(x)` 解析成 x·√x，显示层也要画成 `x√x`。
 */
internal fun identifierAt(text: String, index: Int): String? {
    if (index !in text.indices || !text[index].isLetter()) return null
    var start = index
    while (start > 0 && text[start - 1].isLetter()) start--
    var end = index
    while (end < text.length && text[end].isLetter()) end++

    var offset = start
    for (token in splitIdentifierRun(text.substring(start, end))) {
        if (offset == index) return token
        offset += token.length
        if (offset > index) return null
    }
    return null
}

/**
 * 表达式里是否还出现名为 [name] 的独立标识符。
 *
 * 不能拿整段文字做正则匹配：`2ab` 里的 a、b 前后都紧贴字母，按「前后不是字母」判会漏掉，
 * 自动滑块就会被误删。这里按解析器的切分规则逐个字母串比对。
 */
internal fun expressionContainsIdentifier(text: String, name: String): Boolean {
    if (name.isEmpty()) return false
    var i = 0
    while (i < text.length) {
        if (!text[i].isLetter()) {
            i++
            continue
        }
        val start = i
        while (i < text.length && text[i].isLetter()) i++
        if (splitIdentifierRun(text.substring(start, i)).contains(name)) return true
    }
    return false
}

fun Expr.variables(): List<String> {
    val found = linkedSetOf<String>()
    fun walk(e: Expr) {
        when (e) {
            is Expr.Num -> Unit
            is Expr.Var -> found += e.name
            is Expr.Unary -> walk(e.operand)
            is Expr.Binary -> { walk(e.left); walk(e.right) }
            is Expr.Call -> e.args.forEach(::walk)
        }
    }
    walk(this)
    return found.toList()
}

fun Expr.eval(x: Double, params: Map<String, Double> = emptyMap(), y: Double = Double.NaN): Double = when (this) {
    is Expr.Num -> value
    is Expr.Var -> when (name) {
        "x" -> x
        "y" -> y
        else -> params[name] ?: Double.NaN
    }
    is Expr.Unary -> {
        val v = operand.eval(x, params, y)
        if (op == '-') -v else v
    }
    is Expr.Binary -> {
        val l = left.eval(x, params, y)
        val r = right.eval(x, params, y)
        when (op) {
            '+' -> l + r
            '-' -> l - r
            '*' -> l * r
            '/' -> l / r
            '^' -> {
                // 负底数的分数次幂在实数域无意义，直接给 NaN 而不是 NaN 崩溃
                if (l < 0 && r != r.toInt().toDouble()) Double.NaN else Math.pow(l, r)
            }
            else -> Double.NaN
        }
    }
    is Expr.Call -> {
        val a = args.firstOrNull()?.eval(x, params, y) ?: Double.NaN
        when (name) {
            "sin" -> sin(a)
            "cos" -> cos(a)
            "tan" -> tan(a)
            "ln" -> ln(a)
            "lg", "log" -> log10(a)
            "sqrt" -> if (a < 0) Double.NaN else sqrt(a)
            "abs" -> abs(a)
            "exp" -> exp(a)
            else -> Double.NaN
        }
    }
}

/* ------------------------------------------------------------------
 * 曲线定义：显式 y=f(x) 与隐式 F(x,y)=0
 * ---------------------------------------------------------------- */

sealed interface CurveDef {
    /** y = f(x)，逐点采样，能正确处理渐近线断开 */
    data class Explicit(val f: Expr) : CurveDef

    /** F(x,y) = 0，圆、椭圆这类一个 x 对应两个 y 的曲线只能这么画 */
    data class Implicit(val f: Expr) : CurveDef
}

/**
 * 解析一行输入，模式由用户在界面上显式切换（点击 f(x) / F(x,y) 标签）。
 *
 * 显式模式：
 * - 普通表达式 → y = f(x)
 * - 「y = 表达式」→ 也按显式处理，享受渐近线断开的画质
 * - 出现别的等号 → 报错，并提示切到隐式（而不是猜出一个奇怪的隐函数）
 *
 * 隐式模式：
 * - 普通表达式 → 当作 F(x,y) = 0
 * - 含等号 → 移项成 F = 左 − 右 = 0，学生可以直接照书写方程
 */
internal fun parseCurve(mode: FnMode, raw: String): CurveDef {
    // 末尾的 {0,10} 是定义域，不是表达式的一部分；写坏了在这里就报错
    val suffix = DomainSuffix.parse(raw)
    suffix.error?.let { throw ParseException(it, suffix.expr.length) }
    val text = suffix.expr.trim()
    if (mode == FnMode.IMPLICIT) {
        if (text.isEmpty()) throw ParseException("还没有输入表达式", 0)
        val eq = text.indexOf('=')
        if (eq < 0) return CurveDef.Implicit(parseExpression(text))

        val lhs = text.substring(0, eq).trim()
        val rhs = text.substring(eq + 1).trim()
        if (lhs.isEmpty()) throw ParseException("等号左边是空的", eq)
        if (rhs.isEmpty()) throw ParseException("等号右边是空的", eq)
        return CurveDef.Implicit(Expr.Binary('-', parseExpression(lhs), parseExpression(rhs)))
    }

    // 显式：允许「y = ...」，但不接受别的等号
    val eq = text.indexOf('=')
    if (eq < 0) return explicitCurve(text)

    val lhs = text.substring(0, eq).trim()
    val rhs = text.substring(eq + 1).trim()
    if (lhs == "y") {
        if (rhs.isEmpty()) throw ParseException("等号右边是空的", eq)
        return explicitCurve(rhs)
    }
    throw ParseException("显式函数不能含等号，点上方 f(x) 可切换为隐式方程", eq)
}

/**
 * 显式函数的表达式必须只含 x：出现 y 说明学生其实想画方程，
 * 与其画出一条空图还不如直接提示切换模式。
 */
private fun explicitCurve(text: String): CurveDef {
    val expr = parseExpression(text)
    if (expr.variables().contains("y")) {
        throw ParseException("显式函数里不能出现 y；点上方 f(x) 可切换为隐式方程", 0)
    }
    return CurveDef.Explicit(expr)
}

fun CurveDef.variables(): List<String> = when (this) {
    is CurveDef.Explicit -> f.variables()
    is CurveDef.Implicit -> f.variables()
}

/**
 * 用 marching squares 提取 F(x,y)=0 的等值线。
 *
 * 显式采样对「一个 x 两个 y」的曲线无能为力（圆、椭圆、双曲线），
 * 所以在网格上求值、按符号变化插值出线段。每个格子独立出一小段，
 * 相邻线段端点重合，圆头线帽会把它们连成光滑曲线。
 */
fun sampleImplicit(
    f: (Double, Double) -> Double,
    xMin: Double,
    xMax: Double,
    yMin: Double,
    yMax: Double,
    cols: Int = 180,
    rows: Int = 180,
    maxSegments: Int = Int.MAX_VALUE,
    isActive: () -> Boolean = { true },
    refineDepth: Int = 0,
): List<List<Pair<Double, Double>>> {
    if (cols <= 0 || rows <= 0 || xMax <= xMin || yMax <= yMin) return emptyList()

    val segments = ArrayList<List<Pair<Double, Double>>>(cols * 4)
    val dx = (xMax - xMin) / cols
    val dy = (yMax - yMin) / rows

    /**
     * 提取一个格子；[depth] 只用于自适应细分。
     *
     * 仅凭四个角变号就连线，会在一个格子跨越多条等值线时拼出假闭环。sin(x*y)
     * 在远离原点时最容易触发：零线是 xy=kπ 的双曲线，而不是一团小圆圈。
     * 因此再检查线段中点的真实函数值；不符合线性插值结果就把格子四等分，
     * 到指定深度仍不可靠时宁可不画，也不把猜测的拓扑提交给平滑与绘制。
     */
    fun emitCell(
        x0: Double,
        y0: Double,
        x1: Double,
        y1: Double,
        v0: Double,
        v1: Double,
        v2: Double,
        v3: Double,
        depth: Int,
    ) {
        if (segments.size >= maxSegments) return
        // 任何一角未定义就整格跳过，避免在渐近线附近画出假线
        if (v0.isNaN() || v1.isNaN() || v2.isNaN() || v3.isNaN()) return

        var idx = 0
        if (v0 > 0) idx = idx or 1
        if (v1 > 0) idx = idx or 2
        if (v2 > 0) idx = idx or 4
        if (v3 > 0) idx = idx or 8
        if (idx == 0 || idx == 15) return

        val dx = x1 - x0
        val dy = y1 - y0
        // 四条边上的零点位置
        val bx = x0 + dx * fraction(v0, v1); val by = y0
        val rx = x1; val ry = y0 + dy * fraction(v1, v2)
        val tx = x0 + dx * fraction(v3, v2); val ty = y1
        val lx = x0; val ly = y0 + dy * fraction(v0, v3)

        val cellSegments = ArrayList<List<Pair<Double, Double>>>(2)
        fun add(ax: Double, ay: Double, cx: Double, cy: Double) {
            cellSegments += listOf(ax to ay, cx to cy)
        }

        when (idx) {
            1, 14 -> add(lx, ly, bx, by)
            2, 13 -> add(bx, by, rx, ry)
            3, 12 -> add(lx, ly, rx, ry)
            4, 11 -> add(rx, ry, tx, ty)
            6, 9 -> add(bx, by, tx, ty)
            7, 8 -> add(lx, ly, tx, ty)
            // 5 和 10 是鞍点，先用一种连法；中点校验失败时会自动细分
            5 -> { add(lx, ly, tx, ty); add(bx, by, rx, ry) }
            10 -> { add(lx, ly, bx, by); add(rx, ry, tx, ty) }
        }

        if (refineDepth > 0 && cellSegments.isNotEmpty()) {
            val scale = maxOf(abs(v0), abs(v1), abs(v2), abs(v3), 1e-9)
            val reliable = cellSegments.all { segment ->
                val a = segment[0]
                val b = segment[1]
                val midpoint = f((a.first + b.first) / 2, (a.second + b.second) / 2)
                midpoint.isFinite() && abs(midpoint) <= scale * 0.08
            }
            if (!reliable) {
                if (depth >= refineDepth) return

                val xm = (x0 + x1) / 2
                val ym = (y0 + y1) / 2
                val bottom = f(xm, y0)
                val right = f(x1, ym)
                val top = f(xm, y1)
                val left = f(x0, ym)
                val center = f(xm, ym)
                emitCell(x0, y0, xm, ym, v0, bottom, center, left, depth + 1)
                emitCell(xm, y0, x1, ym, bottom, v1, right, center, depth + 1)
                emitCell(x0, ym, xm, y1, left, center, top, v3, depth + 1)
                emitCell(xm, ym, x1, y1, center, right, v2, top, depth + 1)
                return
            }
        }
        segments.addAll(cellSegments)
    }

    var lower = DoubleArray(cols + 1) { c -> f(xMin + c * dx, yMin) }

    for (r in 0 until rows) {
        // 线段太多或上层已被取消（新手势取代了这次计算）就尽早收工：
        // 已经采到的线照常返回，不会留下空画布。
        if (segments.size >= maxSegments) return segments
        if (r % 8 == 0 && !isActive()) return segments

        val y0 = yMin + r * dy
        val y1 = y0 + dy
        val upper = DoubleArray(cols + 1) { c -> f(xMin + c * dx, y1) }

        for (c in 0 until cols) {
            val x0 = xMin + c * dx
            emitCell(
                x0 = x0,
                y0 = y0,
                x1 = x0 + dx,
                y1 = y1,
                v0 = lower[c],
                v1 = lower[c + 1],
                v2 = upper[c + 1],
                v3 = upper[c],
                depth = 0,
            )
        }
        lower = upper
    }
    return segments
}

/** 在 a→b 之间按符号变化线性插值，返回 0..1 的比例。 */
private fun fraction(a: Double, b: Double): Double {
    val d = a - b
    return if (abs(d) < 1e-12) 0.5 else (a / d).coerceIn(0.0, 1.0)
}

/**
 * 采样成若干段折线。
 *
 * 关键在断点处理：`tan(x)`、`1/x` 这类函数如果直接逐点连线，会在渐近线处画出一条
 * 竖直假线。这里的判定是「相邻两点都在可视区外，且跳到另一侧」就断开。
 *
 * 采样点数由 UI 按画布像素宽度给出：[count] 越大折线越平滑。计算可能被上层取消
 * （拖动时新手势会替换旧计算），[isActive] 返回 false 时提前收工并返回已采到的部分。
 */
fun Expr.sampleSegments(
    xMin: Double,
    xMax: Double,
    count: Int,
    params: Map<String, Double>,
    yMin: Double,
    yMax: Double,
    isActive: () -> Boolean = { true },
): List<List<Pair<Double, Double>>> {
    val segments = mutableListOf<List<Pair<Double, Double>>>()
    var current = mutableListOf<Pair<Double, Double>>()
    val span = (yMax - yMin).coerceAtLeast(1e-9)
    var previous: Double? = null

    for (i in 0..count) {
        if (i % 256 == 0 && !isActive()) break

        val x = xMin + (xMax - xMin) * i / count
        val y = eval(x, params)

        if (!y.isFinite()) {
            if (current.size > 1) segments += current
            current = mutableListOf()
            previous = null
            continue
        }

        // 远到没边的点不画，避免把纵轴压扁。
        // 判定必须相对当前视野而不是相对 0：深度放大到 y 远离原点时（例如看 x^2 在 y≈100 附近），
        // 以 |y| 为准会把视野里的点全部当成「太远」丢掉，整条曲线就画不出来。
        if (y < yMin - span * 50 || y > yMax + span * 50) {
            if (current.size > 1) segments += current
            current = mutableListOf()
            previous = y
            continue
        }

        val p = previous
        if (p != null && abs(y - p) > span * 2 && (y < yMin || y > yMax) && (p < yMin || p > yMax)) {
            // 跨越渐近线，断开
            if (current.size > 1) segments += current
            current = mutableListOf()
        }

        current += x to y
        previous = y
    }
    if (current.size > 1) segments += current
    return segments
}

