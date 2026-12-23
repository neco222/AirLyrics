package jp.neco222.dynamiclyrics.app.host

import jp.neco222.dynamiclyrics.ui.components.AirTonalButtonTone
import jp.neco222.dynamiclyrics.ui.components.airTonalButtonStyle
import jp.neco222.dynamiclyrics.ui.components.styleAirTonalButton
import jp.neco222.dynamiclyrics.R
import android.content.Context
import android.graphics.Canvas
import android.graphics.Typeface
import android.view.Gravity
import android.widget.TextView
import androidx.appcompat.widget.AppCompatTextView
import androidx.core.graphics.withScale
import jp.neco222.dynamiclyrics.ui.components.enableSoftPressFeedback
import jp.neco222.dynamiclyrics.ui.components.playTinyPulse
import jp.neco222.dynamiclyrics.ui.components.setAirStartIcon
import jp.neco222.dynamiclyrics.ui.model.MainUiHost
import jp.neco222.dynamiclyrics.ui.model.OptionItem
import jp.neco222.dynamiclyrics.design.tokens.AirUiTokens

internal fun MainUiHost.optionButtonImpl(item: OptionItem): TextView {
    val button = if (item.mirrorContent) MirroredOptionButton(this) else TextView(this)
    return button.apply {
        gravity = Gravity.CENTER
        textSize = AirUiTokens.TextSize.Body
        typeface = Typeface.DEFAULT_BOLD
        setPadding(dp(AirUiTokens.Space.Xxl + AirUiTokens.Space.Xxs), dp(AirUiTokens.Space.ControlV), dp(AirUiTokens.Space.Xxl + AirUiTokens.Space.Xxs), dp(AirUiTokens.Space.ControlV))
        applyOptionButtonState(this, item.title, item.selected)
        // Option chips are touch targets, not keyboard targets. Taking focus makes Android run a
        // focus search (and requestChildRectangleOnScreen) on every tap, which scrolls whichever
        // scroll container is behind the panel.
        isFocusable = false
        isFocusableInTouchMode = false
        enableSoftPressFeedback(AirUiTokens.Motion.OptionPressScale)
        setOnClickListener {
            item.action()
            playTinyPulse(this)
        }
    }
}

internal fun MainUiHost.applyOptionButtonStateImpl(button: TextView, title: String, selected: Boolean) {
    button.text = title
    val tone = if (selected) AirTonalButtonTone.SELECTED else AirTonalButtonTone.DEFAULT
    val style = airTonalButtonStyle(tone)
    button.setAirStartIcon(
        host = this,
        iconRes = R.drawable.ic_air_check.takeIf { selected },
        tint = style.textColor
    )
    styleAirTonalButton(button, tone)
}

private class MirroredOptionButton(context: Context) : AppCompatTextView(context) {
    override fun onDraw(canvas: Canvas) {
        // Press feedback owns the view scale. Reflect the label and checkmark while drawing.
        canvas.withScale(x = -1f, y = 1f, pivotX = width / 2f) {
            super.onDraw(canvas)
        }
    }
}
