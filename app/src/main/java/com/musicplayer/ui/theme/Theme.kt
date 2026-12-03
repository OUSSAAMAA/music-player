package com.musicplayer.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

val Purple100 = Color(0xFFEDD9FF)
val Purple300 = Color(0xFFCB86FC)
val Purple500 = Color(0xFFAB47BC)
val Purple700 = Color(0xFF6A0080)
val Purple900 = Color(0xFF38006B)

val NightBlack  = Color(0xFF000000)
val NightSurface = Color(0xFF0D0D12)
val NightCard   = Color(0xFF16161F)
val NightBorder = Color(0xFF2A2A3A)
val TextPrimary  = Color(0xFFEFEDF5)
val TextSecondary = Color(0xFF9896A8)
val ErrorRed    = Color(0xFFFF6B6B)
val FavoriteRed = Color(0xFFFF4D6D)
val SuccessGreen = Color(0xFF4ADE80)

private val ColorScheme = darkColorScheme(
    primary          = Purple300,
    onPrimary        = Color(0xFF1A0040),
    primaryContainer = Purple900,
    onPrimaryContainer = Purple100,
    secondary        = Color(0xFF9C8FFF),
    onSecondary      = Color(0xFF12006B),
    background       = NightBlack,
    onBackground     = TextPrimary,
    surface          = NightSurface,
    onSurface        = TextPrimary,
    surfaceVariant   = NightCard,
    onSurfaceVariant = TextSecondary,
    outline          = NightBorder,
    error            = ErrorRed,
    onError          = Color(0xFF410002),
)

@Composable
fun MusicPlayerTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = ColorScheme,
        content = content,
    )
}
