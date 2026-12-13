# 界面评审 · SubjectToolbox 1.1.1

> 评审范围：客户端全部界面（Jetpack Compose + Material 3）
> 基准设备：1920×1080 px @280dpi → **1097 × 617 dp**（`sensorLandscape`，可用高度只有 617dp）
> 依据：现有截图（`.screenshots/home.png` 等）+ 源码走查（行号对应当前仓库）
> 评审视角：视觉层级 / 栅格与间距 / 一致性 / 无障碍（WCAG 2.2 AA）

---

## 0. 一句话结论

主页"排版不对劲"不是某一个间距错了，而是四件事叠加：

1. **三列固定栅格 + 每学科各自成一列** → 学科越短，列底空白越多，行与行之间出现大小不一的"洞"；
2. **卡片 335×64dp 却只放得下一行标题** → 横向 2/3 是空的，`summary` 字段（每个工具都写了）完全没用上；
3. **头部吃掉约 180dp / 617dp（29%）** → 首屏只能看到 9 / 11 个工具；
4. **公告浮窗直接压在卡片上** → 遮挡 + 抢走该区域的滚动手势。

把这四点分开修，主页不需要换风格就能"顺"起来。

---

## 1. 问题清单（按优先级）

| 级别 | 问题 | 位置 | 影响 |
| --- | --- | --- | --- |
| **P0** | 学科竖列导致参差空白：数学 1 张卡下方空 100dp；「通用」只占 1/3 宽，右侧空 686dp | `HomeScreen.kt:366-389` | 视觉上"没排满"，是"排版有问题"的第一观感 |
| **P0** | 公告浮窗盖住「地理/通用」卡片，且浮窗内 `verticalScroll` 会吞掉该区域的滚动 | `HomeScreen.kt:427-437`、`:75-81` | 内容被遮挡、手势冲突 |
| **P0** | 状态栏不跟随应用内深浅色：强制深色时顶部仍是 `#FAFAF7` 白条，图标被设成浅色 → 白底白字 | `themes.xml`、`MainActivity.kt:46-51` | 截图里顶部那条白带即是此问题 |
| **P0** | 深色下卡片与背景几乎同色（**1.07:1**），边框仅 **1.66:1** | `Theme.kt:84-91`、`Components.kt:198-199` | 卡片"糊"在背景里，全靠 1dp 描边勉强分辨 |
| **P0** | 深色下学科主色低于 3:1：数学 **2.32**、化学 **2.47**、语文 **2.72** | `ToolRegistrations.kt:33-39` + `Components.kt:110` | 图标发闷、学科色失去识别作用（WCAG 1.4.11） |
| **P1** | 页头约 180dp（标题 24sp + 副标题 12sp + 搜索 54dp + 三段间距），搜索框 **1024dp 宽** | `HomeScreen.kt:238-315` | 头重脚轻；搜索语义上只是次要入口，却抢了最大视觉权重 |
| **P1** | 卡片只有标题，`summary` 未使用；卡片宽高比 5.2:1 | `Components.kt:194-241` | 信息密度低，扫读要靠记名字 |
| **P1** | 两个「交互示意图」同名（生物 / 地理）、两个化学工具同图标（都是 `ATOM`） | `BiologyDiagramScreen.kt:29`、`GeographyDiagramScreen.kt:29`、`ChemistryScreen.kt:95`、`PeriodicTableScreen.kt:45` | 同屏出现两个完全一样的标签 / 图标，只能靠位置猜 |
| **P1** | 全站内边距 10 / 12 / 14 / 16 / 18 / 20 / 24 / 28 混用，无栅格 | 各 feature | 页面之间切换时元素"跳动"，没有统一节奏 |
| **P1** | 主页没有 `Scaffold`/`TopAppBar`，页头在滚动区内 | `HomeScreen.kt:237-302` | 往下滚 400dp 后设置、反馈入口消失，要滚回顶部 |
| **P1** | 示意图索引页用 28dp 全宽单列卡片 | `DiagramGallery.kt:178-190` | 1041dp 宽的卡片里只放 30 个字的摘要，横向严重浪费 |
| **P1** | 意见反馈顶栏塞了 2 个 `FilterChip` + 1 个 `TextButton` | `FeedbackScreen.kt:169-201` | 页签语义混在动作区，且"刷新回复"在"写反馈"页签下也常驻 |
| **P2** | 底部操作提示 12sp + 70% 透明度，且只在没有置顶时"我的常用"整段消失 | `HomeScreen.kt:417-422` | 星标这个核心交互没有可见的教学入口 |
| **P2** | 函数编辑器绘图区贴屏幕右/下边缘，x=10 刻度被裁一半 | `MathScreen.kt:784-793` | 坐标读数不完整 |
| **P2** | 未置顶星标仅 `outline@55%`，与卡片上其它元素对比不足 | `Components.kt:235` | 可点但"看不见" |
| **P2** | 字号缩放走 `Typography().scaled()`，行高按比例缩，中文 12sp/16sp 行高偏紧 | `Theme.kt:131-147` | 中文正文行距不足，长段落发挤 |

---

## 2. 主页诊断（带测量）

### 2.1 现状测量（截图折算，1 图像 px ≈ 1dp）

| 项目 | 实测 | 说明 |
| --- | --- | --- |
| 屏幕 | 1097 × 617 dp | 横屏平板，**高度只有 617dp** |
| 页面内边距 | 左右 28dp、上下 20dp | `HomeScreen.kt:242` |
| 标题 / 副标题 | 24sp `headlineSmall` / 12sp `bodySmall`，间距 **2dp** | `:246-259` |
| 搜索框 | 1024dp 宽 × 54dp 高，1dp 描边 | `:309-315` |
| 页头总占用 | 24（状态栏）+ 20 + 48（标题两行）+ 14 + 54（搜索）+ 22 ≈ **182dp** | 首行学科标题落在 y≈190，只剩 435dp 给内容 |
| 列数 / 列宽 | 固定 3 列，335dp / 列，间距 18dp | `:178`、`:366-389` |
| 卡片 | 335 × 64 dp（≈5.2:1），徽章 40dp | `Components.kt:196-208` |
| 首屏可见 | 9 / 11 张卡，「通用」整段被裁在屏幕外 | — |
| 数学列空档 | 卡片底 285 → 下一行 385，空 **100dp** | 列高由本列工具数决定 |
| 「通用」行 | 占 1/3 宽，右侧 **686dp** 全空 | 不足 3 个学科时不会回流 |
| 公告浮窗 | 420 × ~150 dp，距右下 28/20 | `:72-73`、`:434-436` |

### 2.2 为什么会"看着别扭"

