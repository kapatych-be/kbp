package by.kbp.schedule

import java.time.LocalDateTime
import java.time.LocalDate

internal fun widgetDate(now: LocalDateTime, hour: Int): LocalDate =
    studyDate(now.toLocalDate().plusDays(if (hour in 0..23 && now.hour >= hour) 1L else 0L))

internal fun intervalMinutes(hour: Int, saver: Boolean) = when {
    hour < 6 || hour >= 23 -> 180
    saver -> 90
    hour in 6..9 || hour in 16..21 -> 25
    else -> 55
}

internal fun Change.allowedBy(today: LocalDate, replacements: Boolean, cancellations: Boolean, week: Boolean): Boolean {
    if (!week && date != studyDate(today.plusDays(1))) return false
    val cancelled = after == null || after.contains("Пара снята", ignoreCase = true)
    return if (cancelled) cancellations else replacements
}

internal fun recentGroups(previous: String, name: String): List<String> =
    (listOf(name) + previous.lines()).filter { it.isNotBlank() }.distinct().take(5)

internal fun reminderAllowed(tag: String, skip: String?, postponed: String?, until: Long, now: Long) =
    tag != skip && (tag != postponed || now >= until)

internal fun refreshMinutes(now:LocalDateTime, limited:Boolean, bells:List<Bell>):Int {
    val normal = intervalMinutes(now.hour,limited)
    val minute = now.toLocalTime().toSecondOfDay()/60
    return when {
        limited || normal == 180 -> normal
        now.dayOfWeek.value == 7 -> if (now.hour >= 17) 45 else 120
        bells.any { minute in (it.start-30) until it.end } -> 25
        now.dayOfWeek.value == 6 -> 90
        else -> normal
    }
}

internal fun comparableChecks(primary:Long, secondary:Long, now:Long):Boolean =
    primary > 0 && secondary > 0 && now-primary in 0L..900_000L &&
        now-secondary in 0L..900_000L && kotlin.math.abs(primary-secondary) <= 120_000L
