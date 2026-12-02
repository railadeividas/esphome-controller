package com.example.esphomecontroller

import androidx.compose.material3.ColorScheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.graphics.luminance
import androidx.compose.runtime.Composable
import androidx.compose.material3.NavigationRailItemDefaults
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.ButtonDefaults
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.BorderStroke

/*
 * Colour styles (Settings › Appearance › Colour style). Tokens come from the colour playground
 * (not kept in the repository): neutral surfaces, one accent ([AppPalette.primary]) for links,
 * power buttons, sliders and the navigation pill, a warm glow for lit entities, unknown states in the same muted colour as other values,
 * tonal settings icons and a separate sheet surface. Layout does not change between styles.
 *
 * Use MaterialTheme.colorScheme for standard roles (built from the palette by [colorScheme]) and [LocalAppColors]
 * for the app-specific ones below; do not hard-code colours in screens.
 */

/** One style's colours for one theme (light or dark). */
@Immutable
data class AppPalette(
    val dark: Boolean,
    /** Page background. */
    val background: Color,
    /** Header bar and status bar behind it. */
    val top: Color,
    /** Hairline under the header and above the bottom bar (beside the rail). */
    val topLine: Color,
    val card: Color,
    /** Card of an entity that is on. */
    val cardOn: Color,
    /** 1 dp card border. */
    val cardLine: Color,
    val onSurface: Color,
    val onSurfaceVariant: Color,
    val primary: Color,
    val onPrimary: Color,
    val primaryContainer: Color,
    val onPrimaryContainer: Color,
    /** Icon of an entity that is on, and its glow behind it. */
    val warm: Color,
    val glow: Color,
    /** Name of an entity that is not on. */
    val offName: Color,
    /** Idle power button: container and icon. */
    val powerOff: Color,
    val powerOffIcon: Color,
    val divider: Color,
    /** Navigation bar or rail background, label and unselected icon colours. */
    val navBackground: Color,
    val navLabel: Color,
    val navIcon: Color,
    /** Bottom sheet surface and the scrim behind it. */
    val sheet: Color,
    val scrim: Color,
    /** Online: connection dot and "Connected". */
    val online: Color,
    /** Settings category icon colours: dashboards, locations, appearance, chart, about. */
    val settingsIcons: List<Color>,
) {
    /** The same palette with a pure black page, header and navigation (OLED), keeping cards and sheets. */
    fun pureBlack() = copy(background = Color.Black, top = Color.Black, navBackground = Color.Black, topLine = cardLine)

    /** A tonal circle for [color] on a card: the glyph colour at 14 % (light) or 18 % (dark) over the card. */
    fun tonal(color: Color) = lerp(card, color, if (dark) 0.18f else 0.14f)

    /** Material colour roles for components that read MaterialTheme.colorScheme. */
    fun colorScheme(): ColorScheme {
        val outline = lerp(card, onSurfaceVariant, 0.55f)
        return if (dark) darkColorScheme(
            primary = primary, onPrimary = onPrimary, primaryContainer = primaryContainer, onPrimaryContainer = onPrimaryContainer,
            secondary = primary, onSecondary = onPrimary, secondaryContainer = primaryContainer, onSecondaryContainer = onPrimaryContainer,
            tertiary = warm, tertiaryContainer = glow, onTertiaryContainer = onSurface,
            background = background, onBackground = onSurface,
            surface = card, onSurface = onSurface, surfaceVariant = divider, onSurfaceVariant = onSurfaceVariant,
            surfaceContainerLowest = card, surfaceContainerLow = card, surfaceContainer = card,
            surfaceContainerHigh = sheet, surfaceContainerHighest = powerOff,
            surfaceTint = Color.Transparent, outline = outline, outlineVariant = cardLine, scrim = scrim,
        ) else lightColorScheme(
            primary = primary, onPrimary = onPrimary, primaryContainer = primaryContainer, onPrimaryContainer = onPrimaryContainer,
            secondary = primary, onSecondary = onPrimary, secondaryContainer = primaryContainer, onSecondaryContainer = onPrimaryContainer,
            tertiary = warm, tertiaryContainer = glow, onTertiaryContainer = onSurface,
            background = background, onBackground = onSurface,
            surface = card, onSurface = onSurface, surfaceVariant = divider, onSurfaceVariant = onSurfaceVariant,
            surfaceContainerLowest = card, surfaceContainerLow = card, surfaceContainer = card,
            surfaceContainerHigh = sheet, surfaceContainerHighest = powerOff,
            surfaceTint = Color.Transparent, outline = outline, outlineVariant = cardLine, scrim = scrim,
        )
    }
}

