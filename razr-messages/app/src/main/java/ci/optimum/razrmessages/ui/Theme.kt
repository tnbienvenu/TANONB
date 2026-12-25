package ci.optimum.razrmessages.ui

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import ci.optimum.razrmessages.data.ThemeMode

/** Couleurs issues de DESIGN_TOKENS.json. */
data class Bubbles(val incoming: Color, val outgoing: Color)

val LocalBubbles = staticCompositionLocalOf { Bubbles(Color.Gray, Color.Gray) }

private val dark = darkColorScheme(
    primary = Color(0xFF65DDCC), onPrimary = Color(0xFF102C29),
    primaryContainer = Color(0xFF164E49), onPrimaryContainer = Color(0xFFF1F5F6),
    secondaryContainer = Color(0xFF164E49), onSecondaryContainer = Color(0xFFF1F5F6),
    background = Color(0xFF10151B), onBackground = Color(0xFFF1F5F6),
    surface = Color(0xFF10151B), onSurface = Color(0xFFF1F5F6),
    surfaceContainer = Color(0xFF1B242D), surfaceContainerLow = Color(0xFF1B242D),
    surfaceContainerHigh = Color(0xFF27343D), surfaceContainerHighest = Color(0xFF27343D),
    surfaceVariant = Color(0xFF27343D), onSurfaceVariant = Color(0xFFB1BEC7),
    outline = Color(0xFF43525F), outlineVariant = Color(0xFF43525F), error = Color(0xFFFFB4AB),
)

private val light = lightColorScheme(
    primary = Color(0xFF146A62), onPrimary = Color.White,
    primaryContainer = Color(0xFFCAEFE8), onPrimaryContainer = Color(0xFF14242C),
    secondaryContainer = Color(0xFFCAEFE8), onSecondaryContainer = Color(0xFF14242C),
    background = Color(0xFFF4F7F8), onBackground = Color(0xFF14242C),
    surface = Color(0xFFF4F7F8), onSurface = Color(0xFF14242C),
    surfaceContainer = Color.White, surfaceContainerLow = Color.White,
    surfaceContainerHigh = Color(0xFFE7EEF0), surfaceContainerHighest = Color(0xFFE7EEF0),
    surfaceVariant = Color(0xFFE7EEF0), onSurfaceVariant = Color(0xFF51616A),
    outline = Color(0xFFB0BEC5), outlineVariant = Color(0xFFB0BEC5), error = Color(0xFFA9242D),
)

@Composable
fun RazrTheme(mode: ThemeMode, content: @Composable () -> Unit) {
    val isDark = when (mode) {
        ThemeMode.SYSTEM -> isSystemInDarkTheme()
        ThemeMode.DARK -> true
        ThemeMode.LIGHT -> false
    }
    val bubbles = if (isDark) Bubbles(Color(0xFF29353F), Color(0xFF164E49)) else Bubbles(Color(0xFFE1E9EC), Color(0xFFCAEFE8))
    CompositionLocalProvider(LocalBubbles provides bubbles) {
        MaterialTheme(
            colorScheme = if (isDark) dark else light,
            typography = Typography(
                headlineSmall = TextStyle(fontSize = 26.sp, lineHeight = 32.sp, fontWeight = FontWeight.SemiBold),
                titleMedium = TextStyle(fontSize = 16.sp, lineHeight = 22.sp, fontWeight = FontWeight.SemiBold),
            ),
            shapes = Shapes(medium = RoundedCornerShape(18.dp), small = RoundedCornerShape(12.dp), extraLarge = RoundedCornerShape(24.dp)),
            content = content,
        )
    }
}
