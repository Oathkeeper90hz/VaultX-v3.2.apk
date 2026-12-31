package com.raju.vaultx.ui.theme

import androidx.compose.foundation.gestures.FlingBehavior
import androidx.compose.foundation.gestures.ScrollScope
import androidx.compose.foundation.gestures.ScrollableDefaults
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import com.raju.vaultx.data.prefs.AppThemeMode

data class VxExtendedColors(
    val topBarBg: Color,
    val topBarContent: Color,
    val breadcrumbBg: Color,
    val dividerColor: Color,
    val cardBg: Color,
    val primaryText: Color,
    val subtitleText: Color,
    val folderClassicGold: Color,
    val analyzerDirectBlue: Color,
    val analyzerSubGreen: Color,
    val pinTeal: Color,
    val vaultAccent: Color,
    val isDark: Boolean
)

val LocalVxColors = staticCompositionLocalOf {
    VxExtendedColors(
        topBarBg = Color(0xFF181C22),
        topBarContent = Color(0xFFF8FAFC),
        breadcrumbBg = Color(0xFF1A1F26),
        dividerColor = Color(0xFF28303B),
        cardBg = Color(0xFF1B2028),
        primaryText = Color(0xFFF1F5F9),
        subtitleText = Color(0xFF94A3B8),
        folderClassicGold = Color(0xFFF0B43C),
        analyzerDirectBlue = Color(0x6638BDF8),
        analyzerSubGreen = Color(0x664ADE80),
        pinTeal = Color(0xFF2DD4BF),
        vaultAccent = Color(0xFF14B8A6),
        isDark = true
    )
}

/**
 * Custom smooth FlingBehavior scaled by user's adjustable Screen Response & Smoothness Sensitivity (0.6x..2.0x).
 */
@Composable
fun rememberAdjustableFlingBehavior(sensitivity: Float): FlingBehavior {
    val base = ScrollableDefaults.flingBehavior()
    return remember(base, sensitivity) {
        object : FlingBehavior {
            override suspend fun ScrollScope.performFling(initialVelocity: Float): Float {
                return with(base) { performFling(initialVelocity * sensitivity) }
            }
        }
    }
}

private val LightColorScheme = lightColorScheme(
    primary = Color(0xFF0284C7),
    onPrimary = Color.White,
    secondary = Color(0xFF0D9488),
    onSecondary = Color.White,
    background = Color(0xFFF6F7F9),
    surface = Color(0xFFFFFFFF),
    surfaceVariant = Color(0xFFEFF2F6),
    onBackground = Color(0xFF1A1F26),
    onSurface = Color(0xFF1A1F26),
    onSurfaceVariant = Color(0xFF526071)
)

private val DarkColorScheme = darkColorScheme(
    primary = Color(0xFF38BDF8),
    onPrimary = Color(0xFF082F49),
    secondary = Color(0xFF2DD4BF),
    onSecondary = Color(0xFF042F2E),
    background = Color(0xFF12151A),
    surface = Color(0xFF181C23),
    surfaceVariant = Color(0xFF232934),
    onBackground = Color(0xFFF1F5F9),
    onSurface = Color(0xFFF1F5F9),
    onSurfaceVariant = Color(0xFF9CA9BA)
)

private val AmoledColorScheme = darkColorScheme(
    primary = Color(0xFF38BDF8),
    onPrimary = Color(0xFF082F49),
    secondary = Color(0xFF2DD4BF),
    onSecondary = Color(0xFF042F2E),
    background = Color(0xFF000000),
    surface = Color(0xFF0D1014),
    surfaceVariant = Color(0xFF181D24),
    onBackground = Color(0xFFF8FAFC),
    onSurface = Color(0xFFF8FAFC),
    onSurfaceVariant = Color(0xFFA3B1C2)
)

@Composable
fun VaultXTheme(
    themeMode: AppThemeMode,
    content: @Composable () -> Unit
) {
    val sysDark = isSystemInDarkTheme()
    val effective = when (themeMode) {
        AppThemeMode.SYSTEM -> if (sysDark) AppThemeMode.DARK else AppThemeMode.LIGHT
        else -> themeMode
    }

    val colorScheme = when (effective) {
        AppThemeMode.LIGHT -> LightColorScheme
        AppThemeMode.DARK -> DarkColorScheme
        AppThemeMode.AMOLED -> AmoledColorScheme
        AppThemeMode.SYSTEM -> DarkColorScheme
    }

    val ext = when (effective) {
        AppThemeMode.LIGHT -> VxExtendedColors(
            topBarBg = Color(0xFF1E242C),
            topBarContent = Color(0xFFF8FAFC),
            breadcrumbBg = Color(0xFFECEFF4),
            dividerColor = Color(0xFFE2E8F0),
            cardBg = Color(0xFFFFFFFF),
            primaryText = Color(0xFF1A1F26),
            subtitleText = Color(0xFF5A6778),
            folderClassicGold = Color(0xFFD99824),
            analyzerDirectBlue = Color(0x5538BDF8),
            analyzerSubGreen = Color(0x554ADE80),
            pinTeal = Color(0xFF0D9488),
            vaultAccent = Color(0xFF0D9488),
            isDark = false
        )
        AppThemeMode.DARK -> VxExtendedColors(
            topBarBg = Color(0xFF1A1F27),
            topBarContent = Color(0xFFF8FAFC),
            breadcrumbBg = Color(0xFF161A21),
            dividerColor = Color(0xFF262D38),
            cardBg = Color(0xFF1D222B),
            primaryText = Color(0xFFF1F5F9),
            subtitleText = Color(0xFF9CA9BA),
            folderClassicGold = Color(0xFFF0B43C),
            analyzerDirectBlue = Color(0x5538BDF8),
            analyzerSubGreen = Color(0x554ADE80),
            pinTeal = Color(0xFF2DD4BF),
            vaultAccent = Color(0xFF2DD4BF),
            isDark = true
        )
        AppThemeMode.AMOLED -> VxExtendedColors(
            topBarBg = Color(0xFF0A0D11),
            topBarContent = Color(0xFFF8FAFC),
            breadcrumbBg = Color(0xFF080A0D),
            dividerColor = Color(0xFF1D232C),
            cardBg = Color(0xFF10141A),
            primaryText = Color(0xFFF8FAFC),
            subtitleText = Color(0xFFA3B1C2),
            folderClassicGold = Color(0xFFF0B43C),
            analyzerDirectBlue = Color(0x5538BDF8),
            analyzerSubGreen = Color(0x554ADE80),
            pinTeal = Color(0xFF2DD4BF),
            vaultAccent = Color(0xFF2DD4BF),
            isDark = true
        )
        AppThemeMode.SYSTEM -> VxExtendedColors(
            topBarBg = Color(0xFF1A1F27),
            topBarContent = Color(0xFFF8FAFC),
            breadcrumbBg = Color(0xFF161A21),
            dividerColor = Color(0xFF262D38),
            cardBg = Color(0xFF1D222B),
            primaryText = Color(0xFFF1F5F9),
            subtitleText = Color(0xFF9CA9BA),
            folderClassicGold = Color(0xFFF0B43C),
            analyzerDirectBlue = Color(0x5538BDF8),
            analyzerSubGreen = Color(0x554ADE80),
            pinTeal = Color(0xFF2DD4BF),
            vaultAccent = Color(0xFF2DD4BF),
            isDark = true
        )
    }

    MaterialTheme(colorScheme = colorScheme) {
        CompositionLocalProvider(
            LocalVxColors provides ext,
            LocalContentColor provides colorScheme.onBackground
        ) {
            content()
        }
    }
}
