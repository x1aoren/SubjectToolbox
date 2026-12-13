package cn.stb.core.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 更新日志的纯 JVM 单测。
 *
 * 这里只覆盖两件事：版本比较的边界，以及「从旧版本升级上来该看到哪些条目」。
 * 两者决定升级提示弹窗弹不弹、弹什么，错了用户就会漏看或反复看到更新提示。
 */
class ChangelogTest {

    @Test
    fun `版本比较按数字段逐段进行`() {
        assertTrue(Changelog.compareVersionNames("1.0.1", "1.0.0")!! > 0)
        assertTrue(Changelog.compareVersionNames("1.0.0", "1.0.1")!! < 0)
        assertTrue(Changelog.compareVersionNames("1.0.1", "1.0.1") == 0)

        // 逐段按数字比，不能按字符串比：1.10 比 1.9 新
        assertTrue(Changelog.compareVersionNames("1.10.0", "1.9.9")!! > 0)
        assertTrue(Changelog.compareVersionNames("2", "1.99")!! > 0)
        assertTrue(Changelog.compareVersionNames("1.0.0.1", "1.0.0")!! > 0)
    }

    @Test
    fun `缺失的版本段按零补齐`() {
        assertTrue(Changelog.compareVersionNames("1.0", "1.0.0") == 0)
        assertTrue(Changelog.compareVersionNames("v1.0.0", "1.0") == 0)
        assertTrue(Changelog.compareVersionNames("1.0.1", "1.0")!! > 0)
    }

    @Test
    fun `无法解析的版本名返回 null`() {
        assertNull(Changelog.compareVersionNames("abc", "1.0.0"))
        assertNull(Changelog.compareVersionNames("1.x.0", "1.0.0"))
        assertNull(Changelog.compareVersionNames("", "1.0.0"))
        assertNull(Changelog.compareVersionNames("1.0.0", "   "))
        assertNull(Changelog.compareVersionNames("1.-1.0", "1.0.0"))
    }

    @Test
    fun `内置日志按新到旧排列`() {
        assertEquals(
            listOf("1.3.0", "1.2.0", "1.1.0", "1.0.0"),
            Changelog.releases.map { it.versionName },
        )
        assertEquals(4, Changelog.releases.size)

        val current = Changelog.current()
        assertEquals("1.3.0", current.versionName)
        assertEquals(4, current.versionCode)
        assertEquals("2026-12-13", current.date)
        assertEquals(
            "新增背单词与课程表；公式大全补上生物与地理两科；函数编辑器能用点连线、让函数跟着点动；交互示意图在平板上全面提速。",
            current.headline,
        )
        assertEquals("1.3.0", Changelog.currentVersionName())

        val oldest = Changelog.releases.last()
        assertEquals("1.0.0", oldest.versionName)
        assertEquals(1, oldest.versionCode)
        assertEquals("2026-11-08", oldest.date)
    }

    @Test
    fun `1_3_0 覆盖背单词与词典联动`() {
        val changes = Changelog.releases.first { it.versionName == "1.3.0" }.changes
        assertTrue(
            "应说明内置人教版词表与按单元选范围",
            changes.any { it.kind == ChangeKind.NEW && it.text.contains("背单词") && it.text.contains("2525") },
        )
        assertTrue(
            "应说明三种练习方式",
            changes.any { it.kind == ChangeKind.NEW && it.text.contains("翻卡") && it.text.contains("拼写") },
        )
        assertTrue(
            "应说明跨天复习",
            changes.any { it.kind == ChangeKind.NEW && it.text.contains("跨天复习") },
        )
        assertTrue(
            "应说明词典的加入背诵计划",
            changes.any { it.kind == ChangeKind.NEW && it.text.contains("加入背诵计划") },
        )
        assertTrue(
            "应说明进度只存本机",
            changes.any { it.text.contains("只存在本机") },
        )
        assertTrue(
            "应说明公式大全新增生物与地理两科",
            changes.any {
                it.kind == ChangeKind.NEW && it.text.contains("生物与地理") && it.text.contains("386")
            },
        )
        assertTrue(
            "应说明变量名按公式排版",
            changes.any {
                it.kind == ChangeKind.IMPROVE && it.text.contains("变量说明") && it.text.contains("公式排版")
            },
        )
        assertTrue(changes.all { it.text.isNotBlank() })
    }