/** The colour styles offered in Settings; [key] is what is saved. */
enum class AppStyle(val key: String, val label: String, val light: AppPalette, val dark: AppPalette) {
    AMBER(
        "amber", "Graphite & Amber",
        tokens(false, bg = 0xf6f5f2, top = 0xf6f5f2, topLine = 0xe6e3dc, card = 0xffffff, cardOn = 0xfff8ec, cardLine = 0xebe8e1, on = 0x1c1b19, onv = 0x62605b,
            pri = 0xa85f00, onPri = 0xffffff, pcon = 0xffe1b3, onPcon = 0x3a2400, warm = 0xe88f00, glow = 0xffe7bf, offName = 0x3a3935,
            pwOff = 0xf0eee9, pwOffIcon = 0xa9a59c, div = 0xeeebe5, navBg = 0xffffff, navLabel = 0x62605b, navIcon = 0x3e3c38, sheet = 0xffffff,
            scrim = Color(0x1c, 0x1b, 0x19).copy(alpha = 0.38f), ok = 0x1f8a5b, icons = listOf(0x2f6fdb, 0x1f8a5b, 0x7a54d6, 0xc7650f, 0x6b6863)),
        tokens(true, bg = 0x0f1012, top = 0x0f1012, topLine = 0x1f2125, card = 0x191a1d, cardOn = 0x221d15, cardLine = 0x25272b, on = 0xeeece8, onv = 0xa4a19b,
            pri = 0xffb547, onPri = 0x2b1a00, pcon = 0x3d2c10, onPcon = 0xffdca6, warm = 0xffc24d, glow = 0x3a2b10, offName = 0xd6d3cd,
            pwOff = 0x24262a, pwOffIcon = 0x5f5e5a, div = 0x25272b, navBg = 0x151619, navLabel = 0xa4a19b, navIcon = 0xd6d3cd, sheet = 0x1c1d21,
            scrim = Color.Black.copy(alpha = 0.62f), ok = 0x5fd3a0, icons = listOf(0x7fb0ff, 0x5fd3a0, 0xb9a0ff, 0xffa96b, 0xa4a19b)),
    ),
    AURORA(
        "aurora", "Aurora Teal",
        tokens(false, bg = 0xf1f6f5, top = 0xf1f6f5, topLine = 0xdde7e5, card = 0xffffff, cardOn = 0xf0fbf8, cardLine = 0xe2ebe9, on = 0x132120, onv = 0x53676a,
            pri = 0x00796b, onPri = 0xffffff, pcon = 0xc4efe5, onPcon = 0x00201b, warm = 0xf2a300, glow = 0xffefc4, offName = 0x2c3b39,
            pwOff = 0xeaf0ef, pwOffIcon = 0x9fb0ad, div = 0xe7eeec, navBg = 0xffffff, navLabel = 0x53676a, navIcon = 0x2c3b39, sheet = 0xffffff,
            scrim = Color(0x13, 0x21, 0x20).copy(alpha = 0.38f), ok = 0x0e8a5f, icons = listOf(0x2f6fdb, 0x0e8a5f, 0x7a54d6, 0xc7650f, 0x5f6e6c)),
        tokens(true, bg = 0x0b1213, top = 0x0b1213, topLine = 0x1b2729, card = 0x121c1e, cardOn = 0x14231f, cardLine = 0x1f2c2f, on = 0xe2eeec, onv = 0x91a5a2,
            pri = 0x5ee0c4, onPri = 0x003830, pcon = 0x0f3f37, onPcon = 0xa6f5e3, warm = 0xffc24d, glow = 0x3a2e10, offName = 0xcfdcda,
            pwOff = 0x1a2628, pwOffIcon = 0x4e5f5d, div = 0x1f2c2f, navBg = 0x0f181a, navLabel = 0x91a5a2, navIcon = 0xcfdcda, sheet = 0x14201f,
            scrim = Color.Black.copy(alpha = 0.62f), ok = 0x7ae0a8, icons = listOf(0x7fb0ff, 0x5fd3a0, 0xb9a0ff, 0xffa96b, 0x91a5a2)),
    ),
    INDIGO(
        "indigo", "Midnight Indigo",
        tokens(false, bg = 0xf4f5fa, top = 0xf4f5fa, topLine = 0xe1e3ee, card = 0xffffff, cardOn = 0xf5f5ff, cardLine = 0xe4e6f0, on = 0x171826, onv = 0x5b5e73,
            pri = 0x4f46e5, onPri = 0xffffff, pcon = 0xe0e2ff, onPcon = 0x16125a, warm = 0xf2a300, glow = 0xffefc4, offName = 0x2d2f40,
            pwOff = 0xeceef5, pwOffIcon = 0xa3a6ba, div = 0xeceef5, navBg = 0xffffff, navLabel = 0x5b5e73, navIcon = 0x2d2f40, sheet = 0xffffff,
            scrim = Color(0x17, 0x18, 0x26).copy(alpha = 0.38f), ok = 0x1f8a5b, icons = listOf(0x2f6fdb, 0x1f8a5b, 0x7a54d6, 0xc7650f, 0x666a80)),
        tokens(true, bg = 0x0d0e14, top = 0x0d0e14, topLine = 0x1d2030, card = 0x161824, cardOn = 0x1b1c33, cardLine = 0x232639, on = 0xe7e8f0, onv = 0x9a9db2,
            pri = 0xa5b4fc, onPri = 0x1e1b4b, pcon = 0x2e3366, onPcon = 0xdde2ff, warm = 0xffc24d, glow = 0x3a2e10, offName = 0xd3d5e2,
            pwOff = 0x1f2232, pwOffIcon = 0x545871, div = 0x232639, navBg = 0x12131d, navLabel = 0x9a9db2, navIcon = 0xd3d5e2, sheet = 0x191b28,
            scrim = Color.Black.copy(alpha = 0.62f), ok = 0x5fd3a0, icons = listOf(0x7fb0ff, 0x5fd3a0, 0xb9a0ff, 0xffa96b, 0x9a9db2)),
    ),
    OCEAN(
        "ocean", "Ocean Blue",
        tokens(false, bg = 0xf3f6fa, top = 0xf3f6fa, topLine = 0xdfe5ee, card = 0xffffff, cardOn = 0xf1f6ff, cardLine = 0xe2e8f1, on = 0x121a26, onv = 0x56637a,
            pri = 0x1a65d6, onPri = 0xffffff, pcon = 0xd8e6ff, onPcon = 0x001a42, warm = 0xf2a300, glow = 0xffefc4, offName = 0x2a3444,
            pwOff = 0xeaeff6, pwOffIcon = 0x9eaabd, div = 0xe7ecf3, navBg = 0xffffff, navLabel = 0x56637a, navIcon = 0x2a3444, sheet = 0xffffff,
            scrim = Color(0x10, 0x18, 0x26).copy(alpha = 0.38f), ok = 0x1f8a5b, icons = listOf(0x1a65d6, 0x1f8a5b, 0x7a54d6, 0xc7650f, 0x66708a)),
        tokens(true, bg = 0x0b0f15, top = 0x0b0f15, topLine = 0x1b2330, card = 0x121822, cardOn = 0x14213a, cardLine = 0x1f2836, on = 0xe5ebf4, onv = 0x93a0b5,
            pri = 0x8ab8ff, onPri = 0x00285c, pcon = 0x173a6e, onPcon = 0xd8e6ff, warm = 0xffc24d, glow = 0x3a2e10, offName = 0xd0d8e4,
            pwOff = 0x1b2330, pwOffIcon = 0x4f5b6e, div = 0x1f2836, navBg = 0x10151d, navLabel = 0x93a0b5, navIcon = 0xd0d8e4, sheet = 0x161c26,
            scrim = Color.Black.copy(alpha = 0.62f), ok = 0x5fd3a0, icons = listOf(0x8ab8ff, 0x5fd3a0, 0xb9a0ff, 0xffa96b, 0x93a0b5)),
    ),
    CORAL(
        "coral", "Rose Coral",
        tokens(false, bg = 0xfaf4f3, top = 0xfaf4f3, topLine = 0xece0de, card = 0xffffff, cardOn = 0xfff2ef, cardLine = 0xefe4e2, on = 0x231918, onv = 0x6b5755,
            pri = 0xc4384a, onPri = 0xffffff, pcon = 0xffdadc, onPcon = 0x40000f, warm = 0xf2a300, glow = 0xffefc4, offName = 0x3d2e2d,
            pwOff = 0xf3ebea, pwOffIcon = 0xb5a3a1, div = 0xf1e8e6, navBg = 0xffffff, navLabel = 0x6b5755, navIcon = 0x3d2e2d, sheet = 0xffffff,
            scrim = Color(0x26, 0x16, 0x16).copy(alpha = 0.38f), ok = 0x1f8a5b, icons = listOf(0x2f6fdb, 0x1f8a5b, 0x7a54d6, 0xc7650f, 0x7a6866)),
        tokens(true, bg = 0x120e0e, top = 0x120e0e, topLine = 0x2a2121, card = 0x1c1616, cardOn = 0x2c1a1c, cardLine = 0x2d2424, on = 0xf2e8e7, onv = 0xb09d9b,
            pri = 0xff8c95, onPri = 0x5e0f1c, pcon = 0x5b2229, onPcon = 0xffdadc, warm = 0xffc24d, glow = 0x3a2e10, offName = 0xe3d6d4,
            pwOff = 0x2a2121, pwOffIcon = 0x66595a, div = 0x2d2424, navBg = 0x171212, navLabel = 0xb09d9b, navIcon = 0xe3d6d4, sheet = 0x211a1a,
            scrim = Color.Black.copy(alpha = 0.62f), ok = 0x5fd3a0, icons = listOf(0x7fb0ff, 0x5fd3a0, 0xb9a0ff, 0xffa96b, 0xb09d9b)),
    ),
    SAGE(
        "sage", "Sage Green",
        tokens(false, bg = 0xf4f5f0, top = 0xf4f5f0, topLine = 0xe0e3d9, card = 0xffffff, cardOn = 0xf3f8ea, cardLine = 0xe5e8de, on = 0x1a1d16, onv = 0x5c6354,
            pri = 0x4f7a1f, onPri = 0xffffff, pcon = 0xd6edb8, onPcon = 0x122000, warm = 0xf2a300, glow = 0xffefc4, offName = 0x33382c,
            pwOff = 0xedefe7, pwOffIcon = 0xa3a999, div = 0xeaece4, navBg = 0xffffff, navLabel = 0x5c6354, navIcon = 0x33382c, sheet = 0xffffff,
            scrim = Color(0x18, 0x1c, 0x14).copy(alpha = 0.38f), ok = 0x2f7d4a, icons = listOf(0x2f6fdb, 0x2f7d4a, 0x7a54d6, 0xc7650f, 0x6a7062)),
        tokens(true, bg = 0x0e100c, top = 0x0e100c, topLine = 0x22271d, card = 0x171a14, cardOn = 0x1e2a14, cardLine = 0x262b21, on = 0xe8ece2, onv = 0xa0a896,
            pri = 0xb2d985, onPri = 0x1f3700, pcon = 0x36521a, onPcon = 0xd6edb8, warm = 0xffc24d, glow = 0x3a2e10, offName = 0xd6dbcd,
            pwOff = 0x22271d, pwOffIcon = 0x575e4e, div = 0x262b21, navBg = 0x131610, navLabel = 0xa0a896, navIcon = 0xd6dbcd, sheet = 0x1a1e17,
            scrim = Color.Black.copy(alpha = 0.62f), ok = 0x7ad69a, icons = listOf(0x7fb0ff, 0x7ad69a, 0xb9a0ff, 0xffa96b, 0xa0a896)),
    ),
    MONO(
        "mono", "Monochrome",
        tokens(false, bg = 0xf5f5f5, top = 0xf5f5f5, topLine = 0xe3e3e3, card = 0xffffff, cardOn = 0xfafafa, cardLine = 0xe6e6e6, on = 0x141414, onv = 0x5f5f5f,
            pri = 0x1a1a1a, onPri = 0xffffff, pcon = 0xe4e4e4, onPcon = 0x141414, warm = 0xf2a300, glow = 0xffefc4, offName = 0x333333,
            pwOff = 0xefefef, pwOffIcon = 0xababab, div = 0xececec, navBg = 0xffffff, navLabel = 0x5f5f5f, navIcon = 0x333333, sheet = 0xffffff,
            scrim = Color.Black.copy(alpha = 0.36f), ok = 0x1f8a5b, icons = listOf(0x3a3a3a, 0x3a3a3a, 0x3a3a3a, 0x3a3a3a, 0x3a3a3a)),
        tokens(true, bg = 0x0e0e0e, top = 0x0e0e0e, topLine = 0x222222, card = 0x171717, cardOn = 0x1f1d19, cardLine = 0x262626, on = 0xededed, onv = 0xa0a0a0,
            pri = 0xf0f0f0, onPri = 0x141414, pcon = 0x333333, onPcon = 0xf0f0f0, warm = 0xffc24d, glow = 0x3a2e10, offName = 0xd6d6d6,
            pwOff = 0x242424, pwOffIcon = 0x5c5c5c, div = 0x262626, navBg = 0x131313, navLabel = 0xa0a0a0, navIcon = 0xd6d6d6, sheet = 0x1b1b1b,
            scrim = Color.Black.copy(alpha = 0.65f), ok = 0x5fd3a0, icons = listOf(0xd0d0d0, 0xd0d0d0, 0xd0d0d0, 0xd0d0d0, 0xd0d0d0)),
    ),
    PLUM(
        "plum", "Plum Violet",
        tokens(false, bg = 0xf7f4f8, top = 0xf7f4f8, topLine = 0xe7e1ea, card = 0xffffff, cardOn = 0xfaf2fc, cardLine = 0xebe5ee, on = 0x1e1820, onv = 0x62586a,
            pri = 0x8a2fa8, onPri = 0xffffff, pcon = 0xf6d9ff, onPcon = 0x330044, warm = 0xf2a300, glow = 0xffefc4, offName = 0x382f3c,
            pwOff = 0xf0ebf2, pwOffIcon = 0xaea3b4, div = 0xefeaf1, navBg = 0xffffff, navLabel = 0x62586a, navIcon = 0x382f3c, sheet = 0xffffff,
            scrim = Color(0x1e, 0x12, 0x22).copy(alpha = 0.38f), ok = 0x1f8a5b, icons = listOf(0x2f6fdb, 0x1f8a5b, 0x8a2fa8, 0xc7650f, 0x6f6676)),
        tokens(true, bg = 0x110d13, top = 0x110d13, topLine = 0x261f2a, card = 0x19141c, cardOn = 0x2a1832, cardLine = 0x2b2430, on = 0xefe7f2, onv = 0xab9eb2,
            pri = 0xe3a3ff, onPri = 0x4d0866, pcon = 0x5a2a6e, onPcon = 0xf6d9ff, warm = 0xffc24d, glow = 0x3a2e10, offName = 0xded3e3,
            pwOff = 0x261f2a, pwOffIcon = 0x625869, div = 0x2b2430, navBg = 0x151018, navLabel = 0xab9eb2, navIcon = 0xded3e3, sheet = 0x1e1821,
            scrim = Color.Black.copy(alpha = 0.62f), ok = 0x5fd3a0, icons = listOf(0x7fb0ff, 0x5fd3a0, 0xe3a3ff, 0xffa96b, 0xab9eb2)),
    ),
    VOLT(
        "volt", "Volt Lime",
        tokens(false, bg = 0xf4f5ef, top = 0xf4f5ef, topLine = 0xe0e2d6, card = 0xffffff, cardOn = 0xf6faea, cardLine = 0xe4e6db, on = 0x171a10, onv = 0x5a604c,
            pri = 0x4a6b00, onPri = 0xffffff, pcon = 0xd9f58a, onPcon = 0x141f00, warm = 0xf2a300, glow = 0xffefc4, offName = 0x30352a,
            pwOff = 0xedeee6, pwOffIcon = 0xa4a894, div = 0xeaebe2, navBg = 0xffffff, navLabel = 0x5a604c, navIcon = 0x30352a, sheet = 0xffffff,
            scrim = Color(0x14, 0x16, 0x0e).copy(alpha = 0.38f), ok = 0x1f8a5b, icons = listOf(0x2f6fdb, 0x1f8a5b, 0x7a54d6, 0xc7650f, 0x676c5c)),
        tokens(true, bg = 0x0c0d0a, top = 0x0c0d0a, topLine = 0x1f221a, card = 0x151712, cardOn = 0x1e2512, cardLine = 0x24271e, on = 0xeef0e6, onv = 0xa2a693,
            pri = 0xc8f53c, onPri = 0x1f2b00, pcon = 0x3b4f0a, onPcon = 0xdcfa8c, warm = 0xffc24d, glow = 0x3a2e10, offName = 0xd8dbcd,
            pwOff = 0x21241b, pwOffIcon = 0x585c4d, div = 0x24271e, navBg = 0x11130e, navLabel = 0xa2a693, navIcon = 0xd8dbcd, sheet = 0x191b15,
            scrim = Color.Black.copy(alpha = 0.65f), ok = 0x5fd3a0, icons = listOf(0x7fb0ff, 0x5fd3a0, 0xb9a0ff, 0xffa96b, 0xa2a693)),
    );

