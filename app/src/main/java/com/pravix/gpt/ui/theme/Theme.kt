package com.pravix.gpt.ui.theme

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import com.pravix.gpt.data.AppSettings

// Brand palette from the PRAVIX logo: crimson red + violet purple on near-black.
val PravixRed = Color(0xFFFF2445)
val PravixPurple = Color(0xFF9B30FF)
val PravixBlue = Color(0xFF9B30FF) // legacy alias (was violet), kept for existing imports
val PravixViolet = Color(0xFF9B30FF)
val PravixBackground = Color(0xFF050507)
val PravixSurface = Color(0xFF17101F)
val PravixSurfaceHigh = Color(0xFF221631)
val PravixText = Color(0xFFF4F1FF)
val PravixTextDim = Color(0xFFA79FC0)
val PravixOutline = Color(0xFF3A2E4F)
val PravixUserBubble = Color(0xFF3B0F2E)
val PravixOk = Color(0xFF4CD07D)

data class ThemePreset(
    val id: String,
    val label: String,
    val primary: Color,
    val secondary: Color,
    val background: Color
)

val ThemePresets = listOf(
    ThemePreset(
        "crimson", "Crimson Glass",
        primary = Color(0xFFFF2445), secondary = Color(0xFF9B30FF), background = Color(0xFF050507)
    ),
    ThemePreset(
        "ultraviolet", "Ultraviolet",
        primary = Color(0xFFA855F7), secondary = Color(0xFF6366F1), background = Color(0xFF070510)
    ),
    ThemePreset(
        "ocean", "Ocean Glass",
        primary = Color(0xFF22D3EE), secondary = Color(0xFF3B82F6), background = Color(0xFF04070C)
    ),
    ThemePreset(
        "emerald", "Emerald",
        primary = Color(0xFF34D399), secondary = Color(0xFF14B8A6), background = Color(0xFF040807)
    )
)

fun presetById(id: String): ThemePreset =
    ThemePresets.firstOrNull { it.id == id } ?: ThemePresets[0]

/** (primary, secondary, background) actually in effect for [settings]. */
fun resolveThemeColors(settings: AppSettings): Triple<Color, Color, Color> =
    if (settings.themePreset == "custom") {
        Triple(
            Color(settings.customPrimary),
            Color(settings.customSecondary),
            Color(settings.customBackground)
        )
    } else {
        val p = presetById(settings.themePreset)
        Triple(p.primary, p.secondary, p.background)
    }

private fun luminance(c: Color): Float =
    0.299f * c.red + 0.587f * c.green + 0.114f * c.blue

private fun buildScheme(settings: AppSettings): ColorScheme {
    val (primary, secondary, bg) = resolveThemeColors(settings)
    val glass = settings.glassAlpha.coerceIn(0.04f, 0.5f)
    val lightBg = luminance(bg) > 0.55f
    val onBg = if (lightBg) Color(0xFF17101F) else PravixText
    // Glass ON: translucent secondary-tinted (deep purple) glass over the backdrop.
    // Glass OFF: solid surfaces blended from the solid black/purple palette.
    val glassSurface = if (settings.glassEnabled) {
        secondary.copy(alpha = (glass * 1.7f).coerceIn(0.08f, 0.6f))
    } else {
        androidx.compose.ui.graphics.lerp(bg, secondary, 0.25f)
    }
    val glassVariant = if (settings.glassEnabled) {
        secondary.copy(alpha = minOf(0.72f, glass * 2.3f + 0.06f))
    } else {
        androidx.compose.ui.graphics.lerp(bg, secondary, 0.38f)
    }
    return darkColorScheme(
        primary = primary,
        onPrimary = Color.White,
        primaryContainer = primary.copy(alpha = 0.30f),
        onPrimaryContainer = Color.White,
        secondary = secondary,
        onSecondary = Color.White,
        secondaryContainer = secondary.copy(alpha = 0.30f),
        onSecondaryContainer = Color.White,
        background = bg,
        onBackground = onBg,
        surface = glassSurface,
        onSurface = onBg,
        surfaceVariant = glassVariant,
        onSurfaceVariant = onBg.copy(alpha = 0.62f),
        surfaceContainer = glassSurface,
        surfaceContainerHigh = glassVariant,
        surfaceDim = bg,
        outline = onBg.copy(alpha = 0.18f),
        outlineVariant = onBg.copy(alpha = 0.12f),
        error = Color(0xFFFF6B6B),
        onError = Color(0xFF2A0A0A)
    )
}

private val PravixTypography = Typography(
    titleLarge = TextStyle(fontWeight = FontWeight.SemiBold, fontSize = 20.sp),
    titleMedium = TextStyle(fontWeight = FontWeight.SemiBold, fontSize = 16.sp),
    bodyLarge = TextStyle(fontSize = 16.sp, lineHeight = 24.sp),
    bodyMedium = TextStyle(fontSize = 14.sp, lineHeight = 21.sp),
    bodySmall = TextStyle(fontSize = 12.sp, lineHeight = 17.sp),
    labelMedium = TextStyle(fontSize = 12.sp, fontWeight = FontWeight.Medium)
)

@Composable
fun PravixTheme(
    settings: AppSettings = AppSettings(),
    content: @Composable () -> Unit
) {
    val scheme = remember(settings) { buildScheme(settings) }
    MaterialTheme(
        colorScheme = scheme,
        typography = PravixTypography,
        content = content
    )
}

/**
 * Frosted-glass backdrop: base color + soft primary/secondary glows.
 * Screens draw translucent (glass) surfaces over this, iOS-style.
 */
@Composable
fun GlassBackground(modifier: Modifier = Modifier) {
    val scheme = MaterialTheme.colorScheme
    Box(modifier.fillMaxSize().background(scheme.background)) {
        Canvas(Modifier.fillMaxSize()) {
            val w = size.width
            val h = size.height
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(scheme.primary.copy(alpha = 0.20f), Color.Transparent),
                    center = Offset(0f, 0f),
                    radius = w * 0.85f
                ),
                radius = w * 0.85f,
                center = Offset(0f, 0f)
            )
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(scheme.secondary.copy(alpha = 0.18f), Color.Transparent),
                    center = Offset(w, h),
                    radius = w * 0.9f
                ),
                radius = w * 0.9f,
                center = Offset(w, h)
            )
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(scheme.primary.copy(alpha = 0.10f), Color.Transparent),
                    center = Offset(w * 0.85f, h * 0.22f),
                    radius = w * 0.5f
                ),
                radius = w * 0.5f,
                center = Offset(w * 0.85f, h * 0.22f)
            )
        }
    }
}