    @Test
    fun `1_3_0 覆盖课程表、对话式反馈与古诗文校对`() {
        val changes = Changelog.releases.first { it.versionName == "1.3.0" }.changes
        assertTrue(
            "应说明课程表工具与当前课次高亮",
            changes.any {
                it.kind == ChangeKind.NEW && it.text.contains("课程表") && it.text.contains("剩余时间")
            },
        )
        assertTrue(
            "应说明未分班时的空态",
            changes.any { it.text.contains("还没有归入班级") },
        )
        assertTrue(
            "应说明反馈的对话式改版与补充说明",
            changes.any {
                it.kind == ChangeKind.NEW && it.text.contains("对话式") && it.text.contains("补充说明")
            },
        )
        assertTrue(
            "应说明古诗文按教材逐字校正",
            changes.any {
                it.kind == ChangeKind.IMPROVE && it.text.contains("统编版") && it.text.contains("126")
            },
        )
        assertTrue(
            "应说明序文不计入背诵遮挡",
            changes.any { it.text.contains("序文") && it.text.contains("遮挡") },
        )
        assertTrue(
            "应说明隐式曲线的精确取点",
            changes.any {
                it.kind == ChangeKind.IMPROVE && it.text.contains("精确取点") && it.text.contains("隐式")
            },
        )
        assertTrue(
            "应说明隐式曲线描点的修复",
            changes.any {
                it.kind == ChangeKind.FIX && it.text.contains("隐式曲线") && it.text.contains("描不了点")
            },
        )

        // 条目一律按「新增 → 优化 → 修复」排列，读者先看多了什么
        val order = changes.map { it.kind }
        assertEquals(order.sortedBy { it.ordinal }, order)
    }

    @Test
    fun `1_3_0 覆盖平板渲染路径与画质开关`() {
        val changes = Changelog.releases.first { it.versionName == "1.3.0" }.changes
        assertEquals(
            setOf(ChangeKind.NEW, ChangeKind.IMPROVE, ChangeKind.FIX),
            changes.map { it.kind }.toSet(),
        )
        assertTrue(
            "应说明跳过整条后处理链",
            changes.any { it.kind == ChangeKind.IMPROVE && it.text.contains("后处理") },
        )
        assertTrue(
            "应说明画质开关",
            changes.any { it.kind == ChangeKind.NEW && it.text.contains("流畅") && it.text.contains("高清") },
        )
        assertTrue(
            "应说明按帧时调分辨率",
            changes.any { it.text.contains("帧时") && it.text.contains("分辨率") },
        )
        assertTrue(
            "应说明真机帧率回传",
            changes.any { it.text.contains("绘制次数") },
        )
        assertTrue(changes.all { it.text.isNotBlank() })
    }

    @Test
    fun `1_3_0 记录函数编辑器的字母连乘`() {
        val changes = Changelog.releases.first { it.versionName == "1.3.0" }.changes
        assertTrue(
            "应说明字母连写等于相乘，并给出 2ab 这个例子",
            changes.any { it.kind == ChangeKind.IMPROVE && it.text.contains("连乘") && it.text.contains("2ab") },
        )
    }

