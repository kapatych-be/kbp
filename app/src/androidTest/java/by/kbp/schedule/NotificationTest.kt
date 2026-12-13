package by.kbp.schedule

import android.app.NotificationManager
import androidx.test.platform.app.InstrumentationRegistry
import org.json.JSONArray
import org.junit.Assert.*
import org.junit.Test
import java.time.*
import java.time.format.DateTimeFormatter
import java.time.temporal.TemporalAdjusters
import java.util.Locale

class NotificationTest {
    @Test fun previewsLeaveSubscriptionAndHomeAlone() {
        val ctx = InstrumentationRegistry.getInstrumentation().targetContext
        val manager = ctx.getSystemService(NotificationManager::class.java)
        val prefs = ctx.schedulePrefs
        fun settings() = listOf("selected", "watch", "watchGroup").map { prefs.getString(it, null) }
        val before = settings()
        try {
            ctx.previewAlert("Л-591", false)
            ctx.previewAlert("Л-591", true)
            Thread.sleep(800)
            val previews = manager.activeNotifications.filter { it.id in 101..102 }
            assertEquals(2, previews.size)
            assertTrue(previews.all { it.notification.extras.getString("android.title")!!.startsWith("Тест") })
            assertEquals(before, settings())
        } finally {
            manager.cancel(101)
            manager.cancel(102)
        }
    }

    @Test fun oneNotificationForOneRoomChange() {
        val ctx = InstrumentationRegistry.getInstrumentation().targetContext
        val prefs = ctx.schedulePrefs
        val manager = ctx.getSystemService(NotificationManager::class.java)
        fun changesShown() = manager.activeNotifications.filter { it.tag == "Тест" && it.id in 1..2 }
        val url = "test-only"
        val selected = prefs.getString("selected",null)
        val watch = prefs.getString("watch",null)
        val originalGroup = prefs.getString("watchGroup",null)
        val group = "Тест"
        val monday = LocalDate.now(zone).with(TemporalAdjusters.next(DayOfWeek.MONDAY))
        val date = DateTimeFormatter.ofPattern("d MMMM",Locale("ru"))
        val data = JSONArray(ctx.assets.open("sample28.json").bufferedReader().use { it.readText() })
        data.getJSONObject(0).put("title",monday.format(date)+" — "+monday.plusDays(5).format(date))
        data.remove(1)
        manager.createNotificationChannel(android.app.NotificationChannel(
            "schedule_changes","Изменения расписания",NotificationManager.IMPORTANCE_DEFAULT))
        assertTrue("Enable notifications on the test emulator first",ctx.alertsAllowed())
        try {
            prefs.edit().putString("selected","Другая группа").putString("watchGroup",group).putString("watch",url).apply()
            manager.cancel(group,1)
            manager.cancel(group,2)
            ctx.acceptOnline(group,url,data)
            assertTrue(changesShown().isEmpty())
            data.getJSONObject(0).getJSONArray("days").getJSONObject(0).getJSONArray("lessons")
                .getJSONObject(2).put("details","Кабинет 777")
            ctx.acceptOnline(group,url,data)
            Thread.sleep(800)
            val shown = changesShown().single()
            val body = shown.notification.extras.getCharSequence("android.text").toString()
            assertTrue(body.contains("777"))
            assertTrue(body.contains("3-я пара —"))
            ctx.acceptOnline(group,url,data)
            Thread.sleep(400)
            assertEquals(shown.postTime,changesShown().single().postTime)
        } finally {
            manager.cancel(group,1)
            manager.cancel(group,2)
            prefs.edit().putString("selected",selected).putString("watchGroup",originalGroup).putString("watch",watch).remove(url)
                .remove("lastOnline:$url").remove("time:$url").remove("backup:$url").remove("backupTime:$url").apply()
        }
    }
}