    /** This style's palette for the [dark] or light theme, with [pureBlack] applied in the dark theme. */
    fun palette(dark: Boolean, pureBlack: Boolean): AppPalette = if (!dark) light else if (pureBlack) this.dark.pureBlack() else this.dark

    companion object {
        val DEFAULT = AMBER
        fun of(key: String?): AppStyle = entries.firstOrNull { it.key == key } ?: DEFAULT
    }
}

private fun rgb(value: Int) = Color(0xFF000000 or value.toLong())

private fun tokens(
    dark: Boolean, bg: Int, top: Int, topLine: Int, card: Int, cardOn: Int, cardLine: Int, on: Int, onv: Int,
    pri: Int, onPri: Int, pcon: Int, onPcon: Int, warm: Int, glow: Int, offName: Int,
    pwOff: Int, pwOffIcon: Int, div: Int, navBg: Int, navLabel: Int, navIcon: Int, sheet: Int, scrim: Color, ok: Int, icons: List<Int>,
) = AppPalette(
    dark = dark, background = rgb(bg), top = rgb(top), topLine = rgb(topLine), card = rgb(card), cardOn = rgb(cardOn), cardLine = rgb(cardLine),
    onSurface = rgb(on), onSurfaceVariant = rgb(onv), primary = rgb(pri), onPrimary = rgb(onPri), primaryContainer = rgb(pcon), onPrimaryContainer = rgb(onPcon),
    warm = rgb(warm), glow = rgb(glow), offName = rgb(offName), powerOff = rgb(pwOff), powerOffIcon = rgb(pwOffIcon), divider = rgb(div),
    navBackground = rgb(navBg), navLabel = rgb(navLabel), navIcon = rgb(navIcon), sheet = rgb(sheet), scrim = scrim, online = rgb(ok),
    settingsIcons = icons.map(::rgb),
)

