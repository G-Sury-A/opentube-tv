package com.opentube.tv.ui.theme

import androidx.compose.runtime.Composable
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.darkColorScheme

private val OpenTubeTvColorScheme = darkColorScheme(
    primary = TvPrimaryWhite,
    onPrimary = TvBackground,
    primaryContainer = TvPrimaryRed,
    onPrimaryContainer = TvPrimaryWhite,
    secondary = TvSecondaryText,
    onSecondary = TvBackground,
    background = TvBackground,
    onBackground = TvPrimaryWhite,
    surface = TvSurface,
    onSurface = TvPrimaryWhite,
    surfaceVariant = TvSurfaceElevated,
    onSurfaceVariant = TvSecondaryText,
    border = TvBorderSubtle,
    error = TvErrorAccent,
    onError = TvBackground
)

@Composable
fun OpenTubeTVTheme(
    content: @Composable () -> Unit
) {
    MaterialTheme(
        colorScheme = OpenTubeTvColorScheme,
        typography = TvTypography,
        content = content
    )
}
