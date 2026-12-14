package by.kbp.schedule

import androidx.compose.material3.*
import androidx.compose.foundation.layout.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.runtime.*
import org.json.*
import java.time.*

internal data class WeekStats(val pairs:Int, val changed:Int, val free:Int, val minutes:Int?)

internal fun weekStats(pages: SchedulePages, w: Int, start: LocalDate?, source: RaspData?): WeekStats {
    var count = 0
    var changes = 0
    var free = 0
    var duration: Int? = 0
    repeat(6) { d ->
        fun slots(actual:Boolean) = pages.rows(w,d,actual).filterNot { it.entry.subject.cancelled() }
            .groupBy({it.number},{it.entry.subject to it.entry.details})
        val current = slots(true)
        val base = slots(false)
        changes += (current.keys + base.keys).count { current[it] != base[it] }
        count += current.size
        if (current.isEmpty()) free++ else {
            val line = Timeline(current.keys.toList(),source?.times(start,d).bells(),null)
            duration = if (line.complete) duration?.plus(line.study) else null
        }
    }
    return WeekStats(count,changes,free,duration)
}

internal fun differencesForDay(rows: List<PairRow>, backup: RaspData, date: LocalDate): List<Int> {
    val day = backup.day(date) ?: return emptyList()
    val other = day.getJSONArray("lessons").entries().groupBy { it.getInt("number") }
    val main = rows.filterNot { it.entry.subject.cancelled() }.groupBy { it.number }
    fun norm(s:String) = s.lowercase().replace('ё','е').filter(Char::isLetterOrDigit)
    return (main.keys + other.keys).sorted().filter { n ->
        val a = main[n].orEmpty()
        val b = other[n].orEmpty()
        val remaining = b.toMutableList()
        a.size != b.size || a.any { row ->
            val match = remaining.indexOfFirst { item ->
                val full = norm(item.getString("subject"))
                val short = norm(row.entry.subject)
                var i = 0
                for (ch in full) if (short.getOrNull(i) == ch) i++
                val room = item.optString("room")
                val teacher = norm(item.optString("details").spaceInitials().substringBefore(" · ").substringBefore(' '))
                val surname = norm(row.entry.details.spaceInitials().substringBefore(" · ").substringBefore(' '))
                (room.isBlank() || row.entry.room.isBlank() || norm(room) == norm(row.entry.room)) &&
                    (teacher.isBlank() || surname.isBlank() || teacher == surname) &&
                    (i == short.length || full == short)
            }
            if (match >= 0) remaining.removeAt(match)
            match < 0
        }
    }
}

@Composable
internal fun PairSheet(row: PairRow, info: FullInfo?, interval: String?, close: () -> Unit) {
    val entry = row.entry
    SettingsSheet("${row.number}-я пара" + (interval?.let { " · $it" } ?: ""),close,dismissIcon = true) {
        Text(info?.name ?: entry.subject,style = MaterialTheme.typography.titleLarge)
        val teacher = info?.teacher?.takeIf { it.isNotBlank() } ?: entry.details.split(" · ").filterNot { it == entry.room }.joinToString(" · ")
        if (teacher.isNotBlank()) Text(teacher)
        if (entry.room.isNotBlank()) Text("Аудитория ${entry.room}",color = MaterialTheme.colorScheme.primary)
        if (entry.added) Text(if (entry.before.isBlank()) "Дополнительная пара" else "Было · ${entry.before}")
        Spacer(Modifier.height(8.dp))
    }
}

internal fun archiveWeeks(old: JSONArray, anchor: LocalDate, fresh: JSONArray, today: LocalDate, saved: String, previous:String?): String {
    val recent = (0 until fresh.length()).map { weekStart(fresh.getJSONObject(it).optString("title"),today) }
    val archive = runCatching { JSONObject(previous ?: "{}") }.getOrElse { JSONObject() }
    repeat(old.length()) { i ->
        val week = old.getJSONObject(i)
        val monday = weekStart(week.optString("title"),anchor) ?: return@repeat
        if (monday !in recent && monday < today) archive.put(monday.toString(),JSONObject().put("week",week).put("saved",saved))
    }
    val limited = JSONObject()
    archive.keys().asSequence().filter { key -> recent.none { it.toString() == key } }
        .sortedDescending().take(4).forEach { limited.put(it,archive.get(it)) }
    return limited.toString()
}

@Composable
internal fun ArchiveSheet(raw:String?, close:()->Unit) {
    val archive = remember(raw) { runCatching { JSONObject(raw ?: "{}") }.getOrElse { JSONObject() } }
    var selected by remember { mutableStateOf("") }
    SettingsSheet("Архив расписания",close) {
        if (archive.length() == 0) Text("Здесь сохранятся четыре последние недели после смены расписания.")
        for (key in archive.keys().asSequence().sortedDescending()) {
            val item = archive.getJSONObject(key)
            val week = item.getJSONObject("week")
            OutlinedButton({ selected = if (selected == key) "" else key }) { Text(week.getString("title")) }
            if (selected == key) {
                Text("Сохранено ${item.getString("saved")}",style = MaterialTheme.typography.labelMedium)
                val pages = remember(key) { SchedulePages(JSONArray().put(week)) }
                repeat(6) { d ->
                    Text(LocalDate.parse(key).plusDays(d.toLong()).format(dayFormat),color = MaterialTheme.colorScheme.primary)
                    val rows = pages.rows(0,d,true)
                    if (rows.isEmpty()) Text("Пар нет")
                    for (r in rows) Text("${r.number}. ${r.entry.subject} · ${r.entry.details}")
                }
            }
        }
    }
}

@Composable
internal fun DifferenceSheet(date:LocalDate, slots:List<Int>, primary:List<PairRow>, backup:RaspData,
    secondary:Boolean, useDetails:()->Unit, close:()->Unit) {
    val items = backup.day(date)?.getJSONArray("lessons")?.entries().orEmpty()
    SettingsSheet("Расхождения · " + date.format(dayFormat),close,dismissIcon = true) {
        Text("В расписании показан " + if (secondary) "rasp.kbp.by" else "kbp.by")
        for (slot in slots) {
            Surface(shape = MaterialTheme.shapes.large,color = MaterialTheme.colorScheme.surfaceContainerHigh) {
                Column(Modifier.fillMaxWidth().padding(16.dp),verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("$slot-я пара",style = MaterialTheme.typography.titleMedium)
                    Text("kbp.by",style = MaterialTheme.typography.labelLarge,color = MaterialTheme.colorScheme.primary)
                    Text(primary.filter { it.number == slot }.joinToString("\n") {
                        listOf(it.entry.subject,it.entry.details).filter(String::isNotBlank).joinToString(" · ")
                    }.ifBlank { "Пары нет" })
                    HorizontalDivider()
                    Text("rasp.kbp.by",style = MaterialTheme.typography.labelLarge,color = MaterialTheme.colorScheme.primary)
                    Text(items.filter { it.optInt("number") == slot }.joinToString("\n") {
                        listOf(it.optString("subject"),it.optString("details")).filter(String::isNotBlank).joinToString(" · ")
                    }.ifBlank { "Пары нет" })
                }
            }
        }
        Text("Можно оставить расписание kbp.by для всех групп, а с rasp.kbp.by брать только названия предметов, время и курс. Сверка и резервное переключение отключатся.")
        FilledTonalButton(onClick = { close(); useDetails() },modifier = Modifier.fillMaxWidth()) {
            Text("Оставить расписание kbp.by")
        }
    }
}