/** The current [AppPalette], provided by AppScreen. */
val LocalAppColors = staticCompositionLocalOf { AppStyle.DEFAULT.palette(dark = true, pureBlack = false) }

/*
 * Component styles. Screens use these instead of configuring Material components' colours inline
 * (docs/DESIGN_RULES.md); WindowInsetsRulesTest-style checks in ColourRulesTest keep raw colours and inline
 * component colours inside this file.
 */

/** The card look used across the app: the palette's card colour, 16 dp corners, flat with a 1 dp border. */
val AppCardShape = RoundedCornerShape(16.dp)
@Composable fun appCardColors(container: Color = LocalAppColors.current.card) = CardDefaults.cardColors(containerColor = container)
@Composable fun appCardElevation() = CardDefaults.cardElevation(defaultElevation = 0.dp)
@Composable fun appCardBorder() = BorderStroke(1.dp, LocalAppColors.current.cardLine)

/** Bottom navigation bar items: selected pill in the primary container, unselected in the navigation colours. */
@Composable fun appNavBarItemColors() = LocalAppColors.current.let { c ->
    NavigationBarItemDefaults.colors(
        selectedIconColor = c.onPrimaryContainer, selectedTextColor = c.onSurface, indicatorColor = c.primaryContainer,
        unselectedIconColor = c.navIcon, unselectedTextColor = c.navLabel,
    )
}

