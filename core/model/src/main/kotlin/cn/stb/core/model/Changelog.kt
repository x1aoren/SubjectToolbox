package cn.stb.core.model

/**
 * 更新内容的分类。UI 层直接用 [label] 画小标签，避免各页面各写一份中文映射。
 */
enum class ChangeKind(val label: String) {
    /** 新功能 */
    NEW("新增"),

    /** 既有功能增强 */
    IMPROVE("优化"),

    /** 问题修复 */
    FIX("修复"),
}

/** 一条更新说明。 */
data class ChangeItem(
    val kind: ChangeKind,
    val text: String,
)

/**
 * 一个版本的更新日志。
 *
 * [versionName] 必须与 `app/build.gradle.kts` 里的 `versionName` 一字不差，
 * 更新提示的「已从 vX 更新至 vY」与「当前版本」标记都靠字符串相等来判定。
 */
data class ReleaseNote(
    val versionName: String,
    val versionCode: Int,
    /** 发布日期，形如 "2026-11-10"。写死而不是取当前时间：内容发布后不应随构建日期漂移。 */
    val date: String,
    val headline: String,
    val changes: List<ChangeItem>,
)

/**
 * 内置更新日志。
 *
 * 这是纯数据，不读网络、不读文件：发版时在 [releases] 最前面加一条即可，
 * 「设置 → 关于 → 更新日志」页与升级提示弹窗会自动带上它。
 *
 * 版本比较按数字段解析（"1.0.1" > "1.0.0"），不引入第三方版本号库——
 * 本项目的版本号由自己控制，格式固定为「主.次.修订」。
 */
object Changelog {

