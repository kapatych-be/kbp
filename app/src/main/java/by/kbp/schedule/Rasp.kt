package by.kbp.schedule

import android.content.Context
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalContext
import kotlinx.coroutines.*
import org.json.*
import java.net.HttpURLConnection
import java.net.URL
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.DayOfWeek
import java.time.format.DateTimeFormatter
import java.util.Locale

internal const val RASP = "https://rasp.kbp.by/"
internal data class RaspGroup(val id: String, val course: Int)
private val groupLink = Regex("""href="/schedule[?]group=([a-zA-Z0-9_-]+)"[^>]*>""")
private val label = Regex("""<span[^>]*>([А-ЯЁа-яё]+-[0-9]{3})</span>\s*<span[^>]*>([1-4])\s+курс</span>""")

internal fun parseRaspGroups(html: String): Map<String, RaspGroup> = buildMap {
    for (link in groupLink.findAll(html)) {
        val end = html.indexOf("</a>", link.range.last)
        if (end < 0) continue
        val match = label.find(html.substring(link.range.last, end)) ?: continue
        val (_, name, year) = match.groupValues
        require(put(name, RaspGroup(link.groupValues[1], year.toInt())) == null)
    }
}

private fun JSONArray.objects() = List(length()) { getJSONObject(it) }
private val clock = Regex("""(?:[01]\d|2[0-3]):[0-5]\d""")
private val dateText = DateTimeFormatter.ofPattern("d MMMM", Locale.forLanguageTag("ru"))

internal fun parseRaspWeek(html: String, name: String, id: String, start: LocalDate): JSONObject {
    // Decode the public page's embedded JSON as text. Never execute remote scripts.
    val payload = buildString {
        for (part in html.split("self.__next_f.push([1,").drop(1)) {
            append(JSONTokener(part).nextValue() as String)
        }
    }
    val offset = payload.indexOf("{\"baseEntries\":")
    require(offset >= 0)
    val raw = JSONTokener(payload.substring(offset)).nextValue() as JSONObject
    require(raw.getString("mode") == "group" && start.dayOfWeek == DayOfWeek.MONDAY)
    val loaded = raw.optJSONArray("loadedDays")?.let { values ->
        (0 until values.length()).map { values.getString(it).removePrefix("\$D").substringBefore('T') }.toSet()
    }
    val dates = raw.getJSONArray("weekDates")
    val bells = raw.getJSONArray("bellTimesByDay")
    require(dates.length() == 6 && bells.length() == 6)
    val base = raw.getJSONArray("baseEntries").objects()
    val changes = raw.getJSONArray("substitutions").objects()
    val extra = raw.getJSONArray("extraLessons").objects()
    require(base.isNotEmpty())
    for (entry in base + changes + extra) {
        require(entry.getString("groupId") == id && entry.getJSONObject("group").getString("name") == name)
        require(entry.getInt("lessonNumber") in 1..24)
    }
    require(base.all { it.getInt("dayOfWeek") in 1..6 })
    val days = JSONArray()
    val originals = JSONArray()
    val names = listOf("Пн","Вт","Ср","Чт","Пт","Сб")
    fun lessons(entries: List<JSONObject>): JSONArray {
        val list = JSONArray()
        for (item in entries.sortedBy { it.getInt("lessonNumber") }) {
            val teacher = item.optJSONObject("teacher")?.optString("name").orEmpty().trim()
                .split(Regex("\\s+")).filter { it.isNotBlank() }
            val short = teacher.take(1).joinToString("") + if (teacher.size > 1)
                " " + teacher.drop(1).joinToString("") { it.take(1) + "." } else ""
            val room = if (item.isNull("room")) "" else item.optString("room")
            val sub = item.optString("subgroup").takeIf { it.isNotBlank() && it != "null" }
            val details = listOfNotNull(short, sub, room).filter { it.isNotEmpty() }.joinToString(" · ")
            list.put(JSONObject().put("number",item.getInt("lessonNumber").toString())
                .put("subject",item.getJSONObject("subject").getString("name"))
                .put("fullTeacher",teacher.joinToString(" ")).put("added",item.has("date")).put("details",details).put("room",room))
        }
        return list
    }
    for (i in 0..5) {
        val date = start.plusDays(i.toLong()).toString()
        require(dates.getString(i).removePrefix("\$D").substringBefore('T') == date)
        val original = base.filter { it.getInt("dayOfWeek") == i + 1 }
        val replacements = changes.filter { it.getString("date") == date }
        val actual = original.filterNot { lesson ->
            replacements.any { it.getInt("lessonNumber") == lesson.getInt("lessonNumber") &&
                (it.optString("subgroup").isBlank() || it.optString("subgroup") == lesson.optString("subgroup")) }
        } + replacements.filterNot { it.getBoolean("cancelled") } + extra.filter { it.getString("date") == date }
        val times = JSONObject()
        val dayBells = bells.getJSONObject(i)
        for (slot in dayBells.keys()) {
            val pair = dayBells.getJSONObject(slot)
            val a = pair.getString("startTime")
            val b = pair.getString("endTime")
            if (clock.matches(a) && clock.matches(b) && a < b) times.put(slot, "$a–$b")
        }
        originals.put(lessons(original))
        days.put(JSONObject().put("published",loaded?.contains(date)).put("name",names[i]).put("lessons",lessons(actual)).put("times",times))
    }
    val title = "${start.dayOfMonth} — ${start.plusDays(5).format(dateText)}"
    val result = JSONObject().put("title",title).put("days",days).put("monday",start.toString())
    if (changes.isNotEmpty() || extra.isNotEmpty()) result.put("original", originals)
    require(validWeeks(JSONArray().put(result)))
    return result
}

