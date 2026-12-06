package io.github.schorsch3000.linkrot.ui

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** The colours of the web pages (server/htdocs/assets/page.css), light and dark. */
@Immutable
data class LinkrotColors(
    val bg: Color,
    val card: Color,
    val fg: Color,
    val muted: Color,
    val line: Color,
    val accent: Color,
    val accentFg: Color,
    val codeBg: Color,
    val rotA: Color,
    val rotB: Color,
    val danger: Color,
    val dark: Boolean,
) {
    /** The icon of a file kind: hsl(hue 55% 40%) on hsl(hue 60% 94%), in the dark hsl(hue 65% 70%) on hsl(hue 25% 20%). */
    fun iconFg(hue: Int): Color = if (dark) Color.hsl(hue.toFloat(), .65f, .70f) else Color.hsl(hue.toFloat(), .55f, .40f)
    fun iconBg(hue: Int): Color = if (dark) Color.hsl(hue.toFloat(), .25f, .20f) else Color.hsl(hue.toFloat(), .60f, .94f)

    companion object {
        val Light = LinkrotColors(
            bg = Color(0xFFF3F4EF), card = Color(0xFFFFFFFF), fg = Color(0xFF1C211D), muted = Color(0xFF646F66),
            line = Color(0xFFDDE1D8), accent = Color(0xFF3D7A4B), accentFg = Color(0xFFFFFFFF), codeBg = Color(0xFFF0F2EC),
            rotA = Color(0xFF5A9A3C), rotB = Color(0xFFA07A2A), danger = Color(0xFFC0504D), dark = false,
        )
        val Dark = LinkrotColors(
            bg = Color(0xFF111411), card = Color(0xFF1A1F1B), fg = Color(0xFFE6EBE7), muted = Color(0xFF94A096),
            line = Color(0xFF2B332D), accent = Color(0xFF7DBD8B), accentFg = Color(0xFF0E1A11), codeBg = Color(0xFF131813),
            rotA = Color(0xFF8CCF5F), rotB = Color(0xFFC9A14A), danger = Color(0xFFE07B78), dark = true,
        )
    }
}

val LocalLinkrotColors = staticCompositionLocalOf { LinkrotColors.Light }

object Linkrot {
    val colors: LinkrotColors
        @Composable get() = LocalLinkrotColors.current
}

val Mono = FontFamily.Monospace

@Composable
fun LinkrotTheme(dark: Boolean = isSystemInDarkTheme(), content: @Composable () -> Unit) {
    val c = if (dark) LinkrotColors.Dark else LinkrotColors.Light
    val scheme = if (dark) {
        darkColorScheme(
            primary = c.accent, onPrimary = c.accentFg, secondary = c.rotB, onSecondary = c.bg,
            background = c.bg, onBackground = c.fg, surface = c.card, onSurface = c.fg,
            surfaceVariant = c.codeBg, onSurfaceVariant = c.muted, surfaceContainer = c.card, surfaceContainerLow = c.card,
            surfaceContainerHigh = c.card, surfaceContainerHighest = c.codeBg, outline = c.line, outlineVariant = c.line,
            error = c.danger, onError = c.bg, secondaryContainer = c.codeBg, onSecondaryContainer = c.fg,
        )
    } else {
        lightColorScheme(
            primary = c.accent, onPrimary = c.accentFg, secondary = c.rotB, onSecondary = c.card,
            background = c.bg, onBackground = c.fg, surface = c.card, onSurface = c.fg,
            surfaceVariant = c.codeBg, onSurfaceVariant = c.muted, surfaceContainer = c.card, surfaceContainerLow = c.card,
            surfaceContainerHigh = c.card, surfaceContainerHighest = c.codeBg, outline = c.line, outlineVariant = c.line,
            error = c.danger, onError = c.card, secondaryContainer = c.codeBg, onSecondaryContainer = c.fg,
        )
    }
    val base = Typography()
    val typography = base.copy(
        headlineSmall = base.headlineSmall.copy(fontSize = 21.6.sp, lineHeight = 28.sp, fontWeight = FontWeight.Bold),
        titleLarge = TextStyle(fontSize = 21.6.sp, lineHeight = 28.sp, fontWeight = FontWeight.Bold),
        bodyLarge = base.bodyLarge.copy(fontSize = 16.sp, lineHeight = 24.sp),
    )
    CompositionLocalProvider(LocalLinkrotColors provides c) {
        MaterialTheme(
            colorScheme = scheme,
            typography = typography,
            shapes = Shapes(
                small = RoundedCornerShape(8.dp),
                medium = RoundedCornerShape(11.dp),
                large = RoundedCornerShape(16.dp),
                extraLarge = RoundedCornerShape(16.dp),
            ),
            content = content,
        )
    }
}
