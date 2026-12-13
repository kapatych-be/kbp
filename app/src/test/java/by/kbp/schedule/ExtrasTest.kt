package by.kbp.schedule

import java.time.LocalDateTime
import org.junit.Assert.*
import org.junit.Test

class ExtrasTest {
    private val now = LocalDateTime.of(2026,12,14,9,30)
    @Test fun ageThresholds() {
        assertEquals("Проверено сейчас",freshness("14.12.2026 09:30",now,true).text)
        assertEquals("Проверено 15 мин назад",freshness("14.12.2026 09:15",now,true).text)
        assertFalse(freshness("13.12.2026 09:31",now,true).stale)
        assertTrue(freshness("13.12.2026 09:30",now,true).stale)
        assertTrue(freshness(null,now,true).stale)
        assertTrue(freshness("из файла 14.12.2026 09:30",now,true).text.startsWith("Из файла"))
    }
    @Test fun onlyCompareOverlappingDates() {
        val today = now.toLocalDate()
        val before = mapOf(today to mapOf("1" to "A","2" to "B"), today.minusWeeks(1) to mapOf("3" to "C"))
        val after = mapOf(today to mapOf("1" to "A","4" to "D"), today.plusWeeks(1) to mapOf("1" to "E"))
        assertEquals(listOf(Change(today,"2","B",null),Change(today,"4",null,"D")),differences(before,after))
        assertTrue(differences(after,after).isEmpty())
    }
}
