package jp.neco222.dynamiclyrics.app.render

import jp.neco222.dynamiclyrics.ui.navigation.SettingsNavigation
import jp.neco222.dynamiclyrics.ui.refresh.PageRebuildReason

internal interface UiInvalidator {
    fun rebuildCurrentPage(
        animateContent: Boolean = true,
        animateTabs: Boolean = true,
        reason: PageRebuildReason? = null,
        settingsNavigation: SettingsNavigation? = null
    )

    fun refreshMediaContent()

    fun refreshTabs(animate: Boolean = true)

    fun refreshFloatingChrome(animateQuickStatus: Boolean = false)

    fun refreshFloatingControls()

    fun refreshFloatingPreview()

    fun refreshFloatingDisplayScope()

    fun refreshLyricsSettingsContent()

    fun recreateMainView()
}
