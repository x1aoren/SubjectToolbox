package cn.stb.core.data.cloud

import android.content.Context
import android.content.pm.PackageInfo
import android.os.Build
import android.os.SystemClock
import cn.stb.core.model.AppSettings
import cn.stb.core.model.CloudAnnouncement
import cn.stb.core.model.CloudContent
import cn.stb.core.model.CloudControl
import cn.stb.core.model.CloudPolicy
import cn.stb.core.model.CloudRelease
import cn.stb.core.model.CloudSnapshot
import cn.stb.core.model.CloudToolState
import cn.stb.core.model.ContentRepository
import cn.stb.core.model.FeedbackLink
import cn.stb.core.model.FeedbackMessage
import cn.stb.core.model.FeedbackThread
import cn.stb.core.model.FeedbackTicket
import cn.stb.core.model.SettingsRepository
import cn.stb.core.model.TimetableSnapshot
import cn.stb.core.model.ToolDescriptor
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.withContext
import kotlinx.coroutines.sync.withLock
import org.json.JSONArray
import org.json.JSONObject
import java.net.URLEncoder
import java.time.Instant
import java.util.UUID
import kotlin.math.min

/**
 * 云端能力的 Android 实现。
 *
 * 设计原则（按学校场景的约束）：
 * - 没有网络时不发起请求，事件先落本地队列；
 * - 前台每 30–60 秒随机轮询一次云端修订号，只有修订号变化才拉完整配置（退后台立即停止）；
 * - 完整配置最多 6 小时兜底同步一次，遥测最多 10 分钟上报一次，失败指数退避；
 * - 队列最多 800 条 / 512 KB，超出丢最旧，绝不会把平板磁盘写满；
 * - 配置缓存到 SharedPreferences，断网启动也能沿用上一次的设备级开关；
 * - 所有网络请求都在 IO 线程，超时 8 秒，不阻塞界面。
 */
