package cn.stb.app

import cn.stb.core.model.ManagedToolIds
import cn.stb.core.model.Subject
import cn.stb.core.model.SubjectIcon
import cn.stb.core.model.SubjectId
import cn.stb.core.model.ToolId
import cn.stb.core.model.ToolKind
import cn.stb.core.model.ToolSpec
import cn.stb.core.registry.ToolCatalog
import cn.stb.core.registry.ToolProvider
import cn.stb.feature.biology.BiologyDiagramToolProvider
import cn.stb.feature.chemistry.ChemistryToolProvider
import cn.stb.feature.dictionary.DictionaryToolProvider
import cn.stb.feature.formula.FormulaToolProvider
import cn.stb.feature.geography.GeographyDiagramToolProvider
import cn.stb.feature.grammar.GrammarToolProvider
import cn.stb.feature.jiangshan.JiangshanToolProvider
import cn.stb.feature.math.MathToolProvider
import cn.stb.feature.periodic.PeriodicTableToolProvider
import cn.stb.feature.poetry.PoetryToolProvider
import cn.stb.feature.textbook.TextbookToolProvider
import cn.stb.feature.timetable.TimetableToolProvider
import cn.stb.feature.vocab.VocabToolProvider
import cn.stb.feature.zhdict.ChineseDictionaryToolProvider

/**
 * 唯一的装配点。
 *
 * 新增一个工具 = 在 tools 里加一行，其余地方（主页、显示管理、搜索、导航）一行都不用改。
 * 这就是「工具即插件」在工程上的全部含义。
 */
object ToolRegistrations {

    val subjects: List<Subject> = listOf(
        Subject(SubjectId("chinese"), "语文", "语", 0xFF9C4438, 0, SubjectIcon.BOOK_OPEN),
        Subject(SubjectId("math"), "数学", "数", 0xFF34558B, 1, SubjectIcon.CHART_SPLINE),
        Subject(SubjectId("english"), "英语", "英", 0xFF2E7D6F, 2, SubjectIcon.LANGUAGES),
        Subject(SubjectId("chemistry"), "化学", "化", 0xFF6B4A8F, 3, SubjectIcon.FLASK),
        Subject(SubjectId("biology"), "生物", "生", 0xFF2E7D32, 4, SubjectIcon.DNA),
        Subject(SubjectId("geography"), "地理", "地", 0xFF9A6B1F, 5, SubjectIcon.EARTH),
        Subject(SubjectId("history"), "历史", "史", 0xFF8A5A2B, 6, SubjectIcon.LANDMARK),
        Subject(SubjectId("other"), "通用", "通", 0xFF546E7A, 7, SubjectIcon.GRID),
    )

    val tools: List<ToolProvider> = listOf(
        PoetryToolProvider(),
        ChineseDictionaryToolProvider(),
        MathToolProvider(),
        DictionaryToolProvider(),
        GrammarToolProvider(),
        VocabToolProvider(),
        ChemistryToolProvider(),
        PeriodicTableToolProvider(),
        BiologyDiagramToolProvider(),
        GeographyDiagramToolProvider(),
        JiangshanToolProvider(),
        TextbookToolProvider(),
        FormulaToolProvider(),
        TimetableToolProvider(),
    )

