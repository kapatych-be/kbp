package by.kbp.schedule

import android.content.SharedPreferences

internal enum class ScheduleSource(val label: String, val hint: String) {
    AUTO("Автоматически", "Сначала kbp.by. Если он недоступен, используем резерв с rasp.kbp.by."),
    KBP("kbp.by", "Пары и замены с сайта колледжа. Можно включить полные названия."),
    RASP("rasp.kbp.by", "Пары и полные названия со второго сайта."),
    DETAILS("kbp.by · Полные названия", "");

    fun record(group: String) = if (this == RASP) "rasp:$group" else group
}

internal fun SharedPreferences.scheduleSource(): ScheduleSource =
    ScheduleSource.entries.find { it.name == getString("scheduleSource", null) }
        ?: if (getBoolean(DETAILS_ONLY,false)) ScheduleSource.DETAILS else ScheduleSource.AUTO

internal fun SharedPreferences.saveSource(source: ScheduleSource) {
    edit().putString("scheduleSource",source.name).remove(DETAILS_ONLY).apply()
}
