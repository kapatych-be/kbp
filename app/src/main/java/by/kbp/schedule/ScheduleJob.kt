package by.kbp.schedule

import android.app.*
import android.app.job.*
import android.content.*
import android.os.*
import android.webkit.*
import org.json.*
import kotlinx.coroutines.*
import java.time.*
import java.time.format.DateTimeFormatter

private const val JOB = 591
private const val CHANNEL = "schedule_changes"
internal val stamp = DateTimeFormatter.ofPattern("dd.MM.yyyy HH:mm")
private val shortDate = DateTimeFormatter.ofPattern("dd.MM")
internal val Context.schedulePrefs get() = getSharedPreferences("schedule", Context.MODE_PRIVATE)

internal fun Context.alertsAllowed(): Boolean {
    val manager = getSystemService(NotificationManager::class.java)
    return manager.areNotificationsEnabled() &&
        manager.getNotificationChannel(CHANNEL)?.importance != NotificationManager.IMPORTANCE_NONE
}

internal fun SharedPreferences.subscriptions(directory: JSONObject? = null): Map<String,String> = buildMap {
    val url = getString("watch",null)
    val name = getString("watchGroup",null)
        ?: directory?.keys()?.asSequence()?.firstOrNull { directory.optString(it) == url }
        ?: getString("selected",null)
    if (url != null && name != null) put(name,url)
    val extra = runCatching { JSONObject(getString("otherWatches","{}")!!) }.getOrNull()
    extra?.keys()?.forEach { put(it,extra.getString(it)) }
}

internal fun Context.saveSubscriptions(groups: Map<String,String>) {
    val prefs = schedulePrefs
    val manager = getSystemService(NotificationManager::class.java)
    for (removed in prefs.subscriptions().keys - groups.keys) {
        manager.cancel(removed,1)
        manager.cancel(removed,2)
    }
    val first = groups.entries.firstOrNull()
    if (groups.isEmpty()) getSystemService(JobScheduler::class.java).cancel(JOB)
    if (prefs.getString("watch",null) != first?.value) {
        manager.cancel(1)
        manager.cancel(2)
    }
    prefs.edit().putString("watch",first?.value).putString("watchGroup",first?.key)
        .putString("otherWatches",JSONObject(groups.filterKeys { it != first?.key }).toString()).apply()
}

internal fun Context.setAlerts(enabled: Boolean, url: String, group: String) {
    val scheduler = getSystemService(JobScheduler::class.java)
    val manager = getSystemService(NotificationManager::class.java)
    val current = schedulePrefs.subscriptions()
    if (!enabled) {
        saveSubscriptions(current - group)
        return
    }
    require(allowed(url) && group.isNotBlank())
    manager.createNotificationChannel(NotificationChannel(CHANNEL,"Изменения расписания",
        NotificationManager.IMPORTANCE_DEFAULT))
    val job = JobInfo.Builder(JOB,ComponentName(this,ScheduleJob::class.java))
        .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY)
        .setRequiresBatteryNotLow(true)
        .setPersisted(true)
        .setPeriodic(30 * 60 * 1000L)
        .build()
    if (scheduler.getPendingJob(JOB) == null) check(scheduler.schedule(job) == JobScheduler.RESULT_SUCCESS)
    saveSubscriptions(current + (group to url))
}

internal fun plan(weeks: JSONArray, anchor: LocalDate, confirmedOnly: Boolean = false): Plan = buildMap {
    for (i in 0 until weeks.length()) {
        val week = weeks.getJSONObject(i)
        val start = weekStart(week.optString("title"),anchor) ?: continue
        val days = week.getJSONArray("days")
        for (day in 0..5) {
            val entry = days.getJSONObject(day)
            if (confirmedOnly && !entry.optBoolean("published",true)) continue
            val lessons = entry.getJSONArray("lessons")
            val slots = (0 until lessons.length()).map { lessons.getJSONObject(it) }
                .groupBy { it.getString("number") }
                .mapValues { (_, entries) -> entries.map {
                    val details = it.optString("details").spaceInitials().pairWording()
                    val room = it.optString("room")
                    val parts = listOf(it.getString("subject").pairWording(),details,
                        room.takeUnless { value -> details.split(" · ").contains(value) }.orEmpty())
                    parts.filter(String::isNotBlank).joinToString(" · ")
                }.sorted().joinToString(" / ") }
            put(start.plusDays(day.toLong()),slots)
        }
    }
}

