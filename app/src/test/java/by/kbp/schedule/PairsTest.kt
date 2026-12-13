package by.kbp.schedule

import org.junit.Assert.*
import org.junit.Test

class PairsTest {
    @Test fun cancellationUsesCollegeWording() {
        assertEquals("Пара снята", "урок снят".pairWording())
        assertEquals("Пара снята · 301", "УРОК СНЯТ · 301".pairWording())
        assertEquals("Логистика", "Логистика".pairWording())
    }

    private val a = PairEntry("Логистика", "Андреев", "524", false, "")
    @Test fun consecutiveIdenticalSubjectsKeepSiteNumbers() {
        val rows = pairRows((1..6).associateWith { listOf(a) })
        assertEquals((1..6).toList(), rows.map { it.number })
    }
    @Test fun keepGapsAndReplacements() {
        val rows = pairRows(mapOf(6 to listOf(a), 2 to listOf(a), 5 to listOf(a.copy(added = true))))
        assertEquals(listOf(2,5,6), rows.map { it.number })
        assertTrue(rows[1].entry.added)
        assertFalse(rows[2].entry.added)
    }
    @Test fun subgroupsShareOnlyTheirOwnNumber() {
        val b = a.copy(room = "525")
        val rows = pairRows(mapOf(1 to listOf(a,b), 2 to listOf(a,b)))
        assertEquals(listOf(1,1,2,2), rows.map { it.number })
        assertEquals(listOf(true,false,true,false), rows.map { it.first })
        assertEquals(listOf(a,b,a,b), rows.map { it.entry })
    }
}
