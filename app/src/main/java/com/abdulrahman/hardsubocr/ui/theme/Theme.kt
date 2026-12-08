package com.abdulrahman.hardsubocr.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.LineHeightStyle
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.sp

val Teal = Color(0xFF5FD4C4)
val Amber = Color(0xFFF2B544)
val Good = Color(0xFF4CC38A)
val Bad = Color(0xFFFF7A6E)

/**
 * Every text of the app in Thmanyah Sans: titles and big numbers (display, headline, title) in Bold
 * and Black, what is read at length (body: hints, logs, the subtitles) in Regular, labels (buttons,
 * tabs, chips) in Medium. Its lines are 1.25 em tall (ascender 1000, descender 250 per 1000), so every
 * line height below leaves the marks above and below Arabic letters room. No letter spacing: Arabic
 * letters join. Without the font in this build, Material's defaults.
 */
fun appTypography(family: FontFamily?): Typography {
    val t = Typography()
    if (family == null) return t
    val trim = LineHeightStyle(LineHeightStyle.Alignment.Center, LineHeightStyle.Trim.None)
    // titles: line height as a share of the size (as before); text and labels: Material's own (≥ 1.33 em)
    fun TextStyle.d(w: FontWeight, lh: Float = 1.32f) =
        copy(fontFamily = family, fontWeight = w, lineHeight = (fontSize.value * lh).sp, lineHeightStyle = trim, letterSpacing = 0.sp)
    fun TextStyle.f(w: FontWeight) =
        copy(fontFamily = family, fontWeight = w, lineHeightStyle = trim, letterSpacing = 0.sp)
    return t.copy(
        displayLarge = t.displayLarge.d(FontWeight.Black),
        displayMedium = t.displayMedium.d(FontWeight.Black),
        displaySmall = t.displaySmall.d(FontWeight.Bold),
        headlineLarge = t.headlineLarge.d(FontWeight.Bold),
        headlineMedium = t.headlineMedium.d(FontWeight.Bold),
        headlineSmall = t.headlineSmall.d(FontWeight.Bold),
        titleLarge = t.titleLarge.d(FontWeight.Bold),
        titleMedium = t.titleMedium.d(FontWeight.Bold, 1.36f),
        titleSmall = t.titleSmall.f(FontWeight.Medium),
        bodyLarge = t.bodyLarge.f(FontWeight.Normal),
        bodyMedium = t.bodyMedium.f(FontWeight.Normal),
        bodySmall = t.bodySmall.f(FontWeight.Normal),
        labelLarge = t.labelLarge.f(FontWeight.Medium),
        labelMedium = t.labelMedium.f(FontWeight.Medium),
        labelSmall = t.labelSmall.f(FontWeight.Medium)
    )
}

/**
 * The app's theme: the look chosen on the appearance page ([Appearance]: 3.0.26), light or dark as the
 * phone is or as chosen there. A change of either crossfades the colours (300 ms) instead of jumping.
 */
@Composable
fun AppTheme(content: @Composable () -> Unit) {
    val dark = Appearance.dark(isSystemInDarkTheme())
    val context = LocalContext.current
    val typography = remember { appTypography(AppFonts.family(context)) }
    val target = Appearance.design.scheme(dark)
    MaterialTheme(colorScheme = animatedScheme(target), typography = typography) {
        // The whole interface is Arabic: force right-to-left even on an English phone.
        CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
            content()
        }
    }
}

/** Every colour of [target], each moving to it over 300 ms when the look or the mode changes. */
@Composable
private fun animatedScheme(target: androidx.compose.material3.ColorScheme): androidx.compose.material3.ColorScheme {
    val spec = androidx.compose.animation.core.tween<Color>(300, easing = androidx.compose.animation.core.FastOutSlowInEasing)
    @Composable
    fun a(c: Color): Color = androidx.compose.animation.animateColorAsState(c, spec, label = "scheme").value
    return target.copy(
        primary = a(target.primary), onPrimary = a(target.onPrimary),
        primaryContainer = a(target.primaryContainer), onPrimaryContainer = a(target.onPrimaryContainer),
        secondary = a(target.secondary), onSecondary = a(target.onSecondary),
        secondaryContainer = a(target.secondaryContainer), onSecondaryContainer = a(target.onSecondaryContainer),
        tertiary = a(target.tertiary),
        background = a(target.background), onBackground = a(target.onBackground),
        surface = a(target.surface), onSurface = a(target.onSurface),
        surfaceVariant = a(target.surfaceVariant), onSurfaceVariant = a(target.onSurfaceVariant),
        surfaceContainerLowest = a(target.surfaceContainerLowest), surfaceContainerLow = a(target.surfaceContainerLow),
        surfaceContainer = a(target.surfaceContainer), surfaceContainerHigh = a(target.surfaceContainerHigh),
        surfaceContainerHighest = a(target.surfaceContainerHighest),
        outline = a(target.outline), outlineVariant = a(target.outlineVariant)
    )
}
