package com.amchogoem.tiatr.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

val StageCrimson = Color(0xFFB71C3A)
val StageCrimsonDark = Color(0xFFE0526D)
val StageGold = Color(0xFFE0B341)

private val AmchoDarkScheme = darkColorScheme(
    primary = StageCrimsonDark,
    onPrimary = Color(0xFF1A050A),
    primaryContainer = Color(0xFF5A1022),
    onPrimaryContainer = Color(0xFFFFD9DF),
    secondary = StageGold,
    onSecondary = Color(0xFF1F1600),
    background = Color(0xFF111318),
    onBackground = Color(0xFFE6E8EE),
    surface = Color(0xFF1A1D24),
    onSurface = Color(0xFFE6E8EE),
    surfaceVariant = Color(0xFF252A34),
    onSurfaceVariant = Color(0xFFA8B0BE),
    outline = Color(0xFF343B48)
)

private val AmchoLightScheme = lightColorScheme(
    primary = StageCrimson,
    onPrimary = Color.White,
    primaryContainer = Color(0xFFFFD9DF),
    onPrimaryContainer = Color(0xFF3E0010),
    secondary = StageGold,
    onSecondary = Color(0xFF1F242D),
    background = Color(0xFFFFFBF7),
    onBackground = Color(0xFF1F242D),
    surface = Color.White,
    onSurface = Color(0xFF1F242D),
    surfaceVariant = Color(0xFFF3EAE3),
    onSurfaceVariant = Color(0xFF5D6470),
    outline = Color(0xFFDCD3CC)
)

@Composable
fun AmchoTiatrTheme(
    darkTheme: Boolean = false,
    content: @Composable () -> Unit
) {
    MaterialTheme(
        colorScheme = if (darkTheme) AmchoDarkScheme else AmchoLightScheme,
        content = content
    )
}
