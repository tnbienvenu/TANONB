package com.tanonb.wifitel

import androidx.compose.foundation.background
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

val Indigo = Color(0xFF4338CA)
val Violet = Color(0xFF7C3AED)
val Green = Color(0xFF12A150)
val Red = Color(0xFFE5484D)
val Orange = Color(0xFFF76B15)
val Night = Color(0xFF15123A)

val HeaderBrush = Brush.linearGradient(listOf(Indigo, Violet))
val CallBrush = Brush.verticalGradient(listOf(Color(0xFF2A2270), Night, Color(0xFF0B0920)))

private val Light = lightColorScheme(
    primary = Indigo,
    onPrimary = Color.White,
    primaryContainer = Color(0xFFE4E1FF),
    onPrimaryContainer = Color(0xFF1C1366),
    secondaryContainer = Color(0xFFE4E1FF),
    onSecondaryContainer = Indigo,
    background = Color(0xFFF4F3FB),
    surface = Color(0xFFF4F3FB),
    surfaceContainerLowest = Color.White,
    surfaceContainer = Color.White,
    surfaceVariant = Color(0xFFE9E7F6),
    error = Red,
)

private val Dark = darkColorScheme(
    primary = Color(0xFFB4AEFF),
    onPrimary = Color(0xFF1C1366),
    primaryContainer = Color(0xFF3A2FA8),
    onPrimaryContainer = Color(0xFFE4E1FF),
    secondaryContainer = Color(0xFF322C6B),
    onSecondaryContainer = Color(0xFFE4E1FF),
    background = Color(0xFF100E1F),
    surface = Color(0xFF100E1F),
    surfaceContainerLowest = Color(0xFF1B1833),
    surfaceContainer = Color(0xFF1B1833),
    surfaceVariant = Color(0xFF2A2647),
    error = Color(0xFFFF8589),
)

@Composable
fun AppTheme(content: @Composable () -> Unit) =
    MaterialTheme(colorScheme = if (isSystemInDarkTheme()) Dark else Light, content = content)

private val AvatarColors = listOf(
    Color(0xFF4F46E5), Color(0xFF0E9384), Color(0xFFDB2777), Color(0xFFEA580C),
    Color(0xFF7C3AED), Color(0xFF0284C7), Color(0xFF65A30D), Color(0xFFB91C5C),
)

/** Pastille aux initiales : chaque personne garde la même couleur. */
@Composable
fun Avatar(name: String, size: Dp = 48.dp, online: Boolean = false) {
    val words = name.trim().split(' ').filter { it.isNotEmpty() }
    val initials = words.take(2).joinToString("") { it.first().uppercase() }.ifEmpty { "?" }
    Box(Modifier.size(size).clearAndSetSemantics {}) {
        Box(
            Modifier.size(size).clip(CircleShape)
                .background(AvatarColors[name.hashCode().mod(AvatarColors.size)]),
            contentAlignment = Alignment.Center,
        ) {
            Text(initials, color = Color.White, fontWeight = FontWeight.Bold, fontSize = (size.value * 0.36f).sp)
        }
        if (online) {
            Box(
                Modifier.align(Alignment.BottomEnd).size(size * 0.28f).clip(CircleShape)
                    .background(MaterialTheme.colorScheme.surfaceContainer),
                contentAlignment = Alignment.Center,
            ) { Box(Modifier.size(size * 0.19f).clip(CircleShape).background(Green)) }
        }
    }
}

/** Gros bouton rond avec sa légende ; toute la colonne est cliquable. */
@Composable
fun RoundAction(
    icon: ImageVector,
    label: String,
    onClick: () -> Unit,
    color: Color = Color.White.copy(alpha = 0.16f),
    iconColor: Color = Color.White,
    labelColor: Color = Color.White,
    size: Dp = 60.dp,
) {
    Surface(onClick = onClick, color = Color.Transparent, shape = MaterialTheme.shapes.large) {
        Column(
            Modifier.widthIn(min = 80.dp, max = 96.dp),
            verticalArrangement = Arrangement.Top,
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Box(Modifier.size(size).clip(CircleShape).background(color), contentAlignment = Alignment.Center) {
                Icon(icon, null, Modifier.size(size * 0.46f), tint = iconColor)
            }
            Spacer(Modifier.height(6.dp))
            Text(label, color = labelColor, style = MaterialTheme.typography.labelMedium, textAlign = TextAlign.Center)
        }
    }
}
