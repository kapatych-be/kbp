package by.kbp.schedule

import androidx.test.platform.app.InstrumentationRegistry
import org.json.*
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.time.LocalDate

class RaspTest {
    private val start = LocalDate.of(2026,12,14)

    @Test fun d691MondayIgnoresMissingSpaceButDetectsRealChanges() {
        val lessons = JSONArray()
        val rows = (3..4).map { number ->
            lessons.put(JSONObject().put("number",number).put("subject","Математика")
                .put("details","Воробьева И.В. · 308").put("room","308"))
            PairRow(number,PairEntry("Математика","ВоробьеваИ.В. · 308","308",false,""),true)
        }
        val week = JSONObject().put("monday",start.toString()).put("days",
            JSONArray().put(JSONObject().put("lessons",lessons)))
        val backup = RaspData(JSONArray().put(week),"",0)
        assertEquals(emptyList<Int>(),differencesForDay(rows,backup,start))
        lessons.getJSONObject(0).put("subject","Алгебра и начала анализа")
        assertTrue(differencesForDay(rows,backup,start).isEmpty())
        lessons.getJSONObject(0).put("room","309")
        assertEquals(listOf(3),differencesForDay(rows,backup,start))
        lessons.getJSONObject(1).put("details","Иванова И.В. · 308")
        assertEquals(listOf(3,4),differencesForDay(rows,backup,start))
    }

    @Test fun b591UpcomingWeekDoesNotInheritCancellation() {
        val dates = JSONArray()
        val bells = JSONArray()
        val next = start.plusWeeks(1)
        repeat(6) { dates.put(next.plusDays(it.toLong()).toString()); bells.put(JSONObject()) }
        val lesson = """{"lessonNumber":7,"groupId":"b","group":{"name":"Б-591"},"dayOfWeek":2,"subject":{"name":"Организация торговой деятельности"},"room":"303"}"""
        val payload = """{"baseEntries":[$lesson],"substitutions":[],"extraLessons":[],"mode":"group","loadedDays":[],"weekDates":$dates,"bellTimesByDay":$bells}"""
        val week = parseRaspWeek("self.__next_f.push([1,"+JSONObject.quote(payload)+"])","Б-591","b",next)
        val data = JSONArray().put(week)
        val tue = next.plusDays(1)
        assertEquals("303",SchedulePages(data).rows(0,1,true).single().entry.room)
        assertFalse(week.getJSONArray("days").getJSONObject(1).getBoolean("published"))
        val old = plan(data,start)
        val lesson7 = week.getJSONArray("days").getJSONObject(1).getJSONArray("lessons").getJSONObject(0)
        lesson7.put("subject","Пара снята").put("room","").put("details","")
        assertTrue(changes(old,plan(data,start,true),start).isEmpty())
        week.getJSONArray("days").getJSONObject(1).put("published",true)
        assertEquals(tue,changes(old,plan(data,start,true),start).single().date)
    }

    @Test fun bellsAndCancellation() {
        val dates = JSONArray()
        val bells = JSONArray()
        repeat(6) {
            dates.put(start.plusDays(it.toLong()).toString())
            bells.put(JSONObject("""{"5":{"startTime":"08:00","endTime":"08:45"}}"""))
        }
        val lesson = """{"lessonNumber":5,"groupId":"a","group":{"name":"Л-591"},"dayOfWeek":1,"subject":{"name":"Право"}}"""
        val change = JSONObject(lesson).put("date",start.toString()).put("cancelled",true)
        val payload = """{"baseEntries":[$lesson],"substitutions":[$change],"extraLessons":[],"mode":"group","weekDates":$dates,"bellTimesByDay":$bells}"""
        val html = "self.__next_f.push([1," + JSONObject.quote(payload) + "])"
        val week = parseRaspWeek(html,"Л-591","a",start)
        assertEquals(0,week.getJSONArray("days").getJSONObject(0).getJSONArray("lessons").length())
        assertEquals(1,week.getJSONArray("original").getJSONArray(0).length())
        val data = RaspData(JSONArray().put(week),"",0)
        assertEquals("08:00–08:45",data.times(start,0)?.getString("5"))
        assertNull(data.times(start.plusWeeks(1),0))
        assertTrue(runCatching { parseRaspWeek(html,"Л-591","b",start) }.isFailure)
        assertTrue(runCatching { parseRaspWeek(html,"Л-591","a",start.plusWeeks(1)) }.isFailure)
    }

    @Test fun liveDirectoryAndSchedule() {
        assumeTrue(InstrumentationRegistry.getArguments().getString("live") == "true")
        val id = parseRaspGroups(readRasp()).getValue("Л-591").id
        val week = parseRaspWeek(readRasp("?group=$id&week=$start"),"Л-591",id,start)
        val data = RaspData(JSONArray().put(week),"",0)
        assertEquals("12:00–12:45",data.times(start,0)?.getString("5"))
        assertEquals("11:40–12:25",data.times(start,5)?.getString("5"))
    }
}
