package com.axonys.ai.ui.components

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

/**
 * Phase A — palettes Axonys extraites de MainActivity (valeurs inchangées).
 * Un seul foyer pour le clair/sombre : l'app ET les captures Paparazzi
 * partagent le même thème, fini les couleurs piégées dans l'activité.
 */
val AxonysDarkColors = darkColorScheme(
    primary = Color(0xFFF4F4F5), onPrimary = Color(0xFF09090B),
    primaryContainer = Color(0xFF27272A), onPrimaryContainer = Color(0xFFFAFAFA),
    secondary = Color(0xFFA1A1AA), onSecondary = Color(0xFF18181B),
    secondaryContainer = Color(0xFF27272A), onSecondaryContainer = Color(0xFFEDEDED),
    background = Color(0xFF09090B), onBackground = Color(0xFFEDEDED),
    surface = Color(0xFF121215), onSurface = Color(0xFFEDEDED),
    surfaceVariant = Color(0xFF18181B), onSurfaceVariant = Color(0xFFA1A1AA),
    surfaceContainerLow = Color(0xFF141416),
    outline = Color(0xFF27272A), outlineVariant = Color(0xFF3F3F46),
    error = Color(0xFFEF4444), errorContainer = Color(0xFF450A0A), onErrorContainer = Color(0xFFFCA5A5)
)

val AxonysLightColors = lightColorScheme(
    primary = Color(0xFF18181B), onPrimary = Color(0xFFFAFAFA),
    primaryContainer = Color(0xFFF4F4F5), onPrimaryContainer = Color(0xFF18181B),
    secondary = Color(0xFF52525B), onSecondary = Color.White,
    secondaryContainer = Color(0xFFF4F4F5), onSecondaryContainer = Color(0xFF27272A),
    background = Color(0xFFFAFAFA), onBackground = Color(0xFF09090B),
    surface = Color.White, onSurface = Color(0xFF09090B),
    surfaceVariant = Color(0xFFF4F4F5), onSurfaceVariant = Color(0xFF52525B),
    surfaceContainerLow = Color(0xFFF4F4F5),
    outline = Color(0xFFE4E4E7), outlineVariant = Color(0xFFD4D4D8),
    error = Color(0xFFDC2626), errorContainer = Color(0xFFFEF2F2), onErrorContainer = Color(0xFF991B1B)
)

object AxonysColors {
    val Zinc950 = Color(0xFF09090B)
    val Zinc900 = Color(0xFF18181B)
    val Zinc800 = Color(0xFF27272A)
    val Zinc700 = Color(0xFF3F3F46)
    val Zinc400 = Color(0xFFA1A1AA)
    val Zinc200 = Color(0xFFE4E4E7)
    val Zinc100 = Color(0xFFF4F4F5)
    val Emerald = Color(0xFF10B981)
    val Amber = Color(0xFFF59E0B)
}

/**
 * Couleurs d'état pour l'orbe/indicateurs (remplace les valeurs ad hoc).
 * Mappées sur des rôles sémantiques, pas sur des hex fixes.
 */
object AxonysStateColors {
    val Speaking = Color(0xFFE91E63)
    val ModelLoading = Color(0xFF00BCD4)
    val ModelLaunching = Color(0xFF4CAF50)
    val ToolRunning = Color(0xFFFF9800)
}

/**
 * Typographie Axonys : une seule source, pas de valeurs ad hoc.
 * Basée sur Material 3 avec ajustements lecture française.
 */
