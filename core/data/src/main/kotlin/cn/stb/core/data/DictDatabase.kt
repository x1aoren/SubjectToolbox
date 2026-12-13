package cn.stb.core.data

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.util.Log
import java.io.File

/**
 * 预置英汉词库 `dict.db` 的唯一入口。
 *
 * 原本这段「首启复制 + 版本标记 + 生词本迁移」写在词典模块里，背单词要读生词本时
 * 就得让两个 feature 互相依赖——那是架构明令禁止的。共享能力必须下沉到 core，
 * 所以这里成了词库的唯一持有者：词典与背单词都通过 [get] 拿同一个实例，
 * 也就不会出现两个模块同时复制 90 MB 词库的情况。
 *
 * 数据来自 ECDICT（https://github.com/skywind3000/ECDICT，MIT），
 * 构建期用 `tools/dictionary/build_dict_db.py` 导入。
 */
class DictDatabase private constructor(context: Context) {

    private val app = context.applicationContext
    private val reader = AssetReader(app)

    private val database: SQLiteDatabase? by lazy { openPrebuilt() }

    /** 读写打开（生词本要写）；失败返回 null，调用方自行降级。 */
    fun writable(): SQLiteDatabase? = database

    /**
     * 词库版本标记：内置常量 + 覆盖层文件大小。
     *
     * 词库不进日常更新通道（约 110 MB），但万一通过内容包替换了，
     * 文件大小变化会触发重新复制；生词本照旧先读出再写回。
     */
    private fun assetStamp(): String {
        val overlaySize = reader.overlayFile(ASSET_PATH)?.length() ?: 0L
        return "$ASSET_VERSION:$overlaySize"
    }

    private fun openPrebuilt(): SQLiteDatabase? {
        val target = app.getDatabasePath(DB_NAME)
        return runCatching {
            target.parentFile?.mkdirs()
            val stamp = File(target.parentFile, "$DB_NAME.version")
            val cached = if (stamp.exists()) stamp.readText().trim() else ""
            if (!target.exists() || cached != assetStamp()) {
                // 生词本与预置库同库，覆盖前先捞出旧数据，复制完再写回，否则升级词库会清空生词本。
                val saved = readWordbook(target)
                copyAsset(target)
                if (saved.isNotEmpty()) restoreWordbook(target, saved)
                stamp.writeText(assetStamp())
            }
            SQLiteDatabase.openDatabase(target.path, null, SQLiteDatabase.OPEN_READWRITE)
        }.onFailure {
            Log.e(TAG, "预置词库打开失败", it)
        }.getOrNull()
    }

    private fun copyAsset(target: File) {
        val tmp = File(target.parentFile, "$DB_NAME.tmp")
        // 覆盖层里有新词库就用它，否则回落到 APK 内置
        reader.open(ASSET_PATH).use { input ->
            tmp.outputStream().use { output -> input.copyTo(output, 64 * 1024) }
        }
        if (target.exists()) target.delete()
        if (!tmp.renameTo(target)) {
            tmp.inputStream().use { input ->
                target.outputStream().use { output -> input.copyTo(output, 64 * 1024) }
            }
            tmp.delete()
        }
    }

    private fun readWordbook(target: File): List<Pair<String, Long>> {
        if (!target.exists()) return emptyList()
        return runCatching {
            val out = mutableListOf<Pair<String, Long>>()
            val old = SQLiteDatabase.openDatabase(target.path, null, SQLiteDatabase.OPEN_READONLY)
            try {
                old.rawQuery("SELECT headword, added_at FROM wordbook", null).use { c ->
                    while (c.moveToNext()) out += c.getString(0) to c.getLong(1)
                }
            } finally {
                old.close()
            }
            out
        }.onFailure {
            Log.w(TAG, "旧版生词本读取失败，跳过迁移", it)
        }.getOrDefault(emptyList())
    }

    private fun restoreWordbook(target: File, saved: List<Pair<String, Long>>) {
        runCatching {
            val db = SQLiteDatabase.openDatabase(target.path, null, SQLiteDatabase.OPEN_READWRITE)
            try {
                db.beginTransaction()
                try {
                    for ((headword, addedAt) in saved) {
                        db.insertWithOnConflict(
                            "wordbook",
                            null,
                            ContentValues().apply {
                                put("headword", headword)
                                put("added_at", addedAt)
                            },
                            SQLiteDatabase.CONFLICT_IGNORE,
                        )
                    }
                    db.setTransactionSuccessful()
                } finally {
                    db.endTransaction()
                }
            } finally {
                db.close()
            }
        }.onFailure {
            Log.w(TAG, "生词本迁移失败", it)
        }
    }

    /** 生词本里的词（按加入时间倒序），背单词用它把学生自己攒的词纳入复习。 */
    fun savedWords(): List<String> {
        val out = mutableListOf<String>()
        runCatching {
            database?.rawQuery("SELECT headword FROM wordbook ORDER BY added_at DESC", null)?.use { c ->
                while (c.moveToNext()) out += c.getString(0)
            }
        }
        return out
    }

    /** 查一个词的音标与释义，背单词用它给词书之外的词（生词本、词典加入的词）补内容。 */
    fun lookup(word: String): DictLookup? {
        val db = database ?: return null
        return runCatching {
            db.rawQuery(
                "SELECT word, phonetic, translation FROM entry WHERE word = ? COLLATE NOCASE LIMIT 1",
                arrayOf(word),
            ).use { c ->
                if (!c.moveToFirst()) return@runCatching null
                DictLookup(
                    word = c.getString(0) ?: word,
                    phonetic = c.getString(1) ?: "",
                    translation = (c.getString(2) ?: "").replace("\\n", "\n").trim(),
                )
            }
        }.getOrNull()
    }

    companion object {
        private const val TAG = "DictDatabase"
        private const val DB_NAME = "dict.db"
        private const val ASSET_VERSION = "4"
        private const val ASSET_PATH = "content/english/$DB_NAME"

        @Volatile
        private var instance: DictDatabase? = null

        fun get(context: Context): DictDatabase =
            instance ?: synchronized(this) {
                instance ?: DictDatabase(context.applicationContext).also { instance = it }
            }
    }
}

/** 词库里查到的最小词条：只有背单词需要的三项。 */
data class DictLookup(val word: String, val phonetic: String, val translation: String)
