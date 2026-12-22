package dev.mudasir.savebox.ui

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import dev.mudasir.savebox.model.SourceApp

private val Indigo = Color(0xFF4F46E5)
private val IndigoLight = Color(0xFFA5B4FC)

private val LightColors = lightColorScheme(
    primary = Indigo,
    onPrimary = Color.White,
    primaryContainer = Color(0xFFE0E7FF),
    onPrimaryContainer = Color(0xFF1E1B4B),
    secondary = Color(0xFF0F766E),
    secondaryContainer = Color(0xFFCCFBF1),
    surface = Color(0xFFFCFCFF),
    background = Color(0xFFF7F7FB),
)

private val DarkColors = darkColorScheme(
    primary = IndigoLight,
    onPrimary = Color(0xFF1E1B4B),
    primaryContainer = Color(0xFF3730A3),
    onPrimaryContainer = Color(0xFFE0E7FF),
    secondary = Color(0xFF5EEAD4),
    secondaryContainer = Color(0xFF115E59),
)

@Composable
fun SaveBoxTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = if (isSystemInDarkTheme()) DarkColors else LightColors,
        content = content,
    )
}

fun SourceApp.brandColor(): Color = when (this) {
    SourceApp.INSTAGRAM -> Color(0xFFE1306C)
    SourceApp.TIKTOK -> Color(0xFF111111)
    SourceApp.FACEBOOK -> Color(0xFF1877F2)
    SourceApp.LINKEDIN -> Color(0xFF0A66C2)
    SourceApp.YOUTUBE -> Color(0xFFFF0000)
    SourceApp.X -> Color(0xFF14171A)
    SourceApp.REDDIT -> Color(0xFFFF4500)
    SourceApp.WEB -> Color(0xFF6B7280)
    SourceApp.SCREENSHOT -> Color(0xFF7C3AED)
    SourceApp.GALLERY -> Color(0xFF059669)
    SourceApp.NOTE -> Color(0xFFD97706)
}

/** Two-letter badge used instead of brand logos. */
fun SourceApp.badge(): String = when (this) {
    SourceApp.INSTAGRAM -> "IG"
    SourceApp.TIKTOK -> "TT"
    SourceApp.FACEBOOK -> "FB"
    SourceApp.LINKEDIN -> "in"
    SourceApp.YOUTUBE -> "YT"
    SourceApp.X -> "X"
    SourceApp.REDDIT -> "R"
    SourceApp.WEB -> "W"
    SourceApp.SCREENSHOT -> "SS"
    SourceApp.GALLERY -> "G"
    SourceApp.NOTE -> "N"
}
