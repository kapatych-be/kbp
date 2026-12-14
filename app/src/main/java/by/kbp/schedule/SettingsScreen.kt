package by.kbp.schedule

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp

@Composable
private fun Section(title: String, content: @Composable ColumnScope.() -> Unit) {
    Text(title, Modifier.padding(start = 12.dp, top = 18.dp, bottom = 8.dp).semantics { heading() },
        style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary)
    Surface(shape = RoundedCornerShape(24.dp), color = MaterialTheme.colorScheme.surfaceContainer) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp),content = content)
    }
}

@Composable
internal fun Option(title: String, note: String = "", click: () -> Unit) {
    Surface(onClick = click, color = androidx.compose.ui.graphics.Color.Transparent,
        shape = MaterialTheme.shapes.medium) {
        Row(Modifier.fillMaxWidth().heightIn(min = 52.dp).padding(vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f).padding(end = 8.dp)) {
                Text(title,style = MaterialTheme.typography.bodyLarge)
                if (note.isNotBlank()) Text(note, style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            CompositionLocalProvider(LocalContentColor provides MaterialTheme.colorScheme.onSurfaceVariant) {
                Glyph("",1,20)
            }
        }
    }
}

@Composable
internal fun SettingsScreen(theme:String, dynamic:Boolean, dense:Boolean, showTime:Boolean,
    home:String, alertGroup:String?, alertStatus:String, group:String?, source:String?,
    compact:(Boolean)->Unit, open:(String)->Unit, close:()->Unit) {
    val prefs = LocalContext.current.schedulePrefs
    var haptic by remember { mutableStateOf(prefs.getBoolean("haptic",true)) }
    val mode = when(theme) { "dark" -> "Тёмная"; "light" -> "Светлая"; else -> "Как в системе" }
    Surface(Modifier.fillMaxSize().semantics { paneTitle = "Настройки" }) {
        Box(Modifier.fillMaxSize(),contentAlignment = Alignment.TopCenter) {
        Column(Modifier.widthIn(max = 720.dp).fillMaxSize().screenEntrance(Unit)) {
            Row(Modifier.fillMaxWidth().heightIn(min = 64.dp).padding(horizontal = 6.dp),
                verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = close) { Glyph("Назад",-1) }
                Text("Настройки",Modifier.padding(start = 8.dp).semantics { heading() },
                    style = MaterialTheme.typography.headlineSmall,fontWeight = FontWeight.SemiBold)
            }
            Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 16.dp)) {
                Section("Оформление") {
                    Option("Тема", mode + if (dynamic) " · Цвета Android" else " · Палитра КБП") { open("theme") }
                    Setting("Компактный вид", dense, compact)
                    Setting("Тактильный отклик",haptic) { haptic = it; prefs.edit().putBoolean("haptic",it).apply() }
                }
                Section("Расписание") {
                    Option("Время пар",if (showTime) "Звонки, таймер и переход на завтра" else "Время скрыто") { open("time") }
                    if (alertGroup != null) Option("Уведомления",alertStatus) { open("alerts") }
                    Option("Виджет",if (home.isBlank()) "Сначала закрепите группу звездой" else "$home · Обычный или 2×2") { open("widget") }
                }
                Section("Данные") {
                    if (source != null) Option("Источник расписания",source) { open("source") }
                    Option("Диагностика","Проверка обоих сайтов и размер данных") { open("diagnostics") }
                    if (group != null) Option("Импорт из файла","Для группы $group") { open("file") }
                    Option("Открыть сайт КБП") { open("site") }
                }
                Section("О приложении") {
                    Option("Как пользоваться") { open("help") }
                    if (BuildConfig.RELEASES_REPO.isNotBlank())
                        Option("GitHub и обновления","Пары КБП · ${BuildConfig.VERSION_NAME}") { open("github") }
                }
                Spacer(Modifier.height(32.dp))
            }
        }
        }
    }
}

@Composable
internal fun SourceSettings(selected:Boolean?, detailsOnly:Boolean, available:Boolean,
    change:(Boolean?,Boolean)->Unit, close:()->Unit) {
    SettingsSheet("Источник расписания",close,dismissIcon = true) {
        Text("Для всех групп",style = MaterialTheme.typography.labelLarge,color = MaterialTheme.colorScheme.primary)
        Setting("Только названия, время и курс с rasp.kbp.by",detailsOnly) { change(null,it) }
        Text("Пары, замены, преподаватели и аудитории — с kbp.by. Без сверки и автоматического перехода на второй сайт. Если kbp.by недоступен, останется сохранённое расписание.",
            style = MaterialTheme.typography.bodyMedium,color = MaterialTheme.colorScheme.onSurfaceVariant)
        if (!detailsOnly && available) {
            HorizontalDivider()
            Text("Для открытой группы",style = MaterialTheme.typography.labelLarge,color = MaterialTheme.colorScheme.primary)
            for ((key,name) in listOf(null to "Автоматически", false to "kbp.by",true to "rasp.kbp.by")) {
                Surface(onClick = { change(key,false); close() },shape = MaterialTheme.shapes.large,
                    color = if (key == selected) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainer) {
                    Row(Modifier.fillMaxWidth().padding(14.dp),verticalAlignment = Alignment.CenterVertically) {
                        RadioButton(key == selected,null)
                        Text(name,Modifier.padding(start = 12.dp))
                    }
                }
            }
        }
        Spacer(Modifier.height(12.dp))
    }
}
