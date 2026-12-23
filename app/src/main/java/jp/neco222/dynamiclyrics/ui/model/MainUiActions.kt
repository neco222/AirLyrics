package jp.neco222.dynamiclyrics.ui.model

import jp.neco222.dynamiclyrics.core.model.ButtonStyle
import jp.neco222.dynamiclyrics.core.model.LyricsSearchOptions
import jp.neco222.dynamiclyrics.core.model.LyricsSearchSource
import jp.neco222.dynamiclyrics.core.model.ThemeAccent
import jp.neco222.dynamiclyrics.ui.navigation.Page
import jp.neco222.dynamiclyrics.ui.navigation.SettingsSubPage

internal data class MainUiActions(
    val selectPage: (Page) -> Unit,
    val openSettingsSubPage: (SettingsSubPage) -> Unit,
    val setSavedLyricsSearchOpen: (Boolean) -> Unit,
    val updateSavedLyricsSearchQuery: (String) -> Unit,
    val setMediaRefreshState: (RefreshState) -> Unit,
    val toggleThemeMode: () -> Unit,
    val selectThemeAccent: (ThemeAccent) -> Unit,
    val selectButtonStyle: (ButtonStyle) -> Unit,
    val toggleFloatingFromNav: () -> Unit,
    val showFloatingLyrics: () -> Unit,
    val hideFloatingLyrics: () -> Unit,
    val toggleLock: () -> Unit,
    val toggleClickThrough: () -> Unit,
    val setAutoHideWhenPaused: (Boolean) -> Unit,
    val setAutoHideWhenLyricsUnavailable: (Boolean) -> Unit,
    val toggleDisplayScope: () -> Boolean,
    val chooseDisplayScopeApps: () -> Unit,
    val reloadFloatingLyrics: () -> Unit,
    val usesPlayerOffset: () -> Boolean?,
    val setUsePlayerOffset: (Boolean) -> Unit,
    val currentLyricsOffsetMs: () -> Long?,
    val beginOffsetEdit: () -> ((Long) -> Unit)?,
    val resetLyricsOffsetForCurrentMedia: () -> Boolean,
    val requestOverlayPermission: () -> Unit,
    val requestNotificationPermission: () -> Unit,
    val openNotificationListenerSettings: () -> Unit,
    val openUsageAccessSettings: () -> Unit,
    val selectLyricsDirectory: () -> Unit,
    val copyLyricsDirectory: () -> Unit,
    val importLyricsForCurrentMedia: () -> Unit,
    val toggleLyricsAutoSearch: () -> Boolean,
    val toggleLyricsAutoSave: () -> Boolean,
    val setLyricsSources: (List<LyricsSearchSource>) -> Unit,
    val setSearchOptions: (LyricsSearchOptions) -> Unit,
    val openLyricsSearch: () -> Unit = {}
)