internal fun readRasp(query: String = ""): String {
    val request = URL(RASP + query).openConnection() as HttpURLConnection
    return try {
        request.connectTimeout = 5000
        request.readTimeout = 8000
        request.instanceFollowRedirects = false
        request.setRequestProperty("Accept","text/html")
        require(request.responseCode == 200)
        request.inputStream.bufferedReader().use { reader ->
            val block = CharArray(8192)
            buildString {
                while (true) {
                    val n = reader.read(block)
                    if (n < 0) break
                    require(length + n <= 2_000_000)
                    append(block, 0, n)
                }
            }
        }
    } finally { request.disconnect() }
}

internal data class RaspData(val weeks: JSONArray, val saved: String, val timestamp: Long) {
    fun times(start: LocalDate?, day: Int): JSONObject? {
        if (start == null) return null
        return weeks.objects().firstOrNull { it.optString("monday") == start.toString() }
            ?.getJSONArray("days")?.getJSONObject(day)?.optJSONObject("times")
    }
}

internal fun Context.raspDirectory(online: Boolean, today: LocalDate): Map<String,RaspGroup> {
    val prefs = schedulePrefs
    val saved = prefs.getLong("raspIndexTime", 0)
    if (online && (prefs.getInt("raspYear",0) != academicYear(today) ||
        System.currentTimeMillis() - saved !in 0L until 86_400_000L)) {
        val groups = runCatching { parseRaspGroups(readRasp()) }.getOrNull()
        if (groups != null && groups.size >= 10) {
            val index = JSONObject()
            groups.forEach { (name, value) -> index.put(name, "${value.id}:${value.course}") }
            prefs.edit().putString("raspIndex", index.toString()).putLong("raspIndexTime", System.currentTimeMillis())
                .putInt("raspYear", academicYear(today)).apply()
            return groups
        }
    }
    if (prefs.getInt("raspYear",0) != academicYear(today)) return emptyMap()
    val index = JSONObject(prefs.getString("raspIndex","{}")!!)
    return index.keys().asSequence().associateWith {
        val info = index.getString(it)
        RaspGroup(info.substringBefore(':'),info.substringAfter(':').toInt())
    }
}

@Composable
internal fun rememberRaspDirectory(online: Boolean, today: LocalDate): Map<String,RaspGroup> {
    val context = LocalContext.current.applicationContext
    val value by produceState(emptyMap<String,RaspGroup>(), online, today) {
        withContext(Dispatchers.IO) {
            value = context.raspDirectory(false, today)
            if (online) value = context.raspDirectory(true, today)
        }
    }
    return value
}

