package com.personal.stockledger.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color

val OceanDark = Color(0xFF071B33)
val OceanBrand = Color(0xFF0E3460)
val OceanLight = Color(0xFF144980)
val GoldAccent = Color(0xFFF5B700)
val GoldBright = Color(0xFFFFE066)

data class FinanceColors(
    val gain: Color,
    val gainContainer: Color,
    val loss: Color,
    val lossContainer: Color,
    val gold: Color,
    val goldContainer: Color
)

val LocalFinanceColors = staticCompositionLocalOf {
    FinanceColors(
        gain = Color(0xFF0D9468),
        gainContainer = Color(0x1F0D9468),
        loss = Color(0xFFDC2626),
        lossContainer = Color(0x1FDC2626),
        gold = Color(0xFFD49600),
        goldContainer = Color(0x24F5B700)
    )
}

private val LightColors = lightColorScheme(
    primary = OceanBrand,
    onPrimary = Color.White,
    primaryContainer = Color(0xFFE6EFFA),
    onPrimaryContainer = OceanDark,
    secondary = Color(0xFFD49600),
    onSecondary = OceanDark,
    secondaryContainer = Color(0xFFFFF3CC),
    onSecondaryContainer = OceanDark,
    background = Color(0xFFF3F6FB),
    onBackground = Color(0xFF0F1D33),
    surface = Color.White,
    onSurface = Color(0xFF0F1D33),
    surfaceVariant = Color(0xFFEDF2F9),
    onSurfaceVariant = Color(0xFF5A6B84),
    outline = Color(0xFFDCE4F0)
)

private val DarkColors = darkColorScheme(
    primary = Color(0xFF60A5FA),
    onPrimary = OceanDark,
    primaryContainer = Color(0xFF173A66),
    onPrimaryContainer = Color(0xFFE0EEFF),
    secondary = GoldAccent,
    onSecondary = OceanDark,
    secondaryContainer = Color(0xFF3E310B),
    onSecondaryContainer = GoldBright,
    background = Color(0xFF07111F),
    onBackground = Color(0xFFEEF4FC),
    surface = Color(0xFF0E1C30),
    onSurface = Color(0xFFEEF4FC),
    surfaceVariant = Color(0xFF152842),
    onSurfaceVariant = Color(0xFF93A7C4),
    outline = Color(0xFF203756)
)

@Composable
fun StockLedgerTheme(
    themeMode: String = "SYSTEM",
    colorSchemePref: String = "GREEN_UP_RED_DOWN",
    content: @Composable () -> Unit
) {
    val isDark = when (themeMode) {
        "DARK" -> true
        "LIGHT" -> false
        else -> isSystemInDarkTheme()
    }

    val green = if (isDark) Color(0xFF22C58B) else Color(0xFF0D9468)
    val greenBg = if (isDark) Color(0x2922C58B) else Color(0x1F0D9468)
    val red = if (isDark) Color(0xFFF87171) else Color(0xFFDC2626)
    val redBg = if (isDark) Color(0x29F87171) else Color(0x1FDC2626)

    val financeColors = if (colorSchemePref == "RED_UP_GREEN_DOWN") {
        FinanceColors(
            gain = red,
            gainContainer = redBg,
            loss = green,
            lossContainer = greenBg,
            gold = if (isDark) GoldBright else Color(0xFFB87F00),
            goldContainer = if (isDark) Color(0x29F5B700) else Color(0x24F5B700)
        )
    } else {
        FinanceColors(
            gain = green,
            gainContainer = greenBg,
            loss = red,
            lossContainer = redBg,
            gold = if (isDark) GoldBright else Color(0xFFB87F00),
            goldContainer = if (isDark) Color(0x29F5B700) else Color(0x24F5B700)
        )
    }

    CompositionLocalProvider(LocalFinanceColors provides financeColors) {
        MaterialTheme(
            colorScheme = if (isDark) DarkColors else LightColors,
            content = content
        )
    }
}
