package app.sendu.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import app.sendu.ui.design.Palette
import app.sendu.ui.design.SenduTypography

/** Kept for places that mark something as live; now the seal red rather than a UI green. */
val LiveGreen = Palette.Vermilion

/**
 * One light theme on purpose: the app is printed matter (cream paper, slate wash, ink), the way the
 * moodboard's plates are, so it looks the same in dark mode rather than inverting into something else.
 */
@Composable
fun SenduTheme(content: @Composable () -> Unit) {
    val colors = lightColorScheme(
        primary = Palette.Ink, onPrimary = Palette.Cream,
        secondary = Palette.SlateDeep, onSecondary = Palette.Cream,
        tertiary = Palette.Vermilion, onTertiary = Palette.Cream,
        background = Palette.Cream, onBackground = Palette.Ink,
        surface = Palette.Cream, onSurface = Palette.Ink,
        surfaceVariant = Palette.CreamDeep, onSurfaceVariant = Palette.InkSoft,
        surfaceContainer = Palette.Cream, surfaceContainerHigh = Palette.Cream, surfaceContainerHighest = Palette.CreamDeep,
        outline = Palette.InkSoft, outlineVariant = Palette.InkFaint,
        error = Palette.Vermilion, onError = Palette.Cream,
        scrim = Color(0x9934485F),
    )
    MaterialTheme(colorScheme = colors, typography = SenduTypography, content = content)
}