- **参差来自布局机制，不是间距**：每个学科是一个独立 `Column`，三个学科组成一行 `Row`，行高由最高的那列决定。学科工具数 2/1/2 时，中间那列必然空一格。整页 7 个学科、11 个工具，这种"洞"会重复出现 3 次，眼睛找不到对齐线。
- **卡片太扁**：335dp 宽里放 40dp 徽章 + 4 个字标题 + 48dp 星标，右侧剩下的都是空气；而 `ToolSpec.summary`（如"必背篇目 · 注释赏析 · 背诵模式"）一直没显示。信息该放的地方空着，不该拉伸的地方被拉满。
- **头部太重**：617dp 高的屏幕上，一条 24sp 标题 + 一条 12sp 副标题 + 一条占满全宽的搜索框，等于把 29% 的首屏用来"介绍这是什么 App"。搜索在 11 个工具的场景里是低频操作，不该获得最大控件。
- **层级只有两级**：页标题 24sp，学科标题 / 卡片标题都是 16sp，7 个学科标题又和卡片长得一样重，整页是"一大片等重的块"，没有可扫读的分段。
- **公告是"盖"不是"让"**：右下角浮层压在卡片上，既不能整体关闭，浮层内部的滚动又会截走下方列表的滑动。

### 2.3 三个改法（按改动量排序）

#### 方案 A（推荐）：两列学科栅格，每学科一行卡片

把"学科 = 一列"改成"学科 = 一个块"，块内工具横排（每块最多 2 张，超出折叠成"还有 N 个"）。

- 每块高度恒定 = 标题 24 + 8 + 卡片 72 = **104dp**，7 块排成 2 列 × 4 行 → 4×104 + 3×24 = 488dp；
- 加上 88dp（状态栏 24 + 顶栏 64）和 16dp 上边距 = **592dp / 617dp**：不滚动就能看到全部 7 学科、11 工具（余量 25dp）；出现公告时只有约 30dp 的滚动；
- 卡片 246dp 宽，正好放"标题 + 一句摘要"；单工具学科让卡片横向占满块宽（相当于栅格里的 span 2），块内不留洞、块与块之间仍对齐；
- 第 8 个格子留给「最近使用」，不会留下无主的空白。

`FlowRow` + 固定块宽即可，不需要 `LazyVerticalGrid`（避免嵌套滚动）：

```kotlin
@Composable
fun SubjectGrid(
    sections: List<HomeSection>,
    onOpen: (ToolSpec) -> Unit,
    onTogglePin: (ToolId) -> Unit,
) {
    val gap = Spacing.Xl               // 24dp
    BoxWithConstraints {
        val blockWidth = (maxWidth - gap) / 2
        FlowRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(gap),
            verticalArrangement = Arrangement.spacedBy(gap),
        ) {
            sections.forEach { section ->
                SubjectBlock(
                    section = section,
                    onOpen = onOpen,
                    onTogglePin = onTogglePin,
                    modifier = Modifier.width(blockWidth),
                )
            }
        }
    }
}

@Composable
private fun SubjectBlock(
    section: HomeSection,
    onOpen: (ToolSpec) -> Unit,
    onTogglePin: (ToolId) -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(modifier) {
        SectionHeader(
            title = section.subject.name,
            accent = subjectAccent(section.subject),
            count = section.tools.size,
            icon = section.subject.icon,
        )
        Spacer(Modifier.height(Spacing.Sm))
        Row(horizontalArrangement = Arrangement.spacedBy(Spacing.Md)) {
            section.tools.take(2).forEach { tool ->
                // 两张时各占一半；只有一张时占满整块宽（等价于 span），块内不出现空洞
                ToolCard(
                    spec = tool,
                    accent = subjectAccent(AppGraph.catalog.subjectOf(tool)),
                    pinned = tool.id in pinnedIds,
                    onClick = { onOpen(tool) },
                    onTogglePin = { onTogglePin(tool.id) },
                    modifier = Modifier.weight(1f).heightIn(min = 72.dp),
                )
            }
        }
        if (section.tools.size > 2) {
            TextButton(onClick = { expandSubject(section.subject.id) }) {
                Text("还有 ${section.tools.size - 2} 个")
            }
        }
    }
}
```

#### 方案 B：学科横带（工具数将来会增长时用这个）

每个学科一条横带：左侧固定 132dp 标签列（色条 + 学科名 + 计数），右侧卡片流（`FlowRow`，卡宽 232dp）。

- 优点：工具加到 20+ 也不会出现"块内溢出"，左侧标签列形成一条稳定的阅读轴，很像目录；
- 代价：每条带右侧会留 200dp 左右余量（当前数据下 3 张卡刚好）；7 条带 ≈ 750dp，需要滚动。

#### 方案 C：最小改动（先不动结构）

保留 3 列，只做四件事：
1. 卡片加高到 72dp 并显示 `summary`（一行，`maxLines = 1`）；
2. 页头压到 64dp 顶栏（标题 + 搜索内置），删掉独立搜索行；
3. 公告改内联横幅（见 2.4）；
4. 间距统一成 4/8/12/16/24/32。

能缓解"空"和"头重"，但数学列的 100dp、通用行的 686dp 空白仍然存在。

### 2.4 公告：从"浮窗"改成"内联横幅"

```kotlin
@Composable
fun AnnouncementBanner(
    items: List<CloudAnnouncement>,
    onAcknowledge: (CloudAnnouncement) -> Unit,
    onMute: (CloudAnnouncement) -> Unit,
) {
    val first = items.firstOrNull() ?: return
    val (container, onContainer) = when (first.level) {
        "critical" -> MaterialTheme.colorScheme.errorContainer to MaterialTheme.colorScheme.onErrorContainer
        "warning" -> MaterialTheme.colorScheme.secondaryContainer to MaterialTheme.colorScheme.onSecondaryContainer
        else -> MaterialTheme.colorScheme.primaryContainer to MaterialTheme.colorScheme.onPrimaryContainer
    }
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = container,
        contentColor = onContainer,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            modifier = Modifier.padding(start = Spacing.Lg, top = Spacing.Md, end = Spacing.Sm, bottom = Spacing.Xs),
            verticalAlignment = Alignment.Top,
        ) {
            Column(Modifier.weight(1f)) {
                Text(first.title, style = MaterialTheme.typography.titleSmall)
                if (first.body.isNotBlank()) {
                    Text(
                        first.body,
                        style = MaterialTheme.typography.bodySmall,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(top = Spacing.Xs),
                    )
                }
            }
            TextButton(onClick = { onMute(first) }) { Text("不再提示") }
            TextButton(onClick = { onAcknowledge(first) }) { Text("知道了") }
        }
    }
    if (items.size > 1) {
        Text(
            "还有 ${items.size - 1} 条公告",
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(start = Spacing.Sm, top = Spacing.Xs),
        )
    }
}
```

