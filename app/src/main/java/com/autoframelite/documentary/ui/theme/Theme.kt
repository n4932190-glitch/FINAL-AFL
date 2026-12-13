package com.autoframelite.documentary.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.dp

private val DocumentaryDarkColorScheme = darkColorScheme(
    primary = CinemaAmber,
    onPrimary = ObsidianBackground,
    primaryContainer = CinemaAmberDark,
    onPrimaryContainer = CinemaAmber,
    secondary = CinemaCyan,
    onSecondary = ObsidianBackground,
    secondaryContainer = CinemaCyanDark,
    onSecondaryContainer = CinemaCyan,
    background = ObsidianBackground,
    onBackground = TextPrimary,
    surface = StudioSurface,
    onSurface = TextPrimary,
    surfaceVariant = ElevatedCard,
    onSurfaceVariant = TextSecondary,
    outline = HairlineBorder,
    error = StatusError,
    onError = TextPrimary,
    errorContainer = StatusErrorBg,
    onErrorContainer = StatusError,
)

private val AutoFrameShapes = Shapes(
    small = RoundedCornerShape(10.dp),
    medium = RoundedCornerShape(14.dp),
    large = RoundedCornerShape(18.dp),
)

@Composable
fun AutoFrameLiteTheme(
    content: @Composable () -> Unit,
) {
    MaterialTheme(
        colorScheme = DocumentaryDarkColorScheme,
        typography = AutoFrameTypography,
        shapes = AutoFrameShapes,
        content = content,
    )
}
