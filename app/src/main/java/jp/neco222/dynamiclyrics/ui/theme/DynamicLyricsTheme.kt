package jp.neco222.dynamiclyrics.ui.theme

import android.graphics.Color
import jp.neco222.dynamiclyrics.core.model.ThemeAccent
import jp.neco222.dynamiclyrics.design.theme.ThemeAccentPalettes

internal object DynamicLyricsTheme {
    private val lightPalette = DynamicLyricsPalette(
        background = Color.rgb(245, 247, 251),
        surface = Color.rgb(233, 239, 247),
        surfaceLight = Color.rgb(240, 245, 251),
        card = Color.rgb(255, 255, 255),
        bubble = Color.argb(248, 248, 251, 255),
        stroke = Color.rgb(215, 224, 234),
        accent = Color.rgb(172, 216, 255),
        onAccent = Color.rgb(8, 46, 75),
        accentLight = Color.rgb(214, 233, 255),
        accentSoft = Color.rgb(186, 223, 227),
        accentPink = Color.rgb(255, 169, 190),
        accentMint = Color.rgb(163, 235, 215),
        successIcon = Color.rgb(18, 104, 90),
        danger = Color.rgb(179, 38, 30),
        textStrong = Color.rgb(23, 34, 53),
        text = Color.rgb(52, 65, 84),
        textMuted = Color.rgb(82, 98, 119)
    )

    private val darkPalette = DynamicLyricsPalette(
        background = Color.rgb(16, 20, 25),
        surface = Color.rgb(24, 30, 38),
        surfaceLight = Color.rgb(36, 44, 55),
        card = Color.rgb(27, 32, 40),
        bubble = Color.argb(248, 28, 36, 47),
        stroke = Color.rgb(60, 73, 88),
        accent = Color.rgb(160, 202, 255),
        onAccent = Color.rgb(6, 51, 81),
        accentLight = Color.rgb(198, 225, 255),
        accentSoft = Color.rgb(148, 202, 202),
        accentPink = Color.rgb(255, 152, 174),
        accentMint = Color.rgb(110, 220, 197),
        successIcon = Color.rgb(116, 218, 199),
        danger = Color.rgb(255, 180, 171),
        textStrong = Color.rgb(227, 233, 244),
        text = Color.rgb(195, 206, 220),
        textMuted = Color.rgb(167, 181, 201)
    )

    fun palette(isDark: Boolean, accent: ThemeAccent): DynamicLyricsPalette {
        val base = if (isDark) darkPalette else lightPalette
        val colors = ThemeAccentPalettes.resolve(accent, isDark)
        return base.copy(
            accent = colors.accent,
            onAccent = colors.onAccent,
            accentLight = colors.accentLight
        )
    }
}