放 `LazyColumn` 第一个 item：不遮挡、不抢手势；多条时只显示第一条 + "还有 N 条"，避免列表被公告顶下去。

### 2.5 主页改版骨架

```kotlin
Scaffold(
    containerColor = MaterialTheme.colorScheme.background,
    topBar = {
        TopAppBar(                                     // 固定 64dp，滚动不消失
            title = {
                Column {
                    Text("学科工具箱", style = MaterialTheme.typography.titleLarge)
                    Text(
                        "${catalog.subjects.size} 个学科 · ${content.totalVisible} 个工具",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            },
            actions = {
                CompactSearchField(query, { query = it }, Modifier.width(320.dp))
                FeedbackAction(unread = feedbackUnread, disabled = feedbackDisabled, onClick = ...)
                IconButton(onClick = onOpenSettings) { Icon(Icons.Filled.Settings, "设置") }
            },
            colors = TopAppBarDefaults.topAppBarColors(
                containerColor = MaterialTheme.colorScheme.background,
            ),
        )
    },
) { padding ->
    LazyColumn(
        modifier = Modifier.fillMaxSize().padding(padding),
        contentPadding = PaddingValues(horizontal = pageGutter(), vertical = Spacing.Lg),
        verticalArrangement = Arrangement.spacedBy(Spacing.Xl),
    ) {
        item { AnnouncementBanner(announcements, ...) }
        if (shown.pinned.isNotEmpty()) item { PinnedRow(shown.pinned, cardWidth = 246.dp) }
        item { SubjectGrid(shown.sections, ...) }
        if (shown.recents.isNotEmpty()) item { RecentsRow(shown.recents, cardWidth = 246.dp) }
        item { EmptyStateIfNoPin() }   // 未置顶时教一次星标怎么用
    }
}
```

顶部搜索内置后：页头 24（状态栏）+ 64 = 88dp，比现在少 94dp（182 → 88）；`LazyColumn` 也让长列表真正惰性化（现在是 `Column + verticalScroll`，11 张卡一次全组合，字号 1.3× 时更明显）。

### 2.6 卡片（桌面卡片信息补全）

```kotlin
Surface(
    onClick = onClick,
    modifier = modifier.heightIn(min = 72.dp),
    shape = RoundedCornerShape(16.dp),
    color = MaterialTheme.colorScheme.surfaceContainer,   // 比 surface 高一档，见 §4.3
    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(start = 14.dp, end = 4.dp, top = 10.dp, bottom = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        ToolBadge(spec, accent, size = 40.dp)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(spec.title, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(                                         // ← 新增：一句摘要
                spec.summary,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        IconButton(onClick = onTogglePin) { ... }
    }
}
```

---

## 3. 逐页清单（主页之外）

| 界面 | 现状 | 问题 | 建议 |
| --- | --- | --- | --- |
| **示意图索引** | 28dp 内边距 + 全宽单列卡片（`DiagramGallery.kt:178-190`） | 1041dp 宽的卡片只放两行摘要；卡片右侧箭头离文字太远 | 自适应 2–3 列（`GridCells.Adaptive(320.dp)`）；卡片改 2 行 + 右上角"云端"角标 |
| **设置 / 显示管理 / 两个日志** | 860dp 限宽 + 20dp 内边距，分组卡片 | 与主页 28dp、示意图 28dp 不一致；分组标题 14sp 偏小；卡片内 18dp 略松 | 统一页边距（24/32）；分组标题改 `titleSmall` + 半粗；卡片内边距 16dp |
| **意见反馈** | 顶栏 = 2 个 `FilterChip` + `刷新回复`（`FeedbackScreen.kt:169-201`） | 页签放进动作区，混用 chip 与 TextButton；"刷新回复"在写反馈页签下也常驻；三控件挤在右上角 | 页签改为内容区顶部的 `SecondaryTabRow` 或分段控件；刷新改为顶栏图标 + `contentDescription`，仅在"我的"页签出现 |
| **古诗词** | 目录 320dp + 正文 28dp（`PoetryScreen.kt:186, 273`） | 正文行长 ≈ 721dp（约 38 汉字），超过阅读舒适区；选中项只有 10% 底色，没有左侧指示条 | 正文 `widthIn(max = 680.dp)` 居中；选中项加 3dp 左侧色条 + 浅底 |
| **英/汉词典、语法、公式** | `maxWidth >= 760dp` 起双栏，20dp 栏边距 | 1097dp 下双栏后右侧仍有一块余量；列表行内边距 14dp 与设置页 20dp 不同源 | 双栏阈值改 720dp，右侧详情 `widthIn(max = 720.dp)`；列表行内边距统一 16dp |
| **化学方程式** | 容器 `widthIn(max = 1040.dp)`，输入框 `widthIn(max = 520.dp)`（`ChemistryScreen.kt:175-178`） | 输入区 520、列表 1040，"头小身大"；列表行 20dp 边距 | 输入区与列表同宽（或输入区贴左、右侧放配平结果），列表行边距 16dp |
| **元素周期表** | 18 列铺满全宽，图例单独一行（`PeriodicTableScreen.kt:123-132`） | 1097dp / 18 ≈ 57dp 单元格，触控刚过 48dp；图例 12sp 贴底，容易被忽略 | 单元格最小 48dp + 表格留 8dp 内边距；图例改为顶部横向 chips，可点筛选 |
| **函数编辑器** | 左 400 / 右 697，画布无内边距（`MathScreen.kt:784-793`） | 画布贴右、下边缘，x=10 刻度被裁；顶栏"函数/作图"分段 + 齿轮 + 标题两行，密度偏高 | 画布加 12dp 内边距（或刻度内缩）；顶栏副标题移到内容区顶部，分段控件与齿轮之间留 16dp |
| **电子教材** | WebView + 顶栏缩放条 | 缩放条 36dp 按钮低于 48dp 触控 | 按钮 40dp + `minimumInteractiveComponentSize()` |
| **工具停用 / 工具不存在** | 28dp 文本页，无图标无动作 | 只有一行说明，缺少"返回主页"的显式按钮 | 加 `EmptyState` 样式 + 主按钮"回主页" |

---

## 4. 设计系统建议

### 4.1 间距：统一到 4pt 系列

现状取值：2 / 3 / 6 / 8 / 10 / 14 / 18 / 20 / 22 / 24 / 28 —— 十一种，肉眼能感到"每一块都对不齐"。