// Both the foreground WebView and JobService deliver results on the main thread.
internal fun Context.acceptOnline(group: String, url: String, data: JSONArray): String =
    prepareOnline(group, url, data).invoke()

// Prepare the expensive comparison off the UI thread. Only commit after the
// caller has checked that this request still owns the current revision.
internal fun Context.prepareOnline(group: String, url: String, data: JSONArray, transferValidated: Boolean = false, raspRaw: String? = null): () -> String {
    val prefs = schedulePrefs
    val now = LocalDateTime.now(zone)
    val saved = now.format(stamp)
    val secondary = raspRaw != null
    val record = if (secondary) "rasp:$group" else group
    val backup = if (secondary) savedRasp(group) else null
    val previous = if (secondary) backup?.weeks?.toString() else prefs.getString(url,null)
    val time = if (secondary) backup?.saved else prefs.getString("time:$url",null)
    val encoded = data.toString()
    val old = if (previous != null && previous != encoded)
        ScheduleSnapshot.read(previous) else null
    val editor = prefs.edit()
    if (old != null && !secondary) {
        editor.putString("backup:$url",previous).putString("backupTime:$url",time)
    }
    val today = now.toLocalDate()
    val anchor = time?.let { runCatching { LocalDateTime.parse(it,stamp).toLocalDate() }.getOrNull() }
    if (anchor != null && old != null) {
        editor.putString("archive:$record",archiveWeeks(old,anchor,data,today,time.orEmpty(),prefs.getString("archive:$record",null)))
    }
    val prior = if (old != null && anchor != null && !time.startsWith("из файла")) plan(old, anchor) else null
    val current = if (prior != null) plan(data, today, confirmedOnly = true) else emptyMap()
    val delta = if (prior == null) emptyList() else differences(prior, current)
    if (prior != null) {
        if (delta.isNotEmpty()) {
            val history = JSONArray()
            for (change in delta.take(100)) {
                history.put(JSONObject().put("saved",saved).put("date",change.date.toString())
                    .put("slot",change.slot).put("before",change.before).put("after",change.after))
            }
            val older = prefs.historyFor(record)
            for (i in 0 until minOf(older.length(), 100 - history.length())) history.put(older.get(i))
            editor.putString("history:$record",history.toString())
        }
    }
    return commit@{
        if ((prefs.scheduleSource() == ScheduleSource.RASP) != secondary) return@commit saved
        if (delta.isNotEmpty()) {
            val pending = prefs.getStringSet("unread:$record", emptySet()).orEmpty()
                .filter { it.substringBefore('/') >= today.toString() }.toMutableSet()
            delta.filter { !it.date.isBefore(today) }.forEach { pending.add("${it.date}/${it.slot}") }
            editor.putStringSet("unread:$record", pending)
        }
        if (transferValidated) ScheduleSnapshot.publishValidated(encoded, data)
        editor.putString(url,raspRaw ?: encoded).putString("time:$url",saved)
            .putLong("lastOnline:$url",System.currentTimeMillis()).putLong("revision:$url",System.nanoTime()).apply()
        if (prefs.getString("selected",null) == group) refreshWidgets()
        val watched = prefs.subscriptions()[group]
        if (prior == null || watched == null || (!secondary && watched != url) || !alertsAllowed()) return@commit saved
        val updates = changes(prior, current, today).filter {
            it.allowedBy(today, prefs.getBoolean("alert:$group:replace", true),
                prefs.getBoolean("alert:$group:cancel", true), prefs.getBoolean("alert:$group:week", true))
        }
        updates.groupBy { it.date == studyDate(today.plusDays(1)) }.forEach { (next, entries) ->
            val id = if (next) 1 else 2
            val date = entries.first().date
            val period = if (next) "на ${date.format(shortDate)}" else "на следующую неделю"
            val body = entries.sortedWith(compareBy({ it.date }, { it.slot.toInt() }))
                .joinToString("\n") { change ->
                    val summary = change.after ?: "отмена · ${change.before}"
                    "${change.date.format(shortDate)} · ${change.slot}-я пара — $summary"
                }.take(3500)
            try {
                postScheduleAlert(id, group, date, "$group · Изменения $period", body)
            } catch (_: SecurityException) { /* Permission revoked during refresh. */ }
        }
        saved
    }
}

