package cn.stb.feature.vocab

import android.content.Context
import cn.stb.core.data.AssetReader
import org.json.JSONObject

/** 一个义项：词性 + 释义。教材词表里一个词常有多个词性。 */
data class VocabSense(val pos: String, val meaning: String)

/** 词书里的一个词。 */
data class VocabWord(
    val index: Int,
    val word: String,
    val phonetic: String,
    val senses: List<VocabSense>,
    val unitId: String,
    /** 人名、地名、书名等专有名词，默认不进背诵队列。 */
    val proper: Boolean,
) {
    /** 进度表的主键：词形小写。 */
    val key: String get() = word.lowercase()

    /** 选择题选项用的主释义（第一个义项，不带词性）。 */
    val primary: String get() = senses.firstOrNull()?.meaning.orEmpty()

    /** 词卡上展示的完整释义。 */
    val plain: String get() = senses.joinToString(" / ") { "${it.pos} ${it.meaning}".trim() }
}

data class VocabUnit(val id: String, val name: String, val words: List<Int>)

data class VocabBook(val id: String, val name: String, val units: List<VocabUnit>)

/**
 * 词书：人教版 7 册（必修一~三 + 选择性必修一~四）的单词表。
 *
 * 数据由 `tools/vocab/enrich_vocab.py` 生成到 `content/english/vocab.json`，
 * 走内容热更新通道——换词表不用发版。
 */
data class VocabDeck(
    val title: String,
    val books: List<VocabBook>,
    val words: List<VocabWord>,
) {
    private val byKey: Map<String, VocabWord> = words.associateBy { it.key }
    private val unitsById: Map<String, VocabUnit> =
        books.flatMap { it.units }.associateBy { it.id }

    fun wordOf(key: String): VocabWord? = byKey[key.lowercase()]

    fun unitOf(unitId: String): VocabUnit? = unitsById[unitId]

    val allUnits: List<VocabUnit> get() = books.flatMap { it.units }
}

/** 读词书 JSON。解析失败返回 null，由界面给出「词书缺失」的空状态。 */
class VocabRepository(context: Context) {

    private val reader = AssetReader(context.applicationContext)

    fun load(): VocabDeck? = runCatching { parse(reader.jsonObject(PATH)) }.getOrNull()

    private fun parse(root: JSONObject): VocabDeck {
        val wordsArray = root.getJSONArray("words")
        val words = ArrayList<VocabWord>(wordsArray.length())
        for (i in 0 until wordsArray.length()) {
            val o = wordsArray.getJSONObject(i)
            val sensesArray = o.optJSONArray("s")
            val senses = buildList {
                for (j in 0 until (sensesArray?.length() ?: 0)) {
                    val s = sensesArray!!.getJSONObject(j)
                    add(VocabSense(s.optString("pos"), s.optString("m")))
                }
            }
            words += VocabWord(
                index = i,
                word = o.getString("w"),
                phonetic = o.optString("p"),
                senses = senses,
                unitId = o.optString("u"),
                proper = o.optInt("x") == 1,
            )
        }

        val booksArray = root.getJSONArray("books")
        val books = buildList {
            for (i in 0 until booksArray.length()) {
                val b = booksArray.getJSONObject(i)
                val unitsArray = b.getJSONArray("units")
                val units = buildList {
                    for (j in 0 until unitsArray.length()) {
                        val u = unitsArray.getJSONObject(j)
                        val ids = buildList {
                            val arr = u.getJSONArray("words")
                            for (k in 0 until arr.length()) add(arr.getInt(k))
                        }
                        add(VocabUnit(u.getString("id"), u.getString("name"), ids))
                    }
                }
                add(VocabBook(b.getString("id"), b.getString("name"), units))
            }
        }

        return VocabDeck(root.optString("title", "词书"), books, words)
    }

    private companion object {
        const val PATH = "content/english/vocab.json"
    }
}
