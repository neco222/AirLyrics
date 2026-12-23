package jp.neco222.dynamiclyrics.ui.model

import jp.neco222.dynamiclyrics.ui.navigation.Page
import jp.neco222.dynamiclyrics.ui.navigation.SettingsSubPage

internal interface MainUiState {
    val currentPage: Page
    val settingsSubPage: SettingsSubPage
    val savedLyricsSearchOpen: Boolean
    val savedLyricsSearchQuery: String
    val locked: Boolean
    val clickThrough: Boolean
    val quickFloatingVisible: Boolean
    val quickFloatingDesiredVisible: Boolean
    val overlayPermissionGranted: Boolean
    val postNotificationsGranted: Boolean
    val notificationListenerGranted: Boolean
    val usageStatsGranted: Boolean
    val mediaRefreshState: RefreshState
}
