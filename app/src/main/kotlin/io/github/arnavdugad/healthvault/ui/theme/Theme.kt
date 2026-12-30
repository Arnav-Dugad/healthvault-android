package io.github.arnavdugad.healthvault.ui.theme

import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.LineHeightStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.arnavdugad.healthvault.R
import io.github.arnavdugad.healthvault.data.ThemeMode

val Light = lightColorScheme(
    primary = Color(0xFF0B6B5F), onPrimary = Color.White, primaryContainer = Color(0xFFD3ECE6), onPrimaryContainer = Color(0xFF053B34), secondary = Color(0xFF3F5F59), onSecondary = Color.White, secondaryContainer = Color(0xFFE3EEEB), onSecondaryContainer = Color(0xFF17322D),
    tertiary = Color(0xFF9C4F22), onTertiary = Color.White, tertiaryContainer = Color(0xFFFBE4D6), onTertiaryContainer = Color(0xFF54260A), background = Color(0xFFF4F7F6), onBackground = Color(0xFF13201E), surface = Color(0xFFF4F7F6), onSurface = Color(0xFF13201E),
    surfaceVariant = Color(0xFFE6EDEB), onSurfaceVariant = Color(0xFF50615D), surfaceContainerLowest = Color.White, surfaceContainerLow = Color(0xFFFBFCFC), surfaceContainer = Color.White, surfaceContainerHigh = Color(0xFFEDF2F0), surfaceContainerHighest = Color(0xFFE3EAE8),
    outline = Color(0xFF7A8A86), outlineVariant = Color(0xFFDCE4E2), error = Color(0xFFB3261E), errorContainer = Color(0xFFFBE2DF), onErrorContainer = Color(0xFF5F1410), inverseSurface = Color(0xFF1D2B28), inverseOnSurface = Color(0xFFEAF1EF), inversePrimary = Color(0xFF82D6C6))
val Dark = darkColorScheme(
    primary = Color(0xFF82D6C6), onPrimary = Color(0xFF00382F), primaryContainer = Color(0xFF134A42), onPrimaryContainer = Color(0xFFC5EDE4), secondary = Color(0xFFB3CCC6), onSecondary = Color(0xFF1E3530), secondaryContainer = Color(0xFF22332F), onSecondaryContainer = Color(0xFFD3E5E0),
    tertiary = Color(0xFFF2B48F), onTertiary = Color(0xFF502306), tertiaryContainer = Color(0xFF5A321A), onTertiaryContainer = Color(0xFFFCDFCE), background = Color(0xFF0B1312), onBackground = Color(0xFFE4ECEA), surface = Color(0xFF0B1312), onSurface = Color(0xFFE4ECEA),
    surfaceVariant = Color(0xFF263330), onSurfaceVariant = Color(0xFFA6B6B2), surfaceContainerLowest = Color(0xFF070D0C), surfaceContainerLow = Color(0xFF101A18), surfaceContainer = Color(0xFF14201E), surfaceContainerHigh = Color(0xFF1D2A27), surfaceContainerHighest = Color(0xFF283633),
    outline = Color(0xFF82928E), outlineVariant = Color(0xFF263431), error = Color(0xFFF6B2AB), errorContainer = Color(0xFF6A1C16), onErrorContainer = Color(0xFFFBDAD6), inverseSurface = Color(0xFFE4ECEA), inverseOnSurface = Color(0xFF1A2624), inversePrimary = Color(0xFF0B6B5F))