/** Navigation rail items (landscape), styled like the bottom bar. */
@Composable fun appNavRailItemColors() = LocalAppColors.current.let { c ->
    NavigationRailItemDefaults.colors(
        selectedIconColor = c.onPrimaryContainer, selectedTextColor = c.onSurface, indicatorColor = c.primaryContainer,
        unselectedIconColor = c.navIcon, unselectedTextColor = c.navLabel,
    )
}

/**
 * Fixed colours for controls that show physical light rather than the app's style: the colour plane, kelvin strip
 * and brightness bar of light controls, and the section title colour picker. They read the same in every style.
 */
object PhysicalColors {
    /** Thumb fill and ring, the colour plane's white overlay, and text and icons on the brightness bar. */
    val White = Color.White
    /** Dark end of the brightness bar (light off). */
    val Dim = Color(0xFF1B1B1F)
    /** Label pill on top of a colour surface, and the ring of slider thumbs on colour tracks. */
    val Shade = Color.Black.copy(alpha = 0.45f)
    val ThumbRing = Color(0xFF333333)

    /** Black or white, whichever reads better on [background] (e.g. a check mark on a colour swatch). */
    fun contentOn(background: Color) = if (background.luminance() > 0.45f) Color.Black else Color.White
}

/**
 * Log level colours as ESPHome shows them (firmware ANSI colours and its web server UI): error red (bold), warning
 * yellow, info green, config magenta, verbose grey. Debug lines use the normal text colour (white in dark, black in
 * light; user decision), and the app's state update lines keep ESPHome's debug cyan ([state]). Fixed across colour
 * styles, like ESPHome; the light theme uses darker shades of the same hues so they stay readable on white.
 */
