package org.rothweiler.homeboard.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

/** One full set of app colors. Each section of the app has its own bright color. */
class Palette(
    val dark: Boolean,
    val bg: Color, val rail: Color, val panel: Color, val panel2: Color, val line: Color,
    val text: Color, val muted: Color, val faint: Color,
    val accent: Color, val accentInk: Color,
    val good: Color, val goodInk: Color, val bad: Color, val warn: Color, val neutral: Color,
    val today: Color, val calendar: Color, val todo: Color, val grocery: Color, val meds: Color, val settings: Color,
    val meal: Color, val chore: Color, val board: Color, val weather: Color,
)

val LightPalette = Palette(
    dark = false,
    bg = Color(0xFFFFF8EE), rail = Color(0xFFFFFFFF), panel = Color(0xFFFFFFFF), panel2 = Color(0xFFF3EEE6), line = Color(0xFFEDE5D8),
    text = Color(0xFF1E2230), muted = Color(0xFF5E6577), faint = Color(0xFF9AA0AE),
    accent = Color(0xFFFF7A3D), accentInk = Color(0xFFFFFFFF),
    good = Color(0xFF22B573), goodInk = Color(0xFFFFFFFF), bad = Color(0xFFF0444F), warn = Color(0xFFE08A00), neutral = Color(0xFF8A94A6),
    today = Color(0xFF2D9CDB), calendar = Color(0xFF8B5CF6), todo = Color(0xFFFF7A3D), grocery = Color(0xFF22B573),
    meds = Color(0xFFEC4899), settings = Color(0xFF64748B),
    meal = Color(0xFFE8A100), chore = Color(0xFF14B8A6), board = Color(0xFF6366F1), weather = Color(0xFF0EA5E9),
)

val DarkPalette = Palette(
    dark = true,
    bg = Color(0xFF12141C), rail = Color(0xFF0D0F15), panel = Color(0xFF1C1F2B), panel2 = Color(0xFF262A38), line = Color(0xFF323748),
    text = Color(0xFFF2F0EA), muted = Color(0xFFA3A9BA), faint = Color(0xFF6F768A),
    accent = Color(0xFFFF8A4C), accentInk = Color(0xFF1A0E05),
    good = Color(0xFF3DDC97), goodInk = Color(0xFF062616), bad = Color(0xFFFF5C6C), warn = Color(0xFFFFC24B), neutral = Color(0xFF8C96AA),
    today = Color(0xFF4FB3FF), calendar = Color(0xFFA78BFA), todo = Color(0xFFFF8A4C), grocery = Color(0xFF3DDC97),
    meds = Color(0xFFFF6BB5), settings = Color(0xFF94A3B8),
    meal = Color(0xFFFFC24B), chore = Color(0xFF2DD4BF), board = Color(0xFF818CF8), weather = Color(0xFF38BDF8),
)

/**
 * Current colors. Chosen from the device's light/dark setting when the screen is created
 * (the activity is recreated when that setting changes).
 */
object HB {
    var p: Palette = DarkPalette

    val dark get() = p.dark
    val bg get() = p.bg
    val rail get() = p.rail
    val panel get() = p.panel
    val panel2 get() = p.panel2
    val line get() = p.line
    val text get() = p.text
    val muted get() = p.muted
    val faint get() = p.faint
    val accent get() = p.accent
    val accentInk get() = p.accentInk
    val good get() = p.good
    val goodInk get() = p.goodInk
    val bad get() = p.bad
    val warn get() = p.warn
    val neutral get() = p.neutral
    val today get() = p.today
    val calendar get() = p.calendar
    val todo get() = p.todo
    val grocery get() = p.grocery
    val meds get() = p.meds
    val settings get() = p.settings
    val meal get() = p.meal
    val chore get() = p.chore
    val board get() = p.board
    val weather get() = p.weather

    /** Colors that rotate through decorative chips. */
    val rainbow get() = listOf(p.today, p.grocery, p.todo, p.calendar, p.meds)

    /** Colors offered for household members. */
    val swatches = listOf("#2d9cdb", "#ec4899", "#22b573", "#ff7a3d", "#8b5cf6", "#ffc24b", "#14b8a6", "#f0444f", "#64748b")
}

fun hexColor(hex: String?, fallback: Color = HB.neutral): Color = try {
    if (hex == null) fallback else Color(android.graphics.Color.parseColor(hex.take(7)))
} catch (e: Exception) { fallback }

@Composable
fun HomeBoardTheme(content: @Composable () -> Unit) {
    val p = HB.p
    val scheme = if (p.dark) darkColorScheme(
        primary = p.accent, onPrimary = p.accentInk,
        secondary = p.good, onSecondary = p.goodInk,
        background = p.bg, onBackground = p.text,
        surface = p.panel, onSurface = p.text,
        surfaceVariant = p.panel2, onSurfaceVariant = p.muted,
        surfaceContainer = p.panel, surfaceContainerHigh = p.panel2, surfaceContainerHighest = p.panel2,
        surfaceContainerLow = p.panel, surfaceContainerLowest = p.bg,
        outline = p.line, outlineVariant = p.line,
        error = p.bad, onError = Color.White,
    ) else lightColorScheme(
        primary = p.accent, onPrimary = p.accentInk,
        secondary = p.good, onSecondary = p.goodInk,
        background = p.bg, onBackground = p.text,
        surface = p.panel, onSurface = p.text,
        surfaceVariant = p.panel2, onSurfaceVariant = p.muted,
        surfaceContainer = p.panel, surfaceContainerHigh = p.panel2, surfaceContainerHighest = p.panel2,
        surfaceContainerLow = p.panel, surfaceContainerLowest = p.bg,
        outline = p.line, outlineVariant = p.line,
        error = p.bad, onError = Color.White,
    )
    val base = Typography()
    val type = base.copy(
        displaySmall = TextStyle(fontSize = 44.sp, fontWeight = FontWeight.Bold, letterSpacing = (-0.8).sp),
        headlineMedium = TextStyle(fontSize = 28.sp, fontWeight = FontWeight.Bold),
        titleLarge = TextStyle(fontSize = 20.sp, fontWeight = FontWeight.Normal),
        bodyLarge = base.bodyLarge.copy(fontSize = 17.sp),
        labelLarge = base.labelLarge.copy(fontSize = 16.sp),
    )
    MaterialTheme(colorScheme = scheme, typography = type, content = content)
}
