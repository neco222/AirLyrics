package jp.neco222.dynamiclyrics.ui.theme

import androidx.annotation.ColorInt
import jp.neco222.dynamiclyrics.core.color.AirColorUtils
import jp.neco222.dynamiclyrics.ui.model.MainUiHost

private const val ON_ACCENT_ICON_ALPHA = 204

internal val MainUiHost.dynamicLyricsPalette: DynamicLyricsPalette
    get() = appearance.frame.palette

internal val MainUiHost.colorBackground: Int
    get() = dynamicLyricsPalette.background
internal val MainUiHost.colorSurface: Int
    get() = dynamicLyricsPalette.surface
internal val MainUiHost.colorSurfaceLight: Int
    get() = dynamicLyricsPalette.surfaceLight
internal val MainUiHost.colorCard: Int
    get() = dynamicLyricsPalette.card
internal val MainUiHost.colorBubble: Int
    get() = dynamicLyricsPalette.bubble
internal val MainUiHost.colorStroke: Int
    get() = dynamicLyricsPalette.stroke
internal val MainUiHost.colorAccent: Int
    get() = dynamicLyricsPalette.accent
internal val MainUiHost.colorAccentText: Int
    get() = appearance.frame.accentText
internal val MainUiHost.colorOnAccent: Int
    get() = dynamicLyricsPalette.onAccent
internal val MainUiHost.colorIconOnAccent: Int
    get() = iconColorOnAccent(colorOnAccent)
internal val MainUiHost.colorAccentLight: Int
    get() = dynamicLyricsPalette.accentLight
internal val MainUiHost.colorAccentSoft: Int
    get() = dynamicLyricsPalette.accentSoft
internal val MainUiHost.colorAccentMint: Int
    get() = dynamicLyricsPalette.accentMint
internal val MainUiHost.colorSuccessIcon: Int
    get() = dynamicLyricsPalette.successIcon
internal val MainUiHost.colorDanger: Int
    get() = dynamicLyricsPalette.danger
internal val MainUiHost.colorTextStrong: Int
    get() = dynamicLyricsPalette.textStrong
internal val MainUiHost.colorText: Int
    get() = dynamicLyricsPalette.text
internal val MainUiHost.colorTextMuted: Int
    get() = dynamicLyricsPalette.textMuted

@ColorInt
internal fun iconColorOnAccent(@ColorInt colorOnAccent: Int): Int {
    return AirColorUtils.withAlpha(colorOnAccent, ON_ACCENT_ICON_ALPHA)
}
