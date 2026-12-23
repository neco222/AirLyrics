package jp.neco222.dynamiclyrics.app.host

import android.content.res.ColorStateList
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import jp.neco222.dynamiclyrics.R
import jp.neco222.dynamiclyrics.app.platform.AppNavigator
import jp.neco222.dynamiclyrics.design.tokens.AirUiTokens
import jp.neco222.dynamiclyrics.ui.components.adaptiveHeader
import jp.neco222.dynamiclyrics.ui.components.airIconView
import jp.neco222.dynamiclyrics.ui.components.bigText
import jp.neco222.dynamiclyrics.ui.components.card
import jp.neco222.dynamiclyrics.ui.components.enableSoftPressFeedback
import jp.neco222.dynamiclyrics.ui.components.normalText
import jp.neco222.dynamiclyrics.ui.components.smallHint
import jp.neco222.dynamiclyrics.ui.model.MainUiHost
import jp.neco222.dynamiclyrics.ui.navigation.SettingsSubPage
import jp.neco222.dynamiclyrics.ui.navigation.parentPage
import jp.neco222.dynamiclyrics.ui.pages.settings.appearanceControlBackground
import jp.neco222.dynamiclyrics.ui.pages.settings.createSettingsAppearanceHeader
import jp.neco222.dynamiclyrics.ui.theme.bindAppearance
import jp.neco222.dynamiclyrics.ui.theme.colorStroke
import jp.neco222.dynamiclyrics.ui.theme.colorSurfaceLight
import jp.neco222.dynamiclyrics.ui.theme.colorAccent
import jp.neco222.dynamiclyrics.ui.theme.colorAccentText
import jp.neco222.dynamiclyrics.ui.theme.colorIconOnAccent
import jp.neco222.dynamiclyrics.ui.theme.colorTextMuted
import jp.neco222.dynamiclyrics.ui.theme.colorTextStrong

internal fun MainUiHost.settingsHomeHeaderImpl(): View {
    return createSettingsAppearanceHeader(this)
}

internal fun MainUiHost.settingsBackHeaderImpl(
    title: String,
    subtitle: String = "",
    titleAction: View? = null,
    inlineTitleAction: View? = null
): View {
    val activity = this
    val parentPage = settingsSubPage.parentPage()
    return LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(0, 0, 0, dp(AirUiTokens.Space.Xl + AirUiTokens.Space.Lg))
        addView(LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            isClickable = true
            isFocusable = true
            setPadding(0, 0, 0, dp(AirUiTokens.Space.Xxl))
            enableSoftPressFeedback(AirUiTokens.Motion.StrongPressScale)
            setOnClickListener {
                if (settingsSubPage != SettingsSubPage.SAVED_LYRICS || savedLyricsSelectionBackHandler?.invoke() != true) {
                    parentPage?.let(uiActions.openSettingsSubPage)
                }
            }
            addView(airIconView(R.drawable.ic_air_arrow_back, colorAccentText).apply {
                layoutParams = LinearLayout.LayoutParams(
                    dp(AirUiTokens.Layout.IconSize),
                    dp(AirUiTokens.Layout.IconSize)
                )
            })
            addView(TextView(activity).apply {
                setText(if (parentPage == SettingsSubPage.LYRICS) {
                    R.string.ui_lyrics
                } else {
                    R.string.ui_settings
                })
                textSize = AirUiTokens.TextSize.Body
                typeface = Typeface.DEFAULT_BOLD
                setTextColor(colorAccentText)
                setPadding(dp(AirUiTokens.Space.Lg), 0, 0, 0)
                layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT)
            })
        })
        val titleView = TextView(activity).apply {
            text = title
            textSize = AirUiTokens.TextSize.PageTitle
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(colorTextStrong)
        }
        val titleContent = if (inlineTitleAction == null) titleView else LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            addView(titleView, LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, 1f
            ))
            addView(inlineTitleAction)
        }
        addView(adaptiveHeader(titleContent, endIcon = titleAction))
        if (subtitle.isNotBlank()) {
            addView(TextView(activity).apply {
                text = subtitle
                textSize = AirUiTokens.TextSize.Body
                setTextColor(colorTextMuted)
                setPadding(0, dp(AirUiTokens.Space.Sm), 0, 0)
            })
        }
    }
}

