package by.kbp.schedule

import android.os.Build
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.ui.platform.LocalContext
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch

private val guide = listOf(
    "Ваша группа" to "Найдите группу по номеру. Звезда закрепит её на старте. Чтобы посмотреть другую группу, нажмите название вверху.",
    "Дни и недели" to "Выберите день. Смахните влево или вправо, чтобы сменить неделю. Нажмите на период, чтобы вернуться к текущей дате. Потяните список вниз, чтобы обновить данные.",
    "Что изменилось" to "Полоска под датой отмечает замены. Нажмите на пару, чтобы узнать, что было раньше. Выключите «Замены», чтобы увидеть исходный список.",
    "Два источника" to "Пары и замены берём с kbp.by. На rasp.kbp.by проверяем звонки и полные названия. Если основной сайт недоступен, откроем резервную копию с отметкой источника. Нажмите на сводку дня, чтобы увидеть все звонки.",
    "Всё под рукой" to "Включите колокольчик в каждой нужной группе. В меню ⋮ есть история и архив. В настройках можно выбрать тему и добавить виджет."
)

@Composable
internal fun Introduction(help: Boolean, hasGroup: Boolean, dynamic: Boolean,
                          choosePalette: (Boolean) -> Unit, finish: () -> Unit) {
    val offerPalette = !help && Build.VERSION.SDK_INT >= 31
    val steps = remember(offerPalette) {
        if (offerPalette) listOf("Выберите оформление" to
            "Цвета можно изменить в меню ⋮ → Настройки → Тема. Светлый и тёмный режимы переключаются вместе с системой.") + guide
        else guide
    }
    val pager = rememberPagerState(pageCount = { steps.size })
    val scope = rememberCoroutineScope()
    val current = pager.currentPage
    val last = current == steps.lastIndex
    val back = {
        if (current == 0) finish()
        else scope.launch { pager.animateScrollToPage(current - 1, animationSpec = ScheduleMotion.spatial()) }
        Unit
    }
    BackHandler(onBack = back)
    val colors = MaterialTheme.colorScheme
    Surface(Modifier.fillMaxSize().screenEntrance(Unit).semantics { paneTitle = "Как пользоваться расписанием" }) {
        Box(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing), contentAlignment = Alignment.Center) {
            Column(Modifier.widthIn(max = 540.dp).fillMaxSize().padding(horizontal = 12.dp)) {
                Row(Modifier.fillMaxWidth().heightIn(min = 52.dp), verticalAlignment = Alignment.CenterVertically) {
                    if (current > 0) IconButton(onClick = back) { Glyph("Назад", -1) }
                    Text("Пары КБП", style = MaterialTheme.typography.titleMedium, color = colors.primary,
                        modifier = Modifier.padding(start = 12.dp).weight(1f))
                    if (!last) TextButton(onClick = finish) { Text(if (help) "Закрыть" else "Пропустить") }
                }
                HorizontalPager(pager, Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically) { page ->
                    Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp)) {
                        Text("Шаг ${page+1} из ${steps.size}", style = MaterialTheme.typography.labelLarge,
                            color = colors.primary)
                        Spacer(Modifier.height(6.dp))
                        Text(steps[page].first, Modifier.semantics { heading() },
                            style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold)
                        Spacer(Modifier.height(22.dp))
                        if (offerPalette && page == 0) PaletteChoice(dynamic, choosePalette)
                        else Example(if (offerPalette) page - 1 else page)
                        Spacer(Modifier.height(20.dp))
                        Text(steps[page].second, style = MaterialTheme.typography.bodyLarge,
                            color = colors.onSurfaceVariant)
                        Spacer(Modifier.height(16.dp))
                    }
                }
                Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 16.dp),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
                    Canvas(Modifier.size(80.dp, 8.dp).semantics {
                        contentDescription = "Шаг ${current+1} из ${steps.size}"
                    }) {
                        val position = pager.currentPage + pager.currentPageOffsetFraction
                        val radius = size.height / 2
                        repeat(steps.size) { i ->
                            drawCircle(colors.outlineVariant, radius,
                                Offset(radius + i * (size.width - size.height) / steps.lastIndex, radius))
                        }
                        val width = 16.dp.toPx()
                        drawRoundRect(colors.primary, Offset(position * (size.width - width) / steps.lastIndex, 0f),
                            Size(width, size.height), CornerRadius(radius))
                    }
                    Spacer(Modifier.width(8.dp))
                    Button(modifier = Modifier.heightIn(min = 52.dp), onClick = {
                        if (last) finish() else scope.launch { pager.animateScrollToPage(current+1, animationSpec = ScheduleMotion.spatial()) }
                    }) {
                        Text(when {
                            !last -> "Далее"
                            help -> "Готово"
                            hasGroup -> "К расписанию"
                            else -> "Выбрать группу"
                        })
                        if (!last) { Spacer(Modifier.width(8.dp)); Glyph("Следующий шаг",1) }
                    }
                }
            }
        }
    }
}

