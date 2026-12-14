package by.kbp.schedule

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.content.res.ColorStateList
import android.os.Build
import androidx.compose.ui.graphics.toArgb
import android.os.Bundle
import android.widget.RemoteViews
import android.view.View
import org.json.JSONArray
import org.json.JSONObject
import java.time.LocalDateTime
import java.time.LocalDate
import android.net.Uri

private const val MOVE_DAY = "by.kbp.schedule.MOVE_DAY"
private fun dayKey(id: Int) = "widgetDay:$id"


class MiniWidget : ScheduleWidget()

open class ScheduleWidget : AppWidgetProvider() {
    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) {
        context.scheduleClock(ids.isNotEmpty() || manager.getAppWidgetIds(ComponentName(context,MiniWidget::class.java)).isNotEmpty())
        ids.forEach { manager.updateAppWidget(it, context.widgetViews(manager.getAppWidgetOptions(it), id = it, mini = this is MiniWidget)) }
    }

    override fun onAppWidgetOptionsChanged(context: Context, manager: AppWidgetManager, id: Int, options: Bundle) {
        manager.updateAppWidget(id, context.widgetViews(options, id = id, mini = this is MiniWidget))
    }

    override fun onDeleted(context: Context, ids: IntArray) {
        val edit = context.schedulePrefs.edit()
        ids.forEach { edit.remove(dayKey(it)) }
        edit.apply()
    }

    override fun onReceive(context: Context, intent: Intent) {
        when (intent.action) {
            MOVE_DAY -> {
                val id = intent.getIntExtra(AppWidgetManager.EXTRA_APPWIDGET_ID,-1)
                val manager = AppWidgetManager.getInstance(context)
                if (id !in manager.getAppWidgetIds(ComponentName(context,ScheduleWidget::class.java))) return
                context.schedulePrefs.edit().putString(dayKey(id),intent.getStringExtra("selection")).apply()
                onUpdate(context,manager,intArrayOf(id))
            }
            CLOCK, Intent.ACTION_BOOT_COMPLETED, Intent.ACTION_MY_PACKAGE_REPLACED,
            Intent.ACTION_DATE_CHANGED, Intent.ACTION_TIME_CHANGED, Intent.ACTION_TIMEZONE_CHANGED -> context.refreshWidgets()
            else -> super.onReceive(context,intent)
        }
    }
}

internal fun Context.refreshWidgets() {
    val manager = AppWidgetManager.getInstance(this)
    val ids = manager.getAppWidgetIds(ComponentName(this, ScheduleWidget::class.java))
    ScheduleWidget().onUpdate(this,manager,ids)
    val small = manager.getAppWidgetIds(ComponentName(this,MiniWidget::class.java))
    for (id in small) manager.updateAppWidget(id,widgetViews(manager.getAppWidgetOptions(id),id=id,mini=true))
}

