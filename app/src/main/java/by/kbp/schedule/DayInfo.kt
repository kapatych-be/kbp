package by.kbp.schedule

import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import org.json.*
import java.time.LocalDate
import java.time.LocalTime
import kotlinx.coroutines.delay

internal fun JSONObject?.bells(): List<Bell> {
    val obj = this ?: return emptyList()
    return obj.keys().asSequence().mapNotNull { key ->
        bell(key.toIntOrNull() ?: return@mapNotNull null, obj.optString(key))
    }.sortedBy { it.number }.toList()
}

internal fun String.cancelled() = pairWording().trim().equals("Пара снята", true)
internal data class FullInfo(val name: String, val teacher: String)

internal fun RaspData.info(start: LocalDate?, index: Int, changes: Boolean, row: PairRow): FullInfo? {
    val week = (0 until weeks.length()).map { weeks.getJSONObject(it) }
        .find { it.optString("monday") == start?.toString() } ?: return null
    val entries = (if (!changes) week.optJSONArray("original")?.optJSONArray(index) else null)
        ?: week.getJSONArray("days").getJSONObject(index).getJSONArray("lessons")
    fun norm(s: String) = s.lowercase().replace('ё','е').filter(Char::isLetterOrDigit)
    val short = norm(row.entry.subject)
    val match = (0 until entries.length()).map { entries.getJSONObject(it) }.singleOrNull {
        val full = norm(it.optString("subject"))
        var pos = 0
        for (c in full) if (short.getOrNull(pos) == c) pos++
        it.getInt("number") == row.number && short.length >= 3 && pos == short.length &&
            norm(it.optString("details")) == norm(row.entry.details) &&
            norm(row.entry.details).any(Char::isLetter) && it.optString("room") == row.entry.room
    } ?: return null
    return FullInfo(match.getString("subject"),match.optString("fullTeacher"))
}

@Composable
internal fun minuteNow(enabled: Boolean): Int? {
    if (!enabled) return null
    return produceState(LocalTime.now(zone).toSecondOfDay()/60) {
        while (true) {
            value = LocalTime.now(zone).toSecondOfDay()/60
            delay(60000L - System.currentTimeMillis()%60000L)
        }
    }.value
}

@Composable
internal fun BellsSheet(date: LocalDate?, bells: List<Bell>, line: Timeline, stats:WeekStats, showTime:Boolean, close: () -> Unit) {
    SettingsSheet(if (showTime) "Звонки · " + (date?.format(dayFormat) ?: "КБП") else "Сводка недели", close) {
        Text("За неделю · " + pairCount(stats.pairs) + (stats.minutes?.let { " · " + durationLabel(it) } ?: "") +
            "\nИзменений · ${stats.changed}    Дней без пар · ${stats.free}")
        if (!showTime) return@SettingsSheet
        HorizontalDivider()
        if (line.complete) {
            Text("Всего ${durationLabel(line.total)} · занятия ${durationLabel(line.study)} · перерывы ${durationLabel(line.total-line.study)}")
        }
        if (bells.isEmpty()) Text("На этот день время звонков пока недоступно.")
        for (b in bells) {
            Row(Modifier.fillMaxWidth(),horizontalArrangement = Arrangement.SpaceBetween) {
                Text("${b.number} пара", color = if (line.active == b) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface)
                Text(b.text)
            }
        }
        Text("Время по Минску · rasp.kbp.by", style = MaterialTheme.typography.labelMedium)
        Spacer(Modifier.height(16.dp))
    }
}

@Composable
internal fun TimeSettings(home: String, visible: Boolean, change: (Boolean) -> Unit, close: () -> Unit) {
    val context = LocalContext.current
    val prefs = context.schedulePrefs
    var live by remember { mutableStateOf(prefs.getBoolean("live", false)) }
    fun enable(on: Boolean) {
        live = on
        prefs.edit().putBoolean("live",on).apply()
        context.refreshWidgets()
    }
    val request = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { enable(it) }
    SettingsSheet("Время пар",close) {
        var nextDay by remember { mutableStateOf(prefs.getBoolean("nextDay",false)) }
        Setting("После пар открывать следующий учебный день",nextDay) {
            nextDay = it
            prefs.edit().putBoolean("nextDay",it).apply()
        }
        Setting("Показывать время и перемены",visible,change)
        if (home.isNotBlank() || live) {
            Setting("Ход пары в уведомлении",live) {
                if (it && Build.VERSION.SDK_INT >= 33) request.launch(android.Manifest.permission.POST_NOTIFICATIONS)
                else enable(it)
            }
            Text("Для закреплённой группы $home. Во время пары появится тихое уведомление с обратным отсчётом. На совместимых устройствах доступен режим Live Updates.")
        } else Text("Закрепите группу звездой, чтобы включить уведомление о ходе пары.")
        Text("Нажмите на сводку под днём недели, чтобы открыть расписание звонков.")
        Spacer(Modifier.height(16.dp))
    }
}

// Resolve abbreviations by subject alone, independently of rooms, staff and substitutions.
internal fun RaspData.subjectNames(): List<String> = buildSet {
    fun collect(items:JSONArray) {
        repeat(items.length()) { add(items.getJSONObject(it).getString("subject")) }
    }
    repeat(weeks.length()) { w ->
        val week = weeks.getJSONObject(w)
        repeat(6) { d ->
            collect(week.getJSONArray("days").getJSONObject(d).getJSONArray("lessons"))
            week.optJSONArray("original")?.optJSONArray(d)?.let(::collect)
        }
    }
}.toList()

internal fun List<String>.resolveSubject(short:String):FullInfo? {
    fun norm(s:String) = s.lowercase().replace('ё','е').filter(Char::isLetterOrDigit)
    val token = norm(short)
    if (token.length < 3 || short.cancelled()) return null
    val match = singleOrNull {
        val full = norm(it)
        var i = 0
        for (c in full) if (token.getOrNull(i) == c) i++
        full.startsWith(token.take(3)) && i == token.length
    } ?: return null
    return FullInfo(match,"")
}