```kotlin
// core/designsystem/Layout.kt
object Spacing {
    val Xs = 4.dp
    val Sm = 8.dp
    val Md = 12.dp
    val Lg = 16.dp
    val Xl = 24.dp
    val Xxl = 32.dp
}

/** 页边距：窄窗口 24dp，宽窗口 32dp，替代现在的“到处 20/28 混用”。 */
@Composable
fun pageGutter(): Dp =
    if (LocalConfiguration.current.screenWidthDp >= 960) Spacing.Xxl else Spacing.Xl
```

| 用途 | 旧值 | 新值 |
| --- | --- | --- |
| 页边距 | 20 / 24 / 28 | 24 / 32 |
| 区段之间 | 18 / 20 / 22 / 24 | 24 |
| 标题与内容 | 10 / 14 | 8 / 12 |
| 卡片之间 | 12 / 14 / 18 | 12 / 16 |
| 卡片内边距 | 8 / 12 / 14 / 18 | 12 / 16 |
| 图标与文字 | 6 / 10 / 12 | 8 / 12 |

### 4.2 字号：补一套中文行高

Material 默认刻度是按拉丁文设计的，中文 12sp 配 16sp 行高（1.33）在长段落里会发挤；`bodyLarge` 还带 0.5sp 字距，中文会显得松散。建议在 `Theme.kt` 里覆盖：

```kotlin
private val CjkTypography = Typography().run {
    copy(
        headlineSmall = headlineSmall.copy(lineHeight = 34.sp, letterSpacing = 0.sp),
        titleLarge    = titleLarge.copy(lineHeight = 30.sp, letterSpacing = 0.sp),
        titleMedium   = titleMedium.copy(lineHeight = 24.sp, letterSpacing = 0.sp),
        bodyLarge     = bodyLarge.copy(lineHeight = 24.sp, letterSpacing = 0.sp),
        bodyMedium    = bodyMedium.copy(lineHeight = 22.sp, letterSpacing = 0.sp),
        bodySmall     = bodySmall.copy(lineHeight = 18.sp, letterSpacing = 0.sp),
        labelLarge    = labelLarge.copy(lineHeight = 20.sp, letterSpacing = 0.2.sp),
    )
}
```

字号层级建议（617dp 高屏）：

| 角色 | 字号 / 行高 | 用途 |
| --- | --- | --- |
| 页面标题 | 22 / 30 | 顶栏标题（现在是 24，挤在两行副标题上） |
| 学科标题 | 16 / 24 SemiBold | 区块锚点 |
| 卡片标题 | 16 / 24 Medium | 工具名 |
| 卡片摘要 | 12 / 18 | `summary`，一行截断 |
| 计数 / 徽章 | 12 / 16 | `labelMedium` |
| 页脚提示 | 12 / 18 | 对比度 ≥ 4.5:1，别再用 70% 透明 |

### 4.3 色彩：深色模式需要一套"提亮"规则

实测对比度（WCAG 2.2）：

| 组合 | 现状 | AA 要求 | 结论 |
| --- | --- | --- | --- |
| 卡片 `#1A1B18` / 背景 `#131412` | **1.07:1** | 3:1（界面边界） | 不达标，卡片"糊"在背景里 |
| 卡片边框 `#3B3C36` / 背景 | **1.66:1** | 3:1 | 不达标，描边几乎看不见 |
| 语文 `#9C4438` / 卡片 | **2.72:1** | 3:1 | 不达标 |
| 数学 `#34558B` / 卡片 | **2.32:1** | 3:1 | 不达标 |
| 化学 `#6B4A8F` / 卡片 | **2.47:1** | 3:1 | 不达标 |
| 英语 / 生物 / 地理 / 通用 | 3.20–3.70:1 | 3:1 | 勉强 |
| 未置顶星标 `outline@55%` | 3.26:1 | 3:1 | 勉强 |

修法（两处改动，全站生效）：

```kotlin
// 1) 深色主题：卡片与背景拉开一档，边框够 3:1
background      = Color(0xFF0F100E)
surface         = Color(0xFF1B1C18)   // + 约 4% 亮度
surfaceContainer= Color(0xFF23241F)   // 卡片实际使用
outlineVariant  = Color(0xFF4A4B43)   // 2.3:1，纯描边可接受
outline         = Color(0xFF6A6B63)   // 3.4:1，用作图标/星标

// 2) 学科色在深色下向白插值 30%：2.3–2.7:1 → 4.5–5.9:1
fun Color.onDark(): Color = lerp(this, Color.White, 0.30f)

@Composable
fun subjectAccent(subject: Subject): Color {
    val base = Color(subject.accent)
    return if (isSystemInDarkTheme()) base.onDark() else base
}
```

插值 30% 后的实测对比度（深色卡片 `#20211D`）：语文 4.80、数学 4.50、英语 5.73、化学 4.66、生物 5.55、地理 5.89、通用 5.53 —— 全部过 3:1，接近 4.5:1。

浅色模式同理：卡片白底 + `#FAFAF7` 背景只差 1.06:1，建议去掉 1dp 描边、改用 2dp 阴影（`shadowElevation = 2.dp`）区分层次。

### 4.4 图标与命名：消除"同屏重名"

- 生物 / 地理的卡都叫「交互示意图」：建议标题改成"细胞分裂""地球运动"，`summary` 里再写"交互示意图 · N 张"；索引页标题已经是"生物 · 交互示意图"，主页不必重复。
- 化学方程式 / 元素周期表都用 `ToolIcon.ATOM`：补一个"方程式"图标（箭头或 ƒ），周期表用方格图标。
- `SectionHeader` 同时用 3dp 色条 + 16dp 学科图标 + 学科色三遍强调同一件事：建议**去掉色条**，只留图标染色（色条 3dp 在 1097dp 屏上几乎是一条噪点）。

---

## 5. 无障碍（WCAG 2.2 AA）检查清单

