package by.kbp.schedule

import android.content.ContextWrapper
import android.os.Bundle
import android.widget.FrameLayout
import android.widget.TextView
import androidx.test.platform.app.InstrumentationRegistry
import org.json.JSONArray
import org.json.JSONObject
import org.junit.*
import org.junit.Assert.*
import java.time.LocalDateTime

class ExtrasDeviceTest {
    private val inst = InstrumentationRegistry.getInstrumentation()
    private val context = object : ContextWrapper(inst.targetContext) {
        override fun getSharedPreferences(name: String, mode: Int) = super.getSharedPreferences("extras-test",mode)
    }
    private val prefs = context.schedulePrefs
    private val url = HOME + "?page=stable&cat=group&id=28"
    private val sample get() = JSONArray(context.assets.open("sample28.json").bufferedReader().use { it.readText() })
    @Before fun init() { prefs.edit().clear().apply() }
    @After fun clear() { prefs.edit().clear().apply() }

    @Test fun pinnedSourcesHaveSeparateBaselines() {
        val group = "Л-591"
        val key = "rasp:$group"
        prefs.edit().putBoolean(DETAILS_ONLY,true).apply()
        assertEquals(ScheduleSource.DETAILS,prefs.scheduleSource())
        prefs.saveSource(ScheduleSource.KBP)
        context.acceptOnline(group,url,sample)
        val primary = prefs.getString(url,null)
        val other = sample
        val lesson = other.getJSONObject(0).getJSONArray("days").getJSONObject(0)
            .getJSONArray("lessons").getJSONObject(0)
        lesson.put("subject","Полное название")
        val pending = context.prepareOnline(group,url,other)
        prefs.saveSource(ScheduleSource.RASP)
        pending()
        assertEquals(primary,prefs.getString(url,null))
        fun update() {
            val raw = JSONObject().put("weeks",other).put("saved","14.12.2026 10:00").put("timestamp",1)
            context.prepareOnline(group,key,other,raspRaw = raw.toString()).invoke()
        }
        update()
        assertEquals(0,prefs.historyFor(key).length())
        assertFalse(prefs.contains("unread:$key"))
        lesson.put("subject","Замена")
        update()
        assertTrue(prefs.historyFor(key).length() > 0)
        assertEquals(0,prefs.historyFor(group).length())
        assertEquals(ScheduleSource.RASP,context.schedulePrefs.scheduleSource())
        prefs.saveSource(ScheduleSource.AUTO)
        assertEquals(ScheduleSource.AUTO,prefs.scheduleSource())
    }

    @Test fun onlineSnapshotReusedUntilContentChanges() {
        val data = sample
        assertTrue(validWeeks(data))
        context.prepareOnline("Л-591", url, data, transferValidated = true).invoke()
        val json = prefs.getString(url, null)!!
        assertSame(data, ScheduleSnapshot.read(json))
        assertNull(ScheduleSnapshot.read("[]"))
        assertNull(ScheduleSnapshot.read("{"))
        val changed = sample
        changed.getJSONObject(0).put("title", "Новое расписание")
        assertEquals("Новое расписание", ScheduleSnapshot.read(changed.toString())!!
            .getJSONObject(0).getString("title"))
        assertEquals(json, ScheduleSnapshot.read(json).toString())
    }

    @Test fun dayClockAndDetails() {
        val weeks = sample
        val day = weeks.getJSONObject(0).put("monday","2026-12-14").getJSONArray("days").getJSONObject(0)
        val times = JSONObject()
        repeat(7) { i -> times.put((i+1).toString(),"%02d:00–%02d:45".format(java.util.Locale.US,i+8,i+8)) }
        day.put("times",times)
        val row = SchedulePages(weeks).rows(0,0,true).first()
        val entry = day.getJSONArray("lessons").getJSONObject(0)
        entry.put("subject","Основы торговой деятельности").put("room","301").put("fullTeacher","Зеневич Мария Викторовна")
        val data = RaspData(weeks,"",0)
        val now = LocalDateTime.of(2026,12,14,10,9)
        assertEquals("Основы торговой деятельности",data.info(now.toLocalDate(),0,true,row)?.name)
        entry.put("room","303")
        assertNull(data.info(now.toLocalDate(),0,true,row))
        prefs.edit().putString("selected","Л-591").putString("rasp:Л-591",
            JSONObject().put("weeks",weeks).put("saved","14.12.2026 10:00").put("timestamp",1).toString()).apply()
        inst.runOnMainSync {
            fun render() = context.widgetViews(Bundle(),now).apply(context,FrameLayout(context))
            val mini = context.widgetViews(Bundle(),now,mini=true).apply(context,FrameLayout(context))
            assertEquals(2,mini.findViewById<android.view.ViewGroup>(R.id.widget_rows).childCount)
            assertEquals("3",mini.findViewById<TextView>(R.id.pair_number).text.toString())
            val view = render()
            assertEquals(android.view.View.VISIBLE,view.findViewById<TextView>(R.id.widget_countdown).visibility)
            assertEquals("3",view.findViewById<TextView>(R.id.pair_number).text.toString())
            prefs.edit().putBoolean("showTime",false).apply()
            assertEquals(android.view.View.GONE,render().findViewById<TextView>(R.id.widget_countdown).visibility)
        }
    }

