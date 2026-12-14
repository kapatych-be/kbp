package by.kbp.schedule

import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import org.json.JSONObject

@Composable
internal fun AlertIcon(enabled: Boolean, label: String) {
    val ink = LocalContentColor.current
    Canvas(Modifier.size(24.dp).iconMotion(enabled, bell = true).semantics { contentDescription = label }) {
        val u = size.width / 24f
        val bell = Path().apply {
            moveTo(4*u,17*u)
            cubicTo(8*u,13*u,3*u,4*u,12*u,4*u)
            cubicTo(21*u,4*u,16*u,13*u,20*u,17*u)
            close()
        }
        val outline = Stroke(1.8f*u, join = StrokeJoin.Round)
        if (enabled) drawPath(bell,ink) else drawPath(bell,ink,style = outline)
        drawCircle(ink,1.3f*u,Offset(12*u,3.4f*u))
        drawLine(ink,Offset(11*u,20*u),Offset(13*u,20*u),2.6f*u,StrokeCap.Round)
        if (!enabled) drawLine(ink,Offset(3*u,3*u),Offset(21*u,21*u),2*u,StrokeCap.Round)
    }
}

private fun normalize(text: String) = text.filter(Char::isLetterOrDigit).uppercase()

@Composable
internal fun GroupPicker(groups: JSONObject, selected: String, query: String,
                         onQuery: (String) -> Unit, onSelect: (String) -> Unit,
                         grid: LazyGridState, letter: String, onLetter: (String) -> Unit,
                         courses: Map<String, RaspGroup>, today: java.time.LocalDate) {
    val colors = MaterialTheme.colorScheme
    val scale = LocalDensity.current.fontScale.coerceAtLeast(1f)
    val prefs = androidx.compose.ui.platform.LocalContext.current.schedulePrefs
    val recent = remember(groups, selected) {
        prefs.getString("recent", "").orEmpty().lines().filter { it != selected && groups.has(it) }.take(4)
    }
    val names = remember(groups) { groups.keys().asSequence().sorted().toList() }
    val letters = remember(names) { names.map { it.takeWhile(Char::isLetter) }.distinct() }
    val matches = remember(names,query,letter) {
        val token = normalize(query)
        names.filter { it.startsWith(letter) && normalize(it).contains(token) }
    }
    val sections = remember(matches, courses, today) {
        matches.groupBy { courses[it]?.course ?: estimatedCourse(it, today) ?: 0 }
            .toSortedMap(compareBy { if (it == 0) Int.MAX_VALUE else it })
    }
    OutlinedTextField(query, { grid.requestScrollToItem(0); onLetter(""); onQuery(it) },
        Modifier.fillMaxWidth().padding(bottom = 6.dp),
        leadingIcon = { Glyph("Поиск",3) }, placeholder = { Text("Название или номер группы") },
        shape = CircleShape, singleLine = true,
        trailingIcon = if (query.isBlank()) null else {{ IconButton(onClick = { grid.requestScrollToItem(0); onQuery("") }) { Glyph("Очистить поиск",4) } }})
    LazyVerticalGrid(columns = GridCells.Adaptive(98.dp * scale), state = grid,
        horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(10.dp),
        contentPadding = PaddingValues(top = 8.dp,bottom = 24.dp)) {
        if (selected in names && query.isEmpty()) item(key = "current", span = { GridItemSpan(maxLineSpan) }) {
            val touch = remember { MutableInteractionSource() }
            Surface(onClick = { onSelect(selected) }, interactionSource = touch,
                modifier = Modifier.pressFeedback(touch), shape = MaterialTheme.shapes.extraLarge,color = colors.primaryContainer) {
                Row(verticalAlignment = Alignment.CenterVertically,modifier = Modifier.padding(8.dp)) {
                    Column(Modifier.weight(1f).padding(12.dp)) {
                        Text("Моя группа",style = MaterialTheme.typography.labelLarge)
                        Text(selected,style = MaterialTheme.typography.headlineMedium,fontWeight = FontWeight.Bold)
                    }
                    Glyph("Открыть расписание",1)
                    Spacer(Modifier.width(10.dp))
                }
            }
        }
        if (query.isEmpty() && letter.isBlank() && recent.isNotEmpty()) item(key = "recent", span = { GridItemSpan(maxLineSpan) }) {
            Column {
                Text("Недавние", style = MaterialTheme.typography.labelLarge, color = colors.onSurfaceVariant)
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    for (name in recent) FilledTonalButton({ onSelect(name) }) { Text(name) }
                }
            }
        }
        if (query.isEmpty()) item(key = "filter",span = { GridItemSpan(maxLineSpan) }) {
            Row(Modifier.horizontalScroll(rememberScrollState()),horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                (listOf("") + letters).forEach { prefix ->
                    Surface(selected = prefix == letter, onClick = { grid.requestScrollToItem(0); onLetter(prefix) }, shape = CircleShape,
                        color = if (letter == prefix) colors.primary else colors.surface) {
                        Box(Modifier.sizeIn(minWidth = 48.dp,minHeight = 48.dp).padding(horizontal = 10.dp),
                            contentAlignment = Alignment.Center) {
                            Text(prefix.ifEmpty { "Все" }, style = MaterialTheme.typography.labelLarge)
                        }
                    }
                }
            }
        }
        if (matches.isEmpty()) item(span = { GridItemSpan(maxLineSpan) }) {
            Text("Такой группы нет. Попробуйте ввести только цифры.",Modifier.padding(vertical = 12.dp))
        }
        for ((course, section) in sections) {
            item(key = "course:$course", span = { GridItemSpan(maxLineSpan) }) {
                Row(Modifier.fillMaxWidth().padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text(if (course == 0) "Другие группы" else "$course курс",
                        style = MaterialTheme.typography.titleMedium, color = colors.primary,
                        fontWeight = FontWeight.SemiBold)
                    HorizontalDivider(Modifier.weight(1f), color = colors.outlineVariant)
                }
            }
            items(section,key = { it }) { name ->
                val touch = remember { MutableInteractionSource() }
                Surface(selected = name == selected, interactionSource = touch, onClick = { onSelect(name) },
                    modifier = Modifier.animateItem(fadeInSpec = ScheduleMotion.effects(), placementSpec = null, fadeOutSpec = null)
                        .pressFeedback(touch),
                    shape = MaterialTheme.shapes.large,
                    color = if (name == selected) colors.primary else colors.surfaceContainer) {
                    Box(Modifier.heightIn(min = 54.dp),contentAlignment = Alignment.Center) {
                        Text(name,style = MaterialTheme.typography.titleMedium,fontWeight = FontWeight.Medium)
                    }
                }
            }
        }
    }
}