| 条目 | 要求 | 现状 | 待办 |
| --- | --- | --- | --- |
| 1.4.3 文本对比度 | ≥ 4.5:1 | 正文/次要文字均达标（`onSurfaceVariant` 9.98:1） | — |
| 1.4.11 非文本对比度 | 图标/边界 ≥ 3:1 | 卡片边框 1.66、数学/化学/语文学科色 2.3–2.7 | 按 §4.3 提亮 |
| 2.4.3 焦点顺序 | 视觉顺序 = 阅读顺序 | 主页卡片按"学科列"排列，读屏顺序是列优先（语文 2 → 数学 1 → 英语 2 …），与视觉的分行阅读不一致 | 改栅格后自然变成行优先；同时给每个学科区块加 `semantics { heading() }` |
| 2.4.7 焦点可见 | 键盘/遥控器可见焦点 | `Surface(onClick)` 无 `focusable` 视觉；平板外接键盘/遥控器场景无焦点环 | 卡片加 `Modifier.focusable()` + 2dp 主色描边；`IconButton` 保持默认 ripple |
| 2.5.8 目标尺寸 | ≥ 24dp（建议 48dp） | 星标 48dp 命中区 ✅；缩放按钮 36dp ✖；公告 TextButton 内容内边距 10dp 偏小 | 缩放按钮 40dp+；公告按钮改用 `ButtonDefaults.TextButtonContentPadding` |
| 1.4.1 不仅靠颜色 | 停用/选中不能只用颜色 | 停用卡片有"已停用"徽章 ✅；古诗词选中项**仅**用底色（10% 主色）+ 文字变色 | 选中项加 3dp 左侧色条 |
| 1.3.1 语义结构 | 标题层级 | 主页学科标题只是 `Text`，无 heading 语义 | `Modifier.semantics { heading() }` |
| 3.3.1 错误提示 | 表单错误必须可感知 | 反馈页 `formMessage` 用 12sp 主色文字，没有 `liveRegion` | `Modifier.semantics { liveRegion = LiveRegionMode.Polite }` |
| 1.4.4 缩放 | 系统字号 200% 不截断 | 应用内有 4 档字号，但 1.3× 下 3 列卡片标题会省略号截断 | 改栅格后卡片更窄，需实测 1.3× + 系统字号 1.5× |

---

## 6. 状态栏 / 导航栏（截图里那条白带）

**现象**：深色主页顶部有一条 `#FAFAF7` 白带，图标几乎看不见。

**根因**：`res/values/themes.xml` 把 `statusBarColor` 写死成 `#FAFAF7`，`values-night/` 才给深色——它跟的是**系统**深浅色；而 `MainActivity.kt:46-51` 的 `isAppearanceLightStatusBars = !dark` 跟的是**应用内**设置。系统浅色 + 应用内强制深色 = 浅色底 + 浅色图标。

**最小修复**（targetSdk 34，无需 edge-to-edge）：

```kotlin
SideEffect {
    val barColor = if (dark) 0xFF131412.toInt() else 0xFFFAFAF7.toInt()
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
```

**根治**（推荐，顺带解决 targetSdk 35 强制 edge-to-edge）：Activity 1.9.3 已有 `enableEdgeToEdge()`，调用后在 `SideEffect` 里按 `dark` 传入 `SystemBarStyle`；所有页面统一走 `Scaffold` 的 `contentWindowInsets`。注意主页目前没有 `Scaffold`，改版后需补 `statusBarsPadding()`/Scaffold，否则内容会顶进状态栏。

---

## 7. 落地顺序

**第 1 批（半天，风险最低，立刻肉眼可见）**
1. 状态栏/导航栏跟随应用深浅色（§6）；
2. 深色卡片底色 + 描边 + 学科色提亮（§4.3）；
3. 间距换成 4/8/12/16/24/32，主页页头压到 64dp 顶栏（§4.1）；
4. 公告从浮窗改内联横幅（§2.4）。

**第 2 批（1 天，主页结构）**
5. 三列 → 两列学科栅格（方案 A），卡片补 `summary`（§2.3 / §2.6）；
6. 未置顶时显示"星标教学"占位卡；
7. 去掉 `SectionHeader` 的 3dp 色条，学科标题加 heading 语义。

**第 3 批（半天，跨页一致性）**
8. 示意图索引改自适应多列（`GridCells.Adaptive(320.dp)`）；
9. 反馈页页签移出顶栏；古诗词正文限宽 680dp；
10. 函数编辑器画布加 12dp 内边距、周期表单元格 ≥ 48dp。

**验收**
- 深色/浅色 × 4 档字号 × 1097×617 与 800×617（分屏）四种组合截图；
- 首屏（不滚动）能看到全部 7 学科、11 工具；
- 对比度脚本复跑，所有 UI 边界/图标 ≥ 3:1，正文 ≥ 4.5:1；
- 读屏顺序为"标题 → 搜索 → 常用 → 语文 2 个 → 数学 1 个 …"（行优先）。

---

## 附：关键文件索引

| 内容 | 文件 |
| --- | --- |
| 主页布局 / 公告浮窗 | `feature/home/.../HomeScreen.kt:178-448` |
| 卡片 / 搜索框 / 学科标题 | `core/designsystem/.../Components.kt:184-429` |
| 主题与配色 | `core/designsystem/.../Theme.kt:69-160` |
| 状态栏 | `app/.../MainActivity.kt:46-51`、`app/src/main/res/values/themes.xml` |
| 学科配色 | `app/.../ToolRegistrations.kt:32-40` |
| 示意图索引 | `core/designsystem/.../DiagramGallery.kt:136-335` |

---

## 8. 第一批实施记录（2026-12-06）

按要求只做第 1 批，**公告浮窗保持原样**（未改成内联横幅，§2.4 的方案留待后续）。

### 改动

| 文件 | 内容 |
| --- | --- |
| `core/designsystem/Layout.kt`（新增） | `Spacing`（4/8/12/16/24/32）、`pageGutter()`、`accentForDark()/accentOnSurface()`、`cardContainerColor()/cardBorderColor()/cardElevation()` |
| `Theme.kt` | 深色配色重做：背景 `#0F100E`、卡片 `#24251F`、描边 `#4A4B43`、`outline #6F7068`；补齐 `surfaceContainer*` 五档（原先落回 Material 默认的紫调，菜单/浮层会偏色）；新增 `LocalIsDarkTheme` |
| `Components.kt` | 卡片改用 `cardContainerColor()` + 3:1 描边 + 浅色 2dp 阴影；`GlyphBadge`/`IconBadge`/`SectionHeader` 的学科色统一走深色提亮；未置顶星标去掉 55% 透明度 |
| `DiagramGallery.kt` | 图卡同步新卡片底色/描边，标签颜色走提亮规则 |
| `HomeScreen.kt` | 包进 `Scaffold` + 64dp `TopAppBar`；标题/副标题进顶栏，搜索改成顶栏内 300dp 的紧凑输入框（窗口 <900dp 时回落内容区）；左右边距走 `pageGutter()`（宽屏 32 / 窄屏 24）；间距全部换成 Spacing 刻度；页脚提示去掉 70% 透明度 |
| `MainActivity.kt` | `statusBarColor`/`navigationBarColor` 与应用内深浅色同步（原先只同步图标明暗） |
| `values-night/themes.xml` | 窗口底色同步到 `#0F100E`，避免启动瞬间闪一下旧底色 |

### 实测（改后 vs 改前）

