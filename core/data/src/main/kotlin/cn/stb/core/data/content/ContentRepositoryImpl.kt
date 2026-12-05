package cn.stb.core.data.content

import android.content.Context
import cn.stb.core.data.AssetReader
import cn.stb.core.data.ContentManifest
import cn.stb.core.data.cloud.CloudApi
import cn.stb.core.data.cloud.NetworkState
import cn.stb.core.data.manifest
import cn.stb.core.data.normalizeContentPath
import cn.stb.core.data.parseDiagrams
import cn.stb.core.model.CloudDiagram
import cn.stb.core.model.ContentChange
import cn.stb.core.model.ContentRelease
import cn.stb.core.model.ContentRepository
import cn.stb.core.model.ContentWeb
import cn.stb.core.model.ContentUpdateResult
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.net.URLEncoder
import java.security.MessageDigest
import java.time.Instant

/**
 * 内容热更新的客户端实现。
 *
 * 结构上是「覆盖层 + 逐文件增量」：
 * 1. 拿云端清单，和本地哈希比，只下载变了的文件；
 * 2. 全部落到 `.staging/` 并逐个校验 SHA-256；
 * 3. 全量通过后才改名进 `files/content/`，任何一步失败都不动现有内容；
 * 4. 写 `.state.json`，清掉 AssetReader 的进程级缓存。
 *
 * 刻意不做整包 ZIP：JSON 层只有约 1 MB，逐文件下载比「解压 + 原子切指针」更简单，
 * 也没有路径穿越的攻击面。SQLite 词库（约 110 MB）不参与自动更新，仍然跟 APK 版本走。
 */
