package com.zentora.drop.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.zentora.drop.model.ThemeMode

@Immutable
data class ZentoraExtendedColors(
    val transferGreen: Color,
    val onTransferGreen: Color,
    val transferGreenContainer: Color,
    val headerStart: Color,
    val headerEnd: Color,
    val violetAccent: Color,
    val warningAmber: Color,
    val warningAmberContainer: Color
)

val LocalZentoraColors = staticCompositionLocalOf {
    ZentoraExtendedColors(
        transferGreen = ZentoraTransferGreen,
        onTransferGreen = Color(0xFF041D12),
        transferGreenContainer = ZentoraTransferGreenContainer,
        headerStart = Color(0xFF172554),
        headerEnd = Color(0xFF3B1D6A),
        violetAccent = ZentoraViolet,
        warningAmber = ZentoraAmber,
        warningAmberContainer = ZentoraAmberContainer
    )
}

private val ZentoraDarkColorScheme = darkColorScheme(
    primary = ZentoraSapphire,
    onPrimary = Color(0xFFFFFFFF),
    primaryContainer = ZentoraSapphireContainer,
    onPrimaryContainer = Color(0xFFBFD7FF),
    secondary = ZentoraTransferGreen,
    onSecondary = Color(0xFF041D12),
    secondaryContainer = ZentoraTransferGreenContainer,
    onSecondaryContainer = Color(0xFF7AF2BD),
    tertiary = ZentoraViolet,
    onTertiary = Color(0xFFFFFFFF),
    tertiaryContainer = ZentoraVioletContainer,
    onTertiaryContainer = Color(0xFFD9C7FF),
    error = ZentoraCoral,
    onError = Color(0xFFFFFFFF),
    errorContainer = ZentoraCoralContainer,
    onErrorContainer = Color(0xFFFCA5A5),
    background = ZentoraGraphiteBg,
    onBackground = ZentoraDarkTextPrimary,
    surface = ZentoraCharcoalSurface,
    onSurface = ZentoraDarkTextPrimary,
    surfaceVariant = ZentoraGraphiteCard,
    onSurfaceVariant = ZentoraDarkTextSecondary,
    surfaceContainerLow = ZentoraCharcoalSurface,
    surfaceContainer = ZentoraGraphiteCard,
    surfaceContainerHigh = ZentoraGraphiteHigh,
    outline = ZentoraGraphiteOutline,
    outlineVariant = ZentoraGraphiteHigh
)

private val ZentoraLightColorScheme = lightColorScheme(
    primary = ZentoraLightSapphire,
    onPrimary = Color(0xFFFFFFFF),
    primaryContainer = ZentoraLightSapphireContainer,
    onPrimaryContainer = ZentoraLightSapphire,
    secondary = ZentoraLightGreen,
    onSecondary = Color(0xFFFFFFFF),
    secondaryContainer = ZentoraLightGreenContainer,
    onSecondaryContainer = Color(0xFF065F46),
    tertiary = ZentoraLightViolet,
    onTertiary = Color(0xFFFFFFFF),
    tertiaryContainer = ZentoraLightVioletContainer,
    onTertiaryContainer = ZentoraLightViolet,
    error = ZentoraLightError,
    onError = Color(0xFFFFFFFF),
    errorContainer = ZentoraLightErrorContainer,
    onErrorContainer = ZentoraLightError,
    background = ZentoraLightBg,
    onBackground = ZentoraLightTextPrimary,
    surface = ZentoraLightSurface,
    onSurface = ZentoraLightTextPrimary,
    surfaceVariant = ZentoraLightCard,
    onSurfaceVariant = ZentoraLightTextSecondary,
    surfaceContainerLow = ZentoraLightSurface,
    surfaceContainer = ZentoraLightCard,
    surfaceContainerHigh = ZentoraLightHigh,
    outline = ZentoraLightOutline,
    outlineVariant = ZentoraLightHigh
)

val ZentoraShapes = Shapes(
    small = RoundedCornerShape(10.dp),
    medium = RoundedCornerShape(16.dp),
    large = RoundedCornerShape(22.dp),
    extraLarge = RoundedCornerShape(28.dp)
)

@Composable
fun ZentoraDropTheme(
    themeMode: ThemeMode = ThemeMode.DARK,
    content: @Composable () -> Unit
) {
    val darkTheme = when (themeMode) {
        ThemeMode.DARK -> true
        ThemeMode.LIGHT -> false
        ThemeMode.SYSTEM -> isSystemInDarkTheme()
    }
    val colorScheme = if (darkTheme) ZentoraDarkColorScheme else ZentoraLightColorScheme
    val extended = if (darkTheme) {
        ZentoraExtendedColors(
            transferGreen = ZentoraTransferGreen,
            onTransferGreen = Color(0xFF041D12),
            transferGreenContainer = ZentoraTransferGreenContainer,
            headerStart = Color(0xFF152248),
            headerEnd = Color(0xFF331B5E),
            violetAccent = ZentoraViolet,
            warningAmber = ZentoraAmber,
            warningAmberContainer = ZentoraAmberContainer
        )
    } else {
        ZentoraExtendedColors(
            transferGreen = ZentoraLightGreen,
            onTransferGreen = Color(0xFFFFFFFF),
            transferGreenContainer = ZentoraLightGreenContainer,
            headerStart = Color(0xFF1D4ED8),
            headerEnd = Color(0xFF5B21B6),
            violetAccent = ZentoraLightViolet,
            warningAmber = Color(0xFFD97706),
            warningAmberContainer = Color(0xFFFEF3C7)
        )
    }

    CompositionLocalProvider(LocalZentoraColors provides extended) {
        MaterialTheme(
            colorScheme = colorScheme,
            typography = ZentoraTypography,
            shapes = ZentoraShapes,
            content = content
        )
    }
}