internal fun MainUiHost.themeToggleButtonImpl(): View {
    val darkTheme = isDarkTheme()
    val contentDescription = getString(
        if (darkTheme) R.string.ui_switch_to_light_mode else R.string.ui_switch_to_dark_mode
    )
    return airIconView(
        iconRes = if (darkTheme) R.drawable.ic_air_light_mode else R.drawable.ic_air_dark_mode,
        tint = colorAccentText,
        contentDescription = contentDescription
    ).apply {
        layoutParams = LinearLayout.LayoutParams(dp(AirUiTokens.Layout.ThemeToggleSize), dp(AirUiTokens.Layout.ThemeToggleSize)).apply {
            setMargins(dp(AirUiTokens.Space.Xxl), 0, 0, 0)
        }
        background = appearanceControlBackground()
        bindAppearance(this) { button ->
            val dark = isDarkTheme()
            if (button.tag != dark) {
                button.tag = dark
                button.setImageResource(if (dark) R.drawable.ic_air_light_mode else R.drawable.ic_air_dark_mode)
                button.contentDescription = getString(
                    if (dark) R.string.ui_switch_to_light_mode else R.string.ui_switch_to_dark_mode
                )
            }
            button.imageTintList = ColorStateList.valueOf(colorAccentText)
            (button.background as GradientDrawable).apply {
                setColor(colorSurfaceLight)
                setStroke(dp(AirUiTokens.Stroke.Hairline), colorStroke)
            }
        }
        elevation = dp(AirUiTokens.Space.Xxs).toFloat()
        enableSoftPressFeedback(AirUiTokens.Motion.StrongPressScale)
        setOnClickListener {
            uiActions.toggleThemeMode()
        }
    }
}

internal fun MainUiHost.settingsCategoryCardImpl(
    title: String,
    subtitle: String,
    status: String,
    iconRes: Int,
    onClick: () -> Unit
): View {
    val activity = this
    return card(activity) {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        enableSoftPressFeedback(AirUiTokens.Motion.FloatingCardPressScale)
        setOnClickListener { onClick() }

        addView(FrameLayout(activity).apply {
            layoutParams = LinearLayout.LayoutParams(dp(AirUiTokens.Layout.SettingsIconBubbleSize), dp(AirUiTokens.Layout.SettingsIconBubbleSize)).apply {
                setMargins(0, 0, dp(AirUiTokens.Space.Xl + AirUiTokens.Space.Lg), 0)
            }
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(colorAccent)
            }
            bindAppearance(this) { bubble ->
                (bubble.background as GradientDrawable).setColor(colorAccent)
            }
            addView(airIconView(iconRes, colorIconOnAccent).apply {
                bindAppearance(this) { it.imageTintList = ColorStateList.valueOf(colorIconOnAccent) }
                layoutParams = FrameLayout.LayoutParams(
                    dp(AirUiTokens.Layout.IconSize),
                    dp(AirUiTokens.Layout.IconSize),
                    Gravity.CENTER
                )
            })
        })

        addView(LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            addView(bigText(activity, title))
            addView(normalText(activity, subtitle))
            addView(smallHint(activity, status))
        })

        addView(airIconView(R.drawable.ic_air_chevron_right, colorAccentText).apply {
            bindAppearance(this) { it.imageTintList = ColorStateList.valueOf(colorAccentText) }
            layoutParams = LinearLayout.LayoutParams(
                dp(AirUiTokens.Layout.IconSize),
                dp(AirUiTokens.Layout.IconSize)
            ).apply { marginStart = dp(AirUiTokens.Space.Xl) }
        })
    }
}

internal fun MainUiHost.permissionSummaryImpl(): String {
    return getString(
        if (overlayPermissionGranted && hasNotificationListenerAccess()) {
            R.string.ui_basic_features_ready
        } else {
            R.string.ui_setup_required
        }
    )
}

internal fun MainUiHost.getAppVersionNameImpl(): String {
    return try {
        val packageInfo = packageManager.getPackageInfo(packageName, 0)
        packageInfo.versionName ?: "1.0"
    } catch (_: Exception) {
        "1.0"
    }
}

internal fun MainUiHost.openUrlImpl(url: String) {
    AppNavigator.openUrl(this, url)
}


internal fun MainUiHost.reloadFloatingLyricsAfterLanguageChangedImpl() {
    uiActions.reloadFloatingLyrics()
}
