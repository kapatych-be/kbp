package by.kbp.schedule

import android.view.HapticFeedbackConstants
import androidx.compose.ui.draw.drawBehind
import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp

@Composable
internal fun selectionTick(): () -> Unit {
    val view = LocalView.current
    return remember(view) { { if (view.context.schedulePrefs.getBoolean("haptic",true)) view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK); Unit } }
}

@Composable
internal fun Modifier.iconMotion(checked: Boolean, bell: Boolean = false): Modifier {
    if (LocalLite.current) return this
    val value = remember { Animatable(0f) }
    var previous by remember { mutableStateOf(checked) }
    LaunchedEffect(checked) {
        if (checked == previous) return@LaunchedEffect
        previous = checked
        value.snapTo(if (checked) 1f else -.7f)
        value.animateTo(0f, spring(dampingRatio = if (bell) .38f else .56f, stiffness = 520f))
    }
    return graphicsLayer {
        rotationZ = value.value * if (bell) 19f else -13f
        scaleX = 1f + value.value * if (bell) .07f else .17f
        scaleY = scaleX
    }
}

@Composable
internal fun PinIcon(pinned: Boolean, label: String) {
    Icon(painterResource(if (pinned) R.drawable.star_filled else R.drawable.star_outline),
        label, Modifier.iconMotion(pinned), tint = MaterialTheme.colorScheme.primary)
}

// One transition clock for all roles. Retarget from the current frame on rapid taps.
@Composable
internal fun paletteTransition(target: ColorScheme): ColorScheme {
    if (LocalLite.current) return target
    var from by remember { mutableStateOf(target) }
    var to by remember { mutableStateOf(target) }
    val fraction = remember { Animatable(1f) }
    val t = fraction.value
    val current = if (t >= 1f) to else to.copy(
        primary = lerp(from.primary, to.primary, t),
        onPrimary = lerp(from.onPrimary, to.onPrimary, t),
        primaryContainer = lerp(from.primaryContainer, to.primaryContainer, t),
        onPrimaryContainer = lerp(from.onPrimaryContainer, to.onPrimaryContainer, t),
        inversePrimary = lerp(from.inversePrimary, to.inversePrimary, t),
        secondary = lerp(from.secondary, to.secondary, t),
        onSecondary = lerp(from.onSecondary, to.onSecondary, t),
        secondaryContainer = lerp(from.secondaryContainer, to.secondaryContainer, t),
        onSecondaryContainer = lerp(from.onSecondaryContainer, to.onSecondaryContainer, t),
        tertiary = lerp(from.tertiary, to.tertiary, t),
        onTertiary = lerp(from.onTertiary, to.onTertiary, t),
        tertiaryContainer = lerp(from.tertiaryContainer, to.tertiaryContainer, t),
        onTertiaryContainer = lerp(from.onTertiaryContainer, to.onTertiaryContainer, t),
        background = lerp(from.background, to.background, t),
        onBackground = lerp(from.onBackground, to.onBackground, t),
        surface = lerp(from.surface, to.surface, t),
        onSurface = lerp(from.onSurface, to.onSurface, t),
        surfaceVariant = lerp(from.surfaceVariant, to.surfaceVariant, t),
        onSurfaceVariant = lerp(from.onSurfaceVariant, to.onSurfaceVariant, t),
        surfaceTint = lerp(from.surfaceTint, to.surfaceTint, t),
        inverseSurface = lerp(from.inverseSurface, to.inverseSurface, t),
        inverseOnSurface = lerp(from.inverseOnSurface, to.inverseOnSurface, t),
        error = lerp(from.error, to.error, t),
        onError = lerp(from.onError, to.onError, t),
        errorContainer = lerp(from.errorContainer, to.errorContainer, t),
        onErrorContainer = lerp(from.onErrorContainer, to.onErrorContainer, t),
        outline = lerp(from.outline, to.outline, t),
        outlineVariant = lerp(from.outlineVariant, to.outlineVariant, t),
        scrim = lerp(from.scrim, to.scrim, t),
        surfaceBright = lerp(from.surfaceBright, to.surfaceBright, t),
        surfaceDim = lerp(from.surfaceDim, to.surfaceDim, t),
        surfaceContainer = lerp(from.surfaceContainer, to.surfaceContainer, t),
        surfaceContainerHigh = lerp(from.surfaceContainerHigh, to.surfaceContainerHigh, t),
        surfaceContainerHighest = lerp(from.surfaceContainerHighest, to.surfaceContainerHighest, t),
        surfaceContainerLow = lerp(from.surfaceContainerLow, to.surfaceContainerLow, t),
        surfaceContainerLowest = lerp(from.surfaceContainerLowest, to.surfaceContainerLowest, t),
    )
    LaunchedEffect(target) {
        if (target === to) return@LaunchedEffect
        fraction.snapTo(0f)
        from = current
        to = target
        fraction.animateTo(1f, tween(240, easing = FastOutSlowInEasing))
    }
    return current
}

// Retain removed slots until their exit finishes. New dates get a fresh list.
@Composable
internal fun AnimatedPairs(rows: List<PairRow>, render: @Composable (Int, PairRow) -> Unit) {
    if (LocalLite.current) {
        rows.forEachIndexed { index, row -> render(index, row) }
        return
    }
    val slots = remember(rows) { rows.groupBy { it.number } }
    var retained by remember { mutableStateOf(slots.keys.toList()) }
    val numbers = remember(retained, slots) { (retained + slots.keys).distinct().sorted() }
    SideEffect { retained = numbers }
    var position = 0
    for (number in numbers) key(number) {
        val entries = slots[number].orEmpty()
        val start = position
        position += entries.size
        val state = remember {
            MutableTransitionState(if (number in retained) entries else emptyList())
        }
        state.targetState = entries
        val transition = rememberTransition(state, label = "Пара")
        if (entries.isEmpty() && transition.currentState.isEmpty() && !transition.isRunning) {
            LaunchedEffect(number) { retained = retained - number }
        }
        transition.AnimatedContent(
            transitionSpec = {
                (fadeIn(tween(145, 45)) + slideInVertically { it / 12 })
                    .togetherWith(fadeOut(tween(90)))
                    .using(SizeTransform { _, _ -> ScheduleMotion.calendar() })
            }
        ) { items ->
            Column(Modifier.fillMaxWidth()) {
                items.forEachIndexed { i, row -> render(start + i, row) }
            }
        }
    }
}

@Composable
internal fun Modifier.replacementPulse(enabled:Boolean, key:PairRow):Modifier {
    if (!enabled || LocalLite.current) return this
    val color = MaterialTheme.colorScheme.tertiaryContainer
    val amount = remember(key) { Animatable(.75f) }
    LaunchedEffect(key) { amount.animateTo(0f,tween(1100)) }
    return drawBehind {
        val radius = 16.dp.toPx()
        drawRoundRect(color.copy(alpha = amount.value),cornerRadius = androidx.compose.ui.geometry.CornerRadius(radius))
    }
}
