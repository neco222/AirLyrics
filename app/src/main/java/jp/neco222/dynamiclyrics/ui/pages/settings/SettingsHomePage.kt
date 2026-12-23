package jp.neco222.dynamiclyrics.ui.pages.settings

import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.InsetDrawable
import android.view.Gravity
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.FrameLayout
import androidx.core.view.ViewCompat
import jp.neco222.dynamiclyrics.R
import jp.neco222.dynamiclyrics.ui.model.MainUiHost
import jp.neco222.dynamiclyrics.ui.layout.ResponsiveColumns
import jp.neco222.dynamiclyrics.ui.layout.ResponsivePage
import jp.neco222.dynamiclyrics.ui.navigation.SettingsSubPage
import jp.neco222.dynamiclyrics.ui.components.*
import jp.neco222.dynamiclyrics.i18n.localizedLyricsSourceList
import jp.neco222.dynamiclyrics.ui.theme.bindAppearance
import jp.neco222.dynamiclyrics.ui.theme.colorAccentText

internal fun createSettingsHomePage(activity: MainUiHost, animateChildren: Boolean = true): View  = with(activity) createSettingsHomePage@ {
    // The accent picker owns its height animation. A second CHANGING
    // LayoutTransition here would animate the same layout work twice.
    val container = pageContainer(activity, animateChanges = false)
    val lyricsSettings = lyricsSettingsState()

    container.addView(settingsHomeHeader())
    val categories = ResponsiveColumns(activity)

    categories.addLeading(
        settingsCategoryCard(
            title = getString(R.string.ui_lyrics),
            subtitle = getString(R.string.ui_lyrics_settings_summary),
            status = when {
                !lyricsSettings.autoSearchOnline -> getString(R.string.ui_online_fallback_off)
                lyricsSettings.selectedLyricsSources.isEmpty() -> getString(R.string.search_no_sources_selected)
                else -> {
                    val sources = localizedLyricsSourceList(lyricsSettings.selectedLyricsSources)
                    val save = getString(if (lyricsSettings.autoSaveLocal) R.string.ui_auto_save else R.string.ui_no_auto_save)
                    "$sources · $save"
                }
            },
            iconRes = R.drawable.ic_air_music_note
        ) {
            uiActions.openSettingsSubPage(SettingsSubPage.LYRICS)
        }.apply { transitionName = SettingsSubPage.LYRICS.name }
    )

    categories.addView(
        settingsCategoryCard(
            title = getString(R.string.ui_system),
            subtitle = getString(R.string.ui_overlay_and_notification_permissions),
            status = permissionSummary(),
            iconRes = R.drawable.ic_air_shield
        ) {
            uiActions.openSettingsSubPage(SettingsSubPage.SYSTEM)
        }.apply { transitionName = SettingsSubPage.SYSTEM.name }
    )

    discordUi?.let { categories.addView(discordSettingsCard(it)) }
    categories.addLeading(aboutSettingsCard())
    container.addView(categories)
    return ResponsivePage(activity, container, "scroll.SETTINGS.HOME").apply {
        if (animateChildren) post { animateChildrenCascade(activity, container) }
    }
}

private fun MainUiHost.aboutSettingsCard(): View {
    val card = settingsCategoryCard(
        title = getString(R.string.ui_about),
        subtitle = getString(R.string.ui_version_project_link_and_changelog),
        status = "DynamicLyrics ${getAppVersionName()}",
        iconRes = R.drawable.ic_air_info
    ) { uiActions.openSettingsSubPage(SettingsSubPage.ABOUT) }
    card.transitionName = SettingsSubPage.ABOUT.name
    val updates = appUpdates ?: return card
    val dot = GradientDrawable().apply {
        shape = GradientDrawable.OVAL
        setSize(dp(7), dp(7))
        setColor(colorAccentText)
    }
    val badge = InsetDrawable(dot, dp(13))
    return FrameLayout(this).apply {
        addView(card, FrameLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
        foregroundGravity = Gravity.TOP or Gravity.END
        bindAppearance(this) { dot.setColor(colorAccentText) }
        bindAppUpdateState(this, updates.availableUpdate) { release ->
            foreground = release?.let { badge }
            ViewCompat.setStateDescription(card, release?.let { getString(R.string.ui_app_update_available_label) })
        }
    }
}