/** Colours with a fixed meaning. They stay the same under dynamic colour, and never carry a meaning without a word or a shape next to them. */
@Immutable data class Meaning(val above: Color, val aboveSoft: Color, val below: Color, val belowSoft: Color, val within: Color, val withinSoft: Color, val people: List<Pair<Color, Color>>, val dark: Boolean)
private val people = listOf(0xFF0B6B5F, 0xFF9C4F22, 0xFF3D5BA9, 0xFF8A3F7D, 0xFF5E6B1E, 0xFF1F6F8B, 0xFFA33A4A, 0xFF6750A4).map { Color(it) }
private val LightMeaning = Meaning(Color(0xFF8A5200), Color(0xFFFCEBCF), Color(0xFF2B58A5), Color(0xFFDFE9FB), Color(0xFF0B6B5F), Color(0xFFD9EEE9), people.map { lerp(it, Color.White, 0.84f) to it }, false)
private val DarkMeaning = Meaning(Color(0xFFF4C274), Color(0xFF42300F), Color(0xFFA9C7FA), Color(0xFF1C3052), Color(0xFF82D6C6), Color(0xFF173A35), people.map { lerp(it, Color(0xFF0B1312), 0.45f) to lerp(it, Color.White, 0.72f) }, true)
val LocalMeaning = staticCompositionLocalOf { LightMeaning }
val meaning: Meaning @Composable @ReadOnlyComposable get() = LocalMeaning.current

private fun latin(w: Int, width: Float = 100f) = Font(R.font.anek_latin, FontWeight(w), variationSettings = FontVariation.Settings(FontVariation.weight(w), FontVariation.width(width)))
private val weights = listOf(400, 500, 600, 700)
private val Text = FontFamily(weights.map { latin(it) }); private val Wide = FontFamily(weights.map { latin(it, 112f) })

private fun type(): Typography {
    val t = Text; val w = Wide
    fun s(f: FontFamily, size: Double, line: Int, weight: Int, tracking: Double = 0.0) = TextStyle(fontFamily = f, fontSize = size.sp, lineHeight = line.sp, fontWeight = FontWeight(weight), letterSpacing = tracking.sp, lineHeightStyle = LineHeightStyle(LineHeightStyle.Alignment.Center, LineHeightStyle.Trim.None))
    return Typography(displayLarge = s(w, 48.0, 54, 600, -1.0), displayMedium = s(w, 38.0, 44, 600, -0.7), displaySmall = s(w, 30.0, 36, 600, -0.4), headlineLarge = s(w, 28.0, 34, 600, -0.4), headlineMedium = s(w, 25.0, 31, 600, -0.3), headlineSmall = s(w, 21.0, 27, 600, -0.2),
        titleLarge = s(t, 20.0, 26, 600, -0.1), titleMedium = s(t, 17.0, 23, 600), titleSmall = s(t, 15.0, 20, 600), bodyLarge = s(t, 17.0, 25, 400), bodyMedium = s(t, 15.5, 22, 400), bodySmall = s(t, 14.0, 19, 400), labelLarge = s(t, 16.0, 20, 600), labelMedium = s(t, 13.5, 18, 500), labelSmall = s(t, 12.5, 16, 500))
}

object Motion {
    fun <T> quick() = spring<T>(dampingRatio = 0.86f, stiffness = 700f)
    fun <T> soft() = spring<T>(dampingRatio = 0.82f, stiffness = 260f)
    fun <T> lively() = spring<T>(dampingRatio = 0.62f, stiffness = 420f)
    fun <T> calm() = spring<T>(dampingRatio = 1f, stiffness = Spring.StiffnessLow)
}

@Composable
fun HealthVaultTheme(mode: ThemeMode, dynamic: Boolean, content: @Composable () -> Unit) {
    val dark = when (mode) { ThemeMode.SYSTEM -> isSystemInDarkTheme(); ThemeMode.LIGHT -> false; ThemeMode.DARK -> true }
    val context = LocalContext.current
    val scheme = remember(dark, dynamic, context) { if (dynamic) (if (dark) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)) else if (dark) Dark else Light }
    val base = if (dark) DarkMeaning else LightMeaning
    CompositionLocalProvider(LocalMeaning provides if (dynamic) base.copy(within = scheme.primary, withinSoft = scheme.primaryContainer) else base) {
        MaterialTheme(scheme, shapes = Shapes(RoundedCornerShape(8.dp), RoundedCornerShape(12.dp), RoundedCornerShape(16.dp), RoundedCornerShape(20.dp), RoundedCornerShape(28.dp)), typography = remember { type() }) { CompositionLocalProvider(androidx.compose.material3.LocalContentColor provides scheme.onBackground, content = content) }
    }
}
