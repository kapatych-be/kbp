package by.kbp.schedule

import android.content.ContextWrapper
import androidx.test.platform.app.InstrumentationRegistry
import org.json.JSONObject
import org.junit.*
import org.junit.Assert.*

class DirectoryTest {
    private val context = object : ContextWrapper(InstrumentationRegistry.getInstrumentation().targetContext) {
        override fun getSharedPreferences(name: String, mode: Int) =
            super.getSharedPreferences("directory-test", mode)
    }
    private val prefs = context.schedulePrefs
    private fun url(id: Int) = HOME + "?page=stable&cat=group&id=$id"
    private fun directory(vararg names: String) = JSONObject().apply {
        names.forEachIndexed { index, name -> put(name, url(index)) }
    }

    @Before fun init() {
        prefs.edit().clear().putString("groups", directory("Л-491","Л-591","Л-691").toString())
            .putString("selected","Л-491").putString("watch",url(1)).putString("watchGroup","Л-591")
            .putString(url(0),"old").putString(url(1),"saved").putString(url(2),"other").apply()
    }
    @After fun clear() { prefs.edit().clear().apply() }

    @Test fun keepMultipleSubscriptionsAndRemoveOnlyGraduates() {
        assertEquals(mapOf("Л-591" to url(1)),prefs.subscriptions())
        context.saveSubscriptions(prefs.subscriptions() + ("Л-691" to url(2)))
        assertEquals(2,prefs.subscriptions().size)
        assertTrue(context.saveDirectory(directory("Л-491","Л-691","Л-791")))
        assertEquals(mapOf("Л-691" to url(1)),prefs.subscriptions())
        assertEquals("Л-491",prefs.getString("selected",null))
    }
    @Test fun graduationAndReassignedIds() {
        assertTrue(context.saveDirectory(directory("Л-791","Л-691","Л-591")))
        assertFalse(prefs.contains("selected"))
        assertFalse(prefs.contains(url(0)))
        assertEquals("saved",prefs.getString(url(2),null))
        assertEquals("other",prefs.getString(url(1),null))
        assertEquals(url(2),prefs.getString("watch",null))
        assertFalse(prefs.directoryDue())
        assertTrue(prefs.directoryDue(prefs.getLong("groupsSaved",0)+86_400_000))
    }
    @Test fun rejectPartialOrDuplicateDirectory() {
        val original = prefs.all
        assertFalse(context.saveDirectory(directory("Л-791")))
        assertFalse(context.saveDirectory(directory("Л-591","Л-791").put("Л-591",url(1))))
        assertEquals(original,prefs.all)
    }
    @Test fun graduateWithSubscription() {
        assertTrue(context.saveDirectory(directory("Л-491","Л-791","Л-691")))
        assertEquals("Л-491",prefs.getString("selected",null))
        assertFalse(prefs.contains("watch"))
        assertFalse(prefs.contains("watchGroup"))
        assertFalse(prefs.contains(url(1)))
    }
}