@Composable
private fun Example(page: Int) {
    val c = MaterialTheme.colorScheme
    val type = MaterialTheme.typography
    Surface(shape = MaterialTheme.shapes.extraLarge, color = c.surfaceContainerHigh) {
        Column(Modifier.fillMaxWidth().heightIn(min = 220.dp).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterVertically)) {
            when (page) {
                0 -> {
                    var pinned by rememberSaveable { mutableStateOf(false) }
                    Row(Modifier.fillMaxWidth().background(c.surface, CircleShape).padding(16.dp),
                        verticalAlignment = Alignment.CenterVertically) {
                        Glyph("Поиск", 3)
                        Text("591", Modifier.padding(start = 12.dp), style = type.titleMedium)
                    }
                    val fill by animateColorAsState(if (pinned) c.primaryContainer else c.surface,
                        animationSpec = ScheduleMotion.effects(), label = "Группа")
                    Row(Modifier.fillMaxWidth().background(fill, MaterialTheme.shapes.large)
                        .padding(start = 16.dp, end = 6.dp, top = 6.dp, bottom = 6.dp),
                        verticalAlignment = Alignment.CenterVertically) {
                        Text("Л-591", Modifier.weight(1f), style = type.headlineSmall, fontWeight = FontWeight.Bold)
                        IconToggleButton(checked = pinned, onCheckedChange = { pinned = it }) {
                            PinIcon(pinned, "Закрепить в примере")
                        }
                    }
                    Hint(if (pinned) "Так выглядит закреплённая группа" else "Попробуйте нажать на звезду")
                }
                1 -> WeekExample()
                2 -> {
                    var expanded by rememberSaveable { mutableStateOf(false) }
                    var enabled by rememberSaveable { mutableStateOf(true) }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("Вторник", Modifier.weight(1f), style = type.titleMedium)
                        Text("Замены", style = type.labelLarge)
                        Spacer(Modifier.width(8.dp))
                        Switch(enabled, { enabled = it; expanded = false })
                    }
                    Surface(onClick = { expanded = !expanded }, enabled = enabled,
                        shape = MaterialTheme.shapes.large, color = c.surface) {
                        Column(Modifier.fillMaxWidth().padding(16.dp)) {
                            Text(if (enabled) "Замена · 2-я пара" else "2-я пара", style = type.labelLarge, color = c.tertiary)
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(if (enabled) "Астрономия" else "Логистика", Modifier.weight(1f), style = type.titleMedium)
                                if (enabled) Glyph(if (expanded) "Свернуть" else "Показать замену", if (expanded) 5 else 0, 18)
                            }
                            AnimatedVisibility(enabled && expanded) {
                                Text("Было · Логистика", style = type.bodyMedium, color = c.onSurfaceVariant)
                            }
                        }
                    }
                    Hint(when {
                        !enabled -> "Включите замены снова"
                        expanded -> "Теперь выключите замены"
                        else -> "Нажмите на пару в примере"
                    })
                }
                3 -> {
                    Text("kbp.by", style = type.titleMedium, color = c.primary)
                    Text("Расписание и замены", style = type.bodyMedium)
                    HorizontalDivider(Modifier.padding(vertical = 12.dp))
                    Text("rasp.kbp.by", style = type.titleMedium, color = c.primary)
                    Text("Звонки, названия и резервное расписание", style = type.bodyMedium)
                }
                else -> {
                    var alerts by rememberSaveable { mutableStateOf(false) }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("Л-591", Modifier.weight(1f), style = type.headlineSmall, fontWeight = FontWeight.Bold)
                        IconToggleButton(checked = alerts, onCheckedChange = { alerts = it }) {
                            AlertIcon(alerts, "Уведомления в примере")
                        }
                        Glyph("Меню", 2)
                    }
                    Surface(shape = MaterialTheme.shapes.large, color = if (alerts) c.primaryContainer else c.surface) {
                        Column(Modifier.fillMaxWidth().padding(16.dp)) {
                            Text(if (alerts) "Л-591 · Изменения на завтра" else "Уведомления выключены",
                                style = type.titleMedium)
                            Text(if (alerts) "2-я пара теперь в аудитории 301" else "Нажмите на колокольчик в примере",
                                style = type.bodyMedium)
                        }
                    }
                    Hint("Пример не меняет настройки")
                }
            }
        }
    }
}

