package jp.neco222.dynamiclyrics.ui.pages.settings

import android.view.View
import jp.neco222.dynamiclyrics.ui.model.MainUiHost
import jp.neco222.dynamiclyrics.ui.navigation.SettingsSubPage

internal fun createSettingsPage(activity: MainUiHost, animateChildren: Boolean = false): View = with(activity) createSettingsPage@ {
    return when (settingsSubPage) {
        SettingsSubPage.HOME -> createSettingsHomePage(activity, animateChildren = animateChildren)
        SettingsSubPage.SYSTEM -> createSystemSettingsPage(activity, animateChildren)
        SettingsSubPage.LYRICS -> createLyricsSettingsPage(activity)
        SettingsSubPage.SAVED_LYRICS -> createSavedLyricsPage(activity)
        SettingsSubPage.ABOUT -> createAboutSettingsPage(activity, animateChildren)
        SettingsSubPage.APPLE_ACCOUNT -> createAppleAccountPage(activity, animateChildren)
    }
}
