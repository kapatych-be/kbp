package by.kbp.schedule

import android.app.ActivityManager
import android.content.Context
import android.content.SharedPreferences
import android.os.PowerManager
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import java.time.*
import java.time.format.DateTimeFormatter
import kotlin.math.roundToInt
import kotlinx.coroutines.*

internal val LocalLite = staticCompositionLocalOf { false }

internal fun Context.lightweight(): Boolean =
    !android.animation.ValueAnimator.areAnimatorsEnabled() ||
        getSystemService(ActivityManager::class.java).isLowRamDevice ||
        getSystemService(PowerManager::class.java).isPowerSaveMode

internal fun SharedPreferences.noteGroup(name: String) {
    if (name.isBlank()) return
    val previous = getString("recent", "").orEmpty()
    val next = recentGroups(previous, name).joinToString("\n")
    if (next != previous) edit().putString("recent", next).apply()
}

@Composable
internal fun Setting(label: String, checked: Boolean, update: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().heightIn(min = 48.dp)
        .toggleable(checked, role = Role.Switch, onValueChange = update),
        verticalAlignment = Alignment.CenterVertically) {
        Text(label, Modifier.weight(1f).padding(end = 8.dp))
        Switch(checked, null)
    }
}

@Composable
internal fun AlertFilters(group: String) {
    val prefs = LocalContext.current.schedulePrefs
    for ((id, label) in listOf("replace" to "Замены и новые пары", "cancel" to "Отмены пар", "week" to "Следующая неделя")) {
        val key = "alert:$group:$id"
        var checked by remember(key) { mutableStateOf(prefs.getBoolean(key, true)) }
        Setting(label, checked) {
            checked = it
            prefs.edit().putBoolean(key, it).apply()
        }
    }
    Text("Ближайший учебный день учитывается всегда, даже если это понедельник следующей недели.",
        style = MaterialTheme.typography.bodySmall)
}

@Composable
internal fun WidgetOptions(changed: () -> Unit) {
    val context = LocalContext.current
    val prefs = context.schedulePrefs
    fun save(key: String, value: Int) {
        prefs.edit().putInt(key, value).apply()
        context.refreshWidgets()
        changed()
    }
    Column {
        for ((key, label) in listOf("widgetCompact" to "Компактный вид", "widgetTeacher" to "Преподаватели")) {
            var active by remember(key) { mutableStateOf(prefs.getBoolean(key, false)) }
            Setting(label, active) {
                active = it
                prefs.edit().putBoolean(key, it).apply()
                context.refreshWidgets()
                changed()
            }
        }
        var opacity by remember { mutableFloatStateOf(prefs.getInt("widgetOpacity", 100).toFloat()) }
        Text("Прозрачность фона · ${100 - opacity.roundToInt()}%")
        Slider(opacity, { opacity = it }, valueRange = 35f..100f, steps = 12,
            onValueChangeFinished = { save("widgetOpacity", opacity.roundToInt()) })
        var hour by remember { mutableIntStateOf(prefs.getInt("widgetHour", 18)) }
        Setting("Вечером показывать следующий учебный день", hour >= 0) {
            hour = if (it) 18 else -1
            save("widgetHour", hour)
        }
        if (hour >= 0) {
            Text("С $hour:00 по Минску при ближайшем обновлении виджета", style = MaterialTheme.typography.bodySmall)
            Slider(hour.toFloat(), { hour = it.roundToInt() }, valueRange = 15f..23f, steps = 7,
                onValueChangeFinished = { save("widgetHour", hour) })
        }
    }
}

@Composable
internal fun Diagnostics(close: () -> Unit) {
    val context = LocalContext.current
    val prefs = context.schedulePrefs
    val size by produceState<Long?>(null) {
        value = withContext(Dispatchers.IO) {
            prefs.all.filterKeys { it.contains(HOME) || it.startsWith("archive:") || it.startsWith("rasp:") || it.startsWith("history:") || it == "groups" }
                .values.sumOf { it.toString().toByteArray().size.toLong() }
        }
    }
    fun time(key: String): String = prefs.getLong(key, 0).takeIf { it > 0 }?.let {
        Instant.ofEpochMilli(it).atZone(zone).format(DateTimeFormatter.ofPattern("dd.MM.yyyy HH:mm"))
    } ?: "Нет данных"
    SettingsSheet("Диагностика", close) {
        Text("kbp.by · " + prefs.getString("lastStatus", "Запросов ещё не было"))
        Text("Последний запрос · " + time("lastQuery"))
        if (prefs.contains("lastDuration")) Text("Загрузка и обработка · ${prefs.getLong("lastDuration", 0)} мс")
        Text("Успешная синхронизация · " + time("lastSync"))
        HorizontalDivider()
        Text("rasp.kbp.by · " + prefs.getString("raspStatus","Запросов ещё не было"))
        Text("Последний запрос · " + time("raspQuery"))
        Text("Успешная синхронизация · " + time("raspSuccess"))
        HorizontalDivider()
        Text("Данные расписания · " + (size?.let { "${(it + 1023) / 1024} КБ" } ?: "…"))
        Text("Подписок · ${prefs.subscriptions().size}")
        Text(if (LocalLite.current) "Облегчённые эффекты" else "Обычные эффекты")
        Button(close, Modifier.fillMaxWidth()) { Text("Закрыть") }
    }
}

@Composable
internal fun WhatsNew(close: () -> Unit) {
    SettingsSheet("Что нового в ${BuildConfig.VERSION_NAME}", close) {
        Text("Нажмите на пару для подробностей или на сводку дня для итогов недели.")
        Text("Добавлены виджет 2×2 и быстрые действия при удержании иконки. В настройках времени пар можно настроить переход на следующий день.")
        Text("В меню ⋮ остались действия с расписанием. Оформление, виджет и диагностика переехали в «Настройки».")
        Button(close, Modifier.fillMaxWidth()) { Text("Понятно") }
    }
}
