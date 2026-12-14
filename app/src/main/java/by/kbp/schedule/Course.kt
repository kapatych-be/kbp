package by.kbp.schedule

import java.time.LocalDate

internal fun academicYear(date: LocalDate) = date.year - if (date.monthValue < 9) 1 else 0

// The first digit encodes the intake year. Groups admitted after grade 11
// (middle digit 1) follow the next course. Prefer the directory when available.
internal fun estimatedCourse(group: String, date: LocalDate): Int? {
    val digits = group.substringAfterLast('-')
    if (!digits.matches(Regex("[0-9]{3}"))) return null
    val years = Math.floorMod(academicYear(date) - digits.first().digitToInt(), 10)
    return (years + if (digits[1] == '1') 2 else 1).takeIf { it in 1..4 }
}
