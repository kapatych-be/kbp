package by.kbp.schedule

import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.ui.graphics.Color

internal val collegeLight by lazy {
    lightColorScheme(
        primary = Color(0xFF113F40), onPrimary = Color(0xFFFFFAEF),
        primaryContainer = Color(0xFFC9EAE5), onPrimaryContainer = Color(0xFF073736),
        secondary = Color(0xFF485F5C), onSecondary = Color.White,
        secondaryContainer = Color(0xFFD8E8E4), onSecondaryContainer = Color(0xFF203733),
        tertiary = Color(0xFF805000), onTertiary = Color.White,
        tertiaryContainer = Color(0xFFFFDB80), onTertiaryContainer = Color(0xFF422800),
        background = Color(0xFFFFFCF5), onBackground = Color(0xFF162322),
        surface = Color(0xFFFFFCF5), onSurface = Color(0xFF162322),
        surfaceVariant = Color(0xFFE0E7E2), onSurfaceVariant = Color(0xFF40504E),
        surfaceTint = Color(0xFF113F40), outline = Color(0xFF687875), outlineVariant = Color(0xFFC4CEC9),
        surfaceContainerLowest = Color.White, surfaceContainerLow = Color(0xFFF6F5EE),
        surfaceContainer = Color(0xFFF0F1EA), surfaceContainerHigh = Color(0xFFEAECE5),
        surfaceContainerHighest = Color(0xFFE2E7E0), surfaceBright = Color(0xFFFFFCF5),
        surfaceDim = Color(0xFFDADFD9), inverseSurface = Color(0xFF203332),
        inverseOnSurface = Color(0xFFF6F5EE), inversePrimary = Color(0xFFFFDB80)
    )
}

internal val collegeDark by lazy {
    darkColorScheme(
        primary = Color(0xFFFFDB80), onPrimary = Color(0xFF302100),
        primaryContainer = Color(0xFF235050), onPrimaryContainer = Color(0xFFD0F1EB),
        secondary = Color(0xFFB3CCC7), onSecondary = Color(0xFF1F3633),
        secondaryContainer = Color(0xFF334B48), onSecondaryContainer = Color(0xFFD8E8E4),
        tertiary = Color(0xFFFFC45B), onTertiary = Color(0xFF422800),
        tertiaryContainer = Color(0xFF624000), onTertiaryContainer = Color(0xFFFFE4A5),
        background = Color(0xFF0B1515), onBackground = Color(0xFFF6F5EE),
        surface = Color(0xFF0B1515), onSurface = Color(0xFFF6F5EE),
        surfaceVariant = Color(0xFF354745), onSurfaceVariant = Color(0xFFBFCCC7),
        surfaceTint = Color(0xFF97D3CC), outline = Color(0xFF91A29D), outlineVariant = Color(0xFF40504E),
        surfaceContainerLowest = Color(0xFF071010), surfaceContainerLow = Color(0xFF101C1C),
        surfaceContainer = Color(0xFF172423), surfaceContainerHigh = Color(0xFF20302F),
        surfaceContainerHighest = Color(0xFF293B39), surfaceBright = Color(0xFF30423F),
        surfaceDim = Color(0xFF0B1515), inverseSurface = Color(0xFFF6F5EE),
        inverseOnSurface = Color(0xFF162322), inversePrimary = Color(0xFF113F40)
    )
}
