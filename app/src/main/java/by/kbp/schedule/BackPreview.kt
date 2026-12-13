package by.kbp.schedule

import androidx.activity.compose.PredictiveBackHandler
import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

@Composable
internal fun BackPreview(
    screen: Boolean,
    enabled: Boolean,
    back: () -> Unit,
    previous: @Composable ColumnScope.() -> Unit,
    content: @Composable ColumnScope.() -> Unit
) {
    val progress = remember(screen) { Animatable(0f) }
    val scope = rememberCoroutineScope()
    var direction by remember { mutableFloatStateOf(1f) }
    PredictiveBackHandler(enabled) { events ->
        try {
            events.collect { event ->
                direction = if (event.swipeEdge == 0) 1f else -1f
                progress.snapTo(event.progress.coerceIn(0f, 1f))
            }
            back()
        } catch (cancel: CancellationException) {
            scope.launch { progress.animateTo(0f, ScheduleMotion.calendar()) }
            throw cancel
        }
    }
    val reveal by remember(progress) { derivedStateOf { progress.value > 0f } }
    val frame = Modifier.widthIn(max = 720.dp).fillMaxSize()
    if (reveal) {
        Column(frame.clearAndSetSemantics {}.graphicsLayer {
            alpha = .6f + .4f * progress.value
            translationX = -direction * size.width * .08f * (1f - progress.value)
        }.padding(horizontal = 16.dp), content = previous)
    }
    val corners = MaterialTheme.shapes.extraLarge
    Column(frame.graphicsLayer {
        val p = progress.value
        translationX = direction * size.width * p * .88f
        scaleX = 1f - p * .07f
        scaleY = scaleX
        shape = corners
        clip = p > 0f
    }.background(MaterialTheme.colorScheme.surface).padding(horizontal = 16.dp)
        .screenEntrance(screen), content = content)
}
