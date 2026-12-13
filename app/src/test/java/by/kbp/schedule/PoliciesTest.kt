package by.kbp.schedule

import java.time.*
import org.junit.Test
import org.junit.Assert.*

class PoliciesTest {
    @Test fun widgetWeekend() {
        val friday = LocalDateTime.of(2026, 12, 18, 18, 0)
        assertEquals(friday.toLocalDate(), widgetDate(friday, -1))
        assertEquals(friday.toLocalDate(), widgetDate(friday.minusMinutes(1), 18))
        assertEquals(friday.toLocalDate().plusDays(1), widgetDate(friday, 18))
        assertEquals(friday.toLocalDate().plusDays(3), widgetDate(friday.plusDays(1), 18))
        assertEquals(friday.toLocalDate().plusDays(3), widgetDate(friday.plusDays(2), 18))
    }
    @Test fun filters() {
        val saturday = LocalDate.of(2026,12,19)
        val change = Change(saturday.plusDays(2),"3","А","Б")
        assertTrue(change.allowedBy(saturday,true,false,false))
        assertFalse(change.copy(after=null).allowedBy(saturday,true,false,true))
        assertTrue(change.copy(after="Пара снята").allowedBy(saturday,false,true,false))
        assertFalse(change.copy(date=saturday.plusDays(3)).allowedBy(saturday,true,true,false))
        assertFalse(change.allowedBy(saturday,false,true,true))
    }
    @Test fun adaptive() {
        assertTrue(intervalMinutes(8,false) < intervalMinutes(12,false))
        assertTrue(intervalMinutes(18,true) > intervalMinutes(18,false))
        assertTrue(intervalMinutes(2,false) > intervalMinutes(8,true))
    }
    @Test fun recent() {
        assertEquals(listOf("В","А","Б","Г","Д"), recentGroups("А\nБ\nВ\nГ\nД\nЕ","В"))
    }
    @Test fun skippedVersionOnly() {
        assertFalse(reminderAllowed("v2","v2",null,0,10))
        assertTrue(reminderAllowed("v3","v2",null,0,10))
        assertFalse(reminderAllowed("v2",null,"v2",12,10))
        assertTrue(reminderAllowed("v2",null,"v2",12,12))
    }
    @Test fun apkMetadata() {
        val url = "https://github.com/kapatych-be/kbp/releases/download/v1.1/app.apk"
        val hash = "sha256:" + "a".repeat(64)
        assertNotNull(apkAsset("kapatych-be/kbp","v1.1",url,200,hash))
        assertNull(apkAsset("kapatych-be/kbp","v1.2",url,200,hash))
        assertNull(apkAsset("kapatych-be/kbp","v1.1",url,200,""))
        assertNull(apkAsset("kapatych-be/kbp","v1.1",url.replace("github.com","example.org"),200,hash))
    }
}
