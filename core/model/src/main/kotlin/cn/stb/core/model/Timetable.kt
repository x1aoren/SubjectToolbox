package cn.stb.core.model

/**
 * 作息表 / 课程表的客户端模型。
 *
 * 数据由后台 `/v1/schedule/timetable` 一次性下发：作息段（课程段、课间段）、课程目录、
 * 以及「全局默认 + 每个分组」的课程格。跟随全局的班级由服务端展开，客户端只负责显示。
 */

/** 一个作息段：课程段（[isClass]）或课间段。 */
data class SchedulePeriod(
    val id: String,
    val kind: String,
    val name: String,
    val startMinute: Int,
    val endMinute: Int,
    /** ISO 星期 1–7 */
    val days: List<Int>,
) {
    val isClass: Boolean get() = kind == "class"

    fun appliesTo(weekday: Int): Boolean = days.isEmpty() || weekday in days

    /** `08:00–08:45` */
    val rangeLabel: String get() = "${clockText(startMinute)}–${clockText(endMinute)}"

    fun startsAt(minuteOfDay: Int): Boolean = minuteOfDay in startMinute until endMinute
}

/** 课程目录里的一门课程；[tone] 只用于色点（blue / violet / green …）。 */
data class TimetableCourse(
    val id: String,
    val name: String,
    val tone: String,
)

/**
 * 一份课表：`groupId` 为空串表示全局默认课表。
 *
 * [mode]：`global`（全局默认）/ `inherit`（该班仍跟随全局，服务端已展开成同一份格子）/ `custom`（本班独立）。
 */
data class TimetableSheet(
    val groupId: String,
    val name: String,
    val mode: String,
    private val cells: Map<String, String>,
) {
    val isCustom: Boolean get() = mode == "custom"

    fun courseIdAt(weekday: Int, segmentId: String): String? = cells["$weekday:$segmentId"]

    companion object {
        fun cellKey(weekday: Int, segmentId: String): String = "$weekday:$segmentId"
    }
}

/**
 * 课程表快照。
 *
 * [weekday] / [minuteOfDay] 是服务端返回那一刻的学校本地时间；页面会按经过的秒数自行推进，
 * 所以不必为了「当前是第几节」反复请求网络。
 */
data class TimetableSnapshot(
    val time: String,
    val weekday: Int,
    val weekdayLabel: String,
    val minuteOfDay: Int,
    val periods: List<SchedulePeriod>,
    val courses: List<TimetableCourse>,
    val sheets: List<TimetableSheet>,
    val myGroupId: String,
    val myGroupName: String,
    val loadedAtMillis: Long,
) {
    private val courseById: Map<String, TimetableCourse> = courses.associateBy { it.id }

    val mySheet: TimetableSheet?
        get() = sheets.firstOrNull { it.groupId == myGroupId } ?: sheets.firstOrNull()

    fun course(id: String?): TimetableCourse? = id?.let { courseById[it] }

    fun periodFor(weekday: Int, minuteOfDay: Int): SchedulePeriod? =
        periods.firstOrNull { it.appliesTo(weekday) && it.startsAt(minuteOfDay) }

}

/** `1 → 周一`（ISO 星期）。 */
fun weekdayLabelOf(weekday: Int): String =
    when (weekday) {
        1 -> "周一"
        2 -> "周二"
        3 -> "周三"
        4 -> "周四"
        5 -> "周五"
        6 -> "周六"
        7 -> "周日"
        else -> "—"
    }

/** 短标签：`一`…`日`，给星期切换条用。 */
fun weekdayShortOf(weekday: Int): String =
    when (weekday) {
        1 -> "一"
        2 -> "二"
        3 -> "三"
        4 -> "四"
        5 -> "五"
        6 -> "六"
        7 -> "日"
        else -> "—"
    }

/** `480 → 08:00`；1440 显示成 `24:00`。 */
fun clockText(minuteOfDay: Int): String {
    val value = minuteOfDay.coerceIn(0, 1440)
    val hour = value / 60
    val minute = value % 60
    return "${hour.toString().padStart(2, '0')}:${minute.toString().padStart(2, '0')}"
}