val AxonysTypography = Typography(
    displayLarge = TextStyle(
        fontFamily = FontFamily.Default,
        fontWeight = FontWeight.Bold,
        fontSize = 57.sp,
        lineHeight = 64.sp,
        letterSpacing = -0.25.sp
    ),
    displayMedium = TextStyle(
        fontFamily = FontFamily.Default,
        fontWeight = FontWeight.Bold,
        fontSize = 45.sp,
        lineHeight = 52.sp,
        letterSpacing = 0.sp
    ),
    displaySmall = TextStyle(
        fontFamily = FontFamily.Default,
        fontWeight = FontWeight.Bold,
        fontSize = 36.sp,
        lineHeight = 44.sp,
        letterSpacing = 0.sp
    ),
    headlineLarge = TextStyle(
        fontFamily = FontFamily.Default,
        fontWeight = FontWeight.Bold,
        fontSize = 32.sp,
        lineHeight = 40.sp,
        letterSpacing = 0.sp
    ),
    headlineMedium = TextStyle(
        fontFamily = FontFamily.Default,
        fontWeight = FontWeight.SemiBold,
        fontSize = 28.sp,
        lineHeight = 36.sp,
        letterSpacing = 0.sp
    ),
    headlineSmall = TextStyle(
        fontFamily = FontFamily.Default,
        fontWeight = FontWeight.SemiBold,
        fontSize = 24.sp,
        lineHeight = 32.sp,
        letterSpacing = 0.sp
    ),
    titleLarge = TextStyle(
        fontFamily = FontFamily.Default,
        fontWeight = FontWeight.SemiBold,
        fontSize = 22.sp,
        lineHeight = 28.sp,
        letterSpacing = 0.sp
    ),
    titleMedium = TextStyle(
        fontFamily = FontFamily.Default,
        fontWeight = FontWeight.Medium,
        fontSize = 16.sp,
        lineHeight = 24.sp,
        letterSpacing = 0.15.sp
    ),
    titleSmall = TextStyle(
        fontFamily = FontFamily.Default,
        fontWeight = FontWeight.Medium,
        fontSize = 14.sp,
        lineHeight = 20.sp,
        letterSpacing = 0.1.sp
    ),
    labelLarge = TextStyle(
        fontFamily = FontFamily.Default,
        fontWeight = FontWeight.Medium,
        fontSize = 14.sp,
        lineHeight = 20.sp,
        letterSpacing = 0.1.sp
    ),
    labelMedium = TextStyle(
        fontFamily = FontFamily.Default,
        fontWeight = FontWeight.Medium,
        fontSize = 12.sp,
        lineHeight = 16.sp,
        letterSpacing = 0.5.sp
    ),
    labelSmall = TextStyle(
        fontFamily = FontFamily.Default,
        fontWeight = FontWeight.Medium,
        fontSize = 11.sp,
        lineHeight = 16.sp,
        letterSpacing = 0.5.sp
    ),
    bodyLarge = TextStyle(
        fontFamily = FontFamily.Default,
        fontWeight = FontWeight.Normal,
        fontSize = 16.sp,
        lineHeight = 24.sp,
        letterSpacing = 0.5.sp
    ),
    bodyMedium = TextStyle(
        fontFamily = FontFamily.Default,
        fontWeight = FontWeight.Normal,
        fontSize = 14.sp,
        lineHeight = 20.sp,
        letterSpacing = 0.25.sp
    ),
    bodySmall = TextStyle(
        fontFamily = FontFamily.Default,
        fontWeight = FontWeight.Normal,
        fontSize = 12.sp,
        lineHeight = 16.sp,
        letterSpacing = 0.4.sp
    )
)

/** Bleu nuit : zinc assumé bleu (pas noir tiédi). Statuts inchangés. */
val AxonysBlueColors = darkColorScheme(
    primary = Color(0xFF8AB4F8), onPrimary = Color(0xFF0B1226),
    primaryContainer = Color(0xFF1E2C52), onPrimaryContainer = Color(0xFFD7E3FD),
    secondary = Color(0xFF8EA9D6), onSecondary = Color(0xFF0B1226),
    secondaryContainer = Color(0xFF1E2C52), onSecondaryContainer = Color(0xFFD7E3FD),
    background = Color(0xFF0B1226), onBackground = Color(0xFFEDEDED),
    surface = Color(0xFF111C33), onSurface = Color(0xFFEDEDED),
    surfaceVariant = Color(0xFF1A2547), onSurfaceVariant = Color(0xFF93A3C4),
    surfaceContainerLow = Color(0xFF101A30),
    outline = Color(0xFF2B3B63), outlineVariant = Color(0xFF3A4E7E),
    error = Color(0xFFEF4444), errorContainer = Color(0xFF450A0A), onErrorContainer = Color(0xFFFCA5A5)
)

/** Violet pastel : lavande adoucie et éclaircie. Statuts inchangés. */
val AxonysVioletColors = darkColorScheme(
    primary = Color(0xFFD2BFFF), onPrimary = Color(0xFF1A1226),
    primaryContainer = Color(0xFF372A52), onPrimaryContainer = Color(0xFFEEE8FD),
    secondary = Color(0xFFB3A0EC), onSecondary = Color(0xFF1A1226),
    secondaryContainer = Color(0xFF372A52), onSecondaryContainer = Color(0xFFEEE8FD),
    background = Color(0xFF171126), onBackground = Color(0xFFEDEDED),
    surface = Color(0xFF1E1730), onSurface = Color(0xFFEDEDED),
    surfaceVariant = Color(0xFF292040), onSurfaceVariant = Color(0xFFB7A9D1),
    surfaceContainerLow = Color(0xFF1B1429),
    outline = Color(0xFF3D2F5C), outlineVariant = Color(0xFF55437A),
    error = Color(0xFFEF4444), errorContainer = Color(0xFF450A0A), onErrorContainer = Color(0xFFFCA5A5)
)