private fun Context.postScheduleAlert(id: Int, group: String, date: LocalDate, title: String, body: String) {
    val intent = Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP)
        .setData(android.net.Uri.Builder().scheme("kbp").authority("alert").appendPath(group).build())
        .putExtra("openDate",date.toEpochDay()).putExtra("openGroup",group)
    val tap = PendingIntent.getActivity(this,id,intent,PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
    val notification = Notification.Builder(this,CHANNEL)
        .setSmallIcon(R.drawable.ic_schedule).setContentTitle(title)
        .setContentText(body.lineSequence().first()).setStyle(Notification.BigTextStyle().bigText(body))
        .setContentIntent(tap).setAutoCancel(true).build()
    val manager = getSystemService(NotificationManager::class.java)
    if (id in 1..2) manager.notify(group,id,notification) else manager.notify(id,notification)
}

internal fun Context.previewAlert(group: String, week: Boolean) {
    val manager = getSystemService(NotificationManager::class.java)
    manager.createNotificationChannel(NotificationChannel(CHANNEL, "Изменения расписания",
        NotificationManager.IMPORTANCE_DEFAULT))
    check(alertsAllowed())
    val today = LocalDate.now(zone)
    val day = if (week) today.with(java.time.temporal.TemporalAdjusters.next(DayOfWeek.MONDAY))
        else studyDate(today.plusDays(1))
    val period = if (week) "следующая неделя" else day.format(shortDate)
    val example = if (week) "3-я пара отменена" else "2-я пара перенесена в аудиторию 301"
    postScheduleAlert(if (week) 102 else 101, group, day, "Тест · $group · $period",
        "Пример на ${day.format(shortDate)}: $example. Расписание не изменилось.")
}

class ScheduleJob : JobService() {
    private var refresh: OnlineRefresh? = null
    private var browser: WebView? = null
    private var download: Job? = null
    private fun stop() {
        download?.cancel()
        download = null
        refresh?.cancel()
        refresh = null
        val old = browser
        browser = null
        old?.destroy()
    }
    override fun onStopJob(params: JobParameters): Boolean {
        stop()
        return false
    }
    override fun onStartJob(params: JobParameters): Boolean {
        if (!alertsAllowed()) return false
        val battery = getSystemService(BatteryManager::class.java)
        if (!battery.isCharging && battery.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY) in 0..15)
            return false
        val saver = getSystemService(PowerManager::class.java).isPowerSaveMode
        val local = LocalDateTime.now(zone)
        val low = !battery.isCharging && battery.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY) in 16..30
        val secondary = schedulePrefs.scheduleSource() == ScheduleSource.RASP
        val queue = schedulePrefs.subscriptions().entries.sortedBy {
            schedulePrefs.getLong("attemptJob:" + (if (secondary) "rasp:${it.key}" else it.value),0L)
        }.iterator()
        fun advance(): Boolean {
            if (secondary != (schedulePrefs.scheduleSource() == ScheduleSource.RASP)) return false
            while (queue.hasNext()) {
                val (group,url) = queue.next()
                if (!allowed(url) || schedulePrefs.subscriptions()[group] != url) continue
                val now = System.currentTimeMillis()
                val key = if (secondary) "rasp:$group" else url
                val last = maxOf(schedulePrefs.getLong("lastOnline:$key",0L),
                    schedulePrefs.getLong("attemptJob:$key",0L))
                val bells = savedRasp(group)?.day(local.toLocalDate())?.optJSONObject("times").bells()
                val interval = refreshMinutes(local,saver || low,bells) * 60_000L
                if (now - last in 0L until interval) continue
                if (secondary) {
                    schedulePrefs.edit().putLong("attemptJob:$key",now).apply()
                    download = CoroutineScope(Dispatchers.Main).launch {
                        val today = local.toLocalDate()
                        try {
                            val id = withContext(Dispatchers.IO) { raspDirectory(true,today)[group]?.id }
                            if (id != null) loadBackup(group,id,studyDate(today).with(DayOfWeek.MONDAY),savedRasp(group))
                        } catch (e: CancellationException) {
                            throw e
                        } catch (e: Exception) {
                            android.util.Log.w("ScheduleJob","Не удалось обновить rasp.kbp.by",e)
                        }
                        if (isActive && !advance()) jobFinished(params,false)
                    }
                    return true
                }
                val view = runCatching { WebView(this) }.getOrNull() ?: return false
                browser = view
                schedulePrefs.edit().putLong("attemptJob:$url",now).apply()
                refresh = OnlineRefresh(view,url,group) {
                    if (browser === view) {
                        stop()
                        if (!advance()) jobFinished(params,false)
                    }
                }
                refresh?.start()
                return true
            }
            return false
        }
        return advance()
    }
}
