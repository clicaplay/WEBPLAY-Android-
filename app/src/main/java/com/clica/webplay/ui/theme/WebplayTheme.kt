package com.clica.webplay.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import com.clica.webplay.R

// Paleta unificada Obsidian + Vermelho Marca + Foco Branco (alinhada à logo CLICA)
val WebplayBgDeep = Color(0xFF080A0F)
val WebplayBgSurface = Color(0xFF11151E)
val WebplayBgElevated = Color(0xFF1B202C)
val WebplayBorderSubtle = Color(0xFF272D3D)

val WebplayAccentRed = Color(0xFFE50914)
val WebplayAccentRedDark = Color(0xFFB81D24)
val WebplayAccentGlow = Color(0xFF1C090C)
val WebplayFocusBorderColor = Color(0xFFFFFFFF)

val WebplayTextPrimary = Color(0xFFFFFFFF)
val WebplayTextSecondary = Color(0xFFBAC1CE)
val WebplayTextMuted = Color(0xFF9AA3B5)

val WebplayStatusOnline = Color(0xFF22C55E)
val WebplayStatusOffline = Color(0xFFEF4444)
val WebplayStatusWarning = Color(0xFFF59E0B)
val WebplayRatingGold = Color(0xFFF5C518)
val WebplayErrorSoft = Color(0xFFFECACA)

private val WebplayColorScheme = darkColorScheme(
    primary = WebplayAccentRed,
    onPrimary = Color.White,
    secondary = WebplayAccentRedDark,
    onSecondary = Color.White,
    background = WebplayBgDeep,
    onBackground = WebplayTextPrimary,
    surface = WebplayBgSurface,
    onSurface = WebplayTextPrimary,
    surfaceVariant = WebplayBgElevated,
    onSurfaceVariant = WebplayTextSecondary,
    outline = WebplayBorderSubtle
)

// Família tipográfica otimizada (Noto Sans subset PT-BR + algarismos tabulares)
val WebplayFontFamily: FontFamily = FontFamily(
    Font(R.font.webplay_sans_regular, FontWeight.Normal),
    Font(R.font.webplay_sans_medium, FontWeight.Medium),
    Font(R.font.webplay_sans_semibold, FontWeight.SemiBold),
    Font(R.font.webplay_sans_bold, FontWeight.Bold)
)

private fun webplayTypography(isTvLayout: Boolean): Typography {
    val bump = if (isTvLayout) 2f else 0f
    return Typography(
        displaySmall = TextStyle(
            fontFamily = WebplayFontFamily,
            fontWeight = FontWeight.Bold,
            fontSize = (28f + bump).sp,
            lineHeight = (34f + bump).sp
        ),
        headlineSmall = TextStyle(
            fontFamily = WebplayFontFamily,
            fontWeight = FontWeight.Bold,
            fontSize = (20f + bump).sp,
            lineHeight = (26f + bump).sp
        ),
        titleMedium = TextStyle(
            fontFamily = WebplayFontFamily,
            fontWeight = FontWeight.Bold,
            fontSize = (15f + bump).sp,
            lineHeight = (20f + bump).sp
        ),
        bodyMedium = TextStyle(
            fontFamily = WebplayFontFamily,
            fontWeight = FontWeight.Normal,
            fontSize = (13f + bump).sp,
            lineHeight = (19f + bump).sp
        ),
        bodySmall = TextStyle(
            fontFamily = WebplayFontFamily,
            fontWeight = FontWeight.Normal,
            fontSize = (12f + bump).sp,
            lineHeight = (17f + bump).sp
        ),
        labelMedium = TextStyle(
            fontFamily = WebplayFontFamily,
            fontWeight = FontWeight.SemiBold,
            fontSize = (12f + bump).sp,
            lineHeight = (16f + bump).sp
        )
    )
}

@Composable
fun WebplayTheme(
    isTvLayout: Boolean = false,
    content: @Composable () -> Unit
) {
    MaterialTheme(
        colorScheme = WebplayColorScheme,
        typography = webplayTypography(isTvLayout),
        content = content
    )
}