class ContentRepositoryImpl(
    context: Context,
    baseUrl: String,
    apiKey: String,
    userAgent: String,
    private val channel: String,
    private val versionCode: Int,
    allowInsecureTls: Boolean = false,
) : ContentRepository {

    private val app = context.applicationContext
    private val reader = AssetReader(app)
    private val overlayRoot = File(app.filesDir, OVERLAY_DIR)
    private val stagingRoot = File(overlayRoot, STAGING_DIR)
    private val stateFile = File(overlayRoot, STATE_FILE)

    private val api = CloudApi(
        baseUrl = baseUrl,
        apiKey = apiKey,
        userAgent = userAgent,
        allowInsecureTls = allowInsecureTls,
    )

    /** APK 内置清单：既是「保底版本」，也提供每个文件的基线哈希。 */
    private val apkManifest: ContentManifest = runCatching { reader.manifest() }
        .getOrElse { ContentManifest(contentVersion = 1, builtAt = "—", datasets = emptyList()) }
    private val apkHashByPath: Map<String, String> = apkManifest.datasets
        .filter { it.sha256.isNotBlank() }
        .associate { it.path to it.sha256.lowercase() }

    private var stored: StoredState = loadState()

    private val _version = MutableStateFlow(maxOf(apkManifest.contentVersion, stored.contentVersion))
    override val version: StateFlow<Int> = _version.asStateFlow()

    private val _diagrams = MutableStateFlow(stored.diagrams)
    override val diagrams: StateFlow<List<CloudDiagram>> = _diagrams.asStateFlow()

    private val changelogFile = File(overlayRoot, CHANGELOG_FILE)
    private val _changelog = MutableStateFlow(loadChangelog())
    override val changelog: StateFlow<List<ContentRelease>> = _changelog.asStateFlow()

    private val mutex = Mutex()

    @Volatile
    private var lastCheckAt: Long = 0L

    override suspend fun check(force: Boolean): ContentUpdateResult = withContext(Dispatchers.IO) {
        val result = mutex.withLock { checkLocked(force) }
        // 内容变了就顺手刷新更新日志，用户打开「关于」时直接有数据
        if (result.success && result.changed) refreshChangelog()
        result
    }

    override suspend fun refreshChangelog(): Boolean = withContext(Dispatchers.IO) {
        val response = api.get("/v1/content/changelog")
        if (!response.ok) return@withContext false
        val root = runCatching { JSONObject(response.body) }.getOrNull() ?: return@withContext false
        val entries = parseChangelog(root.optJSONArray("entries"))
        if (entries.isEmpty()) return@withContext false
        runCatching {
            overlayRoot.mkdirs()
            changelogFile.writeText(root.optJSONArray("entries").toString())
        }
        _changelog.value = entries
        true
    }

    private fun loadChangelog(): List<ContentRelease> {
        if (!changelogFile.isFile) return emptyList()
        return runCatching {
            parseChangelog(org.json.JSONArray(changelogFile.readText()))
        }.getOrDefault(emptyList())
    }

    private fun parseChangelog(array: org.json.JSONArray?): List<ContentRelease> {
        if (array == null) return emptyList()
        return buildList {
            for (index in 0 until array.length()) {
                val item = array.optJSONObject(index) ?: continue
                val changes = mutableListOf<ContentChange>()
                val rawChanges = item.optJSONArray("changes")
                if (rawChanges != null) {
                    for (at in 0 until rawChanges.length()) {
                        val change = rawChanges.optJSONObject(at) ?: continue
                        val text = change.optString("text")
                        if (text.isNotBlank()) {
                            changes += ContentChange(change.optString("kind", "NEW"), text)
                        }
                    }
                }
                add(
                    ContentRelease(
                        version = item.optInt("version", 0),
                        notes = item.optString("notes"),
                        publishedAt = item.optString("publishedAt"),
                        changes = changes,
                    )
                )
            }
        }
    }

    private fun checkLocked(force: Boolean): ContentUpdateResult {
        if (!NetworkState.isOnline(app)) {
            return ContentUpdateResult(false, version = _version.value, message = "当前没有网络")
        }
        val now = System.currentTimeMillis()
        if (!force && now - lastCheckAt < MIN_CHECK_INTERVAL_MS) {
            return ContentUpdateResult(true, version = _version.value, message = "刚刚检查过")
        }
        lastCheckAt = now

        val local = _version.value
        val response = api.get(
            "/v1/content/manifest?v=$local&app=$versionCode" +
                "&channel=${URLEncoder.encode(channel, "UTF-8")}",
        )
        if (!response.ok) {
            return ContentUpdateResult(
                success = false,
                version = local,
                message = if (response.status == 0) "网络异常，稍后再试" else "检查失败（${response.status}）",
            )
        }

        val root = runCatching { JSONObject(response.body) }.getOrNull()
            ?: return ContentUpdateResult(false, version = local, message = "清单格式无效")
        val remoteVersion = root.optInt("contentVersion", 0)
        if (root.optBoolean("upToDate", false) || remoteVersion <= local) {
            // 服务端版本不高于本地：可能是刚发布还没同步，也可能本地已是最新
            _diagrams.value = parseDiagrams(root).ifEmpty { _diagrams.value }
            return ContentUpdateResult(true, version = local, message = "已是最新内容")
        }

        val minCode = root.optInt("minAppVersionCode", 0)
        if (minCode > versionCode) {
            return ContentUpdateResult(
                success = false,
                version = local,
                message = "新内容要求客户端版本号 ≥ $minCode，请先更新应用",
            )
        }

        val remoteFiles = parseFiles(root)
        val removals = parseRemove(root)

        val changed = remoteFiles.filter { spec ->
            // 词库动辄上百 MB，绝不走自动通道：仍按 APK 版本更新，见 README。
            spec.kind != ContentManifest.Dataset.KIND_SQLITE && spec.sha256 != localHash(spec.path)
        }

        // 先处理移除：后台回滚到「纯安装包内容」时清单里可能一个文件都没有，
        // 只有 remove 列表，删掉覆盖层副本就回到了出厂内容。
        var removedCount = 0
        for (path in removals) {
            val file = File(overlayRoot, path.removePrefix("content/"))
            if (file.isFile && file.delete()) removedCount += 1
        }

        if (changed.isEmpty()) {
            // 状态文件严格镜像清单：不保留任何清单里没有的旧哈希，
            // 否则会出现「磁盘上已删、state 里还记着」的悬空记录
            val hashes = remoteFiles.associate { it.path to it.sha256 }
            pruneOverlay(remoteFiles.map { it.path }.toSet())
            applyState(remoteVersion, hashes, parseDiagrams(root))
            return ContentUpdateResult(
                success = true,
                changed = removedCount > 0,
                version = remoteVersion,
                message = if (removedCount > 0) "已回滚内容，清理 $removedCount 个文件" else "内容已更新",
            )
        }

        val totalBytes = changed.sumOf { it.bytes }
        if (totalBytes > MAX_DOWNLOAD_BYTES) {
            return ContentUpdateResult(
                success = false,
                version = local,
                message = "本次更新约 ${totalBytes / 1024 / 1024} MB，超过单次上限，请联系管理员",
            )
        }

        // ---- 阶段一：全部下载到 staging，逐个校验 ----
        if (stagingRoot.exists()) stagingRoot.deleteRecursively()
        if (!stagingRoot.mkdirs()) {
            return ContentUpdateResult(false, version = local, message = "无法创建临时目录")
        }

        for (spec in changed) {
            val relative = spec.path.removePrefix("content/")
            val target = File(stagingRoot, relative)
            val encoded = URLEncoder.encode(spec.path, "UTF-8")
            val status = api.download("/v1/content/file?path=$encoded&v=$remoteVersion", target)
            if (status !in 200..299) {
                stagingRoot.deleteRecursively()
                return ContentUpdateResult(
                    success = false,
                    version = local,
                    message = "下载 ${spec.path} 失败（$status）",
                )
            }
            if (spec.sha256.isNotBlank() && sha256(target) != spec.sha256) {
                stagingRoot.deleteRecursively()
                return ContentUpdateResult(
                    success = false,
                    version = local,
                    message = "${spec.path} 校验失败，已放弃本次更新",
                )
            }
        }

        // ---- 阶段二：整批改名进覆盖层 ----
        for (spec in changed) {
            val relative = spec.path.removePrefix("content/")
            val source = File(stagingRoot, relative)
            val dest = File(overlayRoot, relative)
            dest.parentFile?.mkdirs()
            if (dest.exists() && !dest.delete()) {
                stagingRoot.deleteRecursively()
                return ContentUpdateResult(false, version = local, message = "写入 ${spec.path} 失败")
            }
            if (!source.renameTo(dest)) {
                source.copyTo(dest, overwrite = true)
                source.delete()
            }
        }
        stagingRoot.deleteRecursively()

        // 以清单为唯一真相：变动过的文件用新哈希，没变动的沿用清单里的值
        val hashes = remoteFiles.associate { it.path to it.sha256 }
        pruneOverlay(remoteFiles.map { it.path }.toSet())
        applyState(remoteVersion, hashes, parseDiagrams(root))

        return ContentUpdateResult(
            success = true,
            changed = true,
            version = remoteVersion,
            message = "已更新 ${changed.size} 个内容文件",
        )
    }

    /**
     * 让覆盖层严格等于清单：清单里没有的文件一律删掉。
     *
     * 只靠服务端的 `remove` 是不够的——设备从 v7 直接跳到 v9 时，看不到 v8 那次移除，
     * 旧文件会一直躺在覆盖层里把安装包里的新内容遮住（覆盖层优先级更高）。
     * 这里按清单做一次镜像式清理，任何跳版本的情况都能自愈。
     *
     * 约定：清单必须是「当前版本的完整文件集合」，不能是增量补丁（服务端就是这么实现的）。
     */
    private fun pruneOverlay(keep: Set<String>) {
        if (!overlayRoot.isDirectory) return
        val rootPath = overlayRoot.canonicalPath + File.separator
        overlayRoot.walkTopDown().forEach { file ->
            if (!file.isFile) return@forEach
            val relative = file.canonicalPath.removePrefix(rootPath).replace('\\', '/')
            // `.state.json` / `.staging` 是客户端自己的管理数据，不清
            if (relative.startsWith(".")) return@forEach
            if ("content/$relative" !in keep) {
                runCatching { file.delete() }
            }
        }
        // 目录也顺手收一下，避免空目录越积越多
        overlayRoot.walkBottomUp().forEach { file ->
            if (file.isDirectory && file != overlayRoot && file.list()?.isEmpty() == true) {
                runCatching { file.delete() }
            }
        }
    }

    /** 本地这个路径的哈希：覆盖层优先，其次 APK 清单里记录的基线哈希。 */
    private fun localHash(path: String): String {
        val overlay = File(overlayRoot, path.removePrefix("content/"))
        if (overlay.isFile) {
            // 覆盖层文件损坏时返回空串，下一次检查会重新下载一份正确的
            return runCatching { sha256(overlay) }.getOrDefault("")
        }
        return apkHashByPath[path].orEmpty()
    }

    private fun applyState(version: Int, hashes: Map<String, String>, diagrams: List<CloudDiagram>) {
        val state = StoredState(
            contentVersion = version,
            appliedAt = Instant.now().toString(),
            hashes = hashes,
            diagrams = diagrams,
        )
        runCatching {
            overlayRoot.mkdirs()
            stateFile.writeText(state.toJson().toString())
        }
        stored = state
        _version.value = maxOf(apkManifest.contentVersion, version)
        _diagrams.value = diagrams
        // 缓存里是旧版本的字符串，必须整体作废
        AssetReader.invalidateCache()
    }

    private fun loadState(): StoredState {
        if (!stateFile.isFile) return StoredState()
        return runCatching { StoredState.fromJson(JSONObject(stateFile.readText())) }
            .getOrDefault(StoredState())
    }

    /** 统一走虚拟 https 源，具体字节由 [openStream] 提供，见 [ContentRepository.localUrl]。 */
    override fun localUrl(path: String): String = ContentWeb.url(path)

    override fun openStream(path: String): java.io.InputStream? = runCatching {
        reader.open(path)
    }.getOrNull()

    override fun isOverridden(path: String): Boolean = reader.overlayFile(path) != null

    /**
     * 一次内容更新在本地留下的痕迹；[hashes] 只记录跟 APK 基线不同的文件。
     */
    private data class StoredState(
        val contentVersion: Int = 0,
        val appliedAt: String = "",
        val hashes: Map<String, String> = emptyMap(),
        val diagrams: List<CloudDiagram> = emptyList(),
    ) {
        fun toJson(): JSONObject = JSONObject().apply {
            put("contentVersion", contentVersion)
            put("appliedAt", appliedAt)
            put(
                "hashes",
                JSONObject().apply {
                    hashes.forEach { (path, hash) -> put(path, hash) }
                },
            )
            put("diagrams", JSONArray().apply {
                diagrams.forEach { item ->
                    put(JSONObject().apply {
                        put("id", item.id)
                        put("parentId", item.parentId)
                        put("title", item.title)
                        put("summary", item.summary)
                        put("glyph", item.glyph)
                        put("tag", item.tag)
                        put("path", item.path)
                        put("managedId", item.managedId)
                        // kind 必须一起落盘：否则重启后图片示意图会被当成 HTML 打开（白屏）
                        put("kind", item.kind)
                        put("keywords", JSONArray(item.keywords))
                    })
                }
            })
        }

        companion object {
            fun fromJson(json: JSONObject): StoredState {
                val hashes = mutableMapOf<String, String>()
                json.optJSONObject("hashes")?.let { object0 ->
                    for (key in object0.keys()) {
                        hashes[key] = object0.optString(key)
                    }
                }
                return StoredState(
                    contentVersion = json.optInt("contentVersion", 0),
                    appliedAt = json.optString("appliedAt"),
                    hashes = hashes,
                    diagrams = parseDiagrams(json),
                )
            }
        }
    }

    private data class RemoteFile(
        val path: String,
        val sha256: String,
        val bytes: Long,
        val kind: String,
    )

    /** 清单里的 `remove`：本版相对上一版删掉的文件，客户端要清掉本地覆盖层副本。 */
    private fun parseRemove(root: JSONObject): List<String> {
        val array = root.optJSONArray("remove") ?: return emptyList()
        return buildList {
            for (index in 0 until array.length()) {
                val path = normalizeContentPath(array.optString(index))
                if (path.isNotEmpty()) add(path)
            }
        }
    }

    private fun parseFiles(root: JSONObject): List<RemoteFile> {
        val array = root.optJSONArray("files") ?: root.optJSONArray("datasets") ?: return emptyList()
        return buildList {
            for (index in 0 until array.length()) {
                val item = array.optJSONObject(index) ?: continue
                val path = normalizeContentPath(item.optString("path"))
                if (path.isEmpty()) continue
                add(
                    RemoteFile(
                        path = path,
                        sha256 = item.optString("sha256").lowercase(),
                        bytes = item.optLong("bytes", 0L),
                        kind = item.optString("kind", ContentManifest.Dataset.KIND_JSON),
                    )
                )
            }
        }
    }

    private companion object {
        const val OVERLAY_DIR = "content"
        const val STAGING_DIR = ".staging"
        const val STATE_FILE = ".state.json"
        const val CHANGELOG_FILE = ".changelog.json"

        /** 非强制检查的最小间隔：内容更新不追实时，半小时一次足够。 */
        const val MIN_CHECK_INTERVAL_MS = 30 * 60 * 1000L

        /**
         * 单次自动更新的体积上限。JSON + HTML 合计约 3 MB，8 MB 留足余量；
         * 超过说明清单里混进了词库这类大文件，应当直接拒绝而不是悄悄下 100 MB。
         */
        const val MAX_DOWNLOAD_BYTES = 8L * 1024 * 1024

        fun sha256(file: File): String {
            val digest = MessageDigest.getInstance("SHA-256")
            file.inputStream().use { input ->
                val buffer = ByteArray(64 * 1024)
                while (true) {
                    val read = input.read(buffer)
                    if (read <= 0) break
                    digest.update(buffer, 0, read)
                }
            }
            return digest.digest().joinToString("") { byte ->
                "%02x".format(byte.toInt() and 0xff)
            }
        }
    }
}
