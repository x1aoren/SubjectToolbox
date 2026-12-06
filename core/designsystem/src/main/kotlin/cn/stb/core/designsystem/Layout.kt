package cn.stb.core.designsystem

import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * 4pt 间距刻度。
 *
 * 之前各页面混用 10 / 14 / 18 / 20 / 22 / 28 等值，切换页面时元素会"跳"一下；
 * 统一到 4 的倍数后，所有界面共用同一条垂直节奏。
 */
object Spacing {
    val Xs = 4.dp
    val Sm = 8.dp
    val Md = 12.dp
    val Lg = 16.dp
    val Xl = 24.dp
    val Xxl = 32.dp
}

/** 页面左右边距：宽窗口 32dp，窄窗口（分屏 / 小窗）24dp。 */
@Composable
@ReadOnlyComposable
fun pageGutter(): Dp =
    if (LocalConfiguration.current.screenWidthDp >= 960) Spacing.Xxl else Spacing.Xl

/**
 * 深色下把学科 / 工具主色向白提亮 30%。
 *
 * 学科色是为浅色卡片挑的（对比度 6–7:1），直接放到深色卡片上只剩 2.3–2.7:1，
 * 低于 WCAG 2.2 对图形元素的 3:1 要求，图标会"发闷"。提亮后实测 4.5–5.9:1。
 */
fun Color.accentForDark(): Color = lerp(this, Color.White, 0.30f)

/** 按当前深浅色取可用于图形的主色，浅色模式原样返回。 */
@Composable
@ReadOnlyComposable
fun Color.accentOnSurface(): Color =
    if (LocalIsDarkTheme.current) accentForDark() else this

/**
 * 卡片底色。
 *
 * 深色下卡片用 surfaceContainer（比背景亮一档），不再和背景糊在一起（原先只有 1.07:1）；
 * 浅色下保持白底，靠 2dp 阴影与描边分层。
 */
@Composable
@ReadOnlyComposable
fun cardContainerColor(): Color =
    if (LocalIsDarkTheme.current) {
        MaterialTheme.colorScheme.surfaceContainer
    } else {
        MaterialTheme.colorScheme.surface
    }

/** 卡片是否需要阴影：深色靠底色分层，浅色靠阴影分层。 */
@Composable
@ReadOnlyComposable
fun cardElevation(): Dp = if (LocalIsDarkTheme.current) 0.dp else 2.dp

/**
 * 卡片描边。
 *
 * 卡片是可点击区域，边界属于"界面组件"：深色下用 outline（对比度 3.08:1，正好过 AA），
 * 浅色下有 2dp 阴影承担分层，描边保持 outlineVariant 的低调值。
 */
@Composable
@ReadOnlyComposable
fun cardBorderColor(): Color =
    if (LocalIsDarkTheme.current) {
        MaterialTheme.colorScheme.outline
    } else {
        MaterialTheme.colorScheme.outlineVariant
    }
