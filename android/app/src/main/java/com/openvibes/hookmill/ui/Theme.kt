package com.openvibes.hookmill.ui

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
import com.openvibes.hookmill.R

/**
 * Dark-only palette matching Hookmill's web tokens (`style.css`):
 * flat surfaces, 8 dp radii, lemon accent (#EDE35B), no gradients or glows.
 */
object C {
    val bg = Color(0xFF111110)
    val surface = Color(0xFF1A1A18)
    val raised = Color(0xFF242421)
    val line = Color(0xFF2D2D29)
    val line2 = Color(0xFF45453F)
    val text = Color(0xFFF3F2EA)
    val muted = Color(0xFF9B9A8F)
    val faint = Color(0xFF6A695F)

    val accent = Color(0xFFEDE35B)
    val accentInk = Color(0xFF181810)
    val accentSoft = Color(0xFF262514)

    val good = Color(0xFF7BE0A6)
    val goodSoft = Color(0xFF13261B)

    val danger = Color(0xFFEF7A6B)
    val dangerSoft = Color(0xFF2A1614)

    fun orderStatusColor(status: String): Color = when (status) {
        "working", "taken" -> accent
        "queued" -> muted
        "done" -> good
        "failed" -> danger
        else -> faint
    }

    fun orderStatusSoft(status: String): Color = when (status) {
        "working", "taken" -> accentSoft
        "done" -> goodSoft
        "failed" -> dangerSoft
        else -> raised
    }

    fun draftStatusColor(status: String): Color = when (status) {
        "ready" -> accent
        "posted" -> good
        "skipped" -> faint
        else -> muted
    }

    fun draftStatusSoft(status: String): Color = when (status) {
        "ready" -> accentSoft
        "posted" -> goodSoft
        else -> raised
    }
}

val Mono = FontFamily.Monospace

/** Bricolage Grotesque (OFL), the headings of the web app. */
val Head = FontFamily(Font(R.font.bricolage, FontWeight.SemiBold))

@Composable
fun HookmillTheme(content: @Composable () -> Unit) {
    val scheme = darkColorScheme(
        primary = C.accent,
        onPrimary = C.accentInk,
        primaryContainer = C.accentSoft,
        onPrimaryContainer = C.accent,
        secondary = C.good,
        onSecondary = C.accentInk,
        secondaryContainer = C.raised,
        onSecondaryContainer = C.text,
        background = C.bg,
        onBackground = C.text,
        surface = C.bg,
        onSurface = C.text,
        surfaceVariant = C.surface,
        onSurfaceVariant = C.muted,
        surfaceContainerLowest = C.bg,
        surfaceContainerLow = C.surface,
        surfaceContainer = C.surface,
        surfaceContainerHigh = C.raised,
        surfaceContainerHighest = C.raised,
        outline = C.line2,
        outlineVariant = C.line,
        error = C.danger,
        onError = C.bg,
    )
    val base = Typography()
    val type = base.copy(
        headlineSmall = base.headlineSmall.copy(fontWeight = FontWeight.SemiBold, letterSpacing = (-0.4).sp, color = C.text),
        titleLarge = base.titleLarge.copy(fontWeight = FontWeight.SemiBold, letterSpacing = (-0.2).sp, color = C.text),
        titleMedium = base.titleMedium.copy(fontWeight = FontWeight.SemiBold, color = C.text),
        labelSmall = TextStyle(fontFamily = Mono, fontSize = 11.sp, letterSpacing = 0.7.sp, color = C.muted),
    )
    MaterialTheme(colorScheme = scheme, typography = type, content = content)
}
