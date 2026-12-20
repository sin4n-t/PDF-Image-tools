package com.example.pdfimagetools.ui

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

val Success = Color(0xFF23865A)
val SuccessDark = Color(0xFF4CB782)

private val Light = lightColorScheme(
    primary = Color(0xFF236B54), onPrimary = Color.White,
    primaryContainer = Color(0xFFDCEAE4), onPrimaryContainer = Color(0xFF0F3A2C),
    secondaryContainer = Color(0xFFDCEAE4), onSecondaryContainer = Color(0xFF0F3A2C),
    background = Color(0xFFF7F7F5), onBackground = Color(0xFF202124),
    surface = Color.White, onSurface = Color(0xFF202124),
    surfaceVariant = Color(0xFFEFEFEA), onSurfaceVariant = Color(0xFF707070),
    surfaceContainer = Color.White, surfaceContainerHigh = Color.White,
    outline = Color(0xFFE5E5E1), outlineVariant = Color(0xFFE5E5E1),
    error = Color(0xFFC74343), onError = Color.White
)
private val Dark = darkColorScheme(
    primary = Color(0xFF6CC3A1), onPrimary = Color(0xFF06271C),
    primaryContainer = Color(0xFF1F4A3B), onPrimaryContainer = Color(0xFFCFE9DE),
    secondaryContainer = Color(0xFF1F4A3B), onSecondaryContainer = Color(0xFFCFE9DE),
    background = Color(0xFF121412), onBackground = Color(0xFFE6E6E3),
    surface = Color(0xFF1A1C1A), onSurface = Color(0xFFE6E6E3),
    surfaceVariant = Color(0xFF242724), onSurfaceVariant = Color(0xFFA3A6A2),
    surfaceContainer = Color(0xFF1A1C1A), surfaceContainerHigh = Color(0xFF222522),
    outline = Color(0xFF3A3E3A), outlineVariant = Color(0xFF2F332F),
    error = Color(0xFFE57373), onError = Color(0xFF2B0A0A)
)

private val F = FontFamily.Default // Roboto on Android
private val Type = Typography(
    headlineSmall = TextStyle(fontFamily = F, fontWeight = FontWeight.Medium, fontSize = 26.sp, lineHeight = 32.sp),
    titleLarge = TextStyle(fontFamily = F, fontWeight = FontWeight.Medium, fontSize = 20.sp, lineHeight = 28.sp),
    titleMedium = TextStyle(fontFamily = F, fontWeight = FontWeight.Medium, fontSize = 16.sp, lineHeight = 24.sp),
    bodyLarge = TextStyle(fontFamily = F, fontSize = 16.sp, lineHeight = 24.sp),
    bodyMedium = TextStyle(fontFamily = F, fontSize = 14.sp, lineHeight = 20.sp),
    bodySmall = TextStyle(fontFamily = F, fontSize = 13.sp, lineHeight = 18.sp),
    labelLarge = TextStyle(fontFamily = F, fontWeight = FontWeight.Medium, fontSize = 14.sp, lineHeight = 20.sp),
    labelMedium = TextStyle(fontFamily = F, fontSize = 13.sp, lineHeight = 18.sp)
)
private val Shape = Shapes(
    extraSmall = RoundedCornerShape(2.dp), small = RoundedCornerShape(4.dp),
    medium = RoundedCornerShape(6.dp), large = RoundedCornerShape(8.dp), extraLarge = RoundedCornerShape(8.dp)
)

@Composable
fun AppTheme(dark: Boolean, content: @Composable () -> Unit) =
    MaterialTheme(colorScheme = if (dark) Dark else Light, typography = Type, shapes = Shape, content = content)
