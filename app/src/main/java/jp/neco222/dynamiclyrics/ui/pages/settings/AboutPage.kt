package jp.neco222.dynamiclyrics.ui.pages.settings

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.ValueAnimator
import android.graphics.Rect
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.animation.DecelerateInterpolator
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import androidx.core.view.doOnPreDraw
import jp.neco222.dynamiclyrics.design.tokens.EntranceMotion
import jp.neco222.dynamiclyrics.R
import jp.neco222.dynamiclyrics.ui.model.MainUiHost
import jp.neco222.dynamiclyrics.ui.components.bigText
import jp.neco222.dynamiclyrics.ui.components.enableSoftPressFeedback
import jp.neco222.dynamiclyrics.ui.components.playTinyPulse
import jp.neco222.dynamiclyrics.ui.components.scroll
import jp.neco222.dynamiclyrics.ui.theme.colorAccentText
import jp.neco222.dynamiclyrics.ui.theme.colorAccentSoft
import jp.neco222.dynamiclyrics.ui.theme.colorSurfaceLight
import jp.neco222.dynamiclyrics.design.tokens.AirUiTokens



// Motion Prompt #002 · MIT License (c) 2026 Shohei Ohtaki · https://showheyohtaki.github.io/motion-prompt/#002
// Motion Prompt #005 · MIT License (c) 2026 Shohei Ohtaki · https://showheyohtaki.github.io/motion-prompt/#005
// Motion Prompt #049 · MIT License (c) 2026 Shohei Ohtaki · https://showheyohtaki.github.io/motion-prompt/#049
internal fun createAboutSettingsPage(activity: MainUiHost, animateChildren: Boolean): View = with(activity) {
    val container = jp.neco222.dynamiclyrics.ui.components.pageContainer(activity)
    val aboutHeader = aboutLogoHeader()
    container.addView(settingsBackHeader(getString(R.string.ui_about)))
    container.addView(aboutHeader)
    val page = scroll(activity, container, animateChildren = false)
    if (animateChildren) {
        revealAboutContent(page, aboutHeader.getChildAt(1), aboutHeader.getChildAt(2))
    }
    return page
}

private fun MainUiHost.revealAboutContent(page: View, title: View, details: View) {
    if (!ValueAnimator.areAnimatorsEnabled()) return
    val titleOffset = dp(8).toFloat()
    val contentOffset = dp(6).toFloat()
    title.clipBounds = Rect()
    title.translationY = titleOffset
    details.alpha = 0f
    details.translationY = contentOffset
    var titleAnimator: ValueAnimator? = null

    fun settle() {
        titleAnimator?.cancel()
        titleAnimator = null
        title.clipBounds = null
        title.translationY = 0f
        details.animate().cancel()
        details.animate().startDelay = 0L
        details.alpha = 1f
        details.translationY = 0f
    }

    page.addOnAttachStateChangeListener(
        object : View.OnAttachStateChangeListener {
            override fun onViewAttachedToWindow(v: View) = Unit
            override fun onViewDetachedFromWindow(v: View) = settle()
        },
    )
    page.doOnPreDraw {
        if ((!page.isAttachedToWindow) || (!ValueAnimator.areAnimatorsEnabled()) || (title.height == 0)) {
            settle()
            return@doOnPreDraw
        }
        titleAnimator = ValueAnimator.ofFloat(0f, 1f).apply {
            startDelay = 30L
            duration = 180L
            interpolator = EntranceMotion.ease
            addUpdateListener { animation ->
                val progress = animation.animatedValue as Float
                title.clipBounds = Rect(0, 0, title.width, (title.height * progress).toInt())
                title.translationY = titleOffset * (1f - progress)
            }
            addListener(object : AnimatorListenerAdapter() {
                override fun onAnimationEnd(animation: Animator) {
                    title.clipBounds = null
                    title.translationY = 0f
                    titleAnimator = null
                }
            })
            start()
        }
        details.animate()
            .alpha(1f)
            .translationY(0f)
            .setStartDelay(60L)
            .setDuration(165L)
            .setInterpolator(DecelerateInterpolator(1.2f))
            .withEndAction { details.animate().setStartDelay(0L) }
            .start()
    }
}

private fun MainUiHost.aboutLogoHeader(): LinearLayout {
    val activity = this
    return LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        gravity = Gravity.CENTER_HORIZONTAL
        val params = LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.WRAP_CONTENT
        )
        params.setMargins(0, 0, 0, dp(AboutTokens.HEADER_BOTTOM_MARGIN_DP))
        layoutParams = params
        setPadding(0, dp(AirUiTokens.Space.Xxs), 0, dp(AirUiTokens.Space.Lg))

        val easterEggOverlay = EasterEggOverlay(activity)

        addView(FrameLayout(activity).apply {
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            )
            minimumHeight = dp(AboutTokens.HEADER_MIN_HEIGHT_DP)

            addView(ImageView(activity).apply {
                setImageResource(R.mipmap.ic_launcher)
                contentDescription = getString(R.string.app_name)
                setOnClickListener { easterEggOverlay.onLogoClicked() }
                layoutParams = FrameLayout.LayoutParams(dp(AboutTokens.LOGO_SIZE_DP), dp(AboutTokens.LOGO_SIZE_DP), Gravity.CENTER)
            })

            addView(easterEggOverlay.apply {
                layoutParams = FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.MATCH_PARENT
                )
            })
        })

        addView(bigText(activity, "DynamicLyrics").apply {
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(0, dp(AirUiTokens.Space.Xl), 0, 0)
        })

        addView(LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            setPadding(0, dp(AirUiTokens.Space.Xxl), 0, 0)
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            )

            addView(aboutVersionEntry(), LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply {
                marginEnd = dp(AirUiTokens.Space.Xl)
            })

            addView(githubIconButton(activity))
        })
    }
}

private fun MainUiHost.githubIconButton(activity: MainUiHost): View {
    return FrameLayout(activity).apply {
        layoutParams = LinearLayout.LayoutParams(dp(AboutTokens.GITHUB_BUTTON_WIDTH_DP), dp(AboutTokens.GITHUB_BUTTON_HEIGHT_DP))
        background = GradientDrawable().apply {
            cornerRadius = dp(AirUiTokens.Radius.Pill).toFloat()
            setColor(colorSurfaceLight)
            setStroke(dp(AirUiTokens.Stroke.Hairline), colorAccentSoft)
        }
        isClickable = true
        isFocusable = true
        enableSoftPressFeedback(AirUiTokens.Motion.StrongPressScale)
        setOnClickListener {
            playTinyPulse(this)
            openUrl("https://github.com/neco222/DynamicLyrics")
        }

        addView(ImageView(activity).apply {
            setImageResource(R.drawable.ic_air_github)
            setColorFilter(colorAccentText)
            scaleType = ImageView.ScaleType.CENTER
            layoutParams = FrameLayout.LayoutParams(dp(AboutTokens.GITHUB_ICON_SIZE_DP), dp(AboutTokens.GITHUB_ICON_SIZE_DP), Gravity.CENTER)
            contentDescription = "GitHub"
        })
    }
}