    /**
     * 受后台单独管控、但不对应独立工具页的条目。
     *
     * id / kind / parentId 必须与《管控扩展-设计契约》第 1 节以及后台目录完全一致：
     * 它们不进入主页工具卡片（[ToolCatalog.allTools] 仍是 14 个主工具），
     * 只参与云端握手/上报（[ToolCatalog.everyEntry]），由对应页面按固定 id 取停用状态。
     */
    val managedEntries: List<ToolSpec> = listOf(
        ToolSpec(
            id = ManagedToolIds.biologyCellDivision,
            subjectId = SubjectId("biology"),
            title = "细胞分裂交互图",
            summary = "有丝分裂 / 减数分裂动画，染色体与 DNA 数目实时统计",
            glyph = "裂",
            keywords = listOf("生物", "细胞", "细胞分裂", "有丝分裂", "减数分裂"),
            kind = ToolKind.DIAGRAM,
            parentId = ToolId("biology.diagram"),
        ),
        ToolSpec(
            id = ManagedToolIds.geographyEarthRotation,
            subjectId = SubjectId("geography"),
            title = "地球运动交互图",
            summary = "自转与晨昏线、公转与黄赤交角，昼夜长短与正午太阳高度",
            glyph = "运",
            keywords = listOf(
                "地理", "地球", "自转", "公转", "晨昏线", "黄赤交角", "昼夜长短", "太阳直射点",
            ),
            kind = ToolKind.DIAGRAM,
            parentId = ToolId("geography.diagram"),
        ),
        /*
         * 1.2.0 新增的六张离线图当时只写在各自的 DiagramEntry 里，没有登记成 ToolSpec，
         * 于是握手清单里没有它们：后台既看不到、也管不了。这里逐条补上，
         * id 与后台 `server/catalog.ts`、客户端 `DiagramEntry.managedId` 三处必须一字不差。
         */
        ToolSpec(
            id = ToolId(ManagedToolIds.BIOLOGY_CELL_3D),
            subjectId = SubjectId("biology"),
            title = "细胞三维结构",
            summary = "三维剖视动物细胞、植物细胞与细菌，逐层拆解细胞器",
            glyph = "胞",
            keywords = listOf("生物", "细胞", "细胞结构", "细胞器", "三维"),
            kind = ToolKind.DIAGRAM,
            parentId = ToolId("biology.diagram"),
        ),
        ToolSpec(
            id = ToolId(ManagedToolIds.BIOLOGY_ATP),
            subjectId = SubjectId("biology"),
            title = "细胞的能量货币",
            summary = "光合作用与细胞呼吸中的物质与能量转化",
            glyph = "能",
            keywords = listOf("生物", "ATP", "能量", "光合作用", "细胞呼吸"),
            kind = ToolKind.DIAGRAM,
            parentId = ToolId("biology.diagram"),
        ),
        ToolSpec(
            id = ToolId(ManagedToolIds.BIOLOGY_DNA),
            subjectId = SubjectId("biology"),
            title = "DNA 与基因表达",
            summary = "双螺旋结构、半保留复制、转录与翻译",
            glyph = "链",
            keywords = listOf("生物", "DNA", "基因", "复制", "转录", "翻译"),
            kind = ToolKind.DIAGRAM,
            parentId = ToolId("biology.diagram"),
        ),
        ToolSpec(
            id = ToolId(ManagedToolIds.GEOGRAPHY_CONTOUR),
            subjectId = SubjectId("geography"),
            title = "等高线地形",
            summary = "二维等高线与三维山体联动，剖面、水位与部位判读",
            glyph = "山",
            keywords = listOf("地理", "等高线", "地形", "剖面", "山脊", "山谷"),
            kind = ToolKind.DIAGRAM,
            parentId = ToolId("geography.diagram"),
        ),
        ToolSpec(
            id = ToolId(ManagedToolIds.GEOGRAPHY_RIVER),
            subjectId = SubjectId("geography"),
            title = "流水地貌与水循环",
            summary = "水循环各环节，河流上中下游的侵蚀与堆积地貌",
            glyph = "流",
            keywords = listOf("地理", "流水", "水循环", "河流", "侵蚀", "三角洲"),
            kind = ToolKind.DIAGRAM,
            parentId = ToolId("geography.diagram"),
        ),
        ToolSpec(
            id = ToolId(ManagedToolIds.GEOGRAPHY_ATMOS),
            subjectId = SubjectId("geography"),
            title = "大气环流与季风",
            summary = "三圈环流、气压带风带季节移动与东亚南亚季风",
            glyph = "环",
            keywords = listOf("地理", "大气环流", "季风", "气压带", "风带"),
            kind = ToolKind.DIAGRAM,
            parentId = ToolId("geography.diagram"),
        ),
        /*
         * 1.4.0 新增的四张图同样要在握手清单里出现，否则后台看不到、也管不了；
         * id 就是 DiagramEntry.managedId，三端逐字一致。
         */
        ToolSpec(
            id = ToolId(ManagedToolIds.BIOLOGY_STEM),
            subjectId = SubjectId("biology"),
            title = "细胞的分化",
            summary = "分子杂交、植物组织培养、体细胞核移植与干细胞命运",
            glyph = "分",
            keywords = listOf("生物", "细胞分化", "全能性", "干细胞", "iPS", "组织培养"),
            kind = ToolKind.DIAGRAM,
            parentId = ToolId("biology.diagram"),
        ),
        ToolSpec(
            id = ToolId(ManagedToolIds.BIOLOGY_STOMACH),
            subjectId = SubjectId("biology"),
            title = "胃的结构与功能",
            summary = "胃壁分层、胃腺与胃液、蠕动排空与消化防御",
            glyph = "胃",
            keywords = listOf("生物", "胃", "胃壁", "胃腺", "胃液", "消化"),
            kind = ToolKind.DIAGRAM,
            parentId = ToolId("biology.diagram"),
        ),
        ToolSpec(
            id = ToolId(ManagedToolIds.GEOGRAPHY_DRIFT),
            subjectId = SubjectId("geography"),
            title = "海陆的变迁",
            summary = "大陆漂移、板块构造与海陆变迁的证据",
            glyph = "陆",
            keywords = listOf("地理", "海陆变迁", "大陆漂移", "板块构造", "化石"),
            kind = ToolKind.DIAGRAM,
            parentId = ToolId("geography.diagram"),
        ),
        ToolSpec(
            id = ToolId(ManagedToolIds.GEOGRAPHY_OCEAN),
            subjectId = SubjectId("geography"),
            title = "洋流",
            summary = "教材主洋流、寒暖流与季风洋流，3D / 2D 教学视图",
            glyph = "洋",
            keywords = listOf("地理", "洋流", "寒流", "暖流", "季风洋流"),
            kind = ToolKind.DIAGRAM,
            parentId = ToolId("geography.diagram"),
        ),
        ToolSpec(
            id = ManagedToolIds.feedback,
            subjectId = SubjectId("other"),
            title = "意见反馈",
            summary = "向学校反馈问题、建议与内容纠错",
            glyph = "反",
            keywords = listOf("反馈", "意见", "建议", "纠错"),
            kind = ToolKind.FEATURE,
        ),
    )
}

/** 持有注册表的具体类型，供导航层按 id 取到可渲染的 provider。 */
object AppContainer {
    lateinit var catalog: ToolCatalog
}
