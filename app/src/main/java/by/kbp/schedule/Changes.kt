package by.kbp.schedule

import java.time.DayOfWeek
import java.time.LocalDate
import java.time.temporal.TemporalAdjusters

internal typealias Plan = Map<LocalDate, Map<String, String>>
internal data class Change(val date: LocalDate, val slot: String, val before: String?, val after: String?)

internal fun changes(previous: Plan, current: Plan, today: LocalDate): List<Change> {
    val tomorrow = studyDate(today.plusDays(1))
    val monday = today.with(TemporalAdjusters.next(DayOfWeek.MONDAY))
    val dates = setOf(tomorrow) + (0L..5L).map { monday.plusDays(it) }
    return differences(previous, current, dates)
}

internal fun differences(previous: Plan, current: Plan, dates: Collection<LocalDate> = current.keys): List<Change> {
    return dates.flatMap { date ->
        val old = previous[date] ?: return@flatMap emptyList()
        val new = current[date] ?: return@flatMap emptyList()
        (old.keys + new.keys).sortedBy { it.toIntOrNull() }.mapNotNull { slot ->
            val before = old[slot]?.takeUnless { it.cancelled() }
            val after = new[slot]?.takeUnless { it.cancelled() }
            if (before?.comparisonKey() == after?.comparisonKey()) null else Change(date,slot,before,after)
        }
    }
}