/** Vert clair : pastel lumineux, texte encre verte. Statuts inchangés. */
val AxonysGreenColors = lightColorScheme(
    primary = Color(0xFF166B4A), onPrimary = Color.White,
    primaryContainer = Color(0xFFD9F0E3), onPrimaryContainer = Color(0xFF0C2418),
    secondary = Color(0xFF3E6B54), onSecondary = Color.White,
    secondaryContainer = Color(0xFFD9F0E3), onSecondaryContainer = Color(0xFF0C2418),
    background = Color(0xFFF2F7F3), onBackground = Color(0xFF0C1510),
    surface = Color.White, onSurface = Color(0xFF16241B),
    surfaceVariant = Color(0xFFE6F0E9), onSurfaceVariant = Color(0xFF4A5D51),
    surfaceContainerLow = Color(0xFFEDF4EE),
    outline = Color(0xFFD5E2D8), outlineVariant = Color(0xFFB9CFBF),
    error = Color(0xFFDC2626), errorContainer = Color(0xFFFEF2F2), onErrorContainer = Color(0xFF991B1B)
)

/** Turquoise pastel : sarcelle adoucie et éclaircie. Statuts inchangés. */
val AxonysTurquoiseColors = darkColorScheme(
    primary = Color(0xFF93E2F2), onPrimary = Color(0xFF0A181D),
    primaryContainer = Color(0xFF17394A), onPrimaryContainer = Color(0xFFD9F3FA),
    secondary = Color(0xFF8ACBDC), onSecondary = Color(0xFF0A181D),
    secondaryContainer = Color(0xFF17394A), onSecondaryContainer = Color(0xFFD9F3FA),
    background = Color(0xFF0C181E), onBackground = Color(0xFFEDEDED),
    surface = Color(0xFF12242C), onSurface = Color(0xFFEDEDED),
    surfaceVariant = Color(0xFF1D3542), onSurfaceVariant = Color(0xFF93B3C1),
    surfaceContainerLow = Color(0xFF102027),
    outline = Color(0xFF27566A), outlineVariant = Color(0xFF3A7186),
    error = Color(0xFFEF4444), errorContainer = Color(0xFF450A0A), onErrorContainer = Color(0xFFFCA5A5)
)

/** Rose clair : pastel lumineux, texte encre prune. Statuts inchangés. */
val AxonysRoseColors = lightColorScheme(
    primary = Color(0xFF9E2B5B), onPrimary = Color.White,
    primaryContainer = Color(0xFFF7DCE8), onPrimaryContainer = Color(0xFF2E0F1E),
    secondary = Color(0xFF7A3A56), onSecondary = Color.White,
    secondaryContainer = Color(0xFFF7DCE8), onSecondaryContainer = Color(0xFF2E0F1E),
    background = Color(0xFFFAF3F6), onBackground = Color(0xFF1C1016),
    surface = Color.White, onSurface = Color(0xFF241019),
    surfaceVariant = Color(0xFFF7E8EE), onSurfaceVariant = Color(0xFF6B4F5B),
    surfaceContainerLow = Color(0xFFF9EFF3),
    outline = Color(0xFFEBD3DE), outlineVariant = Color(0xFFDDBCCB),
    error = Color(0xFFDC2626), errorContainer = Color(0xFFFEF2F2), onErrorContainer = Color(0xFF991B1B)
)

fun axonysColorScheme(theme: com.axonys.ai.ThemeMode, systemDark: Boolean) = when (theme) {
    com.axonys.ai.ThemeMode.LIGHT -> AxonysLightColors
    com.axonys.ai.ThemeMode.DARK -> AxonysDarkColors
    com.axonys.ai.ThemeMode.BLUE -> AxonysBlueColors
    com.axonys.ai.ThemeMode.VIOLET -> AxonysVioletColors
    com.axonys.ai.ThemeMode.GREEN -> AxonysGreenColors
    com.axonys.ai.ThemeMode.TURQUOISE -> AxonysTurquoiseColors
    com.axonys.ai.ThemeMode.ROSE -> AxonysRoseColors
    com.axonys.ai.ThemeMode.SYSTEM -> if (systemDark) AxonysDarkColors else AxonysLightColors
}

/** Thème Axonys : aspect identique dans l'app et en capture. */
@Composable
fun AxonysTheme(
    theme: com.axonys.ai.ThemeMode = com.axonys.ai.ThemeMode.DARK,
    systemDark: Boolean = true,
    content: @Composable () -> Unit
) {
    MaterialTheme(
        colorScheme = axonysColorScheme(theme, systemDark),
        typography = AxonysTypography
    ) {
        content()
    }
}

/** Surcharge historique (sombre/clair booléen) : ne pas étendre. */
@Composable
fun AxonysTheme(dark: Boolean, content: @Composable () -> Unit) {
    AxonysTheme(
        theme = if (dark) com.axonys.ai.ThemeMode.DARK else com.axonys.ai.ThemeMode.LIGHT,
        systemDark = dark,
        content = content
    )
}

