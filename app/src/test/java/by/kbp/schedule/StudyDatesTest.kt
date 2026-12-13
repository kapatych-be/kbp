package by.kbp.schedule

import java.time.LocalDate
import org.junit.Assert.*
import org.junit.Test

class StudyDatesTest {
    private val sun = LocalDate.of(2026,12,20)
    private val starts = listOf("14 — 19 декабря","21 — 26 декабря").map { weekStart(it,sun) }
    @Test fun labels() {
        assertEquals("20 декабря",sun.format(dayFormat))
        assertEquals(listOf("0 пар","1 пара","3 пары","7 пар","11 пар","12 пар"),
            listOf(0,1,3,7,11,12).map(::pairCount))
    }
    @Test fun weekdays() {
        for (i in 1L..6L) assertEquals(sun.plusDays(i),studyDate(sun.plusDays(i)))
        assertEquals(0,preferredWeek(starts,studyDate(sun.minusDays(3))))
    }
    @Test fun sundayAdvancesWeek() {
        assertEquals(sun.plusDays(1),studyDate(sun))
        assertEquals(1,preferredWeek(starts,studyDate(sun)))
    }
    @Test fun newYear() {
        assertEquals(LocalDate.of(2026,12,28), weekStart("28 декабря – 2 января",sun))
        assertEquals(LocalDate.of(2027,1,4), weekStart("4–9 января",sun))
    }
    @Test fun unavailable() {
        assertNull(weekStart("Неделя 1",sun))
        assertNull(weekStart("26 – 31 февраля",sun))
        assertEquals(-1,preferredWeek(starts,sun.plusDays(8)))
    }
}
