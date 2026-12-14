package by.kbp.schedule

import java.time.LocalDate
import org.junit.Assert.*
import org.junit.Test

class ChangesTest {
    private val sun = LocalDate.of(2026,12,13)
    private val mon = sun.plusDays(1)
    private val old = mapOf(mon to mapOf("1" to "Алгебра", "2" to "Физика"))
    private val new = mapOf(mon to mapOf("1" to "Алгебра · 302", "3" to "Химия"))

    @Test fun equivalentTeacherSpellingAndCancellation() {
        val a = mapOf(mon to mapOf("3" to "Математика · ВоробьеваИ.В. · 308","7" to "Пара снята"))
        val b = mapOf(mon to mapOf("3" to "Математика · Воробьёва И. В. · 308"))
        assertTrue(changes(a,b,sun).isEmpty())
        assertEquals("Воробьева И.В.", "ВоробьеваИ.В.".spaceInitials())
        assertFalse(comparableChecks(1000L,200000L,200000L))
        assertTrue(comparableChecks(1000L,2000L,3000L))
    }

    @Test fun noBaselineOrNoChange() {
        assertTrue(changes(emptyMap(),new,sun).isEmpty())
        assertTrue(changes(new,new,sun).isEmpty())
        assertTrue(changes(old,emptyMap(),sun).isEmpty())
    }
    @Test fun overlappingMondayOnce() {
        val diff = changes(old,new,sun)
        assertEquals(listOf("1","2","3"),diff.map { it.slot })
        assertNull(diff[1].after)
        assertNull(diff[2].before)
        assertEquals(diff, changes(old,new,sun.minusDays(1)))
    }
    @Test fun tomorrowAndFollowingWeekOnly() {
        val dates = (0L..14L).map { mon.plusDays(it) }
        val before = dates.associateWith { emptyMap<String,String>() }
        val after = dates.associateWith { mapOf("1" to "Пара") }
        assertEquals(listOf(1,7,8,9,10,11,12).map { dates[it] },
            changes(before,after,mon).map { it.date })
    }
}
