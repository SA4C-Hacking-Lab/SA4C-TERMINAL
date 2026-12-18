package com.example.ui.theme

import android.os.Build
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp

private val Sa4cDarkColorScheme =
  darkColorScheme(
    primary = PhosphorEmerald,
    onPrimary = Color(0xFF002116),
    primaryContainer = Color(0xFF004530),
    onPrimaryContainer = Color(0xFF9DFCE0),
    secondary = CyberCyan,
    onSecondary = Color(0xFF002436),
    secondaryContainer = Color(0xFF0A3A52),
    onSecondaryContainer = Color(0xFFBFE9FF),
    tertiary = AmberRoot,
    onTertiary = Color(0xFF2C1900),
    tertiaryContainer = Color(0xFF472B00),
    onTertiaryContainer = Color(0xFFFFDFAC),
    error = KaliCrimson,
    onError = Color(0xFF3F0013),
    background = ObsidianBg,
    onBackground = TextPrimaryDark,
    surface = ObsidianSurface,
    onSurface = TextPrimaryDark,
    surfaceVariant = ObsidianSurfaceVariant,
    onSurfaceVariant = TextSecondaryDark,
    surfaceContainer = ObsidianSurface,
    surfaceContainerHigh = ObsidianSurfaceVariant,
    surfaceContainerHighest = ObsidianSurfaceHigh,
    outline = ObsidianBorder,
  )

private val Sa4cLightColorScheme =
  lightColorScheme(
    primary = FrostPrimary,
    onPrimary = Color.White,
    primaryContainer = Color(0xFFC2F5E4),
    onPrimaryContainer = Color(0xFF002116),
    secondary = FrostSecondary,
    onSecondary = Color.White,
    secondaryContainer = Color(0xFFD5EFFF),
    onSecondaryContainer = Color(0xFF001E2E),
    tertiary = FrostTertiary,
    onTertiary = Color.White,
    error = Color(0xFFBE123C),
    onError = Color.White,
    background = FrostBg,
    onBackground = TextPrimaryLight,
    surface = FrostSurface,
    onSurface = TextPrimaryLight,
    surfaceVariant = FrostSurfaceVariant,
    onSurfaceVariant = TextSecondaryLight,
    outline = Color(0xFFCBD5E1),
  )

val Sa4cShapes =
  Shapes(
    extraSmall = RoundedCornerShape(6.dp),
    small = RoundedCornerShape(10.dp),
    medium = RoundedCornerShape(14.dp),
    large = RoundedCornerShape(18.dp),
    extraLarge = RoundedCornerShape(24.dp),
  )

@Composable
fun Sa4cTerminalTheme(
  darkTheme: Boolean = true,
  dynamicColor: Boolean = false,
  content: @Composable () -> Unit,
) {
  val colorScheme =
    when {
      dynamicColor && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S -> {
        val context = LocalContext.current
        if (darkTheme) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
      }
      darkTheme -> Sa4cDarkColorScheme
      else -> Sa4cLightColorScheme
    }

  MaterialTheme(
    colorScheme = colorScheme,
    typography = Sa4cTypography,
    shapes = Sa4cShapes,
    content = content,
  )
}
