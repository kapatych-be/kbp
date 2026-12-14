package by.kbp.schedule

import android.appwidget.AppWidgetManager
import kotlinx.coroutines.launch
import android.content.ComponentName
import android.content.SharedPreferences
import android.content.Context
import android.os.Build
import android.os.Bundle
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import java.time.LocalDate
import java.time.LocalDateTime
import kotlinx.coroutines.delay
import org.json.JSONArray

internal fun SharedPreferences.historyFor(group: String) =
    runCatching { JSONArray(getString("history:$group","[]")) }.getOrDefault(JSONArray())

@Composable
internal fun Freshness(saved: String?, hasData: Boolean) {
    var now by remember { mutableStateOf(LocalDateTime.now(zone)) }
    LaunchedEffect(saved) {
        while (saved != null) {
            now = LocalDateTime.now(zone)
            delay(60_000)
        }
    }
    val label = freshness(saved, now, hasData)
    val colors = MaterialTheme.colorScheme
    Text(label.text, style = MaterialTheme.typography.bodySmall,
        color = if (label.stale) colors.error else colors.onSurfaceVariant)
}

internal fun Context.scheduleColors(dark: Boolean, dynamic: Boolean = schedulePrefs.getBoolean("dynamicColors", true)): ColorScheme = when {
    dynamic && Build.VERSION.SDK_INT >= 31 -> if (dark) dynamicDarkColorScheme(this) else dynamicLightColorScheme(this)
    dark -> collegeDark
    else -> collegeLight
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun SettingsSheet(title: String, close: () -> Unit, dismissIcon: Boolean = false, compactTitle: Boolean = false, content: @Composable ColumnScope.() -> Unit) {
    val sheet = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val scope = rememberCoroutineScope()
    ModalBottomSheet(onDismissRequest = close, sheetState = sheet,
        containerColor = MaterialTheme.colorScheme.surfaceContainerLow) {
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 24.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(title, Modifier.weight(1f), style = if (compactTitle) MaterialTheme.typography.titleMedium else MaterialTheme.typography.headlineSmall,
                    color = if (compactTitle) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                    fontWeight = if (compactTitle) FontWeight.Medium else FontWeight.Bold)
                if (dismissIcon) IconButton(onClick = {
                    scope.launch {
                        sheet.hide()
                        if (!sheet.isVisible) close()
                    }
                }) { Glyph("Закрыть",4,20) }
            }
            content()
            Spacer(Modifier.height(6.dp))
        }
    }
}

@Composable
internal fun ThemeDialog(theme: String, select: (String) -> Unit, dynamic: Boolean, onDynamic: (Boolean) -> Unit, close: () -> Unit) {
    val context = LocalContext.current
    val c = MaterialTheme.colorScheme
    val system = isSystemInDarkTheme()
    SettingsSheet("Тема приложения", close) {
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            for ((id,name) in listOf("system" to "Как в системе","light" to "Светлая","dark" to "Тёмная")) {
                val chosen = theme == id
                val dark = if (id == "system") system else id == "dark"
                val sample = remember(dark, dynamic) { context.scheduleColors(dark, dynamic) }
                Surface(shape = MaterialTheme.shapes.large,
                    color = if (chosen) c.primaryContainer else c.surfaceContainerHigh) {
                    Row(Modifier.fillMaxWidth().selectable(chosen, role = Role.RadioButton,
                        onClick = { select(id) }).padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                        Column(Modifier.size(64.dp,52.dp).background(sample.surface, MaterialTheme.shapes.medium)
                            .padding(8.dp), verticalArrangement = Arrangement.SpaceBetween) {
                            Spacer(Modifier.size(24.dp,5.dp).background(sample.onSurface,CircleShape))
                            Spacer(Modifier.size(42.dp,4.dp).background(sample.outlineVariant,CircleShape))
                            Row(Modifier.fillMaxWidth().height(13.dp).background(sample.primary,CircleShape)
                                .padding(horizontal = 6.dp), verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween) {
                                repeat(4) { Spacer(Modifier.size(if (it == 1) 7.dp else 3.dp).background(sample.onPrimary,CircleShape)) }
                            }
                        }
                        Text(name, Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                        RadioButton(chosen, onClick = null)
                    }
                }
            }
        }
        if (Build.VERSION.SDK_INT >= 31) {
            Row(Modifier.fillMaxWidth().toggleable(dynamic, role = Role.Switch, onValueChange = onDynamic)
                .padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("Динамические цвета", style = MaterialTheme.typography.titleMedium)
                    Text(if (dynamic) "Палитра системы" else "Палитра КБП",
                        style = MaterialTheme.typography.bodyMedium, color = c.onSurfaceVariant)
                }
                Switch(checked = dynamic, onCheckedChange = null)
            }
        }
        Text("Тема применяется и к виджету.", color = c.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium)
        Button(onClick = close, modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp)) { Text("Готово") }
    }
}

