package com.example.ui.theme

import android.app.Activity
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat

private val DarkTechColorScheme = darkColorScheme(
    primary = ElectricBlue,
    onPrimary = OnAccentInk,
    primaryContainer = DeepBlueContainer,
    onPrimaryContainer = SkyGlow,
    secondary = CobaltPrimary,
    onSecondary = OnAccentInk,
    secondaryContainer = SlateSurface,
    onSecondaryContainer = TextPrimary,
    tertiary = EmeraldOnline,
    onTertiary = OnAccentInk,
    tertiaryContainer = EmeraldContainer,
    onTertiaryContainer = TextPrimary,
    background = CharcoalAbysmal,
    onBackground = TextPrimary,
    surface = GraphiteElevated,
    onSurface = TextPrimary,
    surfaceVariant = SlateSurface,
    onSurfaceVariant = TextSecondary,
    surfaceContainerLowest = CharcoalAbysmal,
    surfaceContainerLow = GraphiteElevated,
    surfaceContainer = SlateSurface,
    surfaceContainerHigh = SlateVariant,
    outline = BorderHairline,
    outlineVariant = Color(0xFF262626),
    error = CoralError,
    onError = OnAccentInk,
    errorContainer = CoralContainer,
    onErrorContainer = TextPrimary
)

private val AppShapes = Shapes(
    extraSmall = RoundedCornerShape(8.dp),
    small = RoundedCornerShape(10.dp),
    medium = RoundedCornerShape(14.dp),
    large = RoundedCornerShape(18.dp),
    extraLarge = RoundedCornerShape(24.dp)
)

@Composable
fun NubeLocalTheme(
    content: @Composable () -> Unit
) {
    val view = LocalView.current
    if (!view.isInEditMode) {
        SideEffect {
            val window = (view.context as? Activity)?.window
            if (window != null) {
                WindowCompat.getInsetsController(window, view).apply {
                    isAppearanceLightStatusBars = false
                    isAppearanceLightNavigationBars = false
                }
            }
        }
    }

    MaterialTheme(
        colorScheme = DarkTechColorScheme,
        typography = AppTypography,
        shapes = AppShapes,
        content = content
    )
}