    @Test fun archiveSummaryAndCrossCheck() {
        val monday = java.time.LocalDate.of(2026,12,14)
        val weeks = sample
        val pages = SchedulePages(weeks)
        val stats = weekStats(pages,0,monday,null)
        assertTrue(stats.pairs > 0)
        assertTrue(stats.changed >= 3)
        assertNull(stats.minutes)
        val next = JSONArray().put(weeks.getJSONObject(1))
        val archive = JSONObject(archiveWeeks(weeks,monday,next,monday.plusWeeks(1),"saved",null))
        assertTrue(archive.has(monday.toString()))
        assertEquals(1,archive.length())
        val copy = sample
        val day = copy.getJSONObject(0).put("monday",monday.toString()).getJSONArray("days").getJSONObject(0)
        val backup = RaspData(copy,"",1)
        val rows = pages.rows(0,0,true)
        assertEquals(emptyList<Int>(),differencesForDay(rows,backup,monday))
        day.getJSONArray("lessons").getJSONObject(0).put("room","999")
        assertEquals(listOf(1),differencesForDay(rows,backup,monday))
    }

    @Test fun supplementIgnoresRoomAndTeacherButRejectsAmbiguousNames() {
        val weeks = sample
        val monday = java.time.LocalDate.of(2026,12,14)
        val lesson = weeks.getJSONObject(0).put("monday",monday.toString())
            .getJSONArray("days").getJSONObject(0).getJSONArray("lessons").getJSONObject(0)
        lesson.put("subject","Основы торговой деятельности").put("room","999").put("fullTeacher","Другой преподаватель")
        val backup = RaspData(weeks,"",0)
        val names = listOf("Основы торговой деятельности", "Основы права")
        assertEquals(FullInfo("Основы торговой деятельности",""),names.resolveSubject("ОснТоргДеят"))
        assertNull(names.resolveSubject("Осн"))
        assertNull(names.resolveSubject("Химия"))
        val rows = SchedulePages(sample).rows(0,0,true)
        assertEquals(listOf(1),differencesForDay(rows,backup,monday))
        assertTrue(differencesForDay(rows,backup,monday.plusWeeks(3)).isEmpty())
    }

    @Test fun limitedModeNeverUsesBackupLessonsInWidget() {
        val data = JSONObject().put("weeks",sample).put("saved","14.12.2026 10:00").put("timestamp",1)
        prefs.edit().putString("selected","Л-591").putString("rasp:Л-591",data.toString()).putBoolean(DETAILS_ONLY,true).apply()
        inst.runOnMainSync {
            val view = context.widgetViews(Bundle(),LocalDateTime.of(2026,12,14,10,9)).apply(context,FrameLayout(context))
            assertEquals(0,view.findViewById<android.view.ViewGroup>(R.id.widget_rows).childCount)
        }
    }

    @Test fun oldSecondWeekRestoresOnlyMirroredGaps() {
        val data = sample
        val first = data.getJSONObject(0).getJSONArray("days").getJSONObject(1)
        val second = data.getJSONObject(1)
        val days = second.getJSONArray("days")
        val originals = JSONArray()
        repeat(6) { originals.put(JSONArray(days.getJSONObject(it).getJSONArray("lessons").toString())) }
        second.put("original",originals)
        val tuesday = days.getJSONObject(1).getJSONArray("lessons")
        val size = tuesday.length()
        val at = size-1
        val oldSlot = tuesday.getJSONObject(at).getString("number")
        first.put("lessons",JSONArray().put(JSONObject().put("number",oldSlot).put("added",true).put("subject","Пара снята")))
        tuesday.remove(at)
        fun count() = ScheduleSnapshot.read(data.toString())!!.getJSONObject(1).getJSONArray("days")
            .getJSONObject(1).getJSONArray("lessons").length()
        assertEquals(size,count())
        days.getJSONObject(1).put("published",true)
        assertEquals(size-1,count())
    }

    @Test fun snapshotReadCost() {
        val json = sample.toString()
        val cached = requireNotNull(ScheduleSnapshot.read(json))
        fun medianUs(block: () -> Unit): Long {
            repeat(10) { block() }
            return List(51) { kotlin.system.measureNanoTime { block() } }.sorted()[25] / 1000
        }
        val parse = medianUs { check(validWeeks(JSONArray(json))) }
        val reuse = medianUs { check(ScheduleSnapshot.read(json) === cached) }
        android.util.Log.i("SnapshotCost", "median us: parse=$parse reuse=$reuse")
    }

