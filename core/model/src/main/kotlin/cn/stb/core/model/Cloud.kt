package cn.stb.core.model

import kotlinx.coroutines.flow.StateFlow
import kotlin.random.Random

/**
 * 云端下发的单个工具状态。
 *
 * [source] 为 `device` 表示这台设备被单独设置过（后台可以按 SN 单独启停），
 * 为 `global` 表示沿用云端全局开关。
 *
 * [disabledReason] 是后台配置的停用原因（单设备原因 > 全局原因，优先级由服务端合并好再下发）；
 * [disabledReasonSource] 表示这段文案的来源：`device`（仅本设备）或 `global`（学校全局设置）。
 */
data class CloudToolState(
    val enabled: Boolean,
    val reason: String? = null,
    val source: String = "global",
    val note: String? = null,
    val disabledReason: String = "",
    val disabledReasonSource: String? = null,
)

data class CloudAnnouncement(
    val id: String,
    val title: String,
    val body: String,
    val level: String,
    val pinned: Boolean,
)

data class CloudRelease(
    val latestVersion: String,
    val minSupportedVersion: String,
    val forceUpdate: Boolean,
    val updateNotes: String,
    val updateAvailable: Boolean,
    val updateRequired: Boolean,
)

/**
 * 云端内容版本。
 *
 * 1.1 起不再有灰度：只要云端版本高于本地，全部设备都会拿到同一份内容。
 * [version] 是单调递增的整数，与 `assets/content/manifest.json` 的 `contentVersion` 同一套编号。
 */
data class CloudContent(
    val version: Int = 0,
    val notes: String = "",
)

/**
 * 云端下发的一张交互示意图。
 *
 * 和 APK 内置示意图的区别只有两点：HTML 放在可更新的覆盖层里（[path] 指向
 * `files/content/...`，缺失时回落到 assets），以及列表由云端决定而不是写死在代码里。
 *
 * [managedId] 预留给后台按条目管控；为空表示这张图不参与单独停用。
 */
data class CloudDiagram(
    val id: String,
    val parentId: String,
    val title: String,
    val summary: String = "",
    val glyph: String = "图",
    val tag: String = "",
    val path: String,
    val keywords: List<String> = emptyList(),
    val managedId: String = "",
    /** `html` = 可交互页面；`image` = 静态图片（png/jpg/webp/svg），客户端套一层看图壳。 */
    val kind: String = KIND_HTML,
) {
    val isImage: Boolean get() = kind == KIND_IMAGE

    companion object {
        const val KIND_HTML = "html"
        const val KIND_IMAGE = "image"
    }
}

/** 内容版本更新日志里的一条。分类与 App 更新日志同一套（新增 / 优化 / 修复）。 */
data class ContentChange(
    val kind: String,
    val text: String,
)

/**
 * 一个内容版本的更新日志。
 *
 * 和 [ReleaseNote] 的区别：版本号是内容版本（整数），日期是后台发布时间，
 * 数据来自云端（`/v1/content/changelog`），离线时读本地缓存。
 */
data class ContentRelease(
    val version: Int,
    val notes: String,
    val publishedAt: String,
    val changes: List<ContentChange>,
)

/** 一次内容检查/更新的结果，供设置页与遥测使用。 */
data class ContentUpdateResult(
    val success: Boolean,
    val changed: Boolean = false,
    val version: Int = 0,
    val message: String = "",
)

/**
 * 内容仓库：离线优先的内容读取与云端增量更新。
 *
 * 契约里刻意不出现 File / Uri：feature 模块只关心「这个内容路径现在该用什么地址加载」，
 * 具体读 assets 还是读覆盖层由 core:data 决定。
 */
interface ContentRepository {
    /** 当前生效的内容版本（覆盖层版本，没有覆盖层时等于 APK 内置版本）。 */
    val version: StateFlow<Int>

    /** 云端下发的示意图，按 [CloudDiagram.parentId] 分组使用。 */
    val diagrams: StateFlow<List<CloudDiagram>>

    /** 内容版本更新日志（新 → 旧）。离线时返回上次成功拉取并落盘的内容。 */
    val changelog: StateFlow<List<ContentRelease>>

    /** 拉取内容更新日志；成功与否都返回，失败时保留旧缓存。 */
    suspend fun refreshChangelog(): Boolean

    /** 检查并应用更新；[force] 为 true 时忽略节流。所有网络失败都返回失败而不是抛出。 */
    suspend fun check(force: Boolean = false): ContentUpdateResult

    /**
     * 把一个内容路径解析成 WebView 能加载的地址。
     *
     * 返回的是 [ContentWeb.ORIGIN] 下的虚拟地址，**不是** `file://`：
     * Android 的 WebView 渲染进程是沙箱化的，读不到应用私有目录里的 `file://`
     * （表现是一片空白），所以统一走虚拟 https 源，再由 [openStream] 在应用进程里喂字节。
     */
    fun localUrl(path: String): String

