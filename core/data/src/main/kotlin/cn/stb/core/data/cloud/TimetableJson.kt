package cn.stb.core.data.cloud

import cn.stb.core.model.SchedulePeriod
import cn.stb.core.model.TimetableCourse
import cn.stb.core.model.TimetableSheet
import cn.stb.core.model.TimetableSnapshot
import cn.stb.core.model.weekdayLabelOf
import org.json.JSONArray
import org.json.JSONObject

/**
 * `/v1/schedule/timetable` 的解析。
 *
 * 后端保证字段齐全（作息段、课程、每个班的课程格都是服务端算好的），
 * 这里仍然逐个 `opt*`：老后台没有这个接口时页面会明确报错，而不是崩在强转上。
 */
internal fun parseTimetable(json: JSONObject): TimetableSnapshot {
    val now = json.optJSONObject("now") ?: JSONObject()
    val weekday = now.optInt("weekday", 1).coerceIn(1, 7)
    val periods = json.optJSONArray("segments").mapObjects { item ->
        SchedulePeriod(
            id = item.optString("id"),
            kind = item.optString("kind", "class"),
            name = item.optString("name"),
            startMinute = item.optInt("startMinute"),
            endMinute = item.optInt("endMinute"),
            days = item.optJSONArray("days").toIntList(),
        )
    }.filter { it.id.isNotBlank() }.sortedBy { it.startMinute }

    val courses = json.optJSONArray("courses").mapObjects { item ->
        TimetableCourse(
            id = item.optString("id"),
            name = item.optString("name"),
            tone = item.optString("tone", "neutral"),
        )
    }.filter { it.id.isNotBlank() }

    val sheets = json.optJSONArray("sheets").mapObjects { item ->
        val cells = mutableMapOf<String, String>()
        val entries = item.optJSONArray("entries")
        if (entries != null) {
            for (index in 0 until entries.length()) {
                val entry = entries.optJSONObject(index) ?: continue
                val cellWeekday = entry.optInt("weekday")
                val segmentId = entry.optString("segmentId")
                val courseId = entry.optString("courseId")
                if (cellWeekday in 1..7 && segmentId.isNotBlank() && courseId.isNotBlank()) {
                    cells[TimetableSheet.cellKey(cellWeekday, segmentId)] = courseId
                }
            }
        }
        TimetableSheet(
            groupId = item.optString("groupId"),
            name = item.optString("name"),
            mode = item.optString("mode", "global"),
            cells = cells,
        )
    }

    val myGroup = json.optJSONObject("myGroup") ?: JSONObject()
    return TimetableSnapshot(
        time = now.optString("time"),
        weekday = weekday,
        weekdayLabel = now.optString("weekdayLabel").ifBlank { weekdayLabelOf(weekday) },
        minuteOfDay = now.optInt("minuteOfDay").coerceIn(0, 1440),
        periods = periods,
        courses = courses,
        sheets = sheets,
        myGroupId = myGroup.optString("id"),
        myGroupName = myGroup.optString("name"),
        loadedAtMillis = System.currentTimeMillis(),
    )
}

private inline fun <T> JSONArray?.mapObjects(transform: (JSONObject) -> T): List<T> {
    if (this == null) return emptyList()
    val result = ArrayList<T>(length())
    for (index in 0 until length()) {
        val item = optJSONObject(index) ?: continue
        result += transform(item)
    }
    return result
}

private fun JSONArray?.toIntList(): List<Int> {
    if (this == null) return emptyList()
    val result = ArrayList<Int>(length())
    for (index in 0 until length()) {
        val value = optInt(index, 0)
        if (value in 1..7) result += value
    }
    return result.distinct().sorted()
}
