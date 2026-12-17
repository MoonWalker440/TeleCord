package dev.telecord.app.ui

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.runtime.remember
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.foundation.background
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import dev.telecord.app.data.Prefs

class TC(
    val bg: Color, val surface: Color, val surface2: Color, val text: Color, val sub: Color,
    val accent: Color, val divider: Color, val bubbleIn: Color, val bubbleOut: Color, val onBubbleOut: Color, val dark: Boolean
)

val LocalTC = staticCompositionLocalOf<TC> { error("no theme") }

fun buildTC(theme: String, accent: Color, systemDark: Boolean): TC {
    val mode = if (theme == "system") (if (systemDark) "dark" else "light") else theme
    return when (mode) {
        "light" -> TC(Color.White, Color.White, Color(0xFFF1F3F5), Color(0xFF111111), Color(0xFF7A8794), accent, Color(0xFFE6E9EC),
            Color.White, Color(0xFFE3F2FD), Color(0xFF111111), false)
        "dark" -> TC(Color(0xFF0E1621), Color(0xFF17212B), Color(0xFF1F2B38), Color.White, Color(0xFF7D8E9E), accent, Color(0xFF0B121A),
            Color(0xFF182533), Color(0xFF2B5278), Color.White, true)
        else -> TC(Color.Black, Color.Black, Color(0xFF111111), Color.White, Color(0xFF8A8A8E), accent, Color(0xFF1A1A1A),
            Color(0xFF151515), Color(0xFF1E3A56), Color.White, true)
    }
}

@Composable
fun TelecordTheme(content: @Composable () -> Unit) {
    val ctx = androidx.compose.ui.platform.LocalContext.current
    val sysDark = isSystemInDarkTheme()
    val probe = buildTC(Prefs.theme, Color(Prefs.accent), sysDark)
    val accent = if (Prefs.monet && android.os.Build.VERSION.SDK_INT >= 31)
        (if (probe.dark) androidx.compose.material3.dynamicDarkColorScheme(ctx) else androidx.compose.material3.dynamicLightColorScheme(ctx)).primary
    else Color(Prefs.accent)
    val tc = buildTC(Prefs.theme, accent, sysDark)
    val scheme = if (tc.dark) darkColorScheme(
        primary = tc.accent, onPrimary = Color.White, background = tc.bg, onBackground = tc.text,
        surface = tc.surface, onSurface = tc.text, surfaceVariant = tc.surface2, onSurfaceVariant = tc.sub,
        secondaryContainer = tc.surface2, onSecondaryContainer = tc.text, outline = tc.sub
    ) else lightColorScheme(
        primary = tc.accent, onPrimary = Color.White, background = tc.bg, onBackground = tc.text,
        surface = tc.surface, onSurface = tc.text, surfaceVariant = tc.surface2, onSurfaceVariant = tc.sub,
        secondaryContainer = tc.surface2, onSecondaryContainer = tc.text, outline = tc.sub
    )
    val d = LocalDensity.current
    val ff = remember(Prefs.customFont) { loadCustomFont(Prefs.customFont) }
    CompositionLocalProvider(
        LocalTC provides tc,
        LocalDensity provides Density(d.density, d.fontScale * Prefs.textScale),
        androidx.compose.material3.LocalTextStyle provides (if (ff != null) androidx.compose.ui.text.TextStyle.Default.copy(fontFamily = ff) else androidx.compose.ui.text.TextStyle.Default)
    ) {
        MaterialTheme(colorScheme = scheme, typography = if (ff != null) Typography().withFamily(ff) else Typography(), content = content)
    }
}

/** the font the user picked in Settings (null = system font). Anything that is not a real font file is ignored so it can never crash the UI. */
fun loadCustomFont(path: String): androidx.compose.ui.text.font.FontFamily? {
    if (path.isEmpty()) return null
    return try {
        val f = java.io.File(path)
        if (!f.exists()) return null
        if (android.os.Build.VERSION.SDK_INT >= 29) android.graphics.fonts.Font.Builder(f).build()
        androidx.compose.ui.text.font.FontFamily(androidx.compose.ui.text.font.Font(f))
    } catch (e: Throwable) { null }
}