    /** 打开内容流（覆盖层优先、assets 兜底），供 WebView 拦截请求时使用；不存在返回 null。 */
    fun openStream(path: String): java.io.InputStream?

    /** 覆盖层里是否已有这个文件（用于「已从云端更新」标记）。 */
    fun isOverridden(path: String): Boolean
}

/**
 * WebView 的虚拟内容源。
 *
 * 用 https 而不是 `file://` 的原因见 [ContentRepository.localUrl]；用固定域名而不是
 * 随机 UUID，是为了让页面内的相对路径（`katex.min.js`、`fonts` 下的 woff2）能自然解析到同一源。
 */
object ContentWeb {
    const val HOST = "content.stb.local"
    const val ORIGIN = "https://$HOST/"

    fun url(path: String): String = ORIGIN + path.removePrefix("/")

    /** 从虚拟地址还原内容路径；不是这个源的返回 null。 */
    fun pathOf(url: String): String? {
        if (!url.startsWith(ORIGIN)) return null
        val path = url.removePrefix(ORIGIN).substringBefore('#').substringBefore('?')
        return path.ifBlank { null }
    }
}

data class CloudPolicy(
    val configIntervalSeconds: Long = 6 * 60 * 60,
    val telemetryFlushSeconds: Long = 10 * 60,
    val telemetryBatchMax: Int = 200,
    val nextConfigAtMillis: Long = 0L,
    /** 前台轮询云端修订号的最小间隔（秒），由服务端 sync 对象下发，默认 30。 */
    val revisionPollMinSeconds: Long = 30,
    /** 前台轮询云端修订号的最大间隔（秒），由服务端 sync 对象下发，默认 60。 */
    val revisionPollMaxSeconds: Long = 60,
) {

    /**
     * 本轮轮询要等待的毫秒数：把 [revisionPollMinSeconds]/[revisionPollMaxSeconds] 收敛到
     * [MIN_REVISION_POLL_SECONDS]..[MAX_REVISION_POLL_SECONDS] 后，在区间内随机取一个整秒。
     *
     * 服务端可能下发非法值（0、负数、max<min、超大值），这里统一兜底，保证客户端不会
     * 因为配置错误变成高频轮询或长时间不检查。纯函数，方便单测。
     */
    fun revisionPollIntervalMillis(random: Random = Random.Default): Long {
        val minSeconds = revisionPollMinSeconds
            .coerceIn(MIN_REVISION_POLL_SECONDS, MAX_REVISION_POLL_SECONDS)
        val maxSeconds = revisionPollMaxSeconds
            .coerceIn(minSeconds, MAX_REVISION_POLL_SECONDS)
        val seconds = if (maxSeconds <= minSeconds) {
            minSeconds
        } else {
            // nextLong 的 until 是开区间，+1 让最大值也能取到
            random.nextLong(minSeconds, maxSeconds + 1)
        }
        return seconds * 1_000L
    }

    companion object {
        /** 轮询间隔下限：再快就失去「短轮询」的意义，且浪费服务端限流额度。 */
        const val MIN_REVISION_POLL_SECONDS = 10L

        /** 轮询间隔上限：超过 5 分钟已接近兜底同步，失去及时性。 */
        const val MAX_REVISION_POLL_SECONDS = 300L
    }
}

/**
 * 客户端看到的云端状态。
 *
 * [loaded] 表示缓存或网络至少拿到过一次配置；离线启动时会先把缓存里的开关恢复出来，
 * 保证「管理员停用的工具」不会因为断网又冒出来。
 */
data class CloudSnapshot(
    val loaded: Boolean = false,
    val revision: Int? = null,
    val deviceSn: String = "",
    val syncing: Boolean = false,
    val lastSyncAtMillis: Long? = null,
    val maintenance: Boolean = false,
    val maintenanceMessage: String = "",
    val tools: Map<String, CloudToolState> = emptyMap(),
    val announcements: List<CloudAnnouncement> = emptyList(),
    val release: CloudRelease? = null,
    /** 云端最新内容版本；[CloudContent.version] 为 0 表示服务端没配置内容更新。 */
    val content: CloudContent = CloudContent(),
    val policy: CloudPolicy = CloudPolicy(),
) {
    fun isToolDisabled(toolId: String): Boolean = tools[toolId]?.enabled == false

    /**
     * 停用原因：启用/未知工具返回空串；停用工具返回后台下发的 [CloudToolState.disabledReason]，
     * 后台没配原因时用 [DEFAULT_DISABLED_TEXT] 兜底（1.1.0 尚未上线，不再兼容旧版 message 字段）。
     */
    fun disabledReasonFor(toolId: String): String {
        val state = tools[toolId] ?: return ""
        if (state.enabled) return ""
        return state.disabledReason.ifBlank { DEFAULT_DISABLED_TEXT }
    }

    /** 停用文案来源：`device`（仅本设备）/ `global`（学校全局）/ null（未知或已启用）。 */
    fun disabledSourceFor(toolId: String): String? {
        val state = tools[toolId] ?: return null
        if (state.enabled) return null
        return state.disabledReasonSource
    }

    companion object {
        /** 后台没有配置任何停用原因时给用户看的默认文案。 */
        const val DEFAULT_DISABLED_TEXT = "学校管理员暂时关闭了这个工具；你的本地数据不会丢失。"
    }
}