    @Test
    fun `1_3_0 记录作图里的连线与由点定函数`() {
        val changes = Changelog.releases.first { it.versionName == "1.3.0" }.changes
        assertTrue(
            "应说明连线工具做成折线，且不足两点不留痕",
            changes.any {
                it.kind == ChangeKind.NEW && it.text.contains("连线") && it.text.contains("折线")
            },
        )
        assertTrue(
            "应说明两点定直线、三点定抛物线",
            changes.any {
                it.kind == ChangeKind.NEW &&
                    it.text.contains("由点定函数") &&
                    it.text.contains("直线") &&
                    it.text.contains("抛物线")
            },
        )
        assertTrue(
            "应说明拖点时系数与曲线一起重算",
            changes.any { it.kind == ChangeKind.NEW && it.text.contains("拖点") && it.text.contains("重算") },
        )
        assertTrue(
            "应说明退化情形如实提示而不是画假曲线",
            changes.any { it.text.contains("共线") },
        )
        assertTrue(
            "应说明跟随型曲线的只读卡片与解除跟随",
            changes.any {
                it.kind == ChangeKind.IMPROVE && it.text.contains("解除跟随") && it.text.contains("只读")
            },
        )
        assertTrue(
            "应说明删点后自动解绑",
            changes.any { it.kind == ChangeKind.IMPROVE && it.text.contains("解绑") },
        )

        assertTrue(
            "应说明由点决定的曲线在函数列表里带标记",
            changes.any {
                it.kind == ChangeKind.IMPROVE &&
                    it.text.contains("函数列表") &&
                    it.text.contains("直线") &&
                    it.text.contains("抛物线")
            },
        )
        assertTrue(
            "应说明面板按工具收窄",
            changes.any { it.kind == ChangeKind.IMPROVE && it.text.contains("作图面板按工具收窄") },
        )

        // 新增的条目同样要落在「新增 → 优化 → 修复」的分段里
        val order = changes.map { it.kind }
        assertEquals(order.sortedBy { it.ordinal }, order)
    }

    @Test
    fun `上一版版本号用于没有记录时的升级提示`() {
        assertEquals("1.2.0", Changelog.previousVersionName("1.3.0"))
        assertEquals("1.1.0", Changelog.previousVersionName("1.2.0"))
        assertEquals("1.0.0", Changelog.previousVersionName("1.1.0"))
        assertNull("最老的版本没有更早的版本", Changelog.previousVersionName("1.0.0"))
        assertNull("比最老版本还旧也找不到", Changelog.previousVersionName("0.9"))
        assertNull("脏数据返回 null", Changelog.previousVersionName("未知"))
    }

    @Test
    fun `升级提示只包含比旧版本新的版本`() {
        // 1.0.0 → 1.3.0：1.1.0 之后的三版都要提示
        val newer = Changelog.releasesNewerThan("1.0.0")
        assertEquals(listOf("1.3.0", "1.2.0", "1.1.0"), newer.map { it.versionName })

        // 1.2.0 → 1.3.0：只提示这次
        val patch = Changelog.releasesNewerThan("1.2.0")
        assertEquals(1, patch.size)
        assertEquals("1.3.0", patch.first().versionName)

        // 同版本、更高版本、以及补齐 0 的等价写法：都没有新内容
        assertTrue(Changelog.releasesNewerThan("1.3.0").isEmpty())
        assertTrue(Changelog.releasesNewerThan("v1.3.0").isEmpty())
        assertTrue(Changelog.releasesNewerThan("1.3.1").isEmpty())
        assertEquals(3, Changelog.releasesNewerThan("1.0.0.0").size)

        // 跨版本升级不遗漏中间版本
        assertEquals(4, Changelog.releasesNewerThan("0.9").size)
        assertEquals(3, Changelog.releasesNewerThan("1.0").size)
    }

    @Test
    fun `未知版本兜底返回全部更新`() {
        assertEquals(Changelog.releases, Changelog.releasesNewerThan(""))
        assertEquals(Changelog.releases, Changelog.releasesNewerThan("未知"))
        assertEquals(Changelog.releases, Changelog.releasesNewerThan("1.0.x"))
    }