@Composable
internal fun rememberRasp(group: String, id: String?, today: LocalDate, online: Boolean, reload: Int, status: (Boolean, Boolean) -> Unit): RaspData? {
    val context = LocalContext.current.applicationContext
    val prefs = context.schedulePrefs
    val monday = studyDate(today).with(DayOfWeek.MONDAY)
    var result by remember(group, id, monday) { mutableStateOf<RaspData?>(null) }
    LaunchedEffect(group, id, monday, online, reload) {
        if (group.isBlank()) return@LaunchedEffect
        status(true,false)
        val key = "rasp:$group"
        val cached = withContext(Dispatchers.IO) {
            runCatching {
                val value = JSONObject(prefs.getString(key,null)!!)
                require(id == null || value.getString("id") == id)
                val data = value.getJSONArray("weeks")
                require(validWeeks(data))
                val remaining = JSONArray()
                repeat(data.length()) { i ->
                    val week = data.getJSONObject(i)
                    if (week.getString("monday") >= monday.toString()) remaining.put(week)
                }
                require(remaining.length() > 0 && remaining.getJSONObject(0).getString("monday") == monday.toString())
                RaspData(remaining, value.getString("saved"),value.getLong("timestamp"))
            }.getOrNull()
        }
        result = cached
        if (id == null || !online || cached != null && cached.weeks.length() == 2 && reload == 0 &&
            System.currentTimeMillis() - cached.timestamp in 0L until 120_000L) {
            status(false,!online || id == null)
            return@LaunchedEffect
        }
        val fresh = context.loadBackup(group,id,monday,cached)
        if (fresh != null) result = fresh
        status(false,fresh == null)
    }
    return result
}

internal suspend fun Context.loadBackup(group:String,id:String,monday:LocalDate,cached:RaspData?):RaspData? {
    val prefs = schedulePrefs
    val key = "rasp:$group"
    val baseline = prefs.getString(key,null)
    val fresh = withContext(Dispatchers.IO) {
            val weeks = JSONArray()
            for (week in listOf(monday,monday.plusWeeks(1))) {
                ensureActive()
                val data = runCatching { parseRaspWeek(readRasp("?group=$id&week=$week"),group,id,week) }.getOrNull()
                if (data == null) break
                weeks.put(data)
            }
            if (weeks.length() == 0 || weeks.length() < (cached?.weeks?.length() ?: 0)) null else {
                val stampText = LocalDateTime.now(zone).format(stamp)
                val now = System.currentTimeMillis()
                val raw = JSONObject().put("weeks",weeks).put("id",id).put("monday",monday.toString())
                    .put("saved",stampText).put("timestamp",now).toString()
                raw to RaspData(weeks,stampText,now)
            }
        }
    currentCoroutineContext().ensureActive()
    val now = System.currentTimeMillis()
    val edit = prefs.edit().putLong("raspQuery",now).putString("raspStatus","$group · " +
        when (fresh?.second?.weeks?.length()) {
            2 -> "Доступен"
            1 -> "Загружена одна неделя"
            else -> "Не удалось обновить"
        })
    if (fresh != null) {
        val commit = if (prefs.scheduleSource() == ScheduleSource.RASP) withContext(Dispatchers.Default) {
            prepareOnline(group,key,fresh.second.weeks,raspRaw = fresh.first)
        } else null
        if (prefs.getString(key,null) != baseline) return savedRasp(group)
        if (commit != null) commit() else edit.putString(key,fresh.first)
        edit.putLong("raspSuccess",now)
    }
    edit.apply()
    if (fresh != null && prefs.getString("selected", null) == group) refreshWidgets()
    return fresh?.second
}

@Composable
internal fun WarmGroups(active:String, names:List<String>, directory:Map<String,RaspGroup>,today:LocalDate,online:Boolean) {
    val context = LocalContext.current.applicationContext
    LaunchedEffect(active,names,directory,today,online) {
        if (!online || directory.isEmpty()) return@LaunchedEffect
        val network = context.getSystemService(android.net.ConnectivityManager::class.java)
        val power = context.getSystemService(android.os.PowerManager::class.java)
        val battery = context.getSystemService(android.os.BatteryManager::class.java)
        val monday = studyDate(today).with(DayOfWeek.MONDAY)
        delay(4000)
        for (name in names.distinct().filter { it.isNotBlank() && it != active }) {
            val id = directory[name]?.id ?: continue
            if (network.isActiveNetworkMetered || power.isPowerSaveMode ||
                !battery.isCharging && battery.getIntProperty(android.os.BatteryManager.BATTERY_PROPERTY_CAPACITY) in 0..20) break
            val cached = withContext(Dispatchers.IO) { context.savedRasp(name) }?.takeIf { it.day(monday) != null }
            if (cached != null && cached.day(monday.plusWeeks(1)) != null &&
                System.currentTimeMillis()-cached.timestamp in 0L until 3600000L) continue
            context.loadBackup(name,id,monday,cached)
            delay(1500)
        }
    }
}
