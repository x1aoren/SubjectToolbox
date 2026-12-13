package cn.stb.feature.jiangshan

import androidx.compose.runtime.Composable
import cn.stb.core.model.SubjectId
import cn.stb.core.model.ToolIcon
import cn.stb.core.model.ToolId
import cn.stb.core.model.ToolSpec
import cn.stb.core.registry.ToolHost
import cn.stb.core.registry.ToolProvider

/**
 * 历史 · 江山时序。
 *
 * 内容本体是离线 Web 应用（app/src/main/assets/content/jiangshan/），由 [JiangshanScreen]
 * 通过虚拟源 content.stb.local 喂给 WebView；它和「交互示意图」共用同一套内容仓库，
 * 但不进入云端自动更新清单：这份上游第三方地图跟随 APK 发版，避免被内容更新误改。
 */
class JiangshanToolProvider : ToolProvider {

    override val spec = ToolSpec(
        id = ToolId("history.jiangshan"),
        subjectId = SubjectId("history"),
        title = "江山时序",
        summary = "中国历史交互地图 · 战国至今 · 离线",
        glyph = "史",
        icon = ToolIcon.SCROLL,
        keywords = listOf(
            "历史", "中国历史", "历史地图", "地图", "朝代", "疆域", "古今地名",
            "江山时序", "战国", "秦", "汉", "三国", "唐", "宋", "元", "明", "清",
        ),
    )

    @Composable
    override fun Content(host: ToolHost) {
        JiangshanScreen(onBack = host::close)
    }
}