| 指标 | 改前 | 改后 |
| --- | --- | --- |
| 卡片 / 背景 | 1.07:1 | 1.23:1 |
| 卡片描边 / 背景 | 1.66:1 | **3.08:1**（AA 达标） |
| 学科色（深色卡片上） | 数学 2.07 · 化学 2.21 · 语文 2.43 · 生物 3.01 · 英语 3.15 · 地理 3.31 · 通用 2.86 | **4.29 / 4.44 / 4.58 / 5.29 / 5.46 / 5.62 / 5.28** |
| 未置顶星标 | 55% 透明度，2.1–3.3:1 | 100% `outline`，3.08–3.2:1 |
| 页头高度 | 182dp（含状态栏） | **88dp**（状态栏 24 + 顶栏 64） |
| 搜索框宽度 | 1024dp | 300dp |
| 首屏完整可见卡片 | 9 / 11 | 10 / 11（「公式大全」仍在折下，等第 2 批改栅格） |
| 状态栏（深色模式） | 浅色底 + 浅色图标 | 深色底 + 浅色图标 |

### 验证

- `:app:assembleDebug`、`:app:assembleRelease`（含 R8 + `lintVitalRelease`）均通过；
- 模拟器（1080×1920 @280dpi，横屏 1097×617dp）深色/浅色各跑一遍主页与设置页，古诗词页无回归；
- 深色切换回浅色再切回深色，状态栏跟随正常。

### 仍未做（第 2 / 3 批）

三列栅格与卡片信息量、公告内联、示意图索引多列、反馈页签移出顶栏、CJK 字号行高（§4.2）、古诗词正文限宽、函数编辑器画布内边距。

---

## 9. 第二批实施记录（2026-12-06）

公告按用户要求继续保持浮窗，**不做内联**。

### 改动

| 文件 | 内容 |
| --- | --- |
| `HomeScreen.kt` | 学科由「三列竖排」改成「两列学科块」：每块 = 学科标题 + 一行卡片（块内最多两张并排，单工具时那张卡占满块宽）；块高恒定为 24+8+72=104dp；行距 24dp。`subjectColumns` 宽屏 2 / 窄屏（<900dp）1；卡片宽度按块宽推导（246dp @1097dp），置顶与最近使用卡片同步这个宽度 |
| `HomeScreen.kt` | 新增 `PinHintBlock`：没有置顶工具时，它**作为网格里的第 8 格**出现（7 学科 + 1 提示），不额外占高度；搜索时不显示 |
| `HomeScreen.kt` | 页脚那条「点星标置顶」提示删除，改为上面这个提示格（原来要滚到底才看得到） |
| `Components.kt` | `ToolCard` 改 72dp 双行：标题 + 一句 `summary`（原先 summary 从未显示）；`SectionHeader` 去掉左侧 3dp 色条（只留图标染色），标题加 `heading()` 语义 |

### 结果

- 1097×617dp 下：7 个学科、11 个工具、1 个提示格排成 4 行 × 2 列，块高一致，**没有空列、没有参差**；
- 内容总高约 622dp（视口 617dp），最后一行的卡片底边只差几像素，滚动一次即可看全；
- 有置顶时提示格自动让位给「我的常用」，网格从 8 格回到 7 格。

### 已知遗留

- 生物与地理两块相邻后，两张卡都叫「交互示意图」更显突兀（§4.4 建议改成"细胞分裂""地球运动"，属文案决策，未改）；
- 通用行两张卡仍在屏幕最下沿，需要轻微滚动。

### 追加调整（同日，按反馈）

- 深色卡片再压一档：`#24251F` → `#1A1B17`（与背景 1.23:1 → **1.10:1**），层次交给 1dp 描边（vs 背景 3.81:1）——卡片不再"跳出来"；
- 卡片描述由整句摘要改为**摘要首段的小标签**（`必背篇目` / `英汉释义` / `多曲线`…，取 `·` 之前、最多 8 字），不会再被卡片宽度截成半句；卡片高 72 → 68dp。

---

## 10. 第三批实施记录（2026-12-06）

公告浮窗仍保持原样。

| 界面 | 改动 |
| --- | --- |
| 示意图索引 | `Column + verticalScroll + forEach` 改成 `LazyVerticalGrid(GridCells.Adaptive(340.dp))`；搜索框、空态、页脚作为整行 item（`GridItemSpan(maxLineSpan)`）。1097dp 下两列，窗口变窄自动一列；卡片摘要 2 行不再被压成一行 |
| 意见反馈 | 两个 `FilterChip` 与刷新从 `TopAppBar` 移到内容区顶部一行；刷新改成图标按钮，且只在「我的」页签出现（写反馈时本来就刷新不到东西）。顶栏只留标题与返回 |
| 古诗词 | 正文 `widthIn(max = 680.dp)` 在右栏居中；1097dp 下每行从约 38 字回到 24 字左右 |
| 函数编辑器 | 宽屏与窄屏两套布局的画布都加 12dp 内边距，最外侧 x 轴刻度不再被屏幕边缘裁掉半截 |
| 元素周期表 | 格子最小尺寸 40×46 → **48×48dp**；不够大时靠已有的横向/纵向滚动兜底 |

验证：`:app:assembleDebug` 通过；模拟器上实测示意图索引 2×2 网格对齐正常、反馈页签在内容区且刷新只在「我的」出现、诗词正文限宽居中。反馈页在模拟器里显示"网络异常"是因为本地 dev API 没起，不是本次改动。

---

## 11. 第四批实施记录（2026-12-06）

公告浮窗继续保留原交互（右下角浮窗 +「知道了 / 不再提示」），未做自动消失或内联化。

| 文件 | 改动 |
| --- | --- |
| `Theme.kt` | `Typography.cjkAdjusted()` 正式接入 `SubjectToolboxTheme`：正文行高约 1.5×、中文标题/正文字距归零、小字字距 0.2sp；字号缩放仍叠加在修订后的基线上 |
| `HomeScreen.kt` | 搜索无匹配时补 `EmptyState`（带关键词、清空搜索动作），不再只剩一片空白；公告浮窗代码未动 |
| `PoetryScreen.kt` | 目录选中项加 3dp 左侧色条（深色下自动提亮），不再只靠 10% 底色；书单与正文页边距改用 `Spacing` |
| `FeedbackScreen.kt` | 提交结果 / 错误提示加 `LiveRegionMode.Polite`，读屏能播报；内容区边距改用 `Spacing` |
| `Components.kt` | `ZoomStepper` 按钮由 36dp 提到 48dp，满足触控目标尺寸；所有内嵌 WebView 工具同步生效 |
| `PeriodicTable.kt` / `PeriodicTableScreen.kt` | 图例改为可筛选 chip：12dp 色块 + `bodySmall` 文字；点一次高亮该类别、其余格子淡化，再点一次取消，旋屏保留状态 |

### 电子教材进度条：按用户决定不做

