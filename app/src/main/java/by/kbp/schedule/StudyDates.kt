package by.kbp.schedule

import java.time.DayOfWeek
import java.time.LocalDate
import java.time.temporal.ChronoUnit
import kotlin.math.abs

internal fun studyDate(today: LocalDate): LocalDate =
    if (today.dayOfWeek == DayOfWeek.SUNDAY) today.plusDays(1) else today

private val months = "января февраля марта апреля мая июня июля августа сентября октября ноября декабря".split(" ")
private val interval = Regex("""(\d{1,2})\s*([а-яё]*)\s*[-–—]\s*(\d{1,2})\s*([а-яё]+)(?:\s+(\d{4}))?""")

// KBP omits the year. Resolve it against the saved date so an archive doesn't roll forward every January.
internal fun weekStart(title: String, saved: LocalDate): LocalDate? {
    val parts = interval.find(title.lowercase())?.groupValues ?: return null
    val month = months.indexOf(parts[4]) + 1
    val year = parts[5].toIntOrNull()
    val years = if (year == null) saved.year-1..saved.year+1 else year..year
    return years.mapNotNull { y ->
        val end = runCatching { LocalDate.of(y,month,parts[3].toInt()) }.getOrNull() ?: return@mapNotNull null
        val start = end.minusDays(5)
        start.takeIf { it.dayOfMonth == parts[1].toInt() &&
            (parts[2].isEmpty() || months[it.monthValue-1] == parts[2]) }
    }.minByOrNull { abs(ChronoUnit.DAYS.between(saved,it)) }
}

internal fun preferredWeek(starts: List<LocalDate?>, target: LocalDate): Int =
    starts.indexOfFirst { it != null && ChronoUnit.DAYS.between(it,target) in 0L..5L }

internal val dayFormat = java.time.format.DateTimeFormatter.ofPattern("d MMMM",java.util.Locale.forLanguageTag("ru"))

internal fun pairCount(count: Int): String {
    val word = when {
        count % 100 in 11..14 -> "пар"
        count % 10 == 1 -> "пара"
        count % 10 in 2..4 -> "пары"
        else -> "пар"
    }
    return "$count $word"
}

internal data class FreshnessLabel(val text: String, val stale: Boolean = false)

internal fun freshness(saved: String?, now: java.time.LocalDateTime, hasData: Boolean): FreshnessLabel {
    if (saved == null) return if (hasData) FreshnessLabel("Архив за декабрь 2026",true) else FreshnessLabel("Расписание КБП")
    if (saved.startsWith("из файла")) return FreshnessLabel("Из файла · " + saved.takeLast(16))
    val checked = runCatching { java.time.LocalDateTime.parse(saved,stamp) }.getOrNull()
        ?: return FreshnessLabel("Дата проверки неизвестна",true)
    val minutes = ChronoUnit.MINUTES.between(checked,now)
    return when {
        minutes < 0 -> FreshnessLabel("Проверьте дату устройства",true)
        minutes == 0L -> FreshnessLabel("Проверено сейчас")
        minutes < 60 -> FreshnessLabel("Проверено $minutes мин назад")
        minutes < 1440 -> FreshnessLabel("Проверено ${minutes/60} ч назад")
        else -> FreshnessLabel("Устарело · ${saved.take(10)}",true)
    }
}
