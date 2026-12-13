package cn.stb.core.data

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper

/** 一个词的学习进度。 */
data class VocabProgress(
    /** 词形，统一小写；词书更新后词形不变就还能对上。 */
    val word: String,
    /** 熟悉度：0 = 还没记住，1..4 = 复习档位，5 = 已掌握不再复习。 */
    val level: Int,
    /** 下次复习的日期（epoch day），到期的词进入「今日复习」。 */
    val dueDay: Long,
    /** 上次练习的时间戳（毫秒）。 */
    val lastSeen: Long,
    val correct: Int = 0,
    val wrong: Int = 0,
)

private class VocabDb(context: Context) : SQLiteOpenHelper(context, "vocab.db", null, 1) {

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL(
            """
            CREATE TABLE progress(
                word TEXT PRIMARY KEY,
                level INTEGER NOT NULL DEFAULT 0,
                due_day INTEGER NOT NULL DEFAULT 0,
                last_seen INTEGER NOT NULL DEFAULT 0,
                correct INTEGER NOT NULL DEFAULT 0,
                wrong INTEGER NOT NULL DEFAULT 0
            )
            """.trimIndent()
        )
        db.execSQL(
            """
            CREATE TABLE queue(
                word TEXT PRIMARY KEY,
                added_at INTEGER NOT NULL
            )
            """.trimIndent()
        )
        db.execSQL(
            """
            CREATE TABLE setting(
                key TEXT PRIMARY KEY,
                value TEXT NOT NULL
            )
            """.trimIndent()
        )
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) = Unit
}

/**
 * 背单词的用户数据：学习进度、待背队列与工具自己的设置。
 *
 * 单独一个 `vocab.db`，与内容库、词库、最近使用都物理隔离——换词书、升级词库都不会动到
 * 学生背过的记录。
 *
 * [queue] 是词典与背单词之间的唯一通道：词典词条页把词写进队列，背单词从队列读。
 * 两个 feature 之间不直接依赖，符合「跨工具复用必须下沉到 core」的约定。
 */
class VocabStore(context: Context) {

    private val helper = VocabDb(context.applicationContext)

    fun progressOf(word: String): VocabProgress? {
        val key = word.trim().lowercase()
        if (key.isEmpty()) return null
        return helper.readableDatabase.rawQuery(
            "SELECT word, level, due_day, last_seen, correct, wrong FROM progress WHERE word = ?",
            arrayOf(key),
        ).use { c -> if (c.moveToFirst()) c.toProgress() else null }
    }

    fun allProgress(): Map<String, VocabProgress> {
        val out = LinkedHashMap<String, VocabProgress>()
        helper.readableDatabase.rawQuery(
            "SELECT word, level, due_day, last_seen, correct, wrong FROM progress",
            null,
        ).use { c ->
            while (c.moveToNext()) {
                val progress = c.toProgress()
                out[progress.word] = progress
            }
        }
        return out
    }

    fun save(progress: VocabProgress) {
        helper.writableDatabase.insertWithOnConflict(
            "progress",
            null,
            ContentValues().apply {
                put("word", progress.word.lowercase())
                put("level", progress.level)
                put("due_day", progress.dueDay)
                put("last_seen", progress.lastSeen)
                put("correct", progress.correct)
                put("wrong", progress.wrong)
            },
            SQLiteDatabase.CONFLICT_REPLACE,
        )
    }

    fun clearProgress() {
        helper.writableDatabase.delete("progress", null, null)
    }

    /** 加入待背队列；已经在队列里就只更新加入时间。 */
    fun enqueue(word: String) {
        val key = word.trim().lowercase()
        if (key.isEmpty()) return
        helper.writableDatabase.insertWithOnConflict(
            "queue",
            null,
            ContentValues().apply {
                put("word", key)
                put("added_at", System.currentTimeMillis())
            },
            SQLiteDatabase.CONFLICT_REPLACE,
        )
    }

    fun dequeue(word: String) {
        helper.writableDatabase.delete("queue", "word = ?", arrayOf(word.trim().lowercase()))
    }

    fun queue(): List<String> {
        val out = mutableListOf<String>()
        helper.readableDatabase.rawQuery("SELECT word FROM queue ORDER BY added_at DESC", null).use { c ->
            while (c.moveToNext()) out += c.getString(0)
        }
        return out
    }

    fun clearQueue() {
        helper.writableDatabase.delete("queue", null, null)
    }

    fun setting(key: String, default: String): String {
        return helper.readableDatabase.rawQuery(
            "SELECT value FROM setting WHERE key = ?",
            arrayOf(key),
        ).use { c -> if (c.moveToFirst()) c.getString(0) ?: default else default }
    }

    fun putSetting(key: String, value: String) {
        helper.writableDatabase.insertWithOnConflict(
            "setting",
            null,
            ContentValues().apply {
                put("key", key)
                put("value", value)
            },
            SQLiteDatabase.CONFLICT_REPLACE,
        )
    }

    private fun android.database.Cursor.toProgress() = VocabProgress(
        word = getString(0),
        level = getInt(1),
        dueDay = getLong(2),
        lastSeen = getLong(3),
        correct = getInt(4),
        wrong = getInt(5),
    )

    companion object {
        const val KEY_DAILY_NEW = "daily_new"
        const val KEY_MODE = "mode"
        const val KEY_BOOK = "book"
        const val KEY_UNIT = "unit"
        const val KEY_INCLUDE_PROPER = "include_proper"
    }
}
