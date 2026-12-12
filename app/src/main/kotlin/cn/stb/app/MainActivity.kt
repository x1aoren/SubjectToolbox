package cn.stb.app

import android.content.pm.ApplicationInfo
import android.os.Bundle
import android.webkit.WebView
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.core.view.WindowCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import cn.stb.core.designsystem.SubjectToolboxTheme
import cn.stb.core.model.AppGraph
import cn.stb.core.model.AppSettings
import cn.stb.core.model.DarkMode

class MainActivity : ComponentActivity() {

    override fun onStart() {
        super.onStart()
        // 只在前台时记录会话并做一次节流同步；没有网络时 CloudControl 内部直接跳过。
        runCatching { AppGraph.cloud.onForeground() }
    }

    override fun onStop() {
        runCatching { AppGraph.cloud.onBackground() }
        super.onStop()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // 交互图是 WebView 里的 WebGL 页面，出问题（黑屏、帧率低）时唯一的现场在页面里。
        // debug 包默认放开 chrome://inspect，能直接看 renderer.info、跑一段脚本验证；
        // release 包不放开：用户设备上没有调试入口。
        val debuggable = applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE != 0
        if (debuggable) runCatching { WebView.setWebContentsDebuggingEnabled(true) }
        setContent {
            val settings by AppGraph.settings.settings
                .collectAsStateWithLifecycle(initialValue = AppSettings())

            val dark = when (settings.theme.darkMode) {
                DarkMode.FOLLOW_SYSTEM -> isSystemInDarkTheme()
                DarkMode.LIGHT -> false
                DarkMode.DARK -> true
            }

            // 状态栏 / 导航栏的底色和图标明暗都必须跟着「应用内」的深浅色走。
            // 只改图标明暗是不够的：themes.xml 里的 statusBarColor 跟的是系统资源，
            // 系统浅色 + 应用内强制深色时会出现浅色底 + 浅色图标（顶部一条白带）。
            SideEffect {
                val barColor = if (dark) 0xFF0F100E.toInt() else 0xFFFAFAF7.toInt()
                @Suppress("DEPRECATION")
                run {
                    window.statusBarColor = barColor
                    window.navigationBarColor = barColor
                }
                WindowCompat.getInsetsController(window, window.decorView).apply {
                    isAppearanceLightStatusBars = !dark
                    isAppearanceLightNavigationBars = !dark
                }
            }

            // 换主题只重建 ColorScheme，不重建导航栈，所以切换时不会闪一下
            SubjectToolboxTheme(settings.theme) {
                Surface(
                    modifier = Modifier.fillMaxSize(),
                    color = MaterialTheme.colorScheme.background,
                ) {
                    AppNavHost(startToolId = intent?.getStringExtra("toolId"))
                }
            }
        }
    }
}
