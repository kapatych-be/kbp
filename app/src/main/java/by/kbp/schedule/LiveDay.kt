package by.kbp.schedule

import android.app.*
import android.content.*
import android.os.Build
import android.os.Bundle
import org.json.*
import java.time.*

internal const val DETAILS_ONLY = "raspDetailsOnly"
internal const val CLOCK = "by.kbp.schedule.CLOCK"
private const val LIVE_ID = 8150

internal fun Context.savedRasp(group: String): RaspData? = runCatching {
    val raw = JSONObject(schedulePrefs.getString("rasp:$group", null) ?: return null)
    RaspData(raw.getJSONArray("weeks"),raw.getString("saved"),raw.getLong("timestamp"))
}.getOrNull()

internal fun RaspData.day(date: LocalDate): JSONObject? {
    if (date.dayOfWeek == DayOfWeek.SUNDAY) return null
    val start = date.with(DayOfWeek.MONDAY)
    return (0 until weeks.length()).map { weeks.getJSONObject(it) }
        .find { it.optString("monday") == start.toString() }
        ?.getJSONArray("days")?.getJSONObject(date.dayOfWeek.value-1)
}

internal fun JSONArray.entries() = List(length()) { getJSONObject(it) }.filterNot { it.optString("subject").cancelled() }
internal fun List<JSONObject>.rooms(n: Int) = filter { it.optInt("number") == n }
    .map { it.optString("room").ifBlank { it.optString("details").substringAfterLast(" · ","") } }
    .filter(String::isNotBlank).distinct().joinToString("/")

private fun Context.primaryToday(home: String, date: LocalDate): JSONArray? = runCatching {
    val prefs = schedulePrefs
    val url = JSONObject(prefs.getString("groups",null) ?: assets.open("groups.json").bufferedReader().use { it.readText() }).getString(home)
    val anchor = LocalDateTime.parse(prefs.getString("time:$url",null),stamp).toLocalDate()
    val data = ScheduleSnapshot.read(prefs.getString(url,null) ?: return null) ?: return null
    (0 until data.length()).map { data.getJSONObject(it) }
        .find { weekStart(it.optString("title"),anchor) == date.with(DayOfWeek.MONDAY) }
        ?.getJSONArray("days")?.getJSONObject(date.dayOfWeek.value-1)?.getJSONArray("lessons")
}.getOrNull()

// Boundary alarms only. Android drives the countdown without a polling service.
internal fun Context.scheduleClock(widget: Boolean) {
    val prefs = schedulePrefs
    val home = prefs.getString("selected",null).orEmpty()
    val manager = getSystemService(NotificationManager::class.java)
    val alarms = getSystemService(AlarmManager::class.java)
    val pending = PendingIntent.getBroadcast(this,0,Intent(this,ScheduleWidget::class.java).setAction(CLOCK),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
    alarms.cancel(pending)
    val live = prefs.getBoolean("live",false) && manager.areNotificationsEnabled()
    if (home.isBlank() || (!live && !widget)) {
        manager.cancel(LIVE_ID)
        return
    }
    val now = LocalDateTime.now(zone)
    val today = now.toLocalDate()
    val mode = prefs.scheduleSource()
    val rasp = savedRasp(home)
    val day = rasp?.day(today)
    val entries = if (day == null) emptyList() else
        (primaryToday(home,today).takeUnless { mode == ScheduleSource.RASP }
            ?: day.getJSONArray("lessons").takeIf { mode == ScheduleSource.AUTO || mode == ScheduleSource.RASP })
            ?.entries().orEmpty()
    val minute = now.toLocalTime().toSecondOfDay()/60
    val line = Timeline(entries.map { it.getInt("number") },day?.optJSONObject("times").bells(),minute)
    fun epoch(m: Int) = today.atStartOfDay(zone).plusMinutes(m.toLong()).toInstant().toEpochMilli()
    val evening = prefs.getInt("widgetHour",18)*60
    val boundary = (line.schedule.flatMap { listOf(it.start,it.end) } + listOf(evening,1440)).filter { it > minute }.min()
    // Never ask for exact-alarm access or wake a sleeping device.
    if (Build.VERSION.SDK_INT < 31 || alarms.canScheduleExactAlarms()) {
        try {
            alarms.setExact(AlarmManager.RTC,epoch(boundary),pending)
        } catch (_: SecurityException) {
            alarms.set(AlarmManager.RTC,epoch(boundary),pending)
        }
    } else alarms.set(AlarmManager.RTC,epoch(boundary),pending)
    val slot = line.active
    if (!live || slot == null) {
        manager.cancel(LIVE_ID)
        return
    }
    val channel = NotificationChannel("live_pair","Ход пары",NotificationManager.IMPORTANCE_LOW)
    manager.createNotificationChannel(channel)
    val title = entries.filter { it.optInt("number") == slot.number }.joinToString(" / ") { it.getString("subject") }
    val room = entries.rooms(slot.number)
    val open = PendingIntent.getActivity(this,LIVE_ID,Intent(this,MainActivity::class.java)
        .putExtra("openGroup",home).addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
    val end = epoch(slot.end)
    val builder = Notification.Builder(this,channel.id).setSmallIcon(R.drawable.ic_schedule)
        .setContentTitle(title).setContentText(listOf(home,slot.text,room.takeIf(String::isNotEmpty)?.let { "ауд. $it" })
            .filterNotNull().joinToString(" · "))
        .setContentIntent(open).setOngoing(true).setOnlyAlertOnce(true)
        .setWhen(end).setShowWhen(true).setUsesChronometer(true).setChronometerCountDown(true)
        .setTimeoutAfter((end-System.currentTimeMillis()).coerceAtLeast(1L))
    if (Build.VERSION.SDK_INT >= 36) {
        builder.addExtras(Bundle().apply { putBoolean("android.requestPromotedOngoing",true) })
    }
    try { manager.notify(LIVE_ID,builder.build()) } catch (_: SecurityException) { manager.cancel(LIVE_ID) }
}