@Composable
private fun Hint(text: String) {
    Text(text, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.fillMaxWidth(), textAlign = androidx.compose.ui.text.style.TextAlign.Center)
}

@Composable
private fun WeekExample() {
    var next by rememberSaveable { mutableStateOf(false) }
    var day by rememberSaveable { mutableIntStateOf(1) }
    val c = MaterialTheme.colorScheme
    val start = if (next) 21 else 14
    Column(Modifier.fillMaxWidth().background(c.primary, MaterialTheme.shapes.extraLarge)
        .pointerInput(Unit) {
            var distance = 0f
            detectHorizontalDragGestures(
                onDragStart = { distance = 0f },
                onHorizontalDrag = { _, amount -> distance += amount },
                onDragEnd = { if (kotlin.math.abs(distance) > 32.dp.toPx()) next = distance < 0 }
            )
        }.padding(8.dp)) {
        CompositionLocalProvider(LocalContentColor provides c.onPrimary) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(enabled = next, onClick = { next = false }) { Glyph("Предыдущая неделя", -1) }
                Box(Modifier.weight(1f).heightIn(min = 48.dp).clickable { next = false; day = 1 },
                    contentAlignment = Alignment.Center) {
                    Text("$start – ${start+5} дек.", style = MaterialTheme.typography.titleSmall, color = c.onPrimary)
                }
                IconButton(enabled = !next, onClick = { next = true }) { Glyph("Следующая неделя", 1) }
            }
            Row {
                listOf("Пн","Вт","Ср","Чт","Пт","Сб").forEachIndexed { i, label ->
                    val selected = day == i
                    val fill by animateColorAsState(if (selected) c.onPrimary else c.primary,
                        animationSpec = ScheduleMotion.effects(), label = "Дата")
                    Column(Modifier.weight(1f).background(fill, MaterialTheme.shapes.medium)
                        .clickable { day = i }.padding(vertical = 6.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                        val ink = if (selected) c.primary else c.onPrimary
                        Text(label, style = MaterialTheme.typography.labelSmall, color = ink)
                        Text((start+i).toString(), style = MaterialTheme.typography.titleMedium, color = ink)
                        Spacer(Modifier.size(14.dp,3.dp).background(if (i == 1 && !next) ink else fill,CircleShape))
                    }
                }
            }
        }
    }
    Hint(if (next) "Смахните вправо, чтобы вернуться" else "Смахните календарь влево")
}

@Composable
private fun PaletteChoice(dynamic: Boolean, choose: (Boolean) -> Unit) {
    val context = LocalContext.current
    val dark = isSystemInDarkTheme()
    Column(Modifier.selectableGroup(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        for (mode in listOf(false, true)) {
            val sample = remember(dark, mode) { context.scheduleColors(dark, mode) }
            val selected = dynamic == mode
            Surface(shape = MaterialTheme.shapes.extraLarge,
                color = sample.surfaceContainer,
                border = if (selected) BorderStroke(2.dp, sample.primary) else null) {
                Row(Modifier.fillMaxWidth().selectable(selected, role = Role.RadioButton) { choose(mode) }
                    .padding(16.dp), verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                            for (tone in listOf(sample.primary, sample.secondaryContainer, sample.tertiaryContainer))
                                Spacer(Modifier.size(24.dp).background(tone, CircleShape))
                        }
                        Text(if (mode) "Material 3 Expressive" else "Стандартное",
                            style = MaterialTheme.typography.titleMedium, color = sample.onSurface)
                        Text(if (mode) "Динамические цвета Android" else "Бирюза и золото КБП",
                            style = MaterialTheme.typography.bodyMedium, color = sample.onSurfaceVariant)
                    }
                    RadioButton(selected, onClick = null)
                }
            }
        }
    }
}