internal fun Context.widgetViews(options: Bundle, now: LocalDateTime = LocalDateTime.now(zone), id: Int = 0, mini:Boolean = false): RemoteViews {
    val prefs = schedulePrefs
    val home = prefs.getString("selected",null).orEmpty()
    val today = widgetDate(now, prefs.getInt("widgetHour", 18))
    val compact = mini || prefs.getBoolean("widgetCompact", false)
    val teachers = !mini && prefs.getBoolean("widgetTeacher", false)
    val dayScope = "$home/${now.toLocalDate()}/"
    val hour = prefs.getInt("widgetHour",18)
    val scope = dayScope + if (hour >= 0) "$today/" else ""
    val selected = prefs.getString(dayKey(id),null)?.takeIf {
        it.startsWith(scope) || (now.hour < hour && it.startsWith(dayScope) && it.count { c -> c == '/' } == 2)
    }
        ?.substringAfterLast('/')?.let { runCatching { LocalDate.parse(it) }.getOrNull() }
    var target = today
    val dark = when (prefs.getString("theme","system")) {
        "dark" -> true
        "light" -> false
        else -> resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK == Configuration.UI_MODE_NIGHT_YES
    }
    val view = RemoteViews(packageName, R.layout.schedule_widget)
    val colors = scheduleColors(dark)
    val ink = colors.onSurface.toArgb()
    fun RemoteViews.tint(id: Int, color: Int) {
        if (Build.VERSION.SDK_INT >= 31) setColorStateList(id, "setBackgroundTintList", ColorStateList.valueOf(color))
    }
    view.removeAllViews(R.id.widget_rows)
    val launch = Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP)
        .setData(Uri.parse("kbp://widget/$id"))
    var title = ""
    var body = "Откройте группу и нажмите звезду"
    var status = "Выбрать группу  ›"
    var stale = false
    if (home.isNotBlank()) {
        body = "Откройте расписание для обновления"
        status = "Нет сохранённых данных"
        val url = runCatching {
            JSONObject(prefs.getString("groups",null) ?: assets.open("groups.json").bufferedReader().use { it.readText() })
                .getString(home)
        }.getOrNull()
        val mode = prefs.scheduleSource()
        val snapshot = if (mode == ScheduleSource.RASP) null else listOf("" to "time:", "backup:" to "backupTime:").firstNotNullOfOrNull { (prefix, time) ->
            val saved = prefs.getString(time + url,null) ?: return@firstNotNullOfOrNull null
            val json = prefs.getString(prefix + url, null) ?: return@firstNotNullOfOrNull null
            ScheduleSnapshot.read(json)?.let { saved to it }
        }
        val backup = savedRasp(home)
        val limited = mode == ScheduleSource.DETAILS
        val names = if (limited) backup?.subjectNames() else null
        val reserve = if (snapshot == null && (mode == ScheduleSource.AUTO || mode == ScheduleSource.RASP)) backup else null
        val archive = mode == ScheduleSource.AUTO && reserve == null && snapshot == null && home == "Л-591" && url?.endsWith("id=28") == true
        val data = snapshot?.second ?: reserve?.weeks ?: if (archive)
            JSONArray(assets.open("sample28.json").bufferedReader().use { it.readText() }) else null
        if (data != null) {
            val saved = snapshot?.first ?: reserve?.saved.orEmpty()
            val anchor = if (archive) LocalDate.of(2026,12,14) else runCatching {
                LocalDateTime.parse(saved.takeLast(16),stamp).toLocalDate()
            }.getOrDefault(today)
            val dates = sortedMapOf<LocalDate, JSONObject>()
            for (i in 0 until data.length()) {
                val week = data.getJSONObject(i)
                val monday = weekStart(week.optString("title"),anchor) ?: continue
                val days = week.getJSONArray("days")
                for (d in 0 until days.length()) dates[monday.plusDays(d.toLong())] = days.getJSONObject(d)
            }
            target = selected?.takeIf { dates.containsKey(it) } ?: today
            val day = dates[target]
            fun move(button: Int, date: LocalDate?) {
                view.setViewVisibility(button,View.VISIBLE)
                view.setTextColor(button,if (date == null) colors.outlineVariant.toArgb() else colors.primary.toArgb())
                view.setBoolean(button,"setEnabled",date != null)
                val intent = Intent(this,ScheduleWidget::class.java).setAction(MOVE_DAY)
                    .setData(Uri.parse("kbp://day/$id/$button"))
                    .putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID,id)
                    .putExtra("selection", date?.let { scope + it })
                view.setOnClickPendingIntent(button,PendingIntent.getBroadcast(this,0,intent,
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE))
            }
            if (!mini) move(R.id.widget_prev,dates.keys.lastOrNull { it < target })
            if (!mini) move(R.id.widget_next,dates.keys.firstOrNull { it > target })
            stale = archive || freshness(saved, now, true).stale || day == null
            status = when {
                reserve != null -> "rasp.kbp.by · $saved"
                archive -> "Архив за декабрь 2026"
                saved.startsWith("из файла") -> "Из файла · " + saved.takeLast(16)
                stale -> "Устарело · ${saved.take(10)}"
                else -> "Проверено · ${saved.take(5)} в ${saved.takeLast(5)}"
            }
            val raw = day?.getJSONArray("lessons")
            val entries = raw?.entries().orEmpty()
            val bells = if (prefs.getBoolean("showTime",true) && !archive && !saved.startsWith("из файла"))
                backup?.day(target)?.optJSONObject("times").bells() else emptyList()
            val line = Timeline(entries.map { it.getInt("number") }, bells,
                if (target == now.toLocalDate()) now.toLocalTime().toSecondOfDay()/60 else null)
            val focus = line.active ?: line.next?.takeIf { mini || line.inBreak }
            val lessons = if (mini) {
                val remaining = entries.filter { it.optInt("number") >= (focus?.number ?: 0) }.groupBy { it.optInt("number") }
                if (line.complete && line.minute != null && focus == null) JSONArray()
                else JSONArray(remaining.entries.sortedBy { it.key }.take(2).map { (n,items) ->
                    JSONObject().put("number",n).put("room",items.rooms(n))
                        .put("subject",items.joinToString(" / ") { it.getString("subject") })
                        .put("added",items.any { it.optBoolean("added") })
                })
            } else if (focus == null) raw else JSONArray(entries.filter { it.optInt("number") >= focus.number })
            if (focus != null) {
                val deadline = if (line.active == null) focus.start else focus.end
                val remaining = target.atStartOfDay().plusMinutes(deadline.toLong())
                view.setViewVisibility(R.id.widget_countdown,View.VISIBLE)
                view.setTextColor(R.id.widget_countdown,colors.primary.toArgb())
                view.setChronometerCountDown(R.id.widget_countdown,true)
                val room = line.next?.let { entries.rooms(it.number) }.orEmpty()
                val label = if (line.active == null) "До пары" else "До конца"
                val suffix = if (room.isBlank()) "" else " · далее $room"
                view.setChronometer(R.id.widget_countdown,android.os.SystemClock.elapsedRealtime() +
                    java.time.Duration.between(now,remaining).toMillis(), "$label %s$suffix", true)
            } else view.setViewVisibility(R.id.widget_countdown,View.GONE)
            body = when {
                lessons == null -> "На эту дату расписание не сохранено"
                lessons.length() == 0 -> if (mini && entries.isNotEmpty()) "Пары закончились" else "В этот день пар нет"
                else -> {
                    val portrait = resources.configuration.orientation != Configuration.ORIENTATION_LANDSCAPE
                    val minimum = options.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT,180)
                    val maximum = options.getInt(AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT,minimum)
                    val height = if (portrait) maximum else minimum
                    val scale = resources.configuration.fontScale.coerceAtLeast(1f)
                    val available = height - 58 - 35 * scale - (if (focus != null) 20 * scale else 0f)
                    val rowHeight = maxOf(if (compact) 26f else 32f,
                        ((if (compact) 17 else 20) + (if (teachers) 16 else 0)) * scale + (if (compact) 0 else 6))
                    val count = (available / rowHeight).toInt().coerceIn(1,14)
                    val visible = minOf(if (mini) 2 else count,lessons.length())
                    for (i in 0 until visible) {
                        val entry = lessons.getJSONObject(i)
                        val room = entry.optString("room").ifBlank { entry.optString("details").substringAfterLast(" · ","") }
                        val mark = if (focus?.number == entry.optInt("number")) "› " else if (entry.optBoolean("added")) "↻ " else ""
                        val row = RemoteViews(packageName, R.layout.widget_pair)
                        row.setTextViewText(R.id.pair_number,entry.getString("number"))
                        val subject = entry.getString("subject").pairWording()
                        row.setTextViewText(R.id.pair_subject,mark + (names?.resolveSubject(subject)?.name ?: subject))
                        if (compact) {
                            row.setViewPadding(R.id.pair_row, 0, 0, 0, 0)
                            row.setTextViewTextSize(R.id.pair_subject, android.util.TypedValue.COMPLEX_UNIT_SP, 13f)
                        }
                        val teacher = entry.optString("details").spaceInitials().split(" · ").filter { it != room }.joinToString(" · ")
                        if (teachers && teacher.isNotBlank()) {
                            row.setViewVisibility(R.id.pair_teacher, View.VISIBLE)
                            row.setTextViewText(R.id.pair_teacher, teacher)
                            row.setTextColor(R.id.pair_teacher, colors.onSurfaceVariant.toArgb())
                        }
                        row.setTextViewText(R.id.pair_room,room)
                        row.tint(R.id.pair_number, if (mark.isEmpty()) colors.surfaceContainerHighest.toArgb() else colors.tertiaryContainer.toArgb())
                        row.setTextColor(R.id.pair_number, when {
                            Build.VERSION.SDK_INT < 31 -> 0xff113f40.toInt()
                            mark.isNotEmpty() -> colors.onTertiaryContainer.toArgb()
                            else -> ink
                        })
                        row.setTextColor(R.id.pair_subject,if (mark.isEmpty()) ink else colors.tertiary.toArgb())
                        row.setTextColor(R.id.pair_room,ink)
                        view.addView(R.id.widget_rows,row)
                    }
                    val rest = lessons.length() - visible
                    if (rest > 0) status = "Ещё $rest · $status"
                    ""

                }
            }
        }
    }
    if (home.isNotBlank()) {
        val width = options.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH, 280)
        title = if (width < 265 || resources.configuration.fontScale > 1.15f)
            target.format(java.time.format.DateTimeFormatter.ofPattern("dd.MM"))
        else target.format(dayFormat)
        launch.putExtra("openGroup",home).putExtra("openDate",target.toEpochDay())
    }
    if (mini) {
        title = target.format(java.time.format.DateTimeFormatter.ofPattern("dd.MM"))
        if (!stale) view.setViewVisibility(R.id.widget_status,View.GONE)
    }
    view.setImageViewResource(R.id.widget_surface, if (dark) R.drawable.widget_dark else R.drawable.widget_bg)
    if (Build.VERSION.SDK_INT >= 31) view.setColorStateList(R.id.widget_surface, "setImageTintList",
        ColorStateList.valueOf(colors.surfaceContainerLow.toArgb()))
    view.setInt(R.id.widget_surface, "setImageAlpha", prefs.getInt("widgetOpacity",100).coerceIn(35,100) * 255 / 100)
    view.tint(R.id.widget_group,colors.primary.toArgb())
    view.setTextViewText(R.id.widget_group,home.ifBlank { "Пары КБП" })
    view.setTextColor(R.id.widget_group,if (Build.VERSION.SDK_INT >= 31) colors.onPrimary.toArgb() else 0xff113f40.toInt())
    view.setTextViewText(R.id.widget_title,title)
    view.setViewVisibility(R.id.widget_body, if (body.isEmpty()) View.GONE else View.VISIBLE)
    view.setViewVisibility(R.id.widget_rows, if (body.isEmpty()) View.VISIBLE else View.GONE)
    view.setTextViewText(R.id.widget_body,body)
    view.setTextViewText(R.id.widget_status,status)
    view.setTextColor(R.id.widget_title,ink)
    view.setTextColor(R.id.widget_body,ink)
    view.setTextColor(R.id.widget_status,if (stale) colors.error.toArgb() else colors.onSurfaceVariant.toArgb())
    view.setOnClickPendingIntent(R.id.widget_root, PendingIntent.getActivity(this, 591, launch,
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE))
    return view
}
