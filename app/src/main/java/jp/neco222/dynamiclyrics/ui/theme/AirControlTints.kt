package jp.neco222.dynamiclyrics.ui.theme

import android.content.res.ColorStateList
import androidx.appcompat.widget.SwitchCompat
import jp.neco222.dynamiclyrics.core.color.AirColorUtils
import jp.neco222.dynamiclyrics.ui.model.MainUiHost

internal fun SwitchCompat.applyAirThemeTint(host: MainUiHost) {
    // The state is conveyed by the Material thumb and accessibility, not a second text label.
    showText = false
    val states = arrayOf(
        intArrayOf(android.R.attr.state_checked),
        intArrayOf()
    )
    thumbTintList = ColorStateList(
        states,
        intArrayOf(host.colorCard, host.colorTextMuted)
    )
    trackTintList = ColorStateList(
        states,
        intArrayOf(
            host.colorAccentText,
            AirColorUtils.withAlpha(host.colorStroke, 235)
        )
    )
}