data class ToolDescriptor(
    val id: String,
    val title: String,
    val subjectId: String,
)

data class FeedbackTicket(
    val id: String,
    val number: String,
    val status: String,
    val createdAt: String,
)

data class FeedbackMessage(
    val authorType: String,
    val authorName: String,
    val body: String,
    val createdAt: String,
)

/**
 * 被链接合并的另一条反馈。
 *
 * 管理员把重复反馈合并后，客户端不再独立跟踪进度：状态与公开回复都以 [messages] 所属的
 * 目标反馈为准，页面上会显示「已链接到 #xxx」的提示。
 */
data class FeedbackLink(
    val id: String,
    val number: String,
    val title: String,
    val status: String,
    val updatedAt: String,
    val messages: List<FeedbackMessage>,
)

data class FeedbackThread(
    val id: String,
    val number: String,
    val type: String,
    val title: String,
    val content: String,
    val status: String,
    val createdAt: String,
    val updatedAt: String,
    val messages: List<FeedbackMessage>,
    val linked: FeedbackLink? = null,
    /**
     * 现在能不能补充说明。
     *
     * 由服务端按对话轮次判定：管理员公开回复后才放开，学生补充完就收口，
     * 等管理员再次回复才能继续。客户端只读这个结果，不自己推断。
     */
    val canSupplement: Boolean = false,
)

/**
 * 云端控制能力。
 *
 * 放在 core:model 只定义契约，Android 实现（HTTP、文件队列、SN 读取）在 core:data，
 * 由 Application 装配进 [AppGraph]，feature 模块只依赖接口。
 */
interface CloudControl {
    val snapshot: StateFlow<CloudSnapshot>
    val deviceSn: String

    /** 是否有还没看过的管理员回复；反馈页切到「我的」后清零。 */
    val feedbackUnread: StateFlow<Boolean>

    /** 把当前已知的管理员回复标记为已读。 */
    fun markFeedbackRead()

    fun recordEvent(name: String, toolId: String? = null, props: Map<String, Any?> = emptyMap())

    /**
     * 崩溃兜底：在进程即将退出时同步落盘，下一次启动再批量上报。
     * 不走协程，避免进程结束时任务还没来得及执行。
     */
    fun recordCrash(signature: String, message: String, stack: String)

    /**
     * 进入前台：记录会话、启动前台修订号轮询（每 30–60 秒一次，仅前台）、触发一次节流同步。
     */
    fun onForeground()

    /**
     * 退到后台：结束会话、立即停止修订号轮询并 flush 一次遥测；后台不再轮询配置。
     */
    fun onBackground()

    /** 手动/启动同步；内部会按服务端下发的策略节流。返回是否成功完成一次网络同步。 */
    suspend fun syncNow(force: Boolean = false): Boolean

    suspend fun submitFeedback(
        type: String,
        title: String,
        content: String,
        contact: String,
    ): Result<FeedbackTicket>

    /** 按本机设备标识查询反馈与公开回复；30 秒内复用缓存，避免频繁请求。 */
    suspend fun listFeedback(force: Boolean = false): Result<List<FeedbackThread>>

    /**
     * 给一条已收到管理员回复的反馈「补充说明」。
     *
     * 服务端会再判一次轮次（管理员回复后才放开，补充完就收口），
     * 不满足时返回失败并把服务端的中文提示带回来；成功后返回刷新过的列表。
     */
    suspend fun supplementFeedback(feedbackId: String, body: String): Result<List<FeedbackThread>>

    /**
     * 课程表：一次取回本班班课表、全部班级课表与作息段（供「课程表」工具展示）。
     *
     * 15 秒内复用上次结果；网络失败时回落到上一次成功的数据，
     * 这样即使断网，学生也能看到最近一次同步的课表。
     */
    suspend fun loadTimetable(force: Boolean = false): Result<TimetableSnapshot>

    fun isOnline(): Boolean

    fun announcementDismissed(id: String): Boolean

    fun dismissAnnouncement(id: String)
}
