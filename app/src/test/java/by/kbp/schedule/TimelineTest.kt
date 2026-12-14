package by.kbp.schedule

import org.junit.Assert.*
import org.junit.Test

class TimelineTest {
    private val slots = listOf(1,1,2)
    private val bells = listOf(bell(1,"08:00–08:45")!!,bell(2,"08:55–09:40")!!)
    @Test fun refreshPolicy() {
        val monday = java.time.LocalDateTime.of(2026,12,14,11,0)
        assertEquals(25,refreshMinutes(monday,false,listOf(bell(4,"10:45–11:30")!!)))
        assertEquals(90,refreshMinutes(monday,true,bells))
        assertEquals(120,refreshMinutes(monday.minusDays(1),false,bells))
        assertEquals(180,refreshMinutes(monday.withHour(2),false,bells))
    }
    @Test fun boundaries() {
        assertNull(Timeline(slots,bells,479).active)
        assertFalse(Timeline(slots,bells,479).inBreak)
        assertEquals(1,Timeline(slots,bells,480).active?.number)
        val pause = Timeline(slots,bells,525)
        assertNull(pause.active)
        assertTrue(pause.inBreak)
        assertEquals(10,pause.gap(2))
        assertEquals(2,pause.next?.number)
        assertEquals(2,Timeline(slots,bells,535).active?.number)
        assertNull(Timeline(slots,bells,580).active)
        assertNull(Timeline(slots,bells,null).active)
    }
    @Test fun daySummary() {
        val line = Timeline(slots,bells,500)
        assertEquals(90,line.study)
        assertEquals(100,line.total)
        assertEquals("Сегодня 2 пары · 08:00–09:40",line.summary(true))
        assertEquals("1 ч 40 мин", durationLabel(line.total))
    }
    @Test fun pauseLabels() {
        assertEquals("10 мин",Timeline(slots,bells,null).pauseBefore(2)?.label)
        assertEquals("Перемена · осталось 3 мин",Timeline(slots,bells,532).pauseBefore(2)?.label)
        assertEquals("10 мин",Timeline(slots,bells,535).pauseBefore(2)?.label)
        assertNull(Timeline(slots,bells.take(1),530).pauseBefore(2))
        val late = bells + bell(3,"10:00–10:45")!!
        val day = listOf(1,1,3)
        assertEquals("Окно · 1 ч 15 мин",Timeline(day,late,null).pauseBefore(3)?.label)
        assertEquals("Окно · осталось 5 мин",Timeline(day,late,595).pauseBefore(3)?.label)
        assertNull(Timeline(day,late,600).pauseBefore(1))
        assertEquals(3,Timeline(day,late,600).active?.number)
    }
    @Test fun missingBells() {
        assertNull(bell(1,"08:45–08:00"))
        assertNull(bell(1,"25:00–25:45"))
        assertFalse(Timeline(slots,bells.take(1),530).complete)
        assertEquals("2 пары", Timeline(slots,bells.take(1),530).summary(true))
        assertFalse(Timeline(emptyList(),bells,540).complete)
    }
}
