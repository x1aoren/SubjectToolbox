package cn.stb.feature.formula

import cn.stb.core.data.AssetReader
import org.json.JSONArray
import org.json.JSONObject

/** 左栏导航的末级：板块下的一个知识点，[count] 是挂在这个知识点下的公式条数。 */
data class FormulaTopic(val name: String, val count: Int)

/** 左栏导航的第二级：板块，含其下的知识点。 */
data class FormulaChapter(
    val name: String,
    val count: Int,
    val topics: List<FormulaTopic>,
)

/** 左栏导航的顶层：一个学科。 */
data class FormulaSubjectNav(
    val subject: String,
    val count: Int,
    val chapters: List<FormulaChapter>,
)

/** 一条公式在导航里需要的全部信息，[haystack] 是预先拼好的检索串。 */
private data class FormulaEntry(
    val subject: String,
    val chapter: String,
    val topics: List<String>,
    val haystack: String,
)

/**
 * 公式库由页面里的 KaTeX 直接渲染，Kotlin 侧负责左栏那份导航树。
 * 数据格式见 assets/content/formula/formulas.json，基础数据由 HuiTurn/Formula 整理，
 * 补充条目参考 drhuang.com 数理化公式大全。
 */
class FormulaRepository(private val assets: AssetReader) {

    private val entries: List<FormulaEntry> by lazy { parse() }

    fun rawJson(): String = assets.rawText(PATH)

    fun count(): Int = entries.size

    /**
     * 按「学科 → 板块 → 知识点」摊平成导航树，条数一并算好。
     *
     * 传入 [query] 时只统计命中的公式，导航树跟着搜索结果一起收窄；
     * 不传则是完整目录。
     */
    fun nav(query: String = ""): List<FormulaSubjectNav> {
        val keyword = query.trim()
        val source = if (keyword.isEmpty()) entries else entries.filter { matches(it.haystack, keyword) }

        val bySubject = linkedMapOf<String, MutableList<FormulaEntry>>()
        source.forEach { entry ->
            bySubject.getOrPut(entry.subject) { mutableListOf() }.add(entry)
        }

        return bySubject.map { (subject, formulas) ->
            val byChapter = linkedMapOf<String, MutableList<FormulaEntry>>()
            formulas.forEach { entry ->
                byChapter.getOrPut(entry.chapter) { mutableListOf() }.add(entry)
            }

            val order = CHAPTER_ORDER[subject].orEmpty()
            val dataOrder = byChapter.keys.toList()
            val sorted = byChapter.entries.sortedBy { entry ->
                val preferred = order.indexOf(entry.key)
                if (preferred >= 0) preferred else 1000 + dataOrder.indexOf(entry.key)
            }

            FormulaSubjectNav(
                subject = subject,
                count = formulas.size,
                chapters = sorted.map { (chapter, chapterEntries) ->
                    val topicCounts = linkedMapOf<String, Int>()
                    chapterEntries.forEach { entry ->
                        entry.topics.forEach { name ->
                            topicCounts[name] = (topicCounts[name] ?: 0) + 1
                        }
                    }
                    FormulaChapter(
                        name = chapter,
                        count = chapterEntries.size,
                        topics = topicCounts.map { FormulaTopic(it.key, it.value) },
                    )
                },
            )
        }
    }

    /**
     * 页面里按板块分节时也要用同一套顺序，所以把顺序表一并交给它，
     * 避免 Kotlin 和 JS 各维护一份中文板块名。
     */
    fun chapterOrderJson(): String {
        val json = JSONObject()
        CHAPTER_ORDER.forEach { (subject, chapters) ->
            json.put(subject, JSONArray(chapters))
        }
        return json.toString()
    }

    private fun parse(): List<FormulaEntry> {
        val array = assets.jsonObject(PATH).optJSONArray("formulas") ?: return emptyList()
        return (0 until array.length()).mapNotNull { index ->
            val formula = array.optJSONObject(index) ?: return@mapNotNull null
            FormulaEntry(
                subject = formula.optString("subject").ifBlank { "其他" },
                chapter = formula.optString("chapter").ifBlank { "未分类" },
                topics = topicsOf(formula),
                haystack = haystackOf(
                    name = formula.optString("name"),
                    plain = formula.optString("plain"),
                    latex = formula.optString("latex"),
                ),
            )
        }
    }

    /** 老数据没有 topics 时退回板块名，云端下发旧版本也不会出现空分组。 */
    private fun topicsOf(formula: JSONObject): List<String> {
        val array = formula.optJSONArray("topics")
        if (array != null) {
            val names = (0 until array.length()).map { array.optString(it) }.filter { it.isNotBlank() }
            if (names.isNotEmpty()) return names
        }
        val chapter = formula.optString("chapter").ifBlank { "未分类" }
        return listOf(chapter)
    }

    private companion object {
        const val PATH = "content/formula/formulas.json"

        /**
         * 检索串与 index.html 里的 haystack 必须一致，否则左栏和列表会出现
         * 「导航里没有、列表里有」这种对不上的情况。那边改了这里要跟着改。
         */
        fun haystackOf(name: String, plain: String, latex: String): String {
            val loose = latex
                .replace(Regex("""\\[a-zA-Z]+"""), "")
                .replace(Regex("""[{}^_\s]"""), "")
            return listOf(name, plain, latex.replace("\\", ""), loose)
                .joinToString(" ")
                .lowercase()
                .replace(Regex("\\s+"), " ")
        }

        /** 同样对齐 index.html 的 matches：连空格一起比，方便用户省略空格输入。 */
        fun matches(haystack: String, query: String): Boolean {
            val keyword = query.lowercase()
            if (keyword.isEmpty()) return true
            if (haystack.contains(keyword)) return true
            val compactHay = haystack.replace(Regex("\\s+"), "")
            val compactQuery = keyword.replace(Regex("\\s+"), "")
            return compactHay.contains(compactQuery)
        }

        /** 板块的展示顺序按教学进度排，数据里没提到的板块会落到末尾。 */
        val CHAPTER_ORDER = mapOf(
            "数学" to listOf(
                "代数", "几何", "集合与逻辑", "函数", "三角函数", "平面向量",
                "数列", "不等式", "立体几何", "解析几何", "计数原理", "概率统计", "导数", "复数",
            ),
            "物理" to listOf("基础", "力学", "热学", "电学", "光学", "原子物理", "近代物理"),
            "化学" to listOf("基础", "物质结构", "化学反应", "电化学", "物理化学", "有机化学"),
            "生物" to listOf("分子与细胞", "遗传与变异", "种群与生态系统"),
            "地理" to listOf("地球运动", "地图与等值线", "水文与气候", "农业与人口", "人口与城市"),
        )
    }
}