private fun Typography.withFamily(f: androidx.compose.ui.text.font.FontFamily) = Typography(
    displayLarge = displayLarge.copy(fontFamily = f), displayMedium = displayMedium.copy(fontFamily = f), displaySmall = displaySmall.copy(fontFamily = f),
    headlineLarge = headlineLarge.copy(fontFamily = f), headlineMedium = headlineMedium.copy(fontFamily = f), headlineSmall = headlineSmall.copy(fontFamily = f),
    titleLarge = titleLarge.copy(fontFamily = f), titleMedium = titleMedium.copy(fontFamily = f), titleSmall = titleSmall.copy(fontFamily = f),
    bodyLarge = bodyLarge.copy(fontFamily = f), bodyMedium = bodyMedium.copy(fontFamily = f), bodySmall = bodySmall.copy(fontFamily = f),
    labelLarge = labelLarge.copy(fontFamily = f), labelMedium = labelMedium.copy(fontFamily = f), labelSmall = labelSmall.copy(fontFamily = f)
)

val Accents = listOf(0xFF3E9BEA, 0xFF5B8DEF, 0xFF7C4DFF, 0xFFE91E63, 0xFFF44336, 0xFFFF9800, 0xFF2EB67D, 0xFF00BCD4)

fun nameColor(name: String): Color {
    val colors = listOf(0xFFE17076, 0xFFEDA86C, 0xFFA695E7, 0xFF7BC862, 0xFF6EC9CB, 0xFF65AADD, 0xFFEE7AAE)
    return Color(colors[Math.abs(name.hashCode()) % colors.size])
}

/** animation duration honouring the "animation speed" setting (0 = instant) */
fun animMs(base: Int): Int = if (Prefs.animSpeed <= 0f) 0 else (base / Prefs.animSpeed).toInt()

/** Ambient gradient themes (Discord/Revenge style tints) drawn over the true-black base, so AMOLED stays black at the bottom. */
class Ambient(val key: String, val name: String, val c1: Long, val c2: Long)

val Ambients = listOf(
    Ambient("crimson", "Crimson Moon", 0xFFB0102A, 0xFF3A0610),
    Ambient("midnight", "Midnight", 0xFF2630C8, 0xFF0B0F4A),
    Ambient("aurora", "Aurora", 0xFF12A3A0, 0xFF5B2A9C),
    Ambient("sunset", "Sunset", 0xFFE0602A, 0xFF6A1B5C),
    Ambient("mint", "Mint Apple", 0xFF2FB27D, 0xFF0E4A3A),
    Ambient("sakura", "Sakura", 0xFFD65C95, 0xFF4A1736),
    Ambient("ocean", "Ocean", 0xFF1E88E5, 0xFF08304F),
    Ambient("forest", "Forest", 0xFF3E9B4F, 0xFF0F3A1C),
    Ambient("gold", "Golden Hour", 0xFFD9A21E, 0xFF4F3608),
    Ambient("violet", "Violet Haze", 0xFF8E44E0, 0xFF2A1060),
    Ambient("graphite", "Graphite", 0xFF6B7280, 0xFF1F2937)
)

fun ambientOf(key: String): Ambient? = Ambients.firstOrNull { it.key == key }

fun ambientBrush(a: Ambient, strength: Int): Brush {
    val s = (strength.coerceIn(10, 100)) / 100f * 0.55f
    return Brush.verticalGradient(listOf(Color(a.c1).copy(alpha = s), Color(a.c2).copy(alpha = s * 0.55f), Color.Transparent))
}

@Composable
fun ambientActive(): Boolean = Prefs.ambient != "none" && ambientOf(Prefs.ambient) != null && LocalTC.current.dark

/** screen background: the theme background plus the ambient gradient when one is chosen */
@Composable
fun Modifier.appBg(): Modifier {
    val tc = LocalTC.current
    val a = ambientOf(Prefs.ambient)
    return if (a == null || !tc.dark) this.background(tc.bg) else this.background(tc.bg).background(ambientBrush(a, Prefs.ambientStrength))
}

@Composable
fun barColor(default: Color): Color = if (ambientActive()) Color.Transparent else default