    @Test
    fun `1_3_0 覆盖交互示意图的性能与稳定性修复`() {
        val changes = Changelog.releases.first { it.versionName == "1.3.0" }.changes
        assertEquals(
            setOf(ChangeKind.NEW, ChangeKind.IMPROVE, ChangeKind.FIX),
            changes.map { it.kind }.toSet(),
        )

        assertTrue(
            "应说明六张图的性能优化",
            changes.any { it.kind == ChangeKind.IMPROVE && it.text.contains("六张交互示意图") },
        )
        assertTrue(
            "应说明 ATP 黑屏的修复",
            changes.any { it.kind == ChangeKind.FIX && it.text.contains("黑屏") && it.text.contains("加载") },
        )
        assertTrue(
            "应说明闪屏的修复",
            changes.any { it.kind == ChangeKind.FIX && it.text.contains("闪") },
        )
        assertTrue(
            "应说明闪退的修复",
            changes.any { it.kind == ChangeKind.FIX && it.text.contains("闪退") },
        )
        assertTrue(
            "应说明真机指标回传后台",
            changes.any { it.kind == ChangeKind.IMPROVE && it.text.contains("报回后台") },
        )
        assertTrue(
            "应说明内容清单校正",
            changes.any { it.kind == ChangeKind.FIX && it.text.contains("内容清单") },
        )
        assertTrue(
            "应说明同步时间的含义修正",
            changes.any { it.kind == ChangeKind.FIX && it.text.contains("显示的同步") },
        )
        assertTrue(
            "应说明回前台立即同步",
            changes.any { it.kind == ChangeKind.IMPROVE && it.text.contains("回到应用") },
        )
        assertTrue(
            "应说明升级后重新上报清单",
            changes.any { it.kind == ChangeKind.IMPROVE && it.text.contains("工具清单同步") },
        )
        assertTrue(changes.all { it.text.isNotBlank() })
    }

    @Test
    fun `1_2_0 覆盖内容热更新与函数编辑器改进`() {
        val changes = Changelog.releases.first { it.versionName == "1.2.0" }.changes
        assertEquals(25, changes.size)

        // 反馈回复与内容更新各自的红点入口
        assertTrue(
            "应说明管理员回复后的反馈红点",
            changes.any { it.kind == ChangeKind.NEW && it.text.contains("意见反馈") && it.text.contains("红点") },
        )
        assertTrue(
            "应说明内容版本更新后的内容日志红点",
            changes.any { it.kind == ChangeKind.NEW && it.text.contains("内容日志") && it.text.contains("红点") },
        )

        // 配平器支持离子方程式，并配了一套化学键盘
        assertTrue(
            "应说明离子方程式的电荷守恒",
            changes.any { it.kind == ChangeKind.NEW && it.text.contains("离子方程式") && it.text.contains("电荷守恒") },
        )
        assertTrue(
            "应说明化学键盘",
            changes.any { it.kind == ChangeKind.NEW && it.text.contains("化学键盘") },
        )
        assertTrue(
            "应说明元素周期表与方程式联动",
            changes.any {
                it.kind == ChangeKind.NEW &&
                    it.text.contains("元素周期表") &&
                    it.text.contains("元素档案") &&
                    it.text.contains("方程式")
            },
        )

        // 化学检索的空格问题、方程式扩充与双键配平
        assertTrue(
            "应说明多关键词检索",
            changes.any { it.kind == ChangeKind.FIX && it.text.contains("空格") && it.text.contains("关键词") },
        )
        assertTrue(
            "应说明方程式扩充到 536 条",
            changes.any { it.kind == ChangeKind.IMPROVE && it.text.contains("536") },
        )
        assertTrue(
            "应说明配平器粘贴超长文本的修复",
            changes.any { it.kind == ChangeKind.FIX && it.text.contains("粘贴") && it.text.contains("截断") },
        )

        // 地球运动交互图升级
        assertTrue(
            "应说明地球运动交互图",
            changes.any { it.kind == ChangeKind.IMPROVE && it.text.contains("地球运动") },
        )
        assertTrue(
            "应说明示意图缩放改为 50%–300%",
            changes.any { it.kind == ChangeKind.IMPROVE && it.text.contains("50%") && it.text.contains("300%") },
        )

        // 本版的两条主线：内容云端更新、示意图后台推送
        assertTrue(
            "应说明示意图可由后台推送",
            changes.any { it.kind == ChangeKind.NEW && it.text.contains("交互示意图") },
        )
        assertTrue(
            "应说明内容版本更新日志入口",
            changes.any { it.kind == ChangeKind.NEW && it.text.contains("内容版本") },
        )

        // 上一版收进来的两处修复不能被新日志挤掉
        assertTrue(
            "应保留词典检索的说明",
            changes.any { it.kind == ChangeKind.IMPROVE && it.text.contains("例句") && it.text.contains("收起") },
        )
        assertTrue(
            "应保留函数定义域的修复说明",
            changes.any { it.kind == ChangeKind.FIX && it.text.contains("定义域") && it.text.contains("拖动") },
        )

        // 本次三项函数编辑器改动都要在日志里
        assertTrue(
            "应说明绘图设置入口",
            changes.any { it.kind == ChangeKind.NEW && it.text.contains("绘图设置") && it.text.contains("网格") },
        )
        assertTrue(
            "应说明交点坐标标注",
            changes.any { it.kind == ChangeKind.NEW && it.text.contains("交点") },
        )
        assertTrue(
            "应说明锯齿 / 卡顿 / 极端渲染的修复",
            changes.any { it.kind == ChangeKind.FIX && it.text.contains("锯齿") && it.text.contains("sin(x*y)") },
        )
        assertTrue(
            "应说明更大的缩放范围",
            changes.any { it.kind == ChangeKind.IMPROVE && it.text.contains("50000") },
        )

        // 作图页签、描点与动点是这一版函数编辑器的主要新增
        assertTrue(
            "应说明作图页签的描点与吸附",
            changes.any { it.kind == ChangeKind.NEW && it.text.contains("作图") && it.text.contains("吸附") },
        )
        assertTrue(
            "应说明动点滑块与演示播放",
            changes.any { it.kind == ChangeKind.NEW && it.text.contains("动点") && it.text.contains("演示") },
        )
        assertTrue(
            "应说明函数列表里的依附点标记",
            changes.any { it.kind == ChangeKind.IMPROVE && it.text.contains("依附") },
        )

        // 公式大全按知识点分类是这一版面向用户的主要新增
        assertTrue(
            "应说明公式大全的知识点分类",
            changes.any { it.kind == ChangeKind.NEW && it.text.contains("公式大全") && it.text.contains("知识点") },
        )
        assertTrue(
            "应说明补充的圆锥曲线二级结论",
            changes.any { it.kind == ChangeKind.NEW && it.text.contains("二级结论") && it.text.contains("弦长") },
        )
        assertTrue(
            "应说明公式大全顶部高度收窄",
            changes.any { it.kind == ChangeKind.IMPROVE && it.text.contains("公式大全") && it.text.contains("74dp") },
        )
        assertEquals(
            setOf(ChangeKind.NEW, ChangeKind.IMPROVE, ChangeKind.FIX),
            changes.map { it.kind }.toSet(),
        )
        assertTrue(changes.all { it.text.isNotBlank() })
    }

