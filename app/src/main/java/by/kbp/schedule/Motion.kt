package by.kbp.schedule

import android.animation.ValueAnimator
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.dp

// Material 3 Expressive spatial and effects tokens (material3 1.4).
internal object ScheduleMotion {
    fun <T> spatial() = spring<T>(dampingRatio = .92f, stiffness = 440f)
    fun <T> calendar() = spring<T>(dampingRatio = 1f, stiffness = 650f)
    fun <T> fastSpatial() = spring<T>(dampingRatio = .84f, stiffness = 800f)
    fun <T> effects() = spring<T>(dampingRatio = 1f, stiffness = 1600f)
}

@Composable
internal fun Modifier.screenEntrance(screen: Any): Modifier {
    if (LocalLite.current) return this
    val progress = remember(screen) {
        Animatable(if (ValueAnimator.areAnimatorsEnabled()) 0f else 1f)
    }
    LaunchedEffect(progress) { progress.animateTo(1f, ScheduleMotion.spatial()) }
    return graphicsLayer {
        translationY = (1f - progress.value) * 8.dp.toPx()
    }
}

@Composable
internal fun Modifier.pressFeedback(source: MutableInteractionSource): Modifier {
    if (LocalLite.current) return this
    val pressed by source.collectIsPressedAsState()
    val scale = animateFloatAsState(
        if (pressed) .97f else 1f,
        animationSpec = if (pressed) ScheduleMotion.effects() else ScheduleMotion.fastSpatial(),
        label = "Отклик на нажатие"
    )
    return graphicsLayer { scaleX = scale.value; scaleY = scale.value }
}
