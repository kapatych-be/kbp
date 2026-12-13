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
        last = Entry(json, weeks)
        return weeks
    }

    // Only the online parser transfers ownership of its validated JSON tree.
    fun publishValidated(json: String, weeks: JSONArray) {
        last = Entry(json, weeks)
    }
}
