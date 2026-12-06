package cn.stb.app

import android.app.Application
import android.os.Build
import cn.stb.core.data.AppVersion
import cn.stb.core.data.SettingsRepositoryImpl
import cn.stb.core.data.UsageRepositoryImpl
import cn.stb.core.data.cloud.CloudControlImpl
import cn.stb.core.data.content.ContentRepositoryImpl
import cn.stb.core.model.AppGraph
import cn.stb.core.model.ToolDescriptor
import cn.stb.core.registry.ToolCatalog
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

class StbApplication : Application() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun onCreate() {
        super.onCreate()

        val settings = SettingsRepositoryImpl(this)
        val usage = UsageRepositoryImpl(this)
        val catalog = ToolCatalog(
            providers = ToolRegistrations.tools,
            subjectList = ToolRegistrations.subjects,
            managedEntries = ToolRegistrations.managedEntries,
        )

        // 内容仓库先于云端创建：云端同步发现内容版本变化时要能直接触发更新
        val content = ContentRepositoryImpl(
            context = this,
            baseUrl = BuildConfig.STB_API_BASE,
            apiKey = BuildConfig.STB_API_KEY,
            userAgent = "SubjectToolbox/${AppVersion.name(this)} (Android ${Build.VERSION.RELEASE})",
            channel = if (BuildConfig.DEBUG) "beta" else "stable",
            versionCode = AppVersion.code(this),
            allowInsecureTls = BuildConfig.STB_ALLOW_INSECURE_TLS,
        )

        val cloud = CloudControlImpl(
            context = this,
            settings = settings,
            baseUrl = BuildConfig.STB_API_BASE,
            apiKey = BuildConfig.STB_API_KEY,
            channel = if (BuildConfig.DEBUG) "beta" else "stable",
            // 临时 IP 直连：服务器 IP 上是自签证书，构建时由 stb.allowInsecureTls 决定是否跳过校验
            allowInsecureTls = BuildConfig.STB_ALLOW_INSECURE_TLS,
            content = content,
            toolsProvider = {
                // 握手要上报「主工具 + 受管控条目」全量清单，后台工具清单同步才覆盖 100%
                catalog.everyEntry.map { tool ->
                    ToolDescriptor(tool.id.value, tool.title, tool.subjectId.value)
                }
            },
        )

        AppContainer.catalog = catalog
        AppGraph.install(
            catalog = catalog,
            settings = settings,
            usage = usage,
            cloud = cloud,
            content = content,
        )
        installCrashHandler()
        cloud.start()

        seedDefaultPins()
        seedContentBaseline()
    }

    /**
     * 只记录事件，不改变系统原有的崩溃处理：写一行到本地队列，下一次启动上报。
     * 没有网络时也能留下记录；队列有 800 条 / 512 KB 上限。
     */
    private fun installCrashHandler() {
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, throwable ->
            runCatching {
                val frame = throwable.stackTrace.firstOrNull()
                val signature = buildString {
                    append(throwable.javaClass.name)
                    if (frame != null) append("@${frame.fileName ?: "?"}:${frame.lineNumber}")
                }
                AppGraph.cloud.recordCrash(
                    signature = signature,
                    message = throwable.message.orEmpty(),
                    stack = throwable.stackTraceToString(),
                )
            }
            previous?.uncaughtException(thread, throwable)
        }
    }

    /**
     * 首次启动把当前内容版本记为「已看过」。
     *
     * 只补 0 值：老用户升级上来也是从当前版本开始算，不会一打开就亮红点；
     * 之后云端再发新版本，设置页的内容日志照样会提示。
     */
    private fun seedContentBaseline() {
        scope.launch {
            AppGraph.settings.update { current ->
                if (current.lastSeenContentVersion > 0) current
                else current.copy(lastSeenContentVersion = AppGraph.content.version.value)
            }
        }
    }

    /**
     * 首次启动把标了 defaultPinned 的工具放进「我的常用」。
     * 目前没有任何工具声明 defaultPinned，所以新用户首次打开时「我的常用」是空的，
     * 由他自己点星标添加；日后确实需要预置某个工具，标上 defaultPinned 即可。
     * 只播种一次：用户清空置顶后，不会在下次启动被重新填满。
     */
    private fun seedDefaultPins() {
        scope.launch {
            AppGraph.settings.update { current ->
                when {
                    current.seeded -> current
                    // 用户已经手动设过置顶，就别拿默认值盖掉他
                    current.home.pinnedToolIds.isNotEmpty() -> current.copy(seeded = true)
                    else -> current.copy(
                        seeded = true,
                        home = current.home.copy(
                            pinnedToolIds = AppGraph.catalog.allTools
                                .filter { it.defaultPinned }
                                .map { it.id.value },
                        ),
                    )
                }
            }
        }
    }
}