object EspHomeLogColors {
    private val dark = listOf(0xFFFF0000, 0xFFFFFF00, 0xFF32CD32, 0xFFFF00FF, 0xFF00AAAA, 0xFF888888)
    private val light = listOf(0xFFCC0000, 0xFF9A7D00, 0xFF1A8F1A, 0xFFA000A0, 0xFF008B8B, 0xFF6E6E6E)

    /** Colour of [level] (null: a line without an ESPHome prefix, shown in the normal text colour). */
    fun of(level: com.example.esphomecontroller.api.LogLevel?, palette: AppPalette): Color {
        val i = when (level) {
            null -> return palette.onSurface
            com.example.esphomecontroller.api.LogLevel.ERROR -> 0
            com.example.esphomecontroller.api.LogLevel.WARN -> 1
            com.example.esphomecontroller.api.LogLevel.INFO -> 2
            com.example.esphomecontroller.api.LogLevel.CONFIG -> 3
            com.example.esphomecontroller.api.LogLevel.DEBUG -> return palette.onSurface
            com.example.esphomecontroller.api.LogLevel.VERBOSE, com.example.esphomecontroller.api.LogLevel.VERY_VERBOSE -> 5
        }
        return Color((if (palette.dark) dark else light)[i])
    }

    /** State update lines (made by the app from state messages): ESPHome's debug cyan. */
    fun state(palette: AppPalette) = Color((if (palette.dark) dark else light)[4])
}