    /**
     * 全部版本的更新日志，**新 → 旧**排列。
     *
     * 顺序即时间线：第一条是当前版本，最后一个是最早的公开版本。
     *
     * 每个版本内部的条目一律按「新增 → 优化 → 修复」排列，也就是 [ChangeKind] 的声明顺序；
     * 读者先看多了什么，再看改好了什么，最后才看修了什么。
     */
    val releases: List<ReleaseNote> = listOf(
        ReleaseNote(
            versionName = "1.3.0",
            versionCode = 4,
            date = "2026-12-13",
            headline = "新增背单词与课程表；公式大全补上生物与地理两科；函数编辑器能用点连线、让函数跟着点动；交互示意图在平板上全面提速。",
            changes = listOf(
                ChangeItem(
                    ChangeKind.NEW,
                    "生物新增「细胞的分化」「胃的结构与功能」，地理新增「海陆的变迁」「洋流」四张交互示意图。",
                ),
                ChangeItem(
                    ChangeKind.NEW,
                    "通用·课程表：按本班作息逐节显示今天的课，正在上的那节高亮并给出剩余时间；课表由后台按班级维护，本机只读。",
                ),
                ChangeItem(
                    ChangeKind.NEW,
                    "英语·背单词：人教版高中英语 7 册单词表（2525 个词条、36 个单元）全部内置，按册和单元自选范围，每天按设定的量背新词。",
                ),
                ChangeItem(
                    ChangeKind.NEW,
                    "跨天复习：每个词按熟悉度安排 1 / 2 / 4 / 7 天后的复习，到期的词自动出现在「复习」里；连对到最高档即算已掌握，不再出现。",
                ),
                ChangeItem(
                    ChangeKind.NEW,
                    "词典与背单词联动：词条页新增「加入背诵计划」，加进去的词优先排在最前面，答对一次就自动移出；背单词里也能一键把生词本导入待背。",
                ),
                ChangeItem(
                    ChangeKind.NEW,
                    "交互图顶栏新增「流畅 / 高清」开关，并显示实时帧率。流畅档按实测帧时把渲染分辨率在基准值的 55%~100% 之间自动调整，目标是稳住 30fps；切到高清立刻恢复页面原生画质，同一张图里即时生效。",
                ),
                ChangeItem(
                    ChangeKind.NEW,
                    "公式大全物理部分新增 21 条：补齐频率专题（频率与周期、角频率、单摆与弹簧振子频率、多普勒效应、交变电流瞬时值、交流电频率、LC 振荡电路、极限频率、光在介质中的波长），并补上加速度定义、电动势、自感电动势、德布罗意波长、氢原子能级、热机效率等常用公式。",
                ),
                ChangeItem(
                    ChangeKind.NEW,
                    "公式大全新增生物与地理两科。",
                ),
                ChangeItem(
                    ChangeKind.NEW,
                    "公式大全可以按需隐藏学科：顶栏齿轮里关掉暂时不看的学科，左侧分类和搜索都不再出现它，顶栏的条数与知识点数跟着变；设置只存在本机，随时可以再打开。",
                ),
                ChangeItem(
                    ChangeKind.NEW,
                    "意见反馈改成对话式：原始描述单独一块，管理员在左、自己在右，系统提示居中。管理员公开回复后才出现「补充说明」输入框，一轮只补充一次，发出即收口；还没放开时按情况显示「等回复 / 已补充 / 已合并」的锁定提示。",
                ),
                ChangeItem(
                    ChangeKind.NEW,
                    "函数编辑器新增「连线」工具：在作图里依次点已有点就能连起来，两个点是线段，接着点就连成折线；点同一个点或点空白处收工，点不到两个就不留痕迹。连线只记端点，拖哪个端点整条线跟着走。",
                ),
                ChangeItem(
                    ChangeKind.NEW,
                    "由点定函数：选 2 个点生成过它们的直线，选 3 个点生成过它们的抛物线。拖点时系数实时重算，曲线、表达式、交点与吸附一起跟着变，不用手改式子；两点 x 相同或三点共线时会如实说明画不出（或退化成直线），不画一条假曲线。",
                ),
                ChangeItem(
                    ChangeKind.NEW,
                    "历史·江山时序：新增离线中国历史交互地图，覆盖战国至现代 18 个朝代、200+ 幅疆域与州郡政区快照，支持时间轴播放、古今地名点地溯源、人物行迹、天下名关与舆图小试。",
                ),
                ChangeItem(
                    ChangeKind.IMPROVE,
                    "古诗文按统编版教材逐字校对：以五册正版教材的文字层为基准逐篇比对，修正 126 处异文与标点，补上琵琶行、燕歌行、归去来兮辞的序文，删去教材已删的「项脊生曰」一段。序文单独排版、不计入背诵遮挡，词分上下片、文言文按自然段留白。",
                ),
                ChangeItem(
                    ChangeKind.IMPROVE,
                    "公式大全的变量说明里出现带上下标、希腊字母或分式的符号（如 C_{n}、\\rho、v_{0}）时按公式排版，不再显示成一行原始代码；普通字母仍保持原来的文字观感。",
                ),
                ChangeItem(
                    ChangeKind.IMPROVE,
                    "公式大全左栏的展开 / 收起改成滑动加淡入淡出，箭头跟着转过去，收起后列表铺满整屏。",
                ),
                ChangeItem(
                    ChangeKind.IMPROVE,
                    "六张交互示意图在平板上改为直接渲染：跳过 bloom、暗角、颗粒与调色这一整条后处理链，同时关掉实时阴影。画面主体、动画与交互不受影响。",
                ),
                ChangeItem(
                    ChangeKind.IMPROVE,
                    "交互图会把真机上的帧率与每帧绘制次数报回后台，卡在哪一步（提交次数还是填充率）不用再靠电脑推测。",
                ),
                ChangeItem(
                    ChangeKind.IMPROVE,
                    "生物 / 地理六张交互示意图在平板上明显更流畅：渲染分辨率按平板实际尺寸收敛、阴影精度降档、省掉最贵的全屏后期处理与毛玻璃合成，静止时也不再空转。",
                ),
                ChangeItem(
                    ChangeKind.IMPROVE,
                    "回到应用立刻检查云端变化，不再干等 30–60 秒的轮询周期：后台刚停用的工具、刚发的公告，切回来几秒内就生效，不用再去设置里手动点「立即同步」。",
                ),
                ChangeItem(
                    ChangeKind.IMPROVE,
                    "升级安装后第一次启动会立刻重新上报工具清单，后台「工具清单同步」不再停在旧数量、要等 6 小时兜底同步才补齐。",
                ),
                ChangeItem(
                    ChangeKind.IMPROVE,
                    "函数编辑器支持字母连乘：2ab、πr 这类字母连写直接按相乘计算，a、b 会各自生成滑块，不用再额外按一次 ×；漏写括号的 sinx 会提示改成 sin(x)。",
                ),
                ChangeItem(
                    ChangeKind.IMPROVE,
                    "函数编辑器「精确取点」支持隐式方程：输入 x 后沿竖线找 F(x,y)=0 的解，相切处也不会漏；有多个 y 时列成候选让人挑，整列都是解（如 sin(x)=0）则提示再填一个 y。",
                ),
                ChangeItem(
                    ChangeKind.IMPROVE,
                    "由点决定的曲线在函数列表里带「直线 / 抛物线」小标签，编辑面板换成只读卡片，只露当前表达式和它依赖的几个点——这类式子本来就是算出来的，给键盘只会误导；想自己改就先点「解除跟随」，它会定格成普通函数。",
                ),
                ChangeItem(
                    ChangeKind.IMPROVE,
                    "作图面板按工具收窄。",
                ),
                ChangeItem(
                    ChangeKind.IMPROVE,
                    "作图页签里点和曲线改成联合解析：描在跟随曲线上的点能拿到拖点之后的新坐标，不会停在上一帧；删掉某个端点时，依赖它的曲线会自动解绑而不是跟着一起崩掉。",
                ),
                ChangeItem(
                    ChangeKind.FIX,
                    "修复隐式曲线上描不了点，以及增删曲线后点被记到已删除曲线上、退化成自由点的问题；吸附不再依赖已采样的点序列，慢一拍时按点击位置投影回曲线。",
                ),
                ChangeItem(
                    ChangeKind.FIX,
                    "修复「细胞的能量货币」「DNA 与基因表达」在平板上整页黑屏：根因是这两张图给场景加载的环境贴图在该类 GPU 上是坏纹理，导致每个材质的着色器校验失败、一帧都画不出来。流畅档改为不加载环境贴图，画面仍由太阳光与点光源照明。",
                ),
                ChangeItem(
                    ChangeKind.FIX,
                    "修复描边效果依赖环境光遮蔽预通道而导致的着色器报错（真机上每帧刷屏 GL 错误，最后连 WebGL 上下文一起丢失）。",
                ),
                ChangeItem(
                    ChangeKind.FIX,
                    "修复「细胞的能量货币」进入后长时间黑屏：解析阶段本来就慢，之前又被一层不透明黑底盖住且没有任何提示。现在有加载进度，异常会如实说明原因并可重试。",
                ),
                ChangeItem(
                    ChangeKind.FIX,
                    "修复进入示意图时先白闪一下再变黑的问题；切换深浅色导致交互图重新加载时也不会再黑屏。",
                ),
                ChangeItem(
                    ChangeKind.FIX,
                    "修复交互图用久了闪退：网页渲染进程被系统回收时不再直接崩掉，改为提示并可重新加载。",
                ),
                ChangeItem(
                    ChangeKind.FIX,
                    "交互图出错时不再静默黑屏：超时或脚本异常会显示提示与「重新加载」，问题同时记入匿名统计，便于定位。",
                ),
                ChangeItem(
                    ChangeKind.FIX,
                    "修复内容清单里 51 个文件的体积与校验值对不上安装包真实内容的问题，云端更新与覆盖统计不再误判。",
                ),
                ChangeItem(
                    ChangeKind.FIX,
                    "修复「显示的同步其实没同步」：设置里的同步时间以前只要上报了一批使用统计就会刷新，看起来刚同步过，实际配置一条都没拉；现在只表示真的从云端取到了配置，从未成功同步时如实显示「还没有同步过」。",
                ),
            ),
        ),
        ReleaseNote(
            versionName = "1.2.0",
            versionCode = 3,
            date = "2026-12-06",
            headline = "UI 全面优化升级！函数编辑器再次更新，向几何画板靠近。新增古代汉语词典等。",
            changes = listOf(
                ChangeItem(
                    ChangeKind.NEW,
                    "意见反馈：收到回复后，主页右上角的反馈入口亮红点；进入反馈页的「我的」页签后熄灭。",
                ),
                ChangeItem(
                    ChangeKind.NEW,
                    "内容更新：本地或云端内容版本比上次看过的高时，设置 → 关于的「内容日志」入口亮红点，打开日志页后熄灭。",
                ),
                ChangeItem(
                    ChangeKind.NEW,
                    "化学·方程式：配平器支持离子方程式与氧化还原半反应，除原子守恒外还校验电荷守恒。",
                ),
                ChangeItem(
                    ChangeKind.NEW,
                    "化学·方程式新增化学键盘。",
                ),
                ChangeItem(
                    ChangeKind.NEW,
                    "化学·元素周期表与方程式联动：点元素进入元素档案，补充常见化合价、电负性、原子半径、第一电离能与化学性质；下方直接列出含该元素的常见方程式，可一键跳到方程式库并按元素筛选。",
                ),
                ChangeItem(
                    ChangeKind.NEW,
                    "交互示意图支持后台推送。",
                ),
                ChangeItem(
                    ChangeKind.NEW,
                    "新增内容版本更新日志：设置 → 关于 显示当前内容版本。",
                ),
                ChangeItem(
                    ChangeKind.NEW,
                    "公式大全支持按知识点查找：数学、物理、化学按「板块 → 知识点」两级浏览；公式卡片上的知识点标签可以直接点进去看同类公式。",
                ),
                ChangeItem(
                    ChangeKind.NEW,
                    "公式大全补充 12 条圆锥曲线二级结论，覆盖弦长、中点弦与焦点三角形等常考结论。",
                ),
                ChangeItem(
                    ChangeKind.NEW,
                    "函数编辑器右上角新增「绘图设置」：网格与交点坐标可以分别开关。",
                ),
                ChangeItem(
                    ChangeKind.NEW,
                    "函数编辑器会标出同一坐标系里两条曲线的交点坐标，最多 16 个；不想要可以在绘图设置里关掉。",
                ),
                ChangeItem(
                    ChangeKind.NEW,
                    "函数编辑器新增「作图」页签：点一下图像就能标点，靠近交点、曲线、坐标轴或网格刻度会自动吸附；另有交点工具（点两条曲线的交叉处直接标出交点）和精确取点（输入 x 精确落点）；曲线上的点带滑块与演示按钮，动点可以在曲线上来回移动。",
                ),
                ChangeItem(
                    ChangeKind.NEW,
                    "生物·交互示意图新增细胞三维结构、细胞的能量货币（ATP）与 DNA 和基因表达三张离线图：细胞可逐层拆解细胞器，ATP 页演示光合作用与细胞呼吸，DNA 页演示双螺旋、复制、转录与翻译。",
                ),
                ChangeItem(
                    ChangeKind.NEW,
                    "地理·交互示意图新增大气环流与季风、等高线地形、流水地貌与水循环三张离线图。",
                ),
                ChangeItem(
                    ChangeKind.IMPROVE,
                    "函数编辑器：曲线上的依附点在函数列表里标出，点一下直接跳到作图页签并选中，曲线和点不再各管各的。",
                ),
                ChangeItem(
                    ChangeKind.IMPROVE,
                    "化学·方程式从 508 条扩到 536 条：补充实验室制法（亚硫酸钠制二氧化硫、电石制乙炔、漂白粉制氯气）、海水提镁、火法炼铜、电解硫酸铜、海带提碘、泡沫灭火器等高中教材反应，多数条目带说明。",
                ),
                ChangeItem(
                    ChangeKind.IMPROVE,
                    "函数编辑器支持更大的缩放：可视宽度上限从 5000 放宽到 50000，缩到很小时横向刻度会自动收格，范围文字也不再拖一串小数。",
                ),
                ChangeItem(
                    ChangeKind.IMPROVE,
                    "地理·交互示意图：地球自转图升级为地球运动交互图，自转与晨昏线、公转与黄赤交角、太阳直射点移动、昼夜长短与正午太阳高度分 9 个章节讲解，带日期 / 纬度 / 时间滑块与随堂检测。",
                ),
                ChangeItem(
                    ChangeKind.IMPROVE,
                    "交互示意图（生物 / 地理）的缩放改由顶栏控制：50%–300%，每次 20%，百分比与页面实际大小一致。",
                ),
                ChangeItem(
                    ChangeKind.IMPROVE,
                    "公式大全的搜索框与学科切换合起来收窄了一档，顶部常驻高度从 110dp 降到 74dp。",
                ),
                ChangeItem(
                    ChangeKind.IMPROVE,
                    "释义检索只匹配义项主干，例句里出现该词不再算命中（搜「苹果」不会再冒出「咬」「个」「蔫」这类字条）；释义反查改用词库自带的二元组索引，结果单独成组、默认收起，不再和词条命中混在一起。",
                ),
                ChangeItem(
                    ChangeKind.FIX,
                    "化学·配平器：复制一大段文字粘贴进输入框会闪退（超长文本撑爆输入框排版与页面保存状态）；现在超过 300 字自动截断，正常写式子不受影响。",
                ),
                ChangeItem(
                    ChangeKind.FIX,
                    "函数编辑器：给函数设过定义域后拖动图像，曲线会跑到绘图区外、盖到编辑面板上（平板分屏等其它窗口尺寸下同样出现）。现在只在视野与定义域重叠的那一段采样，绘图区也会裁剪，曲线不会再画到框外。",
                ),
                ChangeItem(
                    ChangeKind.FIX,
                    "函数编辑器：曲线按屏幕像素密度采样、整条曲线一次成路径绘制，锯齿和线条过密（如 sin(x*y)）时的卡顿明显改善；极端情况下也不会整片画不出来。",
                ),
                ChangeItem(
                    ChangeKind.FIX,
                    "化学·方程式检索：输入产物后多敲一个空格就一条都搜不到（整串拿去比对文本）。现在按空格、加号、逗号拆成关键词逐个匹配，几个关键词都出现才算命中，H₂O 这类下标写法也认。",
                ),
            ),
        ),
        ReleaseNote(
            versionName = "1.1.0",
            versionCode = 2,
            date = "2026-11-20",
            headline = "函数编辑器大更新，新增汉语词典与英语语法",
            changes = listOf(
                ChangeItem(
                    ChangeKind.NEW,
                    "增加远程遥测等云端功能。",
                ),
                ChangeItem(
                    ChangeKind.NEW,
                    "语文·汉语词典：收录《现代汉语词典》第 7 版 70,113 条词条，支持汉字、词语、拼音与释义检索；繁体和异体写法会自动跳到对应词条。",
                ),
                ChangeItem(
                    ChangeKind.NEW,
                    "汉语词条页展示拼音、繁体、异体和分段释义，义项序号与词性单独标色；本地生词本可收藏常查词条，词库升级时自动保留。",
                ),
                ChangeItem(
                    ChangeKind.NEW,
                    "英语·语法：薄冰大学英语语法 49 篇专题，按 24 类目录排列；标题、表格和例句全部原生 Compose 排版，不套网页，支持全文检索并高亮命中。",
                ),
                ChangeItem(
                    ChangeKind.NEW,
                    "「更新日志」页与版本升级提示上线：每个版本只提示一次，设置 → 关于可随时回看。",
                ),
                ChangeItem(
                    ChangeKind.NEW,
                    "函数定义域：表达式后面直接写 {0,10} 就能限定（一侧留空表示无界），也能用「定义域」对话框设置；输入框右端、函数列表和图例都会带上这个标记。",
                ),
                ChangeItem(
                    ChangeKind.NEW,
                    "字号新增 0.85×「较小」档，和标准、较大、特大同一行切换。",
                ),
                ChangeItem(
                    ChangeKind.NEW,
                    "双击表达式输入框可以唤起系统键盘：方便粘贴内容、输入键位上没有的符号；点一下空白处就退出。",
                ),
                ChangeItem(
                    ChangeKind.IMPROVE,
                    "化学·方程式从 165 条扩到 508 条：按碱金属、常见金属、卤族、氮族、碳族、氧族与有机反应补齐，逐条校验原子守恒。",
                ),
                ChangeItem(
                    ChangeKind.IMPROVE,
                    "方程式卡片的反应条件移到箭头（等号、可逆号）上方，化学式与箭头按基线对齐；搜索框和类型筛选条收窄，一屏能多放几条方程式。",
                ),
                ChangeItem(
                    ChangeKind.IMPROVE,
                    "主页工具卡片只保留工具名，去掉下方的小字描述，卡片高度更紧凑，三栏学科区不再因为描述行数不同而高低不齐。",
                ),
                ChangeItem(
                    ChangeKind.IMPROVE,
                    "主页「我的常用」首次启动不再预置古诗词、汉语词典与词典，改为空白，由用户自己点星标添加。",
                ),
                ChangeItem(
                    ChangeKind.IMPROVE,
                    "函数编辑器整体翻新：显式 / 隐式手动切换、参数滑块可增删并单独设范围与步进、开方所见即所得、2x 这类隐式乘号直接认。",
                ),
                ChangeItem(
                    ChangeKind.IMPROVE,
                    "光标落在上标还是根号里一眼可辨：所在区域整块高亮换色，拖动时手柄旁浮出「基线 / 上标 / 根号内」；点图像区或面板空白处即可收起光标，系统的选词放大镜和工具条也不再打扰。",
                ),
                ChangeItem(
                    ChangeKind.IMPROVE,
                    "学科分区标题、工具卡片和显隐管理里的单字徽章换成 Lucide 图标，共 15 枚，随字号一起缩放。",
                ),
                ChangeItem(
                    ChangeKind.IMPROVE,
                    "公式大全从 116 条扩充到 281 条（数学 143 · 物理 99 · 化学 39），高中部分按教材章节补齐，每条都带变量说明、适用条件和备注。",
                ),
                ChangeItem(
                    ChangeKind.FIX,
                    "修复切换曲线后光标拖不动、点一下输入框还会把上一条曲线的表达式覆盖掉的问题。",
                ),
                ChangeItem(
                    ChangeKind.FIX,
                    "修复两条曲线偶尔共用同一个编号、改一条两条一起变；报错栏固定占位，键盘不再被顶来顶去。",
                ),
                ChangeItem(
                    ChangeKind.FIX,
                    "修复英语词典只输入一个汉字查不到内容的问题（如「水」）；列表也不再卡在 60 条，生词本全量展示，搜索结果可以「加载更多」。",
                ),
            ),
        ),
        ReleaseNote(
            versionName = "1.0.0",
            versionCode = 1,
            date = "2026-11-08",
            headline = "首个正式版本",
            changes = listOf(
                ChangeItem(
                    ChangeKind.NEW,
                    "语文·古诗词：61 篇新课标必背篇目，按册选择，带注释、赏析与背诵模式。",
                ),
                ChangeItem(
                    ChangeKind.NEW,
                    "数学·函数编辑器：最多 6 条曲线同坐标系，圆/椭圆等隐式方程，缩放平移与共享参数滑块。",
                ),
                ChangeItem(
                    ChangeKind.NEW,
                    "英语·词典：ECDICT 77 万词条离线查询，音标、考试标签、词形变化与本地生词本。",
                ),
                ChangeItem(
                    ChangeKind.NEW,
                    "化学·方程式：165 条方程式检索、化学式下标排版与自动配平，另有 118 元素周期表。",
                ),
                ChangeItem(
                    ChangeKind.NEW,
                    "生物 / 地理·交互示意图：细胞分裂与地球自转两组可交互的示意图，索引页可搜索。",
                ),
                ChangeItem(
                    ChangeKind.NEW,
                    "通用·公式大全：116 条数理化公式，KaTeX 排版与符号搜索；电子教材内嵌人教社官网。",
                ),
                ChangeItem(
                    ChangeKind.NEW,
                    "个性化：深浅色、字号、工具置顶、学科与工具显隐管理、最近使用，全部配置只存本机。",
                ),
            ),
        ),
    )

