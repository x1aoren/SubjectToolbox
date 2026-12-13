package cn.stb.feature.vocab

import cn.stb.core.data.DictDatabase
import cn.stb.core.data.VocabProgress
import cn.stb.core.data.VocabStore
import java.time.LocalDate

/** 练习方式。三种共用同一套队列与进度，切换只影响作答界面。 */
enum class VocabMode(val label: String, val hint: String) {
    FLIP("翻卡", "看单词想意思，翻面后自评"),
    CHOICE("选择", "四个释义选一个，答错会重练"),
    SPELL("拼写", "看释义把单词拼出来"),
}

/** 翻卡自评的三档。选择题与拼写只有对错，答对算 [KNOWN]、答错算 [UNKNOWN]。 */
enum class VocabGrade { KNOWN, VAGUE, UNKNOWN }

/** 队列里的一张卡。 */
data class StudyCard(
    val word: VocabWord,
    /** 来自词典「加入背诵计划」或生词本，而不是词书单元。 */
    val fromQueue: Boolean,
    /** 还没背过的新词（今天第一次见）。 */
    val isNew: Boolean,
    /** 本轮连续答对次数，够两次就移出本轮。 */
    val streak: Int = 0,
) {
    val key: String get() = word.key
}

/**
 * 复习调度：当日多轮 + 跨天复习。
 *
 * - 熟悉度 0..5：答对升一档、答错降一档，5 档视为已掌握、不再进队列。
 * - 跨天间隔按档位取 1 / 2 / 4 / 7 天，到期的词自动进「今日复习」。
 * - 当日多轮：答错或「模糊」的卡放回本轮队尾，连续答对两次才移出。
 *
 * 全部状态只写本地 `vocab.db`，不联网。
 */
object VocabScheduler {

    const val MAX_LEVEL = 5

    /** 各档位到下次复习的间隔（天）。0 档当天还要再练。 */
    private val INTERVALS = intArrayOf(0, 1, 2, 4, 7, 15)

    fun today(): Long = LocalDate.now().toEpochDay()

    fun intervalOf(level: Int): Int = INTERVALS[level.coerceIn(0, MAX_LEVEL)]

    /** 一次作答之后的进度。 */
    fun advance(
        old: VocabProgress?,
        word: String,
        grade: VocabGrade,
        today: Long,
        now: Long,
    ): VocabProgress {
        val base = old ?: VocabProgress(word.lowercase(), level = 0, dueDay = today, lastSeen = 0L)
        val level = when (grade) {
            VocabGrade.KNOWN -> (base.level + 1).coerceAtMost(MAX_LEVEL)
            VocabGrade.VAGUE -> base.level
            VocabGrade.UNKNOWN -> (base.level - 1).coerceAtLeast(0)
        }
        return base.copy(
            level = level,
            dueDay = today + intervalOf(level),
            lastSeen = now,
            correct = base.correct + if (grade == VocabGrade.KNOWN) 1 else 0,
            wrong = base.wrong + if (grade == VocabGrade.UNKNOWN) 1 else 0,
        )
    }

    /** 这次作答后这张卡要不要放回本轮队尾。 */
    fun shouldRepeat(card: StudyCard, grade: VocabGrade, newLevel: Int): Boolean = when {
        newLevel >= MAX_LEVEL -> false
        grade == VocabGrade.KNOWN -> card.streak + 1 < 2
        else -> true
    }
}

/** 按今天的情况组队列：待背队列 → 到期复习 → 新词。 */
class VocabQueueBuilder(
    private val deck: VocabDeck,
    private val store: VocabStore,
    private val dict: DictDatabase,
) {

    fun build(
        unitIds: List<String>,
        dailyNew: Int,
        includeProper: Boolean,
        today: Long,
    ): List<StudyCard> {
        val progress = store.allProgress()
        val cards = mutableListOf<StudyCard>()
        val seen = mutableSetOf<String>()

        // 1. 词典「加入背诵计划」与生词本里的词优先，它们是学生自己挑的
        for (key in store.queue()) {
            val word = externalWord(key) ?: continue
            if (!seen.add(word.key)) continue
            val record = progress[word.key]
            cards += StudyCard(word, fromQueue = true, isNew = record == null)
        }

        val selected = unitIds.flatMap { deck.unitOf(it)?.words.orEmpty() }
            .mapNotNull { deck.words.getOrNull(it) }
            .filter { includeProper || !it.proper }

        // 2. 到期复习：进度里 dueDay 已到、且还没掌握的词
        //    0 档（答错过的词）间隔为 0，当天就要再练，不能漏掉
        selected.filter { word ->
            val record = progress[word.key] ?: return@filter false
            record.level < VocabScheduler.MAX_LEVEL && record.dueDay <= today
        }.sortedWith(
            compareBy({ progress[it.key]?.dueDay ?: 0L }, { progress[it.key]?.level ?: 0 })
        ).forEach { word ->
                if (seen.add(word.key)) {
                    cards += StudyCard(word, fromQueue = false, isNew = false)
                }
            }

        // 3. 新词：还没有任何记录的词，按单元顺序取满每日上限
        if (dailyNew > 0) {
            var left = dailyNew
            for (word in selected) {
                if (left <= 0) break
                if (progress.containsKey(word.key)) continue
                if (!seen.add(word.key)) continue
                cards += StudyCard(word, fromQueue = false, isNew = true)
                left--
            }
        }

        return cards
    }

    /** 词书之外的词（生词本、词典加入的词）用词库补出释义与音标。 */
    fun externalWord(key: String): VocabWord? {
        deck.wordOf(key)?.let { return it }
        val lookup = dict.lookup(key) ?: return null
        val senses = lookup.translation.lines()
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .map { line ->
                val head = line.substringBefore(' ', "")
                if (head.endsWith(".") && head.length <= 8) {
                    VocabSense(head, line.removePrefix(head).trim())
                } else {
                    VocabSense("", line)
                }
            }
        if (senses.isEmpty()) return null
        return VocabWord(
            index = -1,
            word = lookup.word,
            phonetic = lookup.phonetic,
            senses = senses,
            unitId = "",
            proper = false,
        )
    }

    /** 生词本里的词（词典收藏的），一键导入待背队列。 */
    fun importWordbook(): Int {
        var added = 0
        val queued = store.queue().toSet()
        for (word in dict.savedWords()) {
            val key = word.lowercase()
            if (key in queued) continue
            store.enqueue(word)
            added++
        }
        return added
    }
}
