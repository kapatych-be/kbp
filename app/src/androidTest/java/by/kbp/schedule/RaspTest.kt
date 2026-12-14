package by.kbp.schedule

import androidx.test.platform.app.InstrumentationRegistry
import org.json.*
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.time.LocalDate

class RaspTest {
    private val start = LocalDate.of(2026,12,14)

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
