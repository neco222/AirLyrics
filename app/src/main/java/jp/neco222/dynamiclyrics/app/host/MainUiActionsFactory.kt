package jp.neco222.dynamiclyrics.app.host

import jp.neco222.dynamiclyrics.app.search.LyricsSearchActivity
import jp.neco222.dynamiclyrics.media.CurrentMediaReader
import jp.neco222.dynamiclyrics.media.MediaSourceStore
import jp.neco222.dynamiclyrics.media.toSongIdentity
import jp.neco222.dynamiclyrics.app.MainGraph
import jp.neco222.dynamiclyrics.settings.store.LyricsSettingsStore
import jp.neco222.dynamiclyrics.ui.model.MainUiActions

internal fun MainGraph.createMainUiActions(): MainUiActions {
    return MainUiActions(
        openLyricsSearch = {
            CurrentMediaReader.readSelectedCurrentMedia(activity, MediaSourceStore.getSelectedPackage(activity))
                ?.let { LyricsSearchActivity.open(activity, it.toSongIdentity(), it.spotifyTrackId) }
        },
        selectPage = viewModel::selectPage,
        openSettingsSubPage = viewModel::openSettingsSubPage,
        setSavedLyricsSearchOpen = viewModel::setSavedLyricsSearchOpen,
        updateSavedLyricsSearchQuery = viewModel::updateSavedLyricsSearchQuery,
        setMediaRefreshState = viewModel::setMediaRefreshState,
        toggleThemeMode = uiHost::toggleThemeMode,
        selectThemeAccent = uiHost::selectThemeAccent,
        selectButtonStyle = uiHost::selectButtonStyle,
        toggleFloatingFromNav = ::toggleFloatingFromNav,
        showFloatingLyrics = ::showFloatingLyrics,
        hideFloatingLyrics = ::hideFloatingLyrics,
        toggleLock = ::toggleFloatingLock,
        toggleClickThrough = ::toggleFloatingClickThrough,
        setAutoHideWhenPaused = floatingController::setAutoHideWhenPaused,
        setAutoHideWhenLyricsUnavailable = floatingController::setAutoHideWhenLyricsUnavailable,
        toggleDisplayScope = ::toggleDisplayScope,
        chooseDisplayScopeApps = { displayScopeWorkflow.showAppPicker() },
        reloadFloatingLyrics = floatingController::reloadLyrics,
        usesPlayerOffset = lyricsWorkflow::usesPlayerOffset,
        setUsePlayerOffset = lyricsWorkflow::setUsePlayerOffset,
        currentLyricsOffsetMs = lyricsWorkflow::currentLyricsOffsetMs,
        beginOffsetEdit = lyricsWorkflow::beginOffsetEdit,
        resetLyricsOffsetForCurrentMedia = lyricsWorkflow::resetLyricsOffsetForCurrentMedia,
        requestOverlayPermission = viewModel::requestOverlayPermission,
        requestNotificationPermission = viewModel::requestNotificationPermission,
        openNotificationListenerSettings = viewModel::openNotificationListenerSettings,
        openUsageAccessSettings = viewModel::openUsageAccessSettings,
        selectLyricsDirectory = viewModel::selectLyricsDirectory,
        copyLyricsDirectory = ::copyLyricsDirectory,
        importLyricsForCurrentMedia = viewModel::requestLyricsImport,
        toggleLyricsAutoSearch = {
            val enabled = !LyricsSettingsStore.isAutoSearchOnlineEnabled(activity)
            LyricsSettingsStore.setAutoSearchOnlineEnabled(activity, enabled)
            floatingController.reloadLyrics()
            enabled
        },
        toggleLyricsAutoSave = {
            val enabled = !LyricsSettingsStore.isAutoSaveLocalEnabled(activity)
            LyricsSettingsStore.setAutoSaveLocalEnabled(activity, enabled)
            enabled
        },
        setSearchOptions = { LyricsSettingsStore.setSearchOptions(activity, it) },
        setLyricsSources = { lyricsSearchSources ->
            LyricsSettingsStore.setLyricsSearchSources(activity, lyricsSearchSources)
            floatingController.reloadLyrics()
        }
    )
}
