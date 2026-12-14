package by.kbp.schedule

import org.json.JSONArray

// One read-only snapshot shared by the activity and widgets. Key by the entire
// payload so a revision, backup or change of group cannot return stale content.
internal object ScheduleSnapshot {
    private class Entry(val json: String, val weeks: JSONArray)
    @Volatile private var last: Entry? = null

    fun read(json: String): JSONArray? {
        last?.let { if (it.json == json) return it.weeks }
        val weeks = runCatching { JSONArray(json) }.getOrNull()?.takeIf(::validWeeks) ?: return null
        restoreUnpublishedDays(weeks)
        last = Entry(json, weeks)
        return weeks
    }

    // Legacy snapshots did not record the day checkbox. Repair only a
    // second-week gap that mirrors replacements on the preceding weekday.
    private fun restoreUnpublishedDays(weeks: JSONArray) {
        if (weeks.length() != 2) return
        val first = weeks.getJSONObject(0).getJSONArray("days")
        val second = weeks.getJSONObject(1)
        val base = second.optJSONArray("original") ?: return
        repeat(6) { index ->
            val day = second.getJSONArray("days").getJSONObject(index)
            if (day.optBoolean("published",false)) return@repeat
            val original = base.optJSONArray(index) ?: return@repeat
            val actual = day.getJSONArray("lessons")
            if (actual.length() >= original.length()) return@repeat
            if ((0 until actual.length()).any { actual.getJSONObject(it).optBoolean("added") }) return@repeat
            if (!day.has("published")) {
                val prior = first.getJSONObject(index).getJSONArray("lessons")
                val replaced = (0 until prior.length()).map { prior.getJSONObject(it) }
                    .filter { it.optBoolean("added") }.map { it.optString("number") }.toSet()
                val remaining = (0 until original.length()).map { original.getJSONObject(it) }.toMutableList()
                for (i in 0 until actual.length()) {
                    val current = actual.getJSONObject(i)
                    val match = remaining.indexOfFirst { it.toString() == current.toString() }
                    if (match < 0) return@repeat
                    remaining.removeAt(match)
                }
                if (!remaining.all { it.optString("number") in replaced }) return@repeat
            }
            day.put("lessons",original).put("published",false)
        }
    }

    // Only the online parser transfers ownership of its validated JSON tree.
    fun publishValidated(json: String, weeks: JSONArray) {
        last = Entry(json, weeks)
    }
}