    /** 当前内置的最新版本条目（[releases] 的第一条）。 */
    fun current(): ReleaseNote = releases.first()

    /** 当前内置的最新版本名，如 "1.1.0"。 */
    fun currentVersionName(): String = releases.first().versionName

    /**
     * 找出比 [versionName] 旧的最近一个发布版本。
     *
     * 没有「上次看到的版本」记录时（首次安装、或从很旧的版本直接覆盖上来），
     * 升级提示需要一个合理的旧版本号来拼标题，这里取最近的一个历史版本。
     * 找不到（比最老版本还旧、或版本名无法解析）返回 null。
     */
    fun previousVersionName(versionName: String): String? {
        if (parseVersionSegments(versionName) == null) return null
        return releases.firstOrNull { release ->
            val comparison = compareVersionNames(release.versionName, versionName)
            comparison != null && comparison < 0
        }?.versionName
    }

    /**
     * 按数字段比较两个版本名，返回 left 相对 right 的方向。
     *
     * 规则：
     * - 允许前导 `v` / `V` 与首尾空白；
     * - 按 `.` 分段后逐段转 Int 比较，缺的段按 0 补齐（因此 "1.0" 与 "1.0.0" 相等）；
     * - 任一段不是非负整数（含空串）即视为无法解析，返回 `null`，由调用方决定兜底策略。
     *
     * @return 负数表示 [left] 更旧，0 表示相同，正数表示 [left] 更新；无法解析返回 null。
     */
    fun compareVersionNames(left: String, right: String): Int? {
        val leftSegments = parseVersionSegments(left) ?: return null
        val rightSegments = parseVersionSegments(right) ?: return null
        val size = maxOf(leftSegments.size, rightSegments.size)
        for (index in 0 until size) {
            // 缺段补 0：1.0 与 1.0.0 视为同一版本
            val a = leftSegments.getOrElse(index) { 0 }
            val b = rightSegments.getOrElse(index) { 0 }
            if (a != b) return a.compareTo(b)
        }
        return 0
    }

