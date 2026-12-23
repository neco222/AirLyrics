package jp.neco222.dynamiclyrics.app.host

import jp.neco222.dynamiclyrics.R
import jp.neco222.dynamiclyrics.ui.model.RefreshState
import jp.neco222.dynamiclyrics.ui.model.MainUiHost

import android.view.View
import android.content.res.ColorStateList
import android.graphics.Typeface
import android.view.Gravity
import android.view.animation.OvershootInterpolator
import jp.neco222.dynamiclyrics.ui.components.playTinyPulse
import jp.neco222.dynamiclyrics.ui.navigation.Page
import android.view.ViewGroup
import android.view.animation.DecelerateInterpolator
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
import jp.neco222.dynamiclyrics.ui.components.AirTonalButtonTone
import jp.neco222.dynamiclyrics.ui.components.airTonalButtonStyle
import jp.neco222.dynamiclyrics.ui.components.styleAirTonalButton
import jp.neco222.dynamiclyrics.ui.components.enableSoftPressFeedback
import jp.neco222.dynamiclyrics.ui.theme.colorAccent
import jp.neco222.dynamiclyrics.design.tokens.AirUiTokens

internal fun MainUiHost.refreshMediaButtonImpl(): View {
    val activity = this
    lateinit var row: LinearLayout
    lateinit var labelView: TextView
    var progressView: ProgressBar? = null

    fun applyButtonState(animateDone: Boolean = false) {
        val buttonTextRes = when (mediaRefreshState) {
            RefreshState.IDLE -> R.string.ui_refresh_media_status
            RefreshState.REFRESHING -> R.string.ui_refreshing
            RefreshState.DONE -> R.string.ui_refreshed
        }
        val tone = when (mediaRefreshState) {
            RefreshState.IDLE -> AirTonalButtonTone.PRIMARY
            RefreshState.REFRESHING -> AirTonalButtonTone.DEFAULT
            RefreshState.DONE -> AirTonalButtonTone.SUCCESS
        }

        row.isEnabled = mediaRefreshState != RefreshState.REFRESHING
        styleAirTonalButton(row, tone)
        labelView.setText(buttonTextRes)
        labelView.setTextColor(airTonalButtonStyle(tone).textColor)

        if (mediaRefreshState == RefreshState.REFRESHING && progressView == null) {
            progressView = ProgressBar(activity).apply {
                isIndeterminate = true
                indeterminateTintList = ColorStateList.valueOf(colorAccent)
                layoutParams = LinearLayout.LayoutParams(dp(AirUiTokens.Layout.StatusIconSize), dp(AirUiTokens.Layout.StatusIconSize)).apply {
                    setMargins(0, 0, dp(AirUiTokens.Space.Xxl), 0)
                }
            }
            row.addView(progressView, 0)
        } else if (mediaRefreshState != RefreshState.REFRESHING && progressView != null) {
            row.removeView(progressView)
            progressView = null
        }

        if (animateDone && mediaRefreshState == RefreshState.DONE) {
            row.rotation = AirUiTokens.Layout.MediaDoneRotation
            row.animate()
                .rotation(0f)
                                .scaleX(AirUiTokens.Layout.MediaDoneScale)
                                .scaleY(AirUiTokens.Layout.MediaDoneScale)
                .setDuration(AirUiTokens.Motion.PressUpMs)
                .setInterpolator(OvershootInterpolator(AirUiTokens.Layout.MediaDoneOvershoot))
                .withEndAction {
                    row.animate()
                                        .scaleX(AirUiTokens.Motion.RestScale)
                                        .scaleY(AirUiTokens.Motion.RestScale)
                        .setDuration(AirUiTokens.Layout.MediaDoneSettleMs)
                        .setInterpolator(DecelerateInterpolator())
                        .start()
                }
                .start()
        }
    }

    row = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER
        minimumHeight = dp(AirUiTokens.Layout.IconTouchSize)
        setPadding(dp(AirUiTokens.Space.ButtonH), dp(AirUiTokens.Space.Xxl + AirUiTokens.Space.Xxs), dp(AirUiTokens.Space.ButtonH), dp(AirUiTokens.Space.Xxl + AirUiTokens.Space.Xxs))
        val params = LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.WRAP_CONTENT
        )
        params.setMargins(0, dp(AirUiTokens.Space.Xxl), 0, 0)
        layoutParams = params
        enableSoftPressFeedback(AirUiTokens.Motion.DefaultPressScale)
    }

    labelView = TextView(this).apply {
        gravity = Gravity.CENTER
        textSize = AirUiTokens.TextSize.Button
        typeface = Typeface.DEFAULT_BOLD
    }
    row.addView(labelView)

    applyButtonState()
    row.setOnClickListener {
        if (mediaRefreshState == RefreshState.REFRESHING) return@setOnClickListener
        playTinyPulse(row)
        startMediaRefreshFeedbackImpl { applyButtonState(animateDone = true) }
        applyButtonState()
    }
    return row
}

internal fun MainUiHost.startMediaRefreshFeedbackImpl(onStateChanged: () -> Unit) {
    mediaRefreshHandler.removeCallbacksAndMessages(null)
    uiActions.setMediaRefreshState(RefreshState.REFRESHING)
    onStateChanged()

    mediaRefreshHandler.postDelayed({
        uiActions.setMediaRefreshState(RefreshState.DONE)
        onStateChanged()
        mediaRefreshHandler.postDelayed({
            if (currentPage == Page.MEDIA) {
                refreshMediaContent()
            }
        }, AirUiTokens.Layout.MediaDoneRefreshMs)
    }, AirUiTokens.Layout.MediaRefreshingMs)
}
