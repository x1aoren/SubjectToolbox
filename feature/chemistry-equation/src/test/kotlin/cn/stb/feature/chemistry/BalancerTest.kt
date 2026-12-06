package cn.stb.feature.chemistry

import androidx.compose.ui.text.TextRange
import cn.stb.core.model.ChemEquation
import cn.stb.core.model.containsElement
import cn.stb.core.model.parseFormula
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BalancerTest {

    private fun coefficients(input: String): List<Int> {
        val result = Balancer.balance(input)
        assertTrue("应当配平成功：$input，实际：$result", result is BalanceResult.Success)
        return (result as BalanceResult.Success).coefficients
    }

    @Test
    fun `水的合成`() {
        assertEquals(listOf(2, 1, 2), coefficients("H2 + O2 -> H2O"))
    }

    @Test
    fun `四氧化三铁的合成`() {
        assertEquals(listOf(3, 2, 1), coefficients("Fe + O2 -> Fe3O4"))
    }

    @Test
    fun `丙烷完全燃烧`() {
        assertEquals(listOf(1, 5, 3, 4), coefficients("C3H8 + O2 -> CO2 + H2O"))
    }

    @Test
    fun `氯酸钾分解`() {
        assertEquals(listOf(2, 2, 3), coefficients("KClO3 -> KCl + O2"))
    }

    @Test
    fun `电解水`() {
        assertEquals(listOf(2, 2, 1), coefficients("H2O -> H2 + O2"))
    }

    @Test
    fun `中和反应`() {
        assertEquals(listOf(1, 1, 1, 1), coefficients("NaOH + HCl -> NaCl + H2O"))
    }

    @Test
    fun `带括号的化学式`() {
        // Al2(SO4)3 的括号解析必须正确，否则铝原子数会算错
        assertEquals(listOf(2, 3, 1, 3), coefficients("Al + H2SO4 -> Al2(SO4)3 + H2"))
    }

    @Test
    fun `箭头写法兼容`() {
        assertEquals(listOf(2, 1, 2), coefficients("H2 + O2 → H2O"))
        assertEquals(listOf(2, 1, 2), coefficients("H2 + O2 = H2O"))
    }

    @Test
    fun `输入自带计量数也能配平且重复配平不累积`() {
        val first = Balancer.balance("4Fe + 3O2 -> 2Fe2O3")
        assertTrue(first is BalanceResult.Success)
        val r1 = first as BalanceResult.Success

        // 计量数应被剥掉，配平器自己算
        assertEquals(listOf(4, 3, 2), r1.coefficients)
        assertEquals(listOf("Fe", "O2"), r1.reactants)
        assertEquals(listOf("Fe2O3"), r1.products)

        // 把配平结果原样再配一次，系数必须一模一样（回归：曾经会把计量数越乘越大）
        val again = Balancer.balance("4Fe + 3O2 -> 2Fe2O3")
        assertEquals(r1.coefficients, (again as BalanceResult.Success).coefficients)
    }

    @Test
    fun `可逆号也能识别为分隔符`() {
        val result = Balancer.balance("N2 + 3H2 ⇌ 2NH3")
        assertTrue(result is BalanceResult.Success)
        assertEquals(listOf(1, 3, 2), (result as BalanceResult.Success).coefficients)
    }

    @Test
    fun `缺少生成物时给出失败而不是硬凑`() {
        val result = Balancer.balance("H2 + O2")
        assertTrue(result is BalanceResult.Failure)
    }

    @Test
    fun `元素不守恒时失败`() {
        val result = Balancer.balance("H2 + O2 -> Na")
        assertTrue(result is BalanceResult.Failure)
    }

    @Test
    fun `化学式解析计数`() {
        assertEquals(mapOf("Ca" to 1, "O" to 2, "H" to 2), parseFormula("Ca(OH)2"))
        assertEquals(mapOf("Al" to 2, "S" to 3, "O" to 12), parseFormula("Al2(SO4)3"))
        assertEquals(mapOf("Fe" to 3, "O" to 4), parseFormula("Fe3O4"))
    }

    @Test
    fun `按元素筛选方程式时不能按文本子串匹配`() {
        val equation = ChemEquation(
            reactants = listOf("Fe"),
            products = listOf("FeCl2", "H2"),
            condition = "",
            type = "置换反应",
            note = "",
        )
        assertTrue(equation.containsElement("Fe"))
        assertTrue(equation.containsElement("Cl"))

        // C 不能因为 Ca、Cl 里含有这个字母就被算进去
        val chlorine = ChemEquation(
            reactants = listOf("Cl2", "Ca(OH)2"),
            products = listOf("CaCl2", "Ca(ClO)2", "H2O"),
            condition = "",
            type = "化合反应",
            note = "",
        )
        assertFalse(chlorine.containsElement("C"))
        assertTrue(chlorine.containsElement("Ca"))
        assertTrue(chlorine.containsElement("Cl"))
    }

    @Test
    fun `离子方程式的电荷与原子同时守恒`() {
        // 沉淀、中和、气体、氧化还原、歧化各来一个
        assertEquals(listOf(1, 3, 1), coefficients("Fe3+ + 3OH- -> Fe(OH)3↓"))
        assertEquals(listOf(1, 1, 1), coefficients("Ag+ + Cl- -> AgCl↓"))
        assertEquals(listOf(1, 1, 1), coefficients("Ba2+ + SO4^2- -> BaSO4↓"))
        assertEquals(listOf(2, 1, 1, 1), coefficients("2H+ + CO3^2- -> H2O + CO2↑"))
        assertEquals(listOf(1, 2, 1, 1, 1), coefficients("Cl2 + OH- -> Cl- + ClO- + H2O"))
        assertEquals(
            listOf(1, 5, 8, 1, 5, 4),
            coefficients("MnO4- + Fe2+ + H+ -> Mn2+ + Fe3+ + H2O"),
        )
    }

    @Test
    fun `电荷写紧一点也能认`() {
        // 没有空格时仍然要分出「电荷的正号」和「项之间的加号」
        assertEquals(listOf(1, 1, 1), coefficients("Ag++Cl- -> AgCl↓"))
        assertEquals(listOf(1, 3, 1), coefficients("Fe3++3OH- -> Fe(OH)3"))
    }

    @Test
    fun `课本排版的上下标可以直接粘进来`() {
        assertEquals(listOf(1, 3, 1), coefficients("Fe³⁺ + 3OH⁻ → Fe(OH)₃↓"))
        assertEquals(listOf(1, 5, 8, 1, 5, 4), coefficients("MnO₄⁻ + 5Fe²⁺ + 8H⁺ → Mn²⁺ + 5Fe³⁺ + 4H₂O"))
    }

    @Test
    fun `氧化还原半反应认得电子`() {
        assertEquals(listOf(1, 1, 1), coefficients("Fe2+ -> Fe3+ + e-"))
        assertEquals(listOf(2, 1, 2), coefficients("Cl- -> Cl2 + e-"))
    }

    @Test
    fun `旁观离子给出提示而不是硬凑系数`() {
        val result = Balancer.balance("Na+ + Cl- + Ag+ + NO3- -> AgCl + Na+ + NO3-")
        assertTrue("应当失败：$result", result is BalanceResult.Failure)
    }

    @Test
    fun `电荷读法`() {
        assertEquals(ChemSpecies("Fe", 3), parseSpecies("Fe3+"))
        assertEquals(ChemSpecies("Al", 3), parseSpecies("Al3+"))
        assertEquals(ChemSpecies("NH4", 1), parseSpecies("NH4+"))
        assertEquals(ChemSpecies("SO4", -2), parseSpecies("SO42-"))
        assertEquals(ChemSpecies("Cr2O7", -2), parseSpecies("Cr2O72-"))
        assertEquals(ChemSpecies("HCO3", -1), parseSpecies("HCO3-"))
        assertEquals(ChemSpecies("MnO4", -1), parseSpecies("MnO4-"))
        assertEquals(ChemSpecies("SO4", -2), parseSpecies("SO4^2-"))
        assertEquals(ChemSpecies("H2O", 0), parseSpecies("H2O(l)"))
        assertEquals(ChemSpecies("e", -1, isElectron = true), parseSpecies("e-"))
    }

    @Test
    fun `有机式里的双键不会被当成箭头`() {
        assertEquals(listOf(1, 1, 1), coefficients("CH2=CH2 + Br2 -> CH2BrCH2Br"))
        // 没有箭头时仍然把等号当分隔符
        assertEquals(listOf(2, 1, 2), coefficients("H2 + O2 = H2O"))
    }

    @Test
    fun `搜索词按空格加号切开后逐个匹配`() {
        assertEquals(listOf("cl2", "h2o"), searchTokens("Cl2 + H2O"))
        assertEquals(listOf("h2o"), searchTokens("  H₂O  "))

        val eq = ChemEquation(
            reactants = listOf("Cl2"),
            products = listOf("H2O", "NaCl"),
            condition = "",
            type = "氧化还原反应",
            note = "",
        )
        assertTrue(searchTokens("Cl2 H2O").all { eq.matchesToken(it) })
        assertTrue(!eq.matchesToken("点燃"))
    }

    @Test
    fun `断开的位置和输入框排版用的是同一套规则`() {
        // 电荷紧贴化学式，只有两侧留空的那个 + 才是分隔符
        assertEquals(listOf("Fe3+", "3OH-"), terms("Fe3+ + 3OH-"))
        // 箭头也算分隔，-> 占两个字符
        assertEquals(listOf("H2", "O2", "H2O"), terms("H2 + O2 -> H2O"))
        assertEquals(listOf("Fe2+", "Fe3+", "e-"), terms("Fe2+ -> Fe3+ + e-"))
        // 有箭头时双键里的 = 不是分隔符；只有等号时才当箭头用
        assertEquals(listOf("CH2=CH2", "Br2", "CH2BrCH2Br"), terms("CH2=CH2 + Br2 -> CH2BrCH2Br"))
        assertEquals(listOf("H2", "O2", "H2O"), terms("H2 + O2 = H2O"))
    }

    @Test
    fun `电荷号码写在符号后面也认`() {
        assertEquals(ChemSpecies("Fe", 3), parseSpecies("Fe+3"))
        assertEquals(ChemSpecies("SO4", -2), parseSpecies("SO4-2"))
        assertEquals(listOf(1, 3, 1), coefficients("Fe+3 + 3OH- -> Fe(OH)3"))

        // 连写时也不能把下一个化学式的计量数当成电荷
        assertEquals(listOf("H2", "2O2"), terms("H2+2O2"))
        // 烷烃里的短横线是碳碳键，不是电荷
        assertEquals(ChemSpecies("CH3-CH3", 0), parseSpecies("CH3-CH3"))
    }

    @Test
    fun `数字和电荷号之间多打空格也当电荷`() {
        // 输入法常会在数字和符号之间留一个空格，显示和配平都得按电荷处理
        val split = splitCharge("Fe3 +")!!
        assertEquals("Fe", split.formula)
        assertEquals(3, split.charge)
        assertEquals(2, split.chargeStart)
        assertEquals(listOf("Fe3 +"), terms("Fe3 +"))
        assertEquals(listOf(1, 3, 1), coefficients("Fe3 + + 3OH- -> Fe(OH)3"))

        // 全角 ＋ － 先规范成 ASCII 再配平（输入框里也会实时换掉）
        assertEquals(listOf(1, 3, 1), coefficients("Fe3＋ + 3OH－ -> Fe(OH)3"))
    }

    @Test
    fun `显式上标槽 电荷写在 ^ 后面`() {
        assertEquals(ChemSpecies("Fe", 3), parseSpecies("Fe^3+"))
        assertEquals(ChemSpecies("OH", -1), parseSpecies("OH^-"))
        // 只按了 ^ 还没输完：先按空电荷处理，公式照常，屏幕上的 ^ 也不露出来
        val empty = splitCharge("Fe^")!!
        assertEquals("Fe", empty.formula)
        assertEquals(0, empty.charge)
        assertEquals(3, empty.chargeStart)
        assertEquals(2, empty.caretIndex)
        assertEquals(listOf(1, 3, 1), coefficients("Fe^3+ + 3OH^- -> Fe(OH)3"))
    }

    @Test
    fun `电荷键只往光标处插 不改动已有内容`() {
        val edit = ChemEdit.insert("Fe", TextRange(2), "^2+", spaced = false)
        assertEquals("Fe^2+", edit.text)
        assertEquals(5, edit.caret)

        // 已经有电荷时再按一次是接在后面，不会把原来那个换掉
        assertEquals("Fe^3+^2-", ChemEdit.insert("Fe^3+", TextRange(5), "^2-", spaced = false).text)
        // x 键只放一个空槽，后面自己打数字和符号
        assertEquals("Fe^", ChemEdit.insert("Fe", TextRange(2), "^", spaced = false).text)
    }

    @Test
    fun `电荷在项里的起始位置`() {
        // 这个下标就是输入框把字符抬到右上角的依据，错一位屏幕上就排错了
        assertEquals(2, splitCharge("Fe3+")!!.chargeStart)
        assertEquals(2, splitCharge("Cu2+")!!.chargeStart)
        assertEquals(3, splitCharge("SO42-")!!.chargeStart)
        assertEquals(3, splitCharge("NH4+")!!.chargeStart)
        assertEquals(3, splitCharge("H2O")!!.chargeStart)
        assertEquals(1, splitCharge("e-")!!.chargeStart)

        val explicit = splitCharge("SO4^2-")!!
        assertEquals(4, explicit.chargeStart)
        assertEquals(3, explicit.caretIndex)
        assertEquals(-2, explicit.charge)
    }

    @Test
    fun `键盘插入时箭头补空格、电荷紧贴`() {
        assertEquals("H2 + O2 → ", ChemEdit.insert("H2 + O2", TextRange(8), "→", spaced = true).text)
        assertEquals("SO4-", ChemEdit.insert("SO4", TextRange(3), "-", spaced = false).text)
        assertEquals("SO42", ChemEdit.insert("SO4", TextRange(3), "2", spaced = false).text)
    }

    private fun terms(text: String): List<String> =
        termRanges(text).map { text.substring(it.first, it.last + 1) }
}
