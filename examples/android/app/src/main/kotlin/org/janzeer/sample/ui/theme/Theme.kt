package org.janzeer.sample.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

val LiveGreen = Color(0xFF16A34A)
val WarnAmber = Color(0xFFD97706)
val ErrorRed = Color(0xFFDC2626)

private val LightColors = lightColorScheme(
    primary = Color(0xFF0E3A4D),
    onPrimary = Color(0xFFFFFFFF),
    primaryContainer = Color(0xFFD2ECF7),
    onPrimaryContainer = Color(0xFF072330),
    secondary = Color(0xFF0284C7),
    onSecondary = Color(0xFFFFFFFF),
    secondaryContainer = Color(0xFFE0F2FE),
    onSecondaryContainer = Color(0xFF0C4A6E),
    background = Color(0xFFF8FAFC),
    onBackground = Color(0xFF0F172A),
    surface = Color(0xFFFFFFFF),
    onSurface = Color(0xFF0F172A),
    surfaceVariant = Color(0xFFEEF2F6),
    onSurfaceVariant = Color(0xFF475569),
    outline = Color(0xFFCBD5E1),
)

private val DarkColors = darkColorScheme(
    primary = Color(0xFF38BDF8),
    onPrimary = Color(0xFF062536),
    primaryContainer = Color(0xFF0F3D52),
    onPrimaryContainer = Color(0xFFD2ECF7),
    secondary = Color(0xFF7DD3FC),
    onSecondary = Color(0xFF082F49),
    secondaryContainer = Color(0xFF164E63),
    onSecondaryContainer = Color(0xFFE0F2FE),
    background = Color(0xFF0B1117),
    onBackground = Color(0xFFF1F5F9),
    surface = Color(0xFF111923),
    onSurface = Color(0xFFF1F5F9),
    surfaceVariant = Color(0xFF1C2735),
    onSurfaceVariant = Color(0xFF94A3B8),
    outline = Color(0xFF334155),
)

@Composable
fun JanzeerTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit,
) {
    MaterialTheme(
        colorScheme = if (darkTheme) DarkColors else LightColors,
        content = content,
    )
}