    @Test fun weekNavigationReusesRowsAndSeparatesReplacements() {
        val pages = SchedulePages(sample)
        val monday = pages.rows(0, 0, true)
        assertTrue(pages.changes(0)[0])
        assertFalse(pages.changes(1).any { it })
        assertSame(pages.rows(1, 0, true), pages.rows(1, 0, false))
        assertNotSame(monday, pages.rows(0, 0, false))
        assertSame(monday, pages.rows(0, 0, true))
        assertNotSame(monday, SchedulePages(sample).rows(0, 0, true))
    }

    @Test fun roomChangeAndCancellationWithoutAddedFlag() {
        val weeks = sample
        val week = weeks.getJSONObject(0)
        val original = week.getJSONArray("original")
        val days = week.getJSONArray("days")
        for (i in 0..5) days.getJSONObject(i).put("lessons", JSONArray(original.getJSONArray(i).toString()))
        days.getJSONObject(0).getJSONArray("lessons").getJSONObject(0).put("room", "777")
        days.getJSONObject(1).getJSONArray("lessons").remove(0)
        assertArrayEquals(booleanArrayOf(true, true, false, false, false, false), SchedulePages(weeks).changes(0))
    }

    @Test fun fullDayImage() {
        val row = PairEntry("Основы права","Петров П. П. · 216","216",false,"")
        val list = (1..9).map { PairRow(it,row.copy(added = it == 3),true) }
        val bitmap = renderDay("Л-591","15 декабря","С учётом замен",list)
        assertEquals(1080,bitmap.width)
        assertTrue(bitmap.height > 1200)
        bitmap.recycle()
    }

    @Test fun widgetAndThemes() {
        val sunday = LocalDateTime.of(2026,12,13,16,30)
        inst.runOnMainSync {
            fun render() = context.widgetViews(Bundle(),sunday).apply(context,FrameLayout(context))
            assertTrue(render().findViewById<TextView>(R.id.widget_body).text.contains("звезду"))
            prefs.edit().putString("selected","Л-591").putString("theme","light")
                .putString("groups",JSONObject().put("Л-591",url).toString())
                .putString(url,sample.toString()).putString("time:$url","13.12.2026 16:00").apply()
            prefs.edit().putString("widgetDay:77","Л-591/2026-12-13/2026-12-15").apply()
            val next = context.widgetViews(Bundle(),sunday,77).apply(context,FrameLayout(context))
            assertTrue(next.findViewById<TextView>(R.id.widget_title).text.contains("15 декабря"))
            val reset = context.widgetViews(Bundle(),sunday.plusDays(1),77).apply(context,FrameLayout(context))
            assertTrue(reset.findViewById<TextView>(R.id.widget_title).text.contains("14 декабря"))
            prefs.edit().putInt("widgetHour", 18).putInt("widgetOpacity", 70)
                .putBoolean("widgetTeacher",true).putBoolean("widgetCompact",true).apply()
            val evening = context.widgetViews(Bundle(),sunday.plusDays(1).plusHours(2)).apply(context,FrameLayout(context))
            assertTrue(evening.findViewById<TextView>(R.id.widget_title).text.contains("15 декабря"))
            assertTrue(evening.findViewById<TextView>(R.id.pair_teacher).text.isNotBlank())
            assertEquals(178,evening.findViewById<android.widget.ImageView>(R.id.widget_surface).imageAlpha)
            val light = render()
            assertTrue(light.findViewById<TextView>(R.id.widget_title).text.contains("14 декабря"))
            assertTrue(light.findViewById<TextView>(R.id.pair_room).text.contains("301"))
            prefs.edit().putString("theme","dark").apply()
            assertNotEquals(light.findViewById<TextView>(R.id.pair_subject).currentTextColor,
                render().findViewById<TextView>(R.id.pair_subject).currentTextColor)
        }
    }

    @Test fun cancelledRefreshLeavesCacheAndHistoryIntact() {
        val data = sample
        context.acceptOnline("Л-591", url, data)
        val before = prefs.all.toMap()
        data.getJSONObject(0).getJSONArray("days").getJSONObject(0).getJSONArray("lessons")
            .getJSONObject(2).put("details", "Кабинет 777")
        // Cancellation drops the prepared commit.
        context.prepareOnline("Л-591", url, data)
        assertEquals(before, prefs.all)
    }

    @Test fun historyWithoutNotifications() {
        val data = sample
        context.acceptOnline("Л-591",url,data)
        assertEquals(0,prefs.historyFor("Л-591").length())
        data.getJSONObject(0).getJSONArray("days").getJSONObject(0).getJSONArray("lessons")
            .getJSONObject(2).put("details","Кабинет 777")
        repeat(2) { context.acceptOnline("Л-591",url,data) }
        val history = prefs.historyFor("Л-591")
        assertEquals(1,history.length())
        assertTrue(history.getJSONObject(0).getString("after").contains("777"))
        assertTrue(history.getJSONObject(0).getString("before").contains("301"))
        assertEquals(0,prefs.historyFor("Л-592").length())
    }
}
