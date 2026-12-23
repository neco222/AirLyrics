package jp.neco222.dynamiclyrics.ui.pages.media

import android.view.View
import com.google.android.material.materialswitch.MaterialSwitch
import jp.neco222.dynamiclyrics.R
import jp.neco222.dynamiclyrics.design.tokens.AirUiTokens
import jp.neco222.dynamiclyrics.ui.components.card
import jp.neco222.dynamiclyrics.ui.components.smallHint
import jp.neco222.dynamiclyrics.ui.model.MainUiHost
import jp.neco222.dynamiclyrics.ui.theme.applyAirThemeTint
import jp.neco222.dynamiclyrics.ui.theme.bindAppearance
import jp.neco222.dynamiclyrics.ui.theme.colorTextStrong

internal fun mediaAutoSelectionCard(host: MainUiHost): View = with(host) {
    fun hint(enabled: Boolean) = getString(
        if (enabled) R.string.ui_media_detection_enabled_hint
        else R.string.ui_media_detection_disabled_hint
    )
    val enabled = isMediaDetectionEnabled()
    val description = smallHint(host, hint(enabled))
    card(host) {
        setTag(R.id.interaction_anchor, "media.detection")
        addView(MaterialSwitch(host).apply {
            setText(R.string.ui_media_auto_selection)
            textSize = AirUiTokens.TextSize.Body
            minimumHeight = dp(AirUiTokens.Layout.IconTouchSize)
            switchPadding = dp(AirUiTokens.Space.Xl)
            bindAppearance(this) {
                it.setTextColor(colorTextStrong)
                it.applyAirThemeTint(host)
            }
            isChecked = enabled
            setOnCheckedChangeListener { _, checked ->
                description.text = hint(checked)
                host.setMediaDetectionEnabled(checked)
            }
        })
        addView(description)
    }
}
