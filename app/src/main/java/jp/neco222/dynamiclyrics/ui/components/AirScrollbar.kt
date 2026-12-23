package jp.neco222.dynamiclyrics.ui.components

import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.view.View
import androidx.core.graphics.ColorUtils
import jp.neco222.dynamiclyrics.ui.model.MainUiHost
import jp.neco222.dynamiclyrics.ui.theme.DynamicLyricsPalette
import jp.neco222.dynamiclyrics.ui.theme.bindAppearance
import jp.neco222.dynamiclyrics.ui.theme.colorTextStrong
import kotlin.math.roundToInt

internal fun View.applyAirScrollbar(host: MainUiHost) {
    val thumb = configureVerticalScrollbar() ?: return
    host.bindAppearance(this) { thumb.setColor(scrollbarColor(host.colorTextStrong)) }
}

internal fun View.applyAirScrollbar(palette: DynamicLyricsPalette) {
    configureVerticalScrollbar()?.setColor(scrollbarColor(palette.textStrong))
}

private fun scrollbarColor(ink: Int) = ColorUtils.setAlphaComponent(ink, 102)

private fun View.configureVerticalScrollbar(): GradientDrawable? {
    val width = (4 * resources.displayMetrics.density).roundToInt()
    isVerticalScrollBarEnabled = true
    scrollBarStyle = View.SCROLLBARS_INSIDE_OVERLAY
    scrollBarSize = width
    isScrollbarFadingEnabled = true
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return null

    verticalScrollbarTrackDrawable = null
    val thumb = GradientDrawable().apply {
        setSize(width, width)
        cornerRadius = width / 2f
    }
    verticalScrollbarThumbDrawable = thumb
    return thumb
}
