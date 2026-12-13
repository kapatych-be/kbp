package by.kbp.schedule

import android.webkit.WebView
import androidx.test.platform.app.InstrumentationRegistry
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import org.junit.Assume.assumeTrue
import java.time.LocalDate
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

class LiveCheck {
    private val inst = InstrumentationRegistry.getInstrumentation()
    private val ctx = inst.targetContext
    private val today = LocalDate.of(2026,12,13)

    private fun sample(): JSONObject {
        val weeks = JSONArray(ctx.assets.open("sample28.json").bufferedReader().use { it.readText() })
        val rows = JSONArray((1..12).toList())
        return JSONObject().put("weeks",weeks).put("groupNames",JSONArray(listOf("Л-591")))
            .put("rowNumbers",JSONArray().put(rows).put(rows))
    }

    @Test fun acceptsCompleteSchedule() {
        assertNotNull(checkedSchedule(sample(),"Л-591",today))
    }

    @Test fun rejectsIncompleteAndStaleResults() {
        assertNull(checkedSchedule(sample(),"Л-592",today))
        assertNull(checkedSchedule(sample(),"Л-591",today.plusWeeks(5)))
        assertNull(checkedSchedule(JSONObject(),"Л-591",today))
        val partial = sample()
        partial.getJSONArray("weeks").remove(1)
        assertNull(checkedSchedule(partial,"Л-591",today))
        val missingRows = sample()
        missingRows.getJSONArray("rowNumbers").put(1,JSONArray(listOf(1,2)))
        assertNull(checkedSchedule(missingRows,"Л-591",today))
    }

    // Opt in with -e live true on a disposable emulator.
    @Test fun liveGroup() {
        assumeTrue(InstrumentationRegistry.getArguments().getString("live") == "true")
        val url = "https://kbp.by/rasp/timetable/view_beta_kbp/?page=stable&cat=group&id=28"
        val done = CountDownLatch(1)
        lateinit var browser: WebView
        lateinit var refresh: OnlineRefresh
        var message: String? = null
        inst.runOnMainSync {
            browser = WebView(ctx)
            refresh = OnlineRefresh(browser,url,"Л-591") {
                message = it
                done.countDown()
            }
            refresh.start()
        }
        try {
            assertTrue(done.await(45,TimeUnit.SECONDS))
            if (message == CHECK_NOTICE) android.util.Log.i("KBPTest","Browser verification pending")
            else {
                assertNull(message)
                assertTrue(validWeeks(JSONArray(ctx.schedulePrefs.getString(url,"[]"))))
            }
        } finally {
            inst.runOnMainSync { refresh.cancel(); browser.destroy() }
        }
    }
}
