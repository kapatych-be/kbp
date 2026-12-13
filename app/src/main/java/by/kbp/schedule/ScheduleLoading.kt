package by.kbp.schedule

import android.animation.ValueAnimator
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.*
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay

@Composable
internal fun ScheduleLoading(imported: Boolean, cancel: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val pulse = remember { Animatable(1f) }
    var visible by remember { mutableStateOf(false) }
    var slow by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        delay(220)
        visible = true
        delay(5780)
        slow = true
    }
    LaunchedEffect(visible) {
        if (visible && ValueAnimator.areAnimatorsEnabled()) {
            repeat(3) {
                pulse.animateTo(.54f, tween(820))
                pulse.animateTo(1f, tween(820))
            }
        }
    }
    val status = when {
        imported -> "Читаем файл…"
        slow -> "Ждём ответа сайта…"
        else -> "Загружаем расписание…"
    }
    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().heightIn(min = 60.dp),verticalAlignment = Alignment.CenterVertically) {
            if (visible) {
                CircularProgressIndicator(Modifier.size(20.dp).clearAndSetSemantics {}, strokeWidth = 2.dp)
                Spacer(Modifier.width(12.dp))
            }
            Text(status, Modifier.weight(1f).semantics { liveRegion = LiveRegionMode.Polite },
                style = MaterialTheme.typography.titleMedium)
            TextButton(onClick = cancel) { Text("Отмена") }
        }
        if (!visible) return@Column
        Column(Modifier.weight(1f).fillMaxWidth().clearAndSetSemantics {}
            .graphicsLayer { alpha = pulse.value }) {
            val widths = listOf(.68f,.53f,.78f,.62f,.72f,.55f,.65f)
            Column(Modifier.weight(1f).fillMaxWidth()) {
                widths.forEachIndexed { index, width ->
                    if (index > 0) HorizontalDivider(Modifier.padding(start = 48.dp),color = colors.surfaceContainerHigh)
                    Row(Modifier.fillMaxWidth().height(66.dp),verticalAlignment = Alignment.CenterVertically) {
                        Spacer(Modifier.size(36.dp).background(colors.surfaceContainerHighest, CircleShape))
                        Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                            Spacer(Modifier.fillMaxWidth(width).height(15.dp).background(colors.surfaceContainerHighest,CircleShape))
                            Spacer(Modifier.height(9.dp))
                            Spacer(Modifier.fillMaxWidth(width * .73f).height(11.dp).background(colors.surfaceContainerHigh,CircleShape))
                        }
                        Spacer(Modifier.size(36.dp,22.dp).background(colors.surfaceContainerHighest,MaterialTheme.shapes.small))
                    }
                }
            }
            Surface(color = colors.surfaceContainerHigh, shape = MaterialTheme.shapes.extraLarge) {
                Column(Modifier.padding(horizontal = 14.dp, vertical = 16.dp),horizontalAlignment = Alignment.CenterHorizontally) {
                    Spacer(Modifier.size(132.dp,15.dp).background(colors.outlineVariant.copy(alpha=.6f),CircleShape))
                    Spacer(Modifier.height(18.dp))
                    Row(Modifier.fillMaxWidth(),horizontalArrangement = Arrangement.SpaceAround) {
                        repeat(6) {
                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                Spacer(Modifier.size(18.dp,9.dp).background(colors.outlineVariant.copy(alpha=.6f),CircleShape))
                                Spacer(Modifier.height(8.dp))
                                Spacer(Modifier.size(28.dp,22.dp).background(colors.outlineVariant.copy(alpha=.6f), MaterialTheme.shapes.small))
                            }
                        }
                    }
                }
            }
            Spacer(Modifier.height(8.dp))
        }
    }
}

@Composable
internal fun NoSchedule(offline: Boolean, imported: Boolean, error: String, retry: () -> Unit,
                        openFile: () -> Unit, openSite: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 12.dp, vertical = 24.dp),
        verticalArrangement = Arrangement.Center) {
        Canvas(Modifier.size(80.dp)) {
            val u = size.width / 80
            drawCircle(colors.secondaryContainer)
            val color = colors.onSecondaryContainer
            drawRoundRect(color, Offset(19*u,22*u),Size(42*u,39*u),CornerRadius(6*u),style = Stroke(3*u))
            fun line(x: Int,y: Int,x2: Int,y2: Int) =
                drawLine(color, Offset(x*u,y*u),Offset(x2*u,y2*u), 3*u,StrokeCap.Round)
            line(20,33,60,33)
            line(30,18,30,26)
            line(50,18,50,26)
            line(40,40,40,47)
            drawCircle(color,2*u,Offset(40*u,53*u))
        }
        Spacer(Modifier.height(24.dp))
        Text(when {
            offline -> "Нет подключения"
            imported -> "Не удалось открыть файл"
            else -> "Расписание недоступно"
        },style = MaterialTheme.typography.headlineSmall,fontWeight = FontWeight.SemiBold)
        Spacer(Modifier.height(10.dp))
        Text(if (offline) "Расписание ещё не сохранено. Когда появится интернет, приложение повторит запрос."
            else error, color = colors.onSurfaceVariant)
        Spacer(Modifier.height(24.dp))
        Button(onClick = if (offline || imported) openFile else retry,
            modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp)) {
            Text(if (offline || imported) "Выбрать другой файл".takeIf { imported } ?: "Импорт из файла" else "Повторить загрузку")
        }
        if (!offline) {
            TextButton(onClick = if (imported) retry else openFile,modifier = Modifier.fillMaxWidth()) {
                Text(if (imported) "Загрузить с сайта" else "Импорт из файла")
            }
            TextButton(onClick = openSite,modifier = Modifier.fillMaxWidth()) { Text("Открыть сайт КБП") }
        }
    }
}
