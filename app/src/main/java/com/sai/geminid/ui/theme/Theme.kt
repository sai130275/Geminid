package com.sai.geminid.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable

private val GeminidDarkColorScheme = darkColorScheme(
    primary = CameraAmber,
    onPrimary = CameraBlack,
    secondary = CameraWhite,
    onSecondary = CameraBlack,
    tertiary = CameraAmber,
    background = CameraBlack,
    onBackground = CameraWhite,
    surface = CameraCharcoal,
    onSurface = CameraWhite,
    surfaceVariant = CameraSurfaceVariant,
    onSurfaceVariant = CameraMutedWhite,
    outline = CameraOutline,
    error = CameraErrorRed,
    onError = CameraBlack
)

@Composable
fun GeminidTheme(
    darkTheme: Boolean = true,
    dynamicColor: Boolean = false,
    content: @Composable () -> Unit
) {
    MaterialTheme(
        colorScheme = GeminidDarkColorScheme,
        typography = Typography,
        content = content
    )
}
