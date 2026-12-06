package cn.stb.core.data

import cn.stb.core.model.ChemEquation
import org.json.JSONArray

/**
 * 化学方程式的只读仓库。
 *
 * 方程式库与元素周期表都要用这份数据，所以放在 core:data 而不是某个 feature 里。
 * assets 里是紧凑的短键（r / p / c / t / n），解析一次后缓存。
 */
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