    /**
     * 找出比 [oldVersionName] 更新的所有版本，仍然按新 → 旧排列。
     *
     * 这是升级提示弹窗的内容来源：
     * - 从 "1.0.0" 升级上来 → 只返回 1.1.0 一条；
     * - 跨版本升级（如 "0.9" → "1.1.0"）→ 返回中间所有版本，不遗漏；
     * - 与当前版本相同或比当前版本还新 → 返回空列表；
     * - [oldVersionName] 无法解析（空串、脏数据）→ 兜底返回全部，宁可多提示也不吞掉更新内容。
     */
    fun releasesNewerThan(oldVersionName: String): List<ReleaseNote> {
        if (parseVersionSegments(oldVersionName) == null) return releases
        return releases.filter { release ->
            val comparison = compareVersionNames(release.versionName, oldVersionName)
            // 内置版本名理论上都可解析；万一写错也按「更新」处理，避免新版本内容被静默吞掉
            comparison == null || comparison > 0
        }
    }

    /**
     * 把版本名拆成数字段，如 "v1.0.1" → [1, 0, 1]；无法解析返回 null。
     */
    private fun parseVersionSegments(raw: String): List<Int>? {
        val text = raw.trim().removePrefix("v").removePrefix("V")
        if (text.isEmpty()) return null
        val parts = text.split('.')
        if (parts.isEmpty()) return null
        return parts.map { part ->
            part.toIntOrNull()?.takeIf { it >= 0 } ?: return null
        }
    }
}