官网「在线阅读」入口实际是 `book.swf`（Adobe Flex/Flash），阅读时的底部翻页 / 页码工具条属于 Flash 播放器；Android WebView 自 4.4 起不再支持 Flash，客户端里无法直接恢复官网原工具条。按用户要求本批**不再尝试恢复进度条**，保留现有的页面加载进度条（`LinearProgressIndicator`），电子教材页本批只通过全局 `ZoomStepper` 把缩放按钮加大到 48dp。

### 待人工验证

中文长段落行距、搜索空态、诗词目录选中色条、反馈提交提示读屏、缩放按钮触控区、周期表图例筛选与旋屏状态。公告浮窗的手动关闭行为需确认未受影响。




---

## 12. 第五批实施记录（2026-12-12）

公告浮窗仍按用户要求保留手动关闭（右下角浮窗 +「知道了 / 不再提示」），本批未改动。

| 文件 | 改动 |
| --- | --- |
| `core/model/Model.kt` | `ToolIcon` 增加 `CALENDAR`；`core/designsystem` 补 `ic_tool_timetable.xml`（Lucide `calendar-days`）与映射 |
| `core/model/Timetable.kt`（新） | 课程表模型：`SchedulePeriod`（课程段 / 课间段、时间范围、适用星期）、`TimetableSheet`（某个班的课程格）、`TimetableSnapshot`（时间 + 全部班级 + 课程目录），`clockText` / `weekdayLabelOf` 等格式化工具 |
| `core/model/Cloud.kt` | `CloudControl.loadTimetable(force)`：一次取回本班与全部班级课表 |
| `core/data/cloud/CloudControlImpl.kt` | 实现 `loadTimetable`：15 秒内复用、断网或失败退回上次成功的数据；`TimetableJson.kt`（新）负责解析 |
| `feature/timetable`（新模块） | 「课程表」工具：顶部摘要卡（正在上什么课、还剩几分钟）、班级 chip（本班高亮 + 其他班级；课表只按班级存，没有全局课表）、星期条（今天带圆点、可「回到今天」）、按时间段逐行列出课程；**当前这节课整行高亮**并标「现在」；未归班的设备提示「还没有班级课表」 |
| `app/ToolRegistrations.kt` | 注册 `TimetableToolProvider`（`other.timetable`，通用学科） |

### 界面要点

- 一行 = 一个作息段：左边「节次 + 08:00–08:45」，右边课程名（带课程色带）；课间段是一条细行，不占课程格。
- 当前时段：摘要卡换主色底并标「正在上课」，对应行加 1.5dp 主色描边 + 「现在」徽标 + 「还剩 N 分钟」；跨节时按服务端时间 + 本地流逝自动推进，不需要重新请求。
- 换班级 / 换星期时列表回到顶部；断网时用上次同步的课表并给出可重试的提示。

验证：`:app:assembleDebug` 通过并装到 `emulator-5554`；本班（高一 1 班）显示 `晚自习 20:00–21:30 数学`，切到「高二 2 班」显示英语；周一显示第 1 节数学 / 第 2 节英语，与后台填的格子一致。

---

## 13. 第六批实施记录（2026-12-12）· 反馈「补充说明」

反馈详情从「一段文字 + 回复列表」改成**对话**，并补上学生侧的追问入口。规则按用户要求：
**管理员公开回复后学生才可以补充说明**，补充完这一轮就收口，等下次回复才能继续。

| 文件 | 改动 |
| --- | --- |
| `core/model/Cloud.kt` | `FeedbackThread.canSupplement`（服务端判轮次，客户端只读）；`CloudControl.supplementFeedback(id, body)` |
| `core/data/cloud/CloudControlImpl.kt` | 实现补充说明：POST `/v1/feedback/:id/replies`，把服务端的中文提示原样带回；成功后强制刷新列表；刷新失败时本地补一条消息，避免「其实已提交成功」被当成失败再发一遍；顺带把 thread 解析抽成 `parseFeedbackThread` / `parseFeedbackMessages` |
| `feature/settings/FeedbackScreen.kt` | 对话式反馈卡：收起时标题 + 原始描述（3 行）+ 最后一条消息预览 + 「管理员已回复，可补充说明」小标；展开后是完整聊天气泡（管理员在左带首字头像、自己在右，补充说明带「补充说明」小标）、系统旁白居中成胶囊；末尾是补充说明输入框，没轮到时换成「为什么现在不能发」的锁定提示 |
| `feature/settings/FeedbackScreen.kt` | 首次进入自动展开「最值得处理」的一条（优先可补充的）；发送成功后顶部显示「补充说明已提交；管理员回复后会再提醒你」 |
| `SubjectToolbox/settings` 依赖 | 未新增依赖，全部用 Compose 基础组件（`BasicTextField` + `FilledIconButton`） |

### 界面要点

- 一张卡 = 一段对话：`#编号 + 状态 + 时间` → 标题 → 类型 → 原始描述（浅底块，收起 3 行）→ 气泡 → 底部「N 条对话 / 补充说明状态 + 展开/收起」。
- 可补充时：卡片描边用主色 35%、底部小标「管理员已回复，可补充说明」、展开后输入框外框浅底 + 圆形发送键 + `0/2000` 计数；发出后本轮结束，锁定提示改为「已补充，等管理员下次回复」。
- 没到时：输入框位置换成锁定条，按情况显示「管理员回复后可以补充说明」「已补充，等管理员下次回复」「这条反馈已合并到 #xxx」三种文案。
- 系统消息（状态流转）居中成小胶囊；原始描述不再在对话里重复出现。
- 被合并的反馈沿用目标反馈的轮次，进度与公开回复仍以目标为准。

### 验证

- `:app:assembleDebug` 通过，装到 `emulator-5554`；实测：管理员回复后展开出现输入框 → 输入并发送 → 服务端 3 条消息、状态回到「已补充，等管理员下次回复」→ 管理员再回复 → 刷新后输入框重新出现。
- 截图：`.temp/feedback-collapsed.png`（收起）、`.temp/feedback-conversation.png`（完整对话）、`.temp/feedback-composer.png`（可补充输入框）。

---

## 14. 第七批实施记录（2026-12-13）· 作图连线与「由点定函数」

作图页签从「只能描点、只能读数」升级成能构造：可以把点连成线段 / 折线，也可以让曲线反过来由点决定。

