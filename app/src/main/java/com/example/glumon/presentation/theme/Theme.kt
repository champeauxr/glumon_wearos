package com.example.glumon.presentation.theme

import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.wear.compose.material3.ColorScheme
import androidx.wear.compose.material3.MaterialTheme
import com.example.glumon.model.GlucoseRangeStatus

object GlumonColors {
    val InRange = Color(0xFF34D399)
    val InRangeContainer = Color(0xFF0D3326)
    val High = Color(0xFFFBBF24)
    val HighContainer = Color(0xFF3B2B0A)
    val Low = Color(0xFFF87171)
    val LowContainer = Color(0xFF3F1215)

    val Accent = Color(0xFF38BDF8)
    val SurfaceCard = Color(0xFF161C24)
    val TextSecondary = Color(0xFF94A3B8)
}

fun GlucoseRangeStatus.accentColor(): Color = when (this) {
    GlucoseRangeStatus.IN_RANGE -> GlumonColors.InRange
    GlucoseRangeStatus.HIGH -> GlumonColors.High
    GlucoseRangeStatus.LOW -> GlumonColors.Low
}

fun GlucoseRangeStatus.containerColor(): Color = when (this) {
    GlucoseRangeStatus.IN_RANGE -> GlumonColors.InRangeContainer
    GlucoseRangeStatus.HIGH -> GlumonColors.HighContainer
    GlucoseRangeStatus.LOW -> GlumonColors.LowContainer
}

private val GlumonWearColorScheme = ColorScheme(
    primary = GlumonColors.Accent,
    onPrimary = Color(0xFF061A26),
    primaryContainer = Color(0xFF0E344B),
    onPrimaryContainer = Color(0xFFD8F3FF),
    secondary = GlumonColors.InRange,
    onSecondary = Color(0xFF04261B),
    surfaceContainer = GlumonColors.SurfaceCard,
    onSurface = Color(0xFFF8FAFC),
    onSurfaceVariant = GlumonColors.TextSecondary,
    background = Color.Black,
    onBackground = Color(0xFFF8FAFC),
    error = GlumonColors.Low,
    onError = Color(0xFF2B070A),
)

@Composable
fun GlumonWearTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = GlumonWearColorScheme,
        content = content,
    )
}
