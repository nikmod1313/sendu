package app.sendu.ui

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

val LiveGreen = Color(0xFF1FA45B)

@Composable
fun SenduTheme(content: @Composable () -> Unit) {
    val colors = if (isSystemInDarkTheme()) {
        darkColorScheme(primary = Color(0xFFF2F2F2), onPrimary = Color(0xFF111111))
    } else {
        lightColorScheme(primary = Color(0xFF111111), onPrimary = Color.White, background = Color.White, surface = Color.White)
    }
    MaterialTheme(colorScheme = colors, content = content)
}