| 文件 | 改动 |
| --- | --- |
| `feature/math-function/.../PointLink.kt`（新） | 由点定函数的全部纯逻辑：`LinkKind`（LINE 2 点 / PARABOLA 3 点）、`solveLineThrough`、`solveParabolaThrough`（Cramer + 范德蒙德行列式判退化）、`polynomialExpression`（系数 → 能被自家解析器读回的表达式）、`FnLink` 编解码、`resolveLinkedCurve` / `resolveLinkedFunctions`、**两趟解析** `resolvePointState` |
| `feature/math-function/.../PlotSegments.kt`（新） | 连线模型与解析：`GraphSegment`（只存端点 id）、`ResolvedSegment`、`resolveSegments`、`SegmentListSaver`、`pruneSegments`；上限 16 条 / 每条 12 个顶点 |
| `feature/math-function/.../PlotPoints.kt` | `PointTool` 增加 `SEGMENT` |
| `feature/math-function/.../MathModel.kt` | `PlotFn.link: FnLink?`、`LegendItem.linkNote`；`FnListSaver` 扩到 8 段，老快照 7 段时 `link = null` |
| `feature/math-function/.../MathPersistence.kt` | `MathSavedState.segments`、`KEY_SEGMENTS`；恢复时用 `pruneSegments` 清掉端点已不存在的连线 |
| `feature/math-function/.../MathScreen.kt` | 新增 `segments` / `selectedSegmentId` / `linkingIds` 状态；把原来的 `resolvedPoints` 换成 `pointScene`（`resolvePointState`），派生 `liveFunctions` 与 `resolvedPoints`；`legend` / `activeCurves` / 采样 / 吸附 / 精确取点全部改用 `liveFunctions`；连线与跟随函数的一整套操作函数；`deletePoint` 连带修剪连线并解绑跟随函数（定格当下表达式）；函数列表改用 `liveFunctions` 显示实时表达式 |
| `feature/math-function/.../PointPanel.kt` | 工具行第四个「连线」；连线中的提示条（已选 N 点 + 撤销 + 结束）；「连线段」区块；「由点定函数」区块（直线 / 抛物线、按勾选顺序标序号、生成、清空、已有跟随关系可解除） |
| `feature/math-function/src/test/.../PointLinkTest.kt`（新，14 条） | 直线 / 抛物线求解、退化说明、表达式生成与回读、拖点重算、删点说明、跟随关系存取、两趟解析 |
| `feature/math-function/src/test/.../PlotSegmentTest.kt`（新，8 条） | 端点解析、缺失端点、隐藏端点、`pruneSegments`、Saver 往返 |

### 界面要点

- 连线：点已有点按顺序接上去，正在连的那段画成同色虚线并在端点上套空心圈；点同一个点或点空白处收工；不足两个点不留痕也不报错（学生点了又反悔是常态）。
- 连线列表一条一行：`A—B`、`A—B—C` + 「N 个端点」，选中加粗到 1.7 倍。
- 由点定函数：勾选的点按顺序标 `1·A`、`2·B`、`3·C`，系数顺序与勾选顺序一致；生成后函数列表带「直线 / 抛物线」小标签。
- 跟随型函数的编辑面板换成**只读卡片**：露出当前表达式、「过 A、B」、「看这些点」、「解除跟随，改为手动编辑」；不给输入框和键盘——表达式是算出来的，给键盘只会误导。
- 画不出来的情形如实说明而不是画假曲线：两点 x 相同 → 「两点的 x 相同，连成的是竖直线」；三点几乎共线 → 「三点几乎在一条直线上，退化成直线」；点被删 → 「已被删除」。

### 验证

- `:feature:math-function:testDebugUnitTest` 166 条全绿（其中 `PointLinkTest` 14、`PlotSegmentTest` 8）；`:core:model:test` 全绿。
- `:app:assembleDebug` 通过，装到 MuMu #2（`127.0.0.1:16448`，900×1600 @240dpi）。
- 实测链路：
  - 两点连线 → 画布出现 A—B；三点 → `A—B—C` 折线并自动选中。
  - 两点生成直线：f2 = `0.027873*x+0.538325`；把 B 拖到别处后表达式重算、曲线跟着动。
  - 三点生成抛物线：f3 = `0.165373*x^2-0.172412*x-6.399975`；拖 C 后 f4 = `-0.92584*x^2+1.149167*x+39.382444`，回代三点分别得 0.749 / 0.374 / 2.164，与 `A(7.11,0.74)`、`B(-5.90,0.37)`、`C(-5.75,2.15)` 一致。
  - 删除 C 点：f4 定格在拖点后的新值（`0.165372*x^2-0.172411*x-6.399954`），并提示「已删除该点，f4 不再跟着点动，保留为普通函数」。
  - 解除跟随：f2 的「直线」标签消失、输入框与键盘恢复可编辑，表达式定格在当时的值。
  - 退出重进：曲线、两条连线（含折线）全部恢复；删掉折线中间的 B 后自动修剪为 A—C，只剩一个端点的线段一并去掉。

### 本次踩到的坑

- 抛物线 Cramer 的 `det` 必须取 `(x1−x2)(x1−x3)(x2−x3)`：换成 `(x2−x1)(x3−x1)(x3−x2)` 会让 a、b、c 全部反号，曲线开口反了（单测直接抓到 `expected:<1.0> but was:<-1.0>`）。
- `polynomialExpression` 在系数为 ±1 且带 x 时不能补 `*`，否则拼出以 `*` 开头的 `*x^2`，解析器读不回来。
- 函数列表一开始用的是 `functions`（模型里的旧表达式），拖点后列表与画布图例对不上；改成 `liveFunctions` 后一致。
- 删点解绑时若直接 `fn.copy(link = null)`，曲线会在删点瞬间跳回上一次拖点之前的表达式；必须用 `liveFunctions` 里的当下值定格。

### 14.1 后续调整（同日）

- **面板按工具收窄**：`精确取点` 只在「描点」工具下出现（它是描点的精确版），`由点定函数` 只在「连线」工具下出现（它和连线是同一件事的两种用法）。其他工具下整块不渲染，后面内容顺次上移，原位置不留提示文字。
- **连线进函数列表**：曲线行之后追加「线」行，格式与曲线行对齐（空心圆 / `线` / 端点串联 `A—B` / 定义域 / `点 A·B` / 删除）。
  - 显示的「定义域」是连线在 x 轴上的**投影区间**（`PlotSegments.SegmentSpan`），写成与曲线一致的 `{a,b}`；竖直折线写成 `{a}`。折线连续经过区间里每个 x，所以这个包络确实就是它的定义域，比拆成分段函数更好理解。
  - 计数分开报：`2/6 + 1 条线`，连线不占 6 条曲线的额度。
  - 端点不足或不可见时在行内给警告图标，不显示空的定义域。
  - 点「线」行会切到作图页签、选中这条线并切到连线工具（连线只能在画布上改）。
- 新增单测 5 条（`PlotSegmentTest`）：投影区间、顺序无关、竖直退化、端点不足、数字去零。math 模块 171 条全绿。
