package lt.trafik.app.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

/** Wireframe look: greys only, ONE accent colour for the single primary action of a screen (spec 6.2). */
val Ink = Color(0xFF111111)
val Grey100 = Color(0xFFF2F2F2)
val Grey200 = Color(0xFFE6E6E6)
val Grey300 = Color(0xFFBDBDBD)
val Grey600 = Color(0xFF666666)
val Accent = Color(0xFF1A5BFF)

private val scheme = lightColorScheme(
    primary = Accent, onPrimary = Color.White,
    secondary = Ink, onSecondary = Color.White,
    background = Color.White, onBackground = Ink,
    surface = Color.White, onSurface = Ink,
    surfaceVariant = Grey100, onSurfaceVariant = Grey600,
    outline = Grey300, outlineVariant = Grey200,
)

@Composable
fun TrafikTheme(content: @Composable () -> Unit) {
    // Light only (wireframes are light). Text uses sp everywhere so it scales to 200%.
    MaterialTheme(colorScheme = scheme, content = content)
}
