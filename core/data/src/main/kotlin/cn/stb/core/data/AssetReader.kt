package cn.stb.core.data

import android.content.Context
import cn.stb.core.model.CloudDiagram
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.InputStream

/**
 * 离线内容入口。所有教材、词库、方程式、图表数据都从这里读。
 *
 * 1.1 起支持**覆盖层**：读取时先看 `filesDir/content/<path>`，存在就用它，否则回落到
 * APK 内的 `assets/content/<path>`。这样云端下发的更新只需要往 filesDir 写文件，
 * 既不用改 APK，也不用维护 current/previous 指针——回滚就是删掉覆盖层目录。
 *
 * 缓存是**进程级**的：各 feature 都在自己的 Composable 里 new 一个 AssetReader，
 * 如果缓存跟着实例走，页面切来切去等于没缓存。内容总量只有约 1 MB，用 24 条 LRU 兜住。
 */
class AssetReader(context: Context) {

    private val app = context.applicationContext
    private val assets = app.assets
    private val overlayRoot: File = File(app.filesDir, OVERLAY_DIR)

    fun rawText(path: String): String {
        synchronized(cache) { cache[path] }?.let { return it }
        val text = readText(path)
        synchronized(cache) { cache[path] = text }
        return text
    }

    fun jsonObject(path: String): JSONObject = JSONObject(rawText(path))

    fun jsonArray(path: String): JSONArray = JSONArray(rawText(path))

    /** 当前是否有覆盖层文件（词库替换、WebView 加载都要问一次）。 */
    fun overlayFile(path: String): File? = runCatching {
        val file = File(overlayRoot, relativePath(path))
        // 兜底防穿越：解析后的规范化路径必须仍在覆盖层根目录内
        if (file.canonicalPath.startsWith(overlayRoot.canonicalPath + File.separator) && file.isFile) {
            file
        } else {
            null
        }
    }.getOrNull()

    /**
     * 打开内容流：覆盖层优先，其次 assets。
     *
     * 词库首启复制走这里，因此云端更新过的词库文件也能被正确复制进 databases/。
     */
    fun open(path: String): InputStream {
        overlayFile(path)?.let { return it.inputStream() }
        return assets.open(path)
    }

    /** WebView 能直接加载的地址：覆盖层用 file://，否则回落 android_asset。 */
    fun localUrl(path: String): String =
        overlayFile(path)?.let { "file://${it.absolutePath}" } ?: "file:///android_asset/$path"

    private fun readText(path: String): String {
        overlayFile(path)?.let { return it.readText(Charsets.UTF_8) }
        return assets.open(path).bufferedReader(Charsets.UTF_8).use { it.readText() }
    }

    /** `content/chinese/poems.json` → `chinese/poems.json`（相对覆盖层根目录）。 */
    private fun relativePath(path: String): String = path.removePrefix(CONTENT_PREFIX)

    companion object {
        private const val CONTENT_PREFIX = "content/"
        private const val OVERLAY_DIR = "content"

        /** 24 条足够放下全部 JSON 内容，同时给异常路径留一个硬上限。 */
        private const val MAX_CACHE_ENTRIES = 24

        private val cache = object : LinkedHashMap<String, String>(16, 0.75f, true) {
            override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, String>): Boolean =
                size > MAX_CACHE_ENTRIES
        }

        /**
         * 内容版本切换后必须调用，否则已打开的页面会继续用旧字符串。
         * 进程级缓存，所以这是个静态入口。
         */
        fun invalidateCache() {
            synchronized(cache) { cache.clear() }
        }
    }
}

/**
 * 内容清单。字段全部可选解析：老 APK 读到新清单不会崩，新 APK 读到老清单也有默认值。
 */
data class ContentManifest(
    val contentVersion: Int,
    val builtAt: String,
    val datasets: List<Dataset>,
    val schema: Int = 1,
    val minAppVersionCode: Int = 0,
    val notes: String = "",
) {
    data class Dataset(
        val id: String,
        val version: Int,
        val path: String,
        val bytes: Long,
        val sha256: String = "",
        val kind: String = KIND_JSON,
    ) {
        companion object {
            const val KIND_JSON = "json"
            const val KIND_HTML = "html"
            const val KIND_SQLITE = "sqlite"
        }
    }
}

fun AssetReader.manifest(): ContentManifest {
    val root = jsonObject("content/manifest.json")
    val array = root.optJSONArray("datasets") ?: JSONArray()
    val list = buildList {
        for (i in 0 until array.length()) {
            val o = array.getJSONObject(i)
            add(
                ContentManifest.Dataset(
                    id = o.getString("id"),
                    version = o.optInt("version", 1),
                    // path 允许写成 content/xxx 或 xxx，统一补上前缀
                    path = normalizeContentPath(o.getString("path")),
                    bytes = o.optLong("bytes", 0),
                    sha256 = o.optString("sha256", ""),
                    kind = o.optString("kind", ContentManifest.Dataset.KIND_JSON),
                )
            )
        }
    }
    return ContentManifest(
        contentVersion = root.optInt("contentVersion", 1),
        builtAt = root.optString("builtAt", "—"),
        datasets = list,
        schema = root.optInt("schema", 1),
        minAppVersionCode = root.optInt("minAppVersionCode", 0),
        notes = root.optString("notes", ""),
    )
}

/** 清单里的示意图（随内容版本一起下发，用于往父工具里追加新图）。 */
fun parseDiagrams(root: JSONObject): List<CloudDiagram> {
    val array = root.optJSONArray("diagrams") ?: return emptyList()
    return buildList {
        for (i in 0 until array.length()) {
            val o = array.optJSONObject(i) ?: continue
            val path = o.optString("path").takeIf { it.isNotBlank() } ?: continue
            val parentId = o.optString("parentId").takeIf { it.isNotBlank() } ?: continue
            val title = o.optString("title").takeIf { it.isNotBlank() } ?: continue
            val id = o.optString("id").takeIf { it.isNotBlank() } ?: continue
            add(
                CloudDiagram(
                    id = id,
                    parentId = parentId,
                    title = title,
                    summary = o.optString("summary"),
                    glyph = o.optString("glyph", "图").take(2).ifBlank { "图" },
                    tag = o.optString("tag"),
                    path = normalizeContentPath(path),
                    keywords = o.optJSONArray("keywords").toStringList(),
                    managedId = o.optString("managedId"),
                    kind = if (o.optString("kind") == CloudDiagram.KIND_IMAGE) {
                        CloudDiagram.KIND_IMAGE
                    } else {
                        CloudDiagram.KIND_HTML
                    },
                )
            )
        }
    }
}

/** 统一成 `content/...`，并挡掉绝对路径与 `..`（清单来自网络，不能默认可信）。 */
internal fun normalizeContentPath(raw: String): String {
    val trimmed = raw.trim().replace('\\', '/')
    val withoutPrefix = trimmed.removePrefix("/").removePrefix("content/")
    val segments = withoutPrefix.split('/').filter { it.isNotEmpty() }
    // 以点开头的段一律拒绝：`.staging` / `.state.json` 是客户端自己的管理目录，
    // 清单里出现同名路径会把它们覆盖掉
    if (segments.isEmpty() || segments.any { it.startsWith(".") || it.contains(':') }) {
        return ""
    }
    return "content/" + segments.joinToString("/")
}

private fun JSONArray?.toStringList(): List<String> {
    if (this == null) return emptyList()
    return buildList {
        for (i in 0 until length()) {
            optString(i).takeIf { it.isNotBlank() }?.let { add(it) }
        }
    }
}