    @Test
    fun `1_1_0 日志覆盖三类变更且包含汉语词典`() {
        val v110 = Changelog.releases.first { it.versionName == "1.1.0" }
        assertEquals(
            setOf(ChangeKind.NEW, ChangeKind.IMPROVE, ChangeKind.FIX),
            v110.changes.map { it.kind }.toSet(),
        )
        assertTrue(
            "1.1.0 更新日志应包含汉语词典",
            v110.changes.any { it.kind == ChangeKind.NEW && it.text.contains("汉语词典") },
        )
        assertTrue(
            "1.1.0 更新日志应包含主页卡片调整",
            v110.changes.any { it.kind == ChangeKind.IMPROVE && it.text.contains("工具卡片") },
        )
        assertTrue(v110.changes.all { it.text.isNotBlank() })
        assertTrue(Changelog.releases.all { release -> release.changes.isNotEmpty() })

        assertTrue(
            "1.1.0 更新日志应包含键盘排版修复",
            v110.changes.any { it.text.contains("键盘") },
        )
        assertTrue(
            "1.1.0 更新日志应包含更新提示",
            v110.changes.any { it.text.contains("更新提示") || it.text.contains("升级提示") },
        )
        assertTrue(
            "1.1.0 更新日志应记录切换曲线的修复",
            v110.changes.any { it.kind == ChangeKind.FIX && it.text.contains("切换") },
        )
    }
}
