package by.kbp.schedule

import java.time.LocalTime

internal data class Bell(val number: Int, val start: Int, val end: Int, val text: String) {
    fun progress(now: Int) = ((now-start).toFloat() / (end-start)).coerceIn(0f,1f)
}

internal fun bell(number: Int, value: String): Bell? = runCatching {
    val (a,b) = value.split('–').map { LocalTime.parse(it).toSecondOfDay()/60 }
    require(a < b)
    Bell(number,a,b,value)
}.getOrNull()

internal fun durationLabel(minutes: Int) = when {
    minutes < 60 -> "$minutes мин"
    minutes % 60 == 0 -> "${minutes/60} ч"
    else -> "${minutes/60} ч ${minutes%60} мин"
}

internal class Timeline(numbers: List<Int>, bells: List<Bell>, val minute: Int?) {
    private val slots = numbers.distinct().sorted()
    val schedule = slots.mapNotNull { n -> bells.singleOrNull { it.number == n } }
    val complete = schedule.isNotEmpty() && schedule.size == slots.size &&
        schedule.zipWithNext().all { (a,b) -> a.end <= b.start }
    val active = schedule.singleOrNull { minute != null && minute in it.start until it.end }
    val next = if (complete && minute != null) schedule.firstOrNull { it.start > minute } else null
    val inBreak = next != null && active == null && minute!! >= schedule.first().end
    val study = schedule.sumOf { it.end-it.start }
    val total = if (complete) schedule.last().end - schedule.first().start else 0
    fun gap(number: Int): Int {
        val i = slots.indexOf(number)
        if (i <= 0) return 0
        val prev = schedule.find { it.number == slots[i-1] } ?: return 0
        return (schedule.find { it.number == number }?.start ?: 0) - prev.end
    }
    fun pauseBefore(number: Int): PairPause? {
        val duration = gap(number)
        if (duration <= 0) return null
        val previous = slots[slots.indexOf(number) - 1]
        val remaining = if (inBreak && next?.number == number) next.start - requireNotNull(minute) else null
        return PairPause(duration, number > previous + 1, remaining)
    }
    fun summary(today: Boolean): String {
        if (!complete) return pairCount(slots.size)
        val first = schedule.first().text.substringBefore('–')
        val last = schedule.last().text.substringAfter('–')
        return (if (today) "Сегодня " else "") + pairCount(slots.size) + " · $first–$last"
    }
}

internal data class PairPause(val duration: Int, val window: Boolean, val remaining: Int?) {
    val label: String get() {
        val kind = if (window) "Окно" else "Перемена"
        return when {
            remaining != null -> "$kind · осталось ${durationLabel(remaining)}"
            window -> "$kind · ${durationLabel(duration)}"
            else -> durationLabel(duration)
        }
    }
}
