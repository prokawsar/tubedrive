package com.tubedrive.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color

/** TubeDrive design tokens (names match the design file: bg, s1…s4, on, onv, p, pc, ok, wn, er…). */
@Immutable
data class TdColors(
    val bg: Color, val s1: Color, val s2: Color, val s3: Color, val s4: Color,
    val on: Color, val onv: Color, val ol: Color, val olv: Color,
    val p: Color, val onp: Color, val pc: Color, val onpc: Color,
    val ok: Color, val onok: Color, val okc: Color, val onokc: Color,
    val wn: Color, val wnc: Color, val onwnc: Color,
    val er: Color, val oner: Color, val erc: Color, val onerc: Color,
    val dis: Color, val ondis: Color,
)

val LightTd = TdColors(
    bg = Color(0xFFFFFBFA), s1 = Color(0xFFFEF1EF), s2 = Color(0xFFF9E9E7), s3 = Color(0xFFF3E3E1), s4 = Color(0xFFEDDDDB),
    on = Color(0xFF231918), onv = Color(0xFF534341), ol = Color(0xFF857371), olv = Color(0xFFD8C2BF),
    p = Color(0xFFC62828), onp = Color(0xFFFFFFFF), pc = Color(0xFFFFDAD6), onpc = Color(0xFF410002),
    ok = Color(0xFF2E6A44), onok = Color(0xFFFFFFFF), okc = Color(0xFFB1F1C1), onokc = Color(0xFF00210F),
    wn = Color(0xFF7A5900), wnc = Color(0xFFFFDEA6), onwnc = Color(0xFF261900),
    er = Color(0xFFBA1A1A), oner = Color(0xFFFFFFFF), erc = Color(0xFFFFDAD6), onerc = Color(0xFF410002),
    dis = Color(0x1F231918), ondis = Color(0x61231918),
)

val DarkTd = TdColors(
    bg = Color(0xFF1A1111), s1 = Color(0xFF231919), s2 = Color(0xFF271D1D), s3 = Color(0xFF322827), s4 = Color(0xFF3D3231),
    on = Color(0xFFF1DEDC), onv = Color(0xFFD8C2BF), ol = Color(0xFFA08C8A), olv = Color(0xFF534341),
    p = Color(0xFFFFB4AB), onp = Color(0xFF690005), pc = Color(0xFF93000A), onpc = Color(0xFFFFDAD6),
    ok = Color(0xFF96D5A6), onok = Color(0xFF00391C), okc = Color(0xFF12512E), onokc = Color(0xFFB1F1C1),
    wn = Color(0xFFF0BF48), wnc = Color(0xFF5C4300), onwnc = Color(0xFFFFDEA6),
    er = Color(0xFFFFB4AB), oner = Color(0xFF690005), erc = Color(0xFF93000A), onerc = Color(0xFFFFDAD6),
    dis = Color(0x1FF1DEDC), ondis = Color(0x61F1DEDC),
)

private val LocalTd = staticCompositionLocalOf { LightTd }

/** Access design tokens: `Td.c.p`, `Td.c.onv`… */
object Td {
    val c: TdColors
        @Composable @ReadOnlyComposable get() = LocalTd.current
}

private fun TdColors.scheme(dark: Boolean) = if (dark) {
    darkColorScheme(
        primary = p, onPrimary = onp, primaryContainer = pc, onPrimaryContainer = onpc,
        secondary = p, onSecondary = onp, secondaryContainer = pc, onSecondaryContainer = onpc,
        tertiary = ok, onTertiary = onok, tertiaryContainer = okc, onTertiaryContainer = onokc,
        error = er, onError = oner, errorContainer = erc, onErrorContainer = onerc,
        background = bg, onBackground = on, surface = bg, onSurface = on,
        surfaceVariant = s4, onSurfaceVariant = onv, outline = ol, outlineVariant = olv,
        surfaceContainerLowest = bg, surfaceContainerLow = s1, surfaceContainer = s2,
        surfaceContainerHigh = s3, surfaceContainerHighest = s4,
    )
} else {
    lightColorScheme(
        primary = p, onPrimary = onp, primaryContainer = pc, onPrimaryContainer = onpc,
        secondary = p, onSecondary = onp, secondaryContainer = pc, onSecondaryContainer = onpc,
        tertiary = ok, onTertiary = onok, tertiaryContainer = okc, onTertiaryContainer = onokc,
        error = er, onError = oner, errorContainer = erc, onErrorContainer = onerc,
        background = bg, onBackground = on, surface = bg, onSurface = on,
        surfaceVariant = s4, onSurfaceVariant = onv, outline = ol, outlineVariant = olv,
        surfaceContainerLowest = bg, surfaceContainerLow = s1, surfaceContainer = s2,
        surfaceContainerHigh = s3, surfaceContainerHighest = s4,
    )
}

@Composable
fun TubeDriveTheme(content: @Composable () -> Unit) {
    val dark = isSystemInDarkTheme()
    val td = if (dark) DarkTd else LightTd
    CompositionLocalProvider(LocalTd provides td) {
        // Default M3 type scale is Roboto 28/36 · 22/28 · 16/24 · 14/20 · 12/16, matching the design.
        MaterialTheme(colorScheme = td.scheme(dark), content = content)
    }
}
