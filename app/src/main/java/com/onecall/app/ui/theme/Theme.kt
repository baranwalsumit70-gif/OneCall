package com.onecall.app.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

object Ink {
    val Black = Color(0xFF000000)
    val Surface = Color(0xFF0D0D0D)
    val Line = Color(0xFF262626)
    val Muted = Color(0xFF8C8C8C)
    val Soft = Color(0xFFBDBDBD)
    val White = Color(0xFFFFFFFF)
}

private val Colors = darkColorScheme(
    primary = Ink.White, onPrimary = Ink.Black,
    secondary = Ink.Soft, onSecondary = Ink.Black,
    background = Ink.Black, onBackground = Ink.White,
    surface = Ink.Surface, onSurface = Ink.White,
    surfaceVariant = Ink.Surface, onSurfaceVariant = Ink.Muted,
    outline = Ink.Line, error = Color(0xFFFF6B6B), onError = Ink.Black,
)

private val Sans = FontFamily.SansSerif

private val Type = Typography(
    displayLarge = TextStyle(fontFamily = Sans, fontWeight = FontWeight.Thin, fontSize = 56.sp, letterSpacing = (-1).sp),
    displayMedium = TextStyle(fontFamily = Sans, fontWeight = FontWeight.ExtraLight, fontSize = 40.sp, letterSpacing = (-0.5).sp),
    headlineMedium = TextStyle(fontFamily = Sans, fontWeight = FontWeight.Light, fontSize = 28.sp),
    titleLarge = TextStyle(fontFamily = Sans, fontWeight = FontWeight.Normal, fontSize = 20.sp, letterSpacing = 0.2.sp),
    titleMedium = TextStyle(fontFamily = Sans, fontWeight = FontWeight.Medium, fontSize = 16.sp, letterSpacing = 0.2.sp),
    bodyLarge = TextStyle(fontFamily = Sans, fontWeight = FontWeight.Normal, fontSize = 16.sp, lineHeight = 24.sp),
    bodyMedium = TextStyle(fontFamily = Sans, fontWeight = FontWeight.Normal, fontSize = 14.sp, lineHeight = 20.sp),
    labelLarge = TextStyle(fontFamily = Sans, fontWeight = FontWeight.Medium, fontSize = 14.sp, letterSpacing = 2.sp),
    labelMedium = TextStyle(fontFamily = Sans, fontWeight = FontWeight.Medium, fontSize = 12.sp, letterSpacing = 1.5.sp),
)

@Composable
fun OneCallTheme(content: @Composable () -> Unit) = MaterialTheme(colorScheme = Colors, typography = Type, content = content)