/** Log filter chips: shown levels in their log colour on a soft tint of it, hidden ones dimmed grey. */
@Composable fun logChipColors(levelColour: Color) = LocalAppColors.current.let { c ->
    FilterChipDefaults.filterChipColors(
        containerColor = Color.Transparent, labelColor = c.onSurfaceVariant.copy(alpha = 0.6f), iconColor = c.onSurfaceVariant.copy(alpha = 0.6f),
        selectedContainerColor = lerp(c.card, levelColour, if (c.dark) 0.16f else 0.12f), selectedLabelColor = levelColour, selectedLeadingIconColor = levelColour,
    )
}

@Composable fun logChipBorder(shown: Boolean, levelColour: Color) = LocalAppColors.current.let { c ->
    BorderStroke(1.dp, if (shown) levelColour.copy(alpha = 0.5f) else c.cardLine)
}

/**
 * Test connection button: a plain outlined button until tested, then the result word in its status colour
 * ([AppPalette.online] or error) on a soft tint of it; [status] is null before a result.
 */
@Composable fun testButtonColors(status: Color?) = LocalAppColors.current.let { c ->
    if (status == null) ButtonDefaults.outlinedButtonColors()
    else ButtonDefaults.outlinedButtonColors(containerColor = lerp(c.card, status, if (c.dark) 0.16f else 0.12f), contentColor = status)
}

@Composable fun testButtonBorder(status: Color?, enabled: Boolean) =
    if (status == null) ButtonDefaults.outlinedButtonBorder(enabled) else BorderStroke(1.dp, lerp(LocalAppColors.current.card, status, 0.5f))