@Composable
internal fun HistoryDialog(group: String, close: () -> Unit) {
    val prefs = LocalContext.current.schedulePrefs
    val record = prefs.scheduleSource().record(group)
    var entries by remember(record) { mutableStateOf(prefs.historyFor(record)) }
    DisposableEffect(group) {
        val listener = SharedPreferences.OnSharedPreferenceChangeListener { store, key ->
            if (key == "history:$record") entries = store.historyFor(record)
        }
        prefs.registerOnSharedPreferenceChangeListener(listener)
        onDispose { prefs.unregisterOnSharedPreferenceChangeListener(listener) }
    }
    AlertDialog(onDismissRequest = close, title = { Text("Изменения · $group") }, text = {
        if (entries.length() == 0) Text("Здесь появятся изменения между загрузками с сайта. Первая загрузка нужна для сравнения.")
        else LazyColumn(Modifier.heightIn(max = 440.dp)) {
            items(entries.length()) { i ->
                val item = entries.getJSONObject(i)
                if (i > 0) HorizontalDivider(Modifier.padding(vertical = 12.dp))
                Text("${LocalDate.parse(item.getString("date")).format(dayFormat)} · ${item.getString("slot")}-я пара",
                    style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                Text(item.optString("after","Пара снята"), color = MaterialTheme.colorScheme.primary)
                Text("Было · " + item.optString("before","Пары не было"), Modifier.padding(vertical = 4.dp))
                Text("Обнаружено " + item.getString("saved"), style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }, confirmButton = { TextButton(onClick = close) { Text("Закрыть") } })
}

@Composable
internal fun WidgetDialog(home: String, close: () -> Unit) {
    val context = LocalContext.current
    val manager = AppWidgetManager.getInstance(context)
    var manual by remember { mutableStateOf(!manager.isRequestPinAppWidgetSupported) }
    var preview by remember { mutableIntStateOf(0) }
    var small by remember { mutableStateOf(false) }
    SettingsSheet("Виджет расписания", close) {
        Setting("Две ближайшие пары · 2×2",small) { small = it }
        if (home.isNotBlank()) {
            Box(Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.primaryContainer,
                MaterialTheme.shapes.extraLarge).padding(14.dp)) {
                key(preview,small) { AndroidView(factory = { ctx ->
                    val options = Bundle().apply { putInt(AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT,222) }
                    ctx.widgetViews(options,mini=small).apply(ctx,android.widget.FrameLayout(ctx)).apply {
                        setOnClickListener(null)
                        isClickable = false
                    }
                }, modifier = Modifier.fillMaxWidth().height(222.dp)) }
            }
        }
        Text(when {
            home.isBlank() -> "Откройте расписание группы и нажмите звезду. Затем вернитесь в «Настройки → Виджет»."
            manual -> "Удерживайте свободное место на рабочем столе, откройте «Виджеты» и выберите «Пары КБП»."
            else -> "Нажмите на виджет, чтобы открыть расписание $home. Растяните его на рабочем столе, чтобы видеть больше пар."
        }, color = MaterialTheme.colorScheme.onSurfaceVariant)
        WidgetOptions { preview++ }
        val pin = home.isNotBlank() && !manual
        Button(onClick = {
            if (!pin || runCatching { manager.requestPinAppWidget(ComponentName(context,if (small) MiniWidget::class.java else ScheduleWidget::class.java),null,null) }
                    .getOrDefault(false)) close() else manual = true
        }, modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp)) {
            Text(if (pin) "Добавить на рабочий стол" else "Готово")
        }
    }
}