class CloudControlImpl(
    context: Context,
    private val settings: SettingsRepository,
    baseUrl: String,
    apiKey: String,
    private val channel: String,
    private val toolsProvider: () -> List<ToolDescriptor>,
    private val content: ContentRepository,
    allowInsecureTls: Boolean = false,
) : CloudControl {

    private val appContext = context.applicationContext
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val prefs = appContext.getSharedPreferences("stb_cloud", Context.MODE_PRIVATE)
    private val queue = TelemetryQueue(appContext)
    private val identity = DeviceIdentity(appContext)
    private val packageInfo: PackageInfo =
        appContext.packageManager.getPackageInfo(appContext.packageName, 0)
    private val appVersion: String = packageInfo.versionName ?: "0"
    private val versionCode: Long =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            packageInfo.longVersionCode
        } else {
            @Suppress("DEPRECATION")
            packageInfo.versionCode.toLong()
        }
    private val api = CloudApi(
        baseUrl = baseUrl,
        apiKey = apiKey,
        userAgent = "SubjectToolbox/$appVersion (Android ${Build.VERSION.RELEASE})",
        allowInsecureTls = allowInsecureTls,
    )

    override val deviceSn: String = identity.sn

    private val _snapshot = MutableStateFlow(
        CloudSnapshot(deviceSn = deviceSn, policy = CloudPolicy()),
    )
    override val snapshot: StateFlow<CloudSnapshot> = _snapshot.asStateFlow()

    /** 红点状态也落盘：离线启动时沿用上次的结果，不至于把没看过的回复藏起来。 */
    private val _feedbackUnread = MutableStateFlow(prefs.getBoolean(KEY_FEEDBACK_UNREAD, false))
    override val feedbackUnread: StateFlow<Boolean> = _feedbackUnread.asStateFlow()

    private val mutex = Mutex()
    @Volatile
    private var settingsState = AppSettings()

    private var started = false

    /** 是否在前台；前台才轮询修订号，退后台立即取消。 */
    @Volatile
    private var foreground = false

    /** 唯一的修订号轮询协程；重复 onForeground 不会叠加。 */
    private var pollJob: Job? = null

    /** 前台遥测上报协程：每 20 秒看一眼本地队列，到点就把积压事件传上去。 */
    private var flushJob: Job? = null

    private var sessionId: String? = null
    private var sessionStartedElapsed = 0L
    private var lastAttemptAt = 0L

    /** 上次修订号探测的时间（elapsedRealtime），用于挡住 5 秒内的重复探测。 */
    private var lastProbeAt = 0L

    private var lastConfigAt: Long = prefs.getLong(KEY_LAST_CONFIG, 0L)
    private var lastFlushAt: Long = prefs.getLong(KEY_LAST_FLUSH, 0L)
    private var nextConfigAt: Long = prefs.getLong(KEY_NEXT_CONFIG, 0L)
    private var feedbackFetchedAt = 0L
    private var feedbackCache: List<FeedbackThread> = emptyList()

    /** 课程表缓存：进页面就请求一次，短时间内重复进入不再打网络。 */
    private var timetableFetchedAt = 0L
    private var timetableCache: TimetableSnapshot? = null

    private val dismissedAnnouncements: MutableSet<String> =
        prefs.getStringSet(KEY_DISMISSED, emptySet())?.toMutableSet() ?: mutableSetOf()

    /** 由 Application 调用一次：恢复缓存、观察隐私开关、触发一次节流同步。 */
    fun start() {
        if (started) return
        started = true
        restoreCache()
        scope.launch {
            settings.settings.collectLatest { current ->
                val wasEnabled = settingsState.telemetryEnabled
                settingsState = current
                if (wasEnabled && !current.telemetryEnabled) {
                    queue.clear()
                }
            }
        }
        scope.launch {
            // 让首帧先渲染，避免启动瞬间抢 IO / 网络
            delay(1_500)
            if (NetworkState.isOnline(appContext)) syncNow(force = false)
        }
    }

    override fun onForeground() {
        foreground = true
        startRevisionPolling()
        startTelemetryTicker()
        if (sessionId == null) {
            val id = UUID.randomUUID().toString().take(8)
            sessionId = id
            sessionStartedElapsed = SystemClock.elapsedRealtime()
            scope.launch { appendEvent("session_start", null, mapOf("sessionId" to id)) }
        }
        scope.launch { syncNow(force = false) }
        // 回到前台顺手看一眼有没有新回复；内部按 30 分钟节流，避开服务端反馈查询的次数限制
        scope.launch { checkFeedbackQuietly() }
    }

    override fun onBackground() {
        // 先停轮询：退到后台后不再发起任何修订号/配置请求
        stopRevisionPolling()
        val id = sessionId ?: return
        val duration = (SystemClock.elapsedRealtime() - sessionStartedElapsed).coerceAtLeast(0L)
        sessionId = null
        scope.launch {
            appendEvent(
                "session_end",
                null,
                mapOf("sessionId" to id, "durationMs" to duration),
            )
            if (NetworkState.isOnline(appContext)) flushTelemetry(force = false)
        }
    }

    /* ------------------------------------------------------------------
     * 前台短轮询：全局修订号 + 单设备覆盖指纹
     * ---------------------------------------------------------------- */

    /**
     * 启动前台轮询协程；已在跑时直接返回（重复 onForeground 不会叠加多条循环）。
     *
     * **先立刻探一次，再进入 30–60 秒的节奏**（具体区间由服务端 sync 对象下发）。
     * 原来的实现是「先等 30–60 秒再探」，于是切后台再回来、或者刚打开应用时，
     * 后台刚改的开关要等满一个周期才下来——这段时间界面看着「已同步」其实没变，
     * 用户只能进设置手动点一次「立即同步」。探测本身只是一次很轻的 GET，
     * 用 [lastProbeAt] 挡住 5 秒内的重复触发（多窗口/快速前后台切换不会打爆限流）。
     *
     * 退后台会调用 [stopRevisionPolling] 取消协程；[start] 不启动它。
     */
    private fun startRevisionPolling() {
        if (pollJob?.isActive == true) return
        pollJob = scope.launch {
            var probeImmediately = true
            while (foreground && isActive) {
                if (!probeImmediately) {
                    delay(_snapshot.value.policy.revisionPollIntervalMillis())
                    if (!foreground || !isActive) break
                }
                probeImmediately = false
                if (!takeProbeSlot()) continue
                try {
                    pollRevisionOnce()
                    // 和配置轮询共用一个节奏；是否真的发请求由 checkFeedbackQuietly 自己节流
                    checkFeedbackQuietly()
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (_: Exception) {
                    // 轮询失败静默处理：下一 tick 再试，不影响其它同步
                }
            }
        }
    }

    /** 距上次探测不足 [MIN_PROBE_INTERVAL_MS] 就跳过，避免前后台快速切换时密集请求。 */
    private fun takeProbeSlot(): Boolean {
        val now = SystemClock.elapsedRealtime()
        if (now - lastProbeAt < MIN_PROBE_INTERVAL_MS) return false
        lastProbeAt = now
        return true
    }

    private fun stopRevisionPolling() {
        foreground = false
        pollJob?.cancel()
        pollJob = null
        flushJob?.cancel()
        flushJob = null
    }

    /**
     * 前台遥测上报循环，和修订号轮询分开：轮询只管配置变更，上报只看本地队列。
     *
     * 之前只在切换前后台（或 6 小时兜底同步）时才有机会上报，用户一直开着应用时事件可能压到
     * 一小时以后才出现在控制台。这里每 20 秒检查一次队列，「发不发」仍由服务端下发的
     * telemetryFlushIntervalSeconds（默认 60 秒）节流，服务端单设备每小时 240 次额度足够。
     */
    private fun startTelemetryTicker() {
        if (flushJob?.isActive == true) return
        flushJob = scope.launch {
            while (foreground && isActive) {
                delay(TELEMETRY_TICK_MS)
                if (!foreground || !isActive) break
                runCatching { flushPendingTelemetry() }
            }
        }
    }

    /** 有积压、有网、且过了节流窗口才真正发请求；没积压时只是读一下本地队列。 */
    private suspend fun flushPendingTelemetry() {
        if (!foreground || !settingsState.telemetryEnabled) return
        if (queue.size() == 0) return
        if (!NetworkState.isOnline(appContext)) return
        mutex.withLock { flushTelemetry(force = false) }
    }

    /** 一个轮询 tick：没加载过就先握手注册；已加载则比对修订号/覆盖指纹，有变化才拉全量。 */
    private suspend fun pollRevisionOnce() {
        if (!NetworkState.isOnline(appContext)) return
        /*
         * 升了版本要先握手一次。
         *
         * 工具清单（含新增的示意图子项）只在握手时上报，而握手原来只发生在
         * 「没加载过配置」或「修订号变化」时。装完新版本、后台又没动过配置的话，
         * 设备会一直不上报新清单，后台「工具清单同步」停在旧的 14/20，
         * 看起来像「上报没生效」，要等 6 小时兜底同步才自愈。
         * 握手同时也会带回完整配置，所以这一步是纯赚的。
         */
        if (prefs.getLong(KEY_REPORTED_VERSION_CODE, 0L) != versionCode) {
            if (syncNow(force = true)) {
                prefs.edit().putLong(KEY_REPORTED_VERSION_CODE, versionCode).apply()
            }
            return
        }
        if (!_snapshot.value.loaded) {
            // 还没拿到过配置：走一次握手，顺带注册设备、拿到首份配置并初始化覆盖指纹
            syncNow(force = true)
            return
        }

        val probe = fetchRevisionProbe() ?: return
        val snapshot = _snapshot.value
        val revisionChanged = probe.revision != null && probe.revision != snapshot.revision
        val overridesChanged = hasOverrideFingerprintChanged(probe.overrides)
        // 内容版本比本地新：单独触发一次内容更新，不必等完整配置刷新
        val contentStale = probe.contentVersion != null && probe.contentVersion > content.version.value
        if (!revisionChanged && !overridesChanged && !contentStale) return

        if (contentStale) {
            // 下载可能要几百毫秒到数秒，放到独立协程，别把 30–60 秒的轮询节奏拖住
            scope.launch { content.check(force = true) }
        }

        if (refreshConfigFromServer()) {
            // 刷新成功才落指纹；失败保留旧值，下一 tick 重新判定并重试
            probe.overrides?.let(::persistOverrideFingerprint)
        }
    }

    /** 拉取云端「修订号 + 本设备覆盖指纹」；网络/解析失败返回 null（静默，下一 tick 重试）。 */
    private fun fetchRevisionProbe(): RevisionProbe? {
        val sn = URLEncoder.encode(deviceSn, "UTF-8")
        // 心跳顺带汇报当前内容版本：内容更新落地后，下一次轮询（30–60 秒内）后台就能看到
        val response = api.get("/v1/config/revision?sn=$sn&contentVersion=${content.version.value}")
        if (!response.ok) return null
        return runCatching {
            val root = JSONObject(response.body)
            if (!root.optBoolean("ok", false)) return@runCatching null
            RevisionProbe(
                revision = if (!root.has("revision") || root.isNull("revision")) {
                    null
                } else {
                    root.optInt("revision", -1).takeIf { it >= 0 }
                },
                overrides = OverrideFingerprint.fromJson(root.optJSONObject("deviceOverrides")),
                contentVersion = if (!root.has("contentVersion") || root.isNull("contentVersion")) {
                    null
                } else {
                    root.optInt("contentVersion", -1).takeIf { it >= 0 }
                },
            )
        }.getOrNull()
    }

    /** 单设备覆盖指纹是否与本地持久化的值不同（本地 -1 表示还没初始化过）。 */
    private fun hasOverrideFingerprintChanged(remote: OverrideFingerprint?): Boolean {
        if (remote == null) return false
        val localCount = prefs.getInt(KEY_OVERRIDE_COUNT, OVERRIDE_COUNT_UNINITIALIZED)
        val localUpdatedAt = prefs.getString(KEY_OVERRIDE_UPDATED_AT, null)
        return remote.count != localCount || remote.updatedAt != localUpdatedAt
    }

    private fun persistOverrideFingerprint(fingerprint: OverrideFingerprint) {
        prefs.edit()
            .putInt(KEY_OVERRIDE_COUNT, fingerprint.count)
            .putString(KEY_OVERRIDE_UPDATED_AT, fingerprint.updatedAt)
            .apply()
    }

    /** 一次 revision 轮询的结果：全局修订号 + 本设备覆盖指纹 + 云端内容版本。 */
    private data class RevisionProbe(
        val revision: Int?,
        val overrides: OverrideFingerprint?,
        val contentVersion: Int?,
    )

    /** 单设备覆盖指纹：设备级停用/恢复不发布修订，只能靠它发现变化。 */
    private data class OverrideFingerprint(
        val count: Int,
        val updatedAt: String?,
    ) {
        companion object {
            fun fromJson(json: JSONObject?): OverrideFingerprint? {
                if (json == null) return null
                val count = json.optInt("count", 0).coerceAtLeast(0)
                val updatedAt = if (!json.has("updatedAt") || json.isNull("updatedAt")) {
                    null
                } else {
                    json.optString("updatedAt").takeIf { it.isNotBlank() }
                }
                return OverrideFingerprint(count, updatedAt)
            }
        }
    }

    override fun recordEvent(name: String, toolId: String?, props: Map<String, Any?>) {
        if (!settingsState.telemetryEnabled) return
        scope.launch { appendEvent(name, toolId, props) }
    }

    override fun recordCrash(signature: String, message: String, stack: String) {
        if (!settingsState.telemetryEnabled) return
        val event = JSONObject().apply {
            put("name", "error")
            put("occurredAt", Instant.now().toString())
            put(
                "props",
                JSONObject().apply {
                    put("signature", signature)
                    put("message", message.take(500))
                    put("stack", stack.take(8_000))
                },
            )
        }
        // 崩溃线程上同步写盘：只追加一行，几百毫秒内结束；离线也能留下记录。
        runCatching { queue.append(event.toString()) }
    }

    private suspend fun appendEvent(name: String, toolId: String?, props: Map<String, Any?>) {
        if (!settingsState.telemetryEnabled) return
        val event = JSONObject().apply {
            put("name", name)
            put("occurredAt", Instant.now().toString())
            if (!toolId.isNullOrBlank()) put("toolId", toolId)
            if (props.isNotEmpty()) put("props", JSONObject(props))
        }
        queue.append(event.toString())
    }

    override suspend fun syncNow(force: Boolean): Boolean = withContext(Dispatchers.IO) {
        syncNowOnIo(force)
    }

    private suspend fun syncNowOnIo(force: Boolean): Boolean = mutex.withLock {
        if (!NetworkState.isOnline(appContext)) return false
        val now = System.currentTimeMillis()
        if (force && now - lastAttemptAt < MIN_FORCE_INTERVAL_MS) return false

        val policy = _snapshot.value.policy
        val effectiveNextConfig = maxOf(nextConfigAt, policy.nextConfigAtMillis)
        val configDue = force || now >= effectiveNextConfig ||
            now - lastConfigAt >= policy.configIntervalSeconds * 1000
        val telemetryDue = settingsState.telemetryEnabled &&
            queue.size() > 0 &&
            (force || now - lastFlushAt >= policy.telemetryFlushSeconds * 1000)
        if (!configDue && !telemetryDue) return false

        lastAttemptAt = now
        _snapshot.update { it.copy(syncing = true) }
        var success = true
        // 只有真的拉到（并应用了）云端配置，才算「同步过」
        var configSynced = false

        if (configDue) {
            val configSuccess = runConfigSync()
            if (configSuccess) {
                configSynced = true
                lastConfigAt = now
                prefs.edit().putLong(KEY_LAST_CONFIG, now).putInt(KEY_CONFIG_FAILURES, 0).apply()
            } else {
                scheduleConfigBackoff(now)
                success = false
            }
        }

        if (settingsState.telemetryEnabled) {
            if (!flushTelemetry(force)) success = false
        } else {
            queue.clear()
        }

        _snapshot.update {
            it.copy(
                syncing = false,
                /*
                 * 「最近同步」只表示「成功从云端取到了配置」。
                 * 以前无论配置是否到期、哪怕只上报了一批遥测，都把时间刷成现在，
                 * 面板显示「刚刚同步」而工具开关根本没变——用户看到的就是
                 * 「显示的同步实则并没有同步」。
                 */
                lastSyncAtMillis = if (configSynced) now else it.lastSyncAtMillis,
            )
        }
        success
    }

    private suspend fun runConfigSync(): Boolean {
        val body = JSONObject().apply {
            put("sn", deviceSn)
            put("model", Build.MODEL.orEmpty())
            put("manufacturer", Build.MANUFACTURER.orEmpty())
            put("osVersion", "Android ${Build.VERSION.RELEASE}")
            put("sdkInt", Build.VERSION.SDK_INT)
            put("appVersion", appVersion)
            put("versionCode", versionCode)
            put("channel", channel)
            // 当前生效的内容版本：后台据此反推这台设备已经拿到哪些云端示意图。
            // 老客户端没有这个字段，服务端按 0（未上报）处理。
            put("contentVersion", content.version.value)
            put("tools", JSONArray().apply {
                toolsProvider().forEach { tool ->
                    put(
                        JSONObject()
                            .put("id", tool.id)
                            .put("title", tool.title)
                            .put("subjectId", tool.subjectId),
                    )
                }
            })
        }

        val response = api.post("/v1/telemetry/handshake", body)
        if (!response.ok) return false
        return applyConfigPayload(response.body)
    }

    /**
     * revision 变化/单设备覆盖指纹变化后拉取完整配置。
     *
     * 走 `GET /v1/config`（不是握手，避免占用握手限流），与 6 小时兜底同步共用
     * [applyConfigPayload] 和同一套缓存键；失败保持现状，由下一 tick 重试。
     * 与 [syncNow] 共用 [mutex]，避免互相覆盖 snapshot。
     */
    private suspend fun refreshConfigFromServer(): Boolean = mutex.withLock {
        if (!NetworkState.isOnline(appContext)) return@withLock false
        val sn = URLEncoder.encode(deviceSn, "UTF-8")
        val version = URLEncoder.encode(appVersion, "UTF-8")
        val response = api.get("/v1/config?version=$version&channel=$channel&sn=$sn")
        if (!response.ok) return@withLock false
        val now = System.currentTimeMillis()
        val applied = applyConfigPayload(response.body, now)
        if (applied) lastConfigAt = now
        applied
    }

    /**
     * 应用一份完整配置响应（握手或 /v1/config）：更新 snapshot、缓存键，并同步单设备覆盖指纹。
     *
     * 调用方必须已持有 [mutex]（或处于同一串行路径），否则可能并发覆盖 snapshot。
     * 响应里带 `deviceOverrides` 时（握手会有）顺手初始化/刷新指纹，供前台轮询比对。
     */
    private fun applyConfigPayload(body: String, now: Long = System.currentTimeMillis()): Boolean =
        runCatching {
            val root = JSONObject(body)
            val parsed = parseSnapshot(root, now)
            _snapshot.value = parsed.copy(
                deviceSn = deviceSn,
                loaded = true,
                syncing = false,
                lastSyncAtMillis = now,
            )
            nextConfigAt = parsed.policy.nextConfigAtMillis
            prefs.edit()
                .putString(KEY_CACHE, root.toString())
                .putLong(KEY_LAST_CONFIG, now)
                .putLong(KEY_LAST_SYNC, now)
                .putLong(KEY_NEXT_CONFIG, nextConfigAt)
                .putInt(KEY_CONFIG_FAILURES, 0)
                .apply()
            // 契约约定 deviceOverrides 在响应顶层；兼容服务端放进 config 对象里的写法
            val overridesJson = root.optJSONObject("deviceOverrides")
                ?: root.optJSONObject("config")?.optJSONObject("deviceOverrides")
            OverrideFingerprint.fromJson(overridesJson)?.let(::persistOverrideFingerprint)
            true
        }.getOrDefault(false)

    private suspend fun flushTelemetry(force: Boolean): Boolean {
        if (!settingsState.telemetryEnabled) {
            queue.clear()
            return true
        }
        if (!NetworkState.isOnline(appContext)) return false
        val now = System.currentTimeMillis()
        val policy = _snapshot.value.policy
        if (!force && now - lastFlushAt < policy.telemetryFlushSeconds * 1000) return true

        val batch = queue.peek(policy.telemetryBatchMax)
        if (batch.isEmpty()) return true

        val events = JSONArray().apply {
            batch.forEach { line ->
                runCatching { JSONObject(line) }.getOrNull()?.let { put(it) }
            }
        }
        val response = api.post(
            "/v1/telemetry/events",
            JSONObject().put("sn", deviceSn).put("events", events),
        )
        return if (response.ok) {
            queue.removeFirst(batch.size)
            lastFlushAt = now
            prefs.edit().putLong(KEY_LAST_FLUSH, now).putInt(KEY_TELEMETRY_FAILURES, 0).apply()
            true
        } else {
            val failures = prefs.getInt(KEY_TELEMETRY_FAILURES, 0) + 1
            lastFlushAt = now + backoffMillis(failures)
            prefs.edit()
                .putLong(KEY_LAST_FLUSH, lastFlushAt)
                .putInt(KEY_TELEMETRY_FAILURES, failures)
                .apply()
            false
        }
    }

    private fun scheduleConfigBackoff(now: Long) {
        val failures = min(6, prefs.getInt(KEY_CONFIG_FAILURES, 0) + 1)
        nextConfigAt = now + backoffMillis(failures)
        prefs.edit()
            .putLong(KEY_NEXT_CONFIG, nextConfigAt)
            .putInt(KEY_CONFIG_FAILURES, failures)
            .apply()
        _snapshot.update {
            it.copy(policy = it.policy.copy(nextConfigAtMillis = nextConfigAt))
        }
    }

    /** 5 分钟起步，最多 1 小时。 */
    private fun backoffMillis(failures: Int): Long {
        val factor = 1L shl (failures - 1).coerceIn(0, 4)
        return min(60 * 60_000L, 5 * 60_000L * factor)
    }

    override suspend fun submitFeedback(
        type: String,
        title: String,
        content: String,
        contact: String,
    ): Result<FeedbackTicket> = withContext(Dispatchers.IO) {
        submitFeedbackOnIo(type, title, content, contact)
    }

    private suspend fun submitFeedbackOnIo(
        type: String,
        title: String,
        content: String,
        contact: String,
    ): Result<FeedbackTicket> {
        if (!NetworkState.isOnline(appContext)) {
            return Result.failure(IllegalStateException("当前没有网络，连接网络后再提交"))
        }
        val body = JSONObject().apply {
            put("sn", deviceSn)
            put("type", type)
            put("title", title)
            put("content", content)
            if (contact.isNotBlank()) put("contact", contact)
        }
        val response = api.post("/v1/feedback", body)
        if (!response.ok) {
            val message = runCatching {
                JSONObject(response.body).optJSONObject("error")?.optString("message")
            }.getOrNull()?.takeIf { it.isNotBlank() }
            return Result.failure(
                IllegalStateException(
                    message ?: if (response.status == 0) "网络异常，请稍后再试" else "提交失败（${response.status}）",
                ),
            )
        }
        feedbackFetchedAt = 0L
        feedbackCache = emptyList()
        return runCatching {
            val feedback = JSONObject(response.body).optJSONObject("feedback")
            if (feedback == null) error("响应缺少反馈编号")
            FeedbackTicket(
                id = feedback.optString("id"),
                number = feedback.optString("number"),
                status = feedback.optString("status"),
                createdAt = feedback.optString("createdAt"),
            )
        }
    }


    override suspend fun listFeedback(force: Boolean): Result<List<FeedbackThread>> = withContext(Dispatchers.IO) {
        val now = System.currentTimeMillis()
        if (!force && now - feedbackFetchedAt in 0L..30_000L && feedbackCache.isNotEmpty()) {
            return@withContext Result.success(feedbackCache)
        }
        if (!NetworkState.isOnline(appContext)) {
            return@withContext Result.failure(IllegalStateException("当前没有网络，连接网络后再查看回复"))
        }
        val sn = URLEncoder.encode(deviceSn, "UTF-8")
        val response = api.get("/v1/feedback?sn=$sn")
        if (!response.ok) {
            return@withContext Result.failure(
                IllegalStateException(
                    errorText(
                        response,
                        if (response.status == 0) "网络异常，请稍后再试" else "获取失败（${response.status}）",
                    ),
                ),
            )
        }
        runCatching {
            val array = JSONObject(response.body).optJSONArray("feedback") ?: JSONArray()
            val threads = buildList {
                for (index in 0 until array.length()) {
                    val item = array.optJSONObject(index) ?: continue
                    add(parseFeedbackThread(item))
                }
            }
            feedbackFetchedAt = System.currentTimeMillis()
            feedbackCache = threads
            publishFeedbackUnread(threads)
            threads
        }
    }

    /**
     * 补充说明：管理员回复后的追问窗口。
     *
     * 能不能发由服务端按对话轮次判定（不满足回 409 并带中文说明），客户端只管把提示显示出来。
     * 发送成功后立刻强制刷新一次列表；万一刷新失败，也不能把「其实已经提交成功」报成失败——
     * 那样学生多半会再发一遍。这时就地补一条本地消息，等他下次刷新自然对齐。
     */
    override suspend fun supplementFeedback(
        feedbackId: String,
        body: String,
    ): Result<List<FeedbackThread>> = withContext(Dispatchers.IO) {
        if (!NetworkState.isOnline(appContext)) {
            return@withContext Result.failure(IllegalStateException("当前没有网络，联网后再补充说明"))
        }
        val payload = JSONObject().apply {
            put("sn", deviceSn)
            put("body", body)
        }
        val path = "/v1/feedback/${URLEncoder.encode(feedbackId, "UTF-8")}/replies"
        val response = api.post(path, payload)
        if (!response.ok) {
            return@withContext Result.failure(
                IllegalStateException(
                    errorText(
                        response,
                        if (response.status == 0) "网络异常，请稍后再试" else "补充失败（${response.status}）",
                    ),
                ),
            )
        }

        feedbackFetchedAt = 0L
        val refreshed = listFeedback(force = true)
        if (refreshed.isSuccess) return@withContext refreshed

        val at = Instant.now().toString()
        val patched = feedbackCache.map { thread ->
            if (thread.id != feedbackId) {
                thread
            } else {
                thread.copy(
                    messages = thread.messages + FeedbackMessage(
                        authorType = "user",
                        authorName = "我",
                        body = body,
                        createdAt = at,
                    ),
                    canSupplement = false,
                    updatedAt = at,
                )
            }
        }
        if (patched.isEmpty()) {
            return@withContext Result.failure(
                IllegalStateException("补充说明已提交，但列表刷新失败，请稍后手动刷新查看"),
            )
        }
        feedbackCache = patched
        Result.success(patched)
    }

    private fun parseFeedbackThread(item: JSONObject): FeedbackThread = FeedbackThread(
        id = item.optString("id"),
        number = item.optString("number"),
        type = item.optString("type", "other"),
        title = item.optString("title"),
        content = item.optString("content"),
        status = item.optString("status", "pending"),
        createdAt = item.optString("createdAt"),
        updatedAt = item.optString("updatedAt"),
        messages = parseFeedbackMessages(item.optJSONArray("messages")),
        linked = item.optJSONObject("linked")?.let { link ->
            FeedbackLink(
                id = link.optString("id"),
                number = link.optString("number"),
                title = link.optString("title"),
                status = link.optString("status", "pending"),
                updatedAt = link.optString("updatedAt"),
                messages = parseFeedbackMessages(link.optJSONArray("messages")),
            )
        },
        // 旧服务端没有这个字段：按「可以补充」处理，别把入口藏掉
        canSupplement = item.optBoolean("canSupplement", true),
    )

    private fun parseFeedbackMessages(array: JSONArray?): List<FeedbackMessage> {
        if (array == null) return emptyList()
        return buildList {
            for (index in 0 until array.length()) {
                val message = array.optJSONObject(index) ?: continue
                add(
                    FeedbackMessage(
                        authorType = message.optString("authorType", "admin"),
                        authorName = message.optString("authorName"),
                        body = message.optString("body"),
                        createdAt = message.optString("createdAt"),
                    ),
                )
            }
        }
    }

    /** 服务端错误体是 `{error:{code,message}}`，拿不到就用兜底文案。 */
    private fun errorText(response: CloudApi.Response, fallback: String): String =
        runCatching {
            JSONObject(response.body).optJSONObject("error")?.optString("message")
        }.getOrNull()?.takeIf { it.isNotBlank() } ?: fallback

    override suspend fun loadTimetable(force: Boolean): Result<TimetableSnapshot> = withContext(Dispatchers.IO) {
        val now = System.currentTimeMillis()
        val cached = timetableCache
        if (!force && cached != null && now - timetableFetchedAt in 0L..TIMETABLE_CACHE_MS) {
            return@withContext Result.success(cached)
        }
        if (!NetworkState.isOnline(appContext)) {
            return@withContext cached?.let { Result.success(it) }
                ?: Result.failure(IllegalStateException("当前没有网络，连接网络后再查看课程表"))
        }
        val sn = URLEncoder.encode(deviceSn, "UTF-8")
        val response = api.get("/v1/schedule/timetable?sn=$sn")
        if (!response.ok) {
            val message = runCatching {
                JSONObject(response.body).optJSONObject("error")?.optString("message")
            }.getOrNull()?.takeIf { it.isNotBlank() }
            // 拿不到新的就退回上次的课表：断网 / 后台维护时学生仍然看得到课表
            if (cached != null) return@withContext Result.success(cached)
            return@withContext Result.failure(
                IllegalStateException(
                    message ?: if (response.status == 0) "网络异常，请稍后再试" else "获取失败（${response.status}）",
                ),
            )
        }
        runCatching { parseTimetable(JSONObject(response.body)) }.fold(
            onSuccess = { snapshot ->
                timetableCache = snapshot
                timetableFetchedAt = System.currentTimeMillis()
                Result.success(snapshot)
            },
            onFailure = { error ->
                cached?.let { Result.success(it) }
                    ?: Result.failure(IllegalStateException("课程表数据解析失败：${error.message ?: "未知错误"}"))
            },
        )
    }

    override fun markFeedbackRead() {
        val latest = prefs.getLong(KEY_FEEDBACK_LATEST_REPLY, 0L)
        val editor = prefs.edit()
        if (latest > 0L) editor.putLong(KEY_FEEDBACK_SEEN_AT, latest)
        editor.putBoolean(KEY_FEEDBACK_UNREAD, false).apply()
        _feedbackUnread.value = false
    }

    /**
     * 按刚拉到的反馈刷新红点。
     *
     * 只认管理员/员工的公开留言，自己的发言和系统状态流转都不算「回复」；
     * 已合并的反馈还要看目标反馈下同步过来的回复。
     * 比较用留言时间而不是当前时间，设备时钟不准也不会把新回复误判成已读。
     */
    private fun publishFeedbackUnread(threads: List<FeedbackThread>) {
        val latest = threads
            .flatMap { thread -> thread.messages + (thread.linked?.messages ?: emptyList()) }
            .filter { it.authorType != "user" && it.authorType != "system" }
            .mapNotNull { parseInstant(it.createdAt) }
            .maxOrNull() ?: 0L
        val unread = latest > prefs.getLong(KEY_FEEDBACK_SEEN_AT, 0L)
        prefs.edit()
            .putLong(KEY_FEEDBACK_LATEST_REPLY, latest)
            .putBoolean(KEY_FEEDBACK_UNREAD, unread)
            .apply()
        _feedbackUnread.value = unread
    }

    /**
     * 前台静默查一次反馈，只为刷新红点。
     *
     * 服务端对同一设备限制 3 次/小时，反馈页本身还要查询，所以这里 30 分钟才放行一次；
     * 失败不提示也不改界面，下一个节流窗口再试。
     */
    private suspend fun checkFeedbackQuietly() {
        if (!NetworkState.isOnline(appContext)) return
        val now = System.currentTimeMillis()
        if (now - prefs.getLong(KEY_FEEDBACK_CHECK_AT, 0L) < FEEDBACK_CHECK_INTERVAL_MS) return
        prefs.edit().putLong(KEY_FEEDBACK_CHECK_AT, now).apply()
        try {
            listFeedback(force = true)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            // 静默：红点保持上一次的状态，下次再查
        }
    }

    override fun isOnline(): Boolean = NetworkState.isOnline(appContext)

    override fun announcementDismissed(id: String): Boolean = id in dismissedAnnouncements

    override fun dismissAnnouncement(id: String) {
        dismissedAnnouncements += id
        prefs.edit().putStringSet(KEY_DISMISSED, dismissedAnnouncements).apply()
    }

    private fun restoreCache() {
        val cached = prefs.getString(KEY_CACHE, null)
        val cachedSyncAt = prefs.getLong(KEY_LAST_SYNC, 0L).takeIf { it > 0 }
        val cachedNext = prefs.getLong(KEY_NEXT_CONFIG, 0L)
        if (cached.isNullOrBlank()) {
            _snapshot.value = CloudSnapshot(
                deviceSn = deviceSn,
                policy = CloudPolicy(nextConfigAtMillis = cachedNext),
            )
            return
        }
        runCatching {
            /*
             * 上次同步时间必须从磁盘读回来。
             * 原来这里用 `cachedSyncAt ?: now` 兜底，于是每次冷启动设置页都显示
             * 「刚刚同步」——而实际上这一轮什么配置都没拉过。
             * 从没成功同步过就如实返回 null，界面显示「还没有同步过」。
             */
            parseSnapshot(JSONObject(cached), cachedSyncAt ?: 0L)
                .copy(deviceSn = deviceSn, loaded = true, lastSyncAtMillis = cachedSyncAt)
        }.onSuccess { _snapshot.value = it }
    }

    private fun parseSnapshot(root: JSONObject, syncedAt: Long): CloudSnapshot {
        val config = root.optJSONObject("config") ?: root
        val tools = mutableMapOf<String, CloudToolState>()
        config.optJSONObject("tools")?.let { toolObject ->
            for (key in toolObject.keys()) {
                val item = toolObject.optJSONObject(key) ?: continue
                tools[key] = CloudToolState(
                    enabled = item.optBoolean("enabled", true),
                    reason = item.nullableString("reason"),
                    source = item.optString("source", "global"),
                    note = item.nullableString("note"),
                    // 停用原因：后台下发的 disabledReason；旧缓存/旧服务端里的 message 字段直接忽略（1.1.0 未上线，不保留兼容）
                    disabledReason = item.nullableString("disabledReason").orEmpty(),
                    disabledReasonSource = item.nullableString("disabledReasonSource"),
                )
            }
        }

        val announcements = mutableListOf<CloudAnnouncement>()
        config.optJSONArray("announcements")?.let { array ->
            for (index in 0 until array.length()) {
                val item = array.optJSONObject(index) ?: continue
                announcements += CloudAnnouncement(
                    id = item.optString("id"),
                    title = item.optString("title"),
                    body = item.optString("body"),
                    level = item.optString("level", "info"),
                    pinned = item.optBoolean("pinned", false),
                )
            }
        }

        val releaseObject = config.optJSONObject("release")
        val release = releaseObject?.let {
            CloudRelease(
                latestVersion = it.optString("latestVersion"),
                minSupportedVersion = it.optString("minSupportedVersion"),
                forceUpdate = it.optBoolean("forceUpdate", false),
                updateNotes = it.optString("updateNotes"),
                updateAvailable = it.optBoolean("updateAvailable", false),
                updateRequired = it.optBoolean("updateRequired", false),
            )
        }

        val sync = config.optJSONObject("sync")
        val configInterval = sync?.optLong("configIntervalSeconds", 6 * 60 * 60) ?: (6 * 60 * 60)
        // 服务端字段名是 telemetryFlushIntervalSeconds，早期客户端读的是 telemetryFlushSeconds，
        // 两种写法都认；兜底区间 15 秒–6 小时，服务端下发 0/负数/超大值时客户端也不会变成高频请求。
        val flushInterval = when {
            sync == null -> DEFAULT_TELEMETRY_FLUSH_SECONDS
            sync.has("telemetryFlushIntervalSeconds") ->
                sync.optLong("telemetryFlushIntervalSeconds", DEFAULT_TELEMETRY_FLUSH_SECONDS)
            sync.has("telemetryFlushSeconds") ->
                sync.optLong("telemetryFlushSeconds", DEFAULT_TELEMETRY_FLUSH_SECONDS)
            else -> DEFAULT_TELEMETRY_FLUSH_SECONDS
        }.coerceIn(MIN_TELEMETRY_FLUSH_SECONDS, MAX_TELEMETRY_FLUSH_SECONDS)
        val batchMax = sync?.optInt("telemetryBatchMax", 200) ?: 200
        // 前台 revision 轮询区间：旧配置/旧缓存里没有这两个字段时用默认 30/60 秒；
        // 非法值由 CloudPolicy.revisionPollIntervalMillis 统一收敛
        val pollMin = sync?.optLong("revisionPollMinSeconds", DEFAULT_REVISION_POLL_MIN_SECONDS)
            ?: DEFAULT_REVISION_POLL_MIN_SECONDS
        val pollMax = sync?.optLong("revisionPollMaxSeconds", DEFAULT_REVISION_POLL_MAX_SECONDS)
            ?: DEFAULT_REVISION_POLL_MAX_SECONDS
        val nextAt = sync?.optString("nextConfigAt")?.let(::parseInstant) ?: (syncedAt + configInterval * 1000)
        val policy = CloudPolicy(
            configIntervalSeconds = configInterval,
            telemetryFlushSeconds = flushInterval,
            telemetryBatchMax = batchMax.coerceIn(20, 300),
            nextConfigAtMillis = maxOf(nextAt, prefs.getLong(KEY_NEXT_CONFIG, 0L)),
            revisionPollMinSeconds = pollMin,
            revisionPollMaxSeconds = pollMax,
        )

        val maintenance = config.optJSONObject("maintenance")
        // 1.1 起内容不再灰度：只带版本号与说明，客户端自己比对本地版本后决定是否更新
        val contentObject = config.optJSONObject("content")
        val cloudContent = CloudContent(
            version = contentObject?.optInt("version", 0) ?: 0,
            notes = contentObject?.optString("notes").orEmpty(),
        )
        val revision = root.optInt("revision", -1).takeIf { it >= 0 }

        return CloudSnapshot(
            loaded = true,
            revision = revision,
            deviceSn = deviceSn,
            lastSyncAtMillis = syncedAt,
            maintenance = maintenance?.optBoolean("enabled", false) ?: false,
            maintenanceMessage = maintenance?.optString("message").orEmpty(),
            tools = tools,
            announcements = announcements,
            release = release,
            content = cloudContent,
            policy = policy,
        )
    }

    private fun JSONObject.nullableString(key: String): String? {
        if (!has(key) || isNull(key)) return null
        return optString(key).takeIf { it.isNotBlank() }
    }

    private fun parseInstant(value: String): Long? =
        runCatching { Instant.parse(value).toEpochMilli() }.getOrNull()

    private companion object {
        /** 课程表缓存有效期：进出页面 / 刷新时的抖动不再重复请求。 */
        const val TIMETABLE_CACHE_MS = 15_000L

        const val KEY_CACHE = "config_cache"
        const val KEY_LAST_CONFIG = "last_config_at"
        const val KEY_LAST_FLUSH = "last_flush_at"
        const val KEY_NEXT_CONFIG = "next_config_at"
        const val KEY_LAST_SYNC = "last_sync_at"
        const val KEY_CONFIG_FAILURES = "config_failures"

        /** 上次成功握手（上报工具清单）时的 versionCode；升级后不一致就补一次握手。 */
        const val KEY_REPORTED_VERSION_CODE = "reported_version_code"
        const val KEY_TELEMETRY_FAILURES = "telemetry_failures"
        const val KEY_DISMISSED = "dismissed_announcements"
        const val KEY_FEEDBACK_LATEST_REPLY = "feedback_latest_reply"
        const val KEY_FEEDBACK_SEEN_AT = "feedback_seen_at"
        const val KEY_FEEDBACK_UNREAD = "feedback_unread"
        const val KEY_FEEDBACK_CHECK_AT = "feedback_check_at"

        /** 单设备覆盖指纹：count 缺省 -1 表示还没初始化过（首次握手前）。 */
        const val KEY_OVERRIDE_COUNT = "override_count"
        const val KEY_OVERRIDE_UPDATED_AT = "override_updated_at"
        const val OVERRIDE_COUNT_UNINITIALIZED = -1

        const val MIN_FORCE_INTERVAL_MS = 30_000L

        /** 两次修订号探测的最小间隔：小于它就认为还是同一次「回到前台」，不重复发请求。 */
        const val MIN_PROBE_INTERVAL_MS = 5_000L
        const val DEFAULT_REVISION_POLL_MIN_SECONDS = 30L
        const val DEFAULT_REVISION_POLL_MAX_SECONDS = 60L

        /** 服务端没下发 sync 对象时的兜底上报间隔（旧服务端行为）。 */
        const val DEFAULT_TELEMETRY_FLUSH_SECONDS = 10 * 60L
        const val MIN_TELEMETRY_FLUSH_SECONDS = 15L
        const val MAX_TELEMETRY_FLUSH_SECONDS = 6 * 60 * 60L

        /** 前台检查遥测队列的间隔：比 60 秒上报窗口小，避免整分钟错过。 */
        const val TELEMETRY_TICK_MS = 20_000L

        /** 服务端反馈查询限 3 次/小时；自动检查 30 分钟一次，给反馈页和手动刷新留出额度。 */
        const val FEEDBACK_CHECK_INTERVAL_MS = 30 * 60_000L
    }
}
