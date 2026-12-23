package jp.neco222.dynamiclyrics.floating

import android.content.ComponentName
import android.service.notification.NotificationListenerService
import jp.neco222.dynamiclyrics.R
import jp.neco222.dynamiclyrics.core.model.SongIdentity
import jp.neco222.dynamiclyrics.media.CurrentMediaReader
import jp.neco222.dynamiclyrics.media.MediaNotificationListenerService
import jp.neco222.dynamiclyrics.media.MediaSourceStore
import jp.neco222.dynamiclyrics.media.model.CurrentMediaInfo
import jp.neco222.dynamiclyrics.media.toSongIdentity
import jp.neco222.dynamiclyrics.settings.store.LyricsOffsetStore
import jp.neco222.dynamiclyrics.settings.store.LyricsSettingsStore
import jp.neco222.dynamiclyrics.settings.store.QuickFloatingStore

// VLC may send a stream name, then a station name, before the first song. Both share one deadline.
private const val STREAM_METADATA_WAIT_MS = 3_500L
private const val TRACK_METADATA_WAIT_MS = 750L

internal fun CurrentMediaInfo.ruleMetadataWaitMs() =
    if (durationMs > 0L && artist.isNotBlank()) TRACK_METADATA_WAIT_MS else STREAM_METADATA_WAIT_MS

internal fun FloatingLyricsService.cancelRuleFallback() {
    val pending = ruleFallbackLookup ?: return
    syncHandler.removeCallbacks(pending)
    ruleFallbackLookup = null
}

internal fun FloatingLyricsService.shouldObserveSelectedMedia(): Boolean {
    return isWindowControllerReady() &&
        MediaSourceStore.isDetectionEnabled(this) &&
        QuickFloatingStore.isDesiredVisible(this) &&
        (windowController.isVisible || autoHideState.shouldHide || autoHiddenForDisplayScope) &&
        !selectedSourcePackage.isNullOrBlank()
}

internal fun FloatingLyricsService.startSelectedMediaObservation() {
    if (!shouldObserveSelectedMedia()) {
        stopSelectedMediaObservation()
        return
    }

    publishOverlayTimeline()
    refreshSelectedCurrentMediaInfo()
    scheduleSelectedCurrentMediaInfoRefresh()
}

internal fun FloatingLyricsService.stopSelectedMediaObservation() {
    detachOverlayTimeline()
    syncHandler.removeCallbacks(currentMediaRefreshRunnable)
    cancelRuleFallback()
}

internal fun FloatingLyricsService.scheduleSelectedCurrentMediaInfoRefresh() {
    syncHandler.removeCallbacks(currentMediaRefreshRunnable)
    if (shouldObserveSelectedMedia()) {
        syncHandler.postDelayed(
            currentMediaRefreshRunnable,
            FloatingLyricsService.CURRENT_MEDIA_REFRESH_INTERVAL_MS
        )
    }
}

internal fun FloatingLyricsService.refreshSelectedCurrentMediaInfo() {
    if (!shouldObserveSelectedMedia()) return

    val media = readSelectedCurrentMediaInfo()
    if (media != null) {
        applyCurrentMediaInfo(media)
    } else {
        selectedSourcePackage?.let(::handleMediaSourceLost)
    }
}

internal fun FloatingLyricsService.applyCurrentMediaInfo(media: CurrentMediaInfo): Boolean {
    if (media.title.isBlank()) return false
    if (!shouldAcceptMediaUpdate(media.sourcePackage)) return false
    if (!mediaSnapshotGate.markAcceptedIfFresh(media)) return false

    val song = media.toSongIdentity()
    if (currentMedia.isEmpty || !currentMedia.toSongIdentity().matchesRecording(song)) {
        playbackClock.reset()
    }
    currentMedia = media
    playbackClock.update(media.positionMs, media.isPlaying)

    syncHandler.removeCallbacks(mediaRestoreRunnable)
    mediaRestoreAttempt = 0

    renderer.setLyricsOffset(LyricsOffsetStore.getOffsetMs(this, media.toSongIdentity(), media.sourcePackage))
    renderer.updateSpicyPlayback()
    reevaluateAutoHide()
    // Restoring the window can synchronously read and apply a newer player snapshot.
    if (currentMedia !== media) return true

    val playbackLyricsKey = media.playbackLyricsKey()
    if (automaticOnlineLookupSuppressedSong != null &&
        !isAutomaticOnlineLookupSuppressed(media)
    ) {
        automaticOnlineLookupSuppressedSong = null
    }
    val samePlayback = playbackLyricsKey == lastPlaybackLyricsKey
    if (media.isRuleFallback && !samePlayback) {
        awaitRuleMatch(media)
        detachOverlayTimeline()
        return true
    }
    cancelRuleFallback()
    val idArrived = media.spotifyTrackId != null && media.spotifyTrackId != lastLookupSpotifyTrackId
    val retryWithId = samePlayback && idArrived &&
        autoHideState.lyricsAvailability != LyricsAvailability.AVAILABLE &&
        !isAutomaticOnlineLookupSuppressed(media) &&
        LyricsSettingsStore.isAutoSearchOnlineEnabled(this) &&
        LyricsSettingsStore.getSearchOptions(this).useSpotifyId
    if (samePlayback && !retryWithId) {
        renderer.tick()
        publishOverlayTimeline()
        scheduleNextLyricsSync()
        return true
    }
    lastLookupSpotifyTrackId = media.spotifyTrackId

    val lookupRequestKey = media.lyricsLookupRequestKey()
    lastPlaybackLyricsKey = playbackLyricsKey
    activeLyricsLookupRequestKey = lookupRequestKey
    loadLyricsForSong(media = media, lookupRequestKey = lookupRequestKey)

    return true
}

private fun FloatingLyricsService.awaitRuleMatch(media: CurrentMediaInfo) {
    if (ruleFallbackLookup != null) return
    if (lastPlaybackLyricsKey != null) {
        clearLyricsState { getString(R.string.ui_waiting_for_media_message) }
    }
    val pending = Runnable {
        ruleFallbackLookup = null
        reloadCurrentLyrics()
    }
    ruleFallbackLookup = pending
    syncHandler.postDelayed(pending, media.ruleMetadataWaitMs())
}

internal fun CurrentMediaInfo.playbackLyricsKey(): PlaybackLyricsKey {
    val songKey = toSongIdentity().storageKey()
    val normalizedAlbum = SongIdentity.normalizeText(album)
    return PlaybackLyricsKey("$sourcePackage|$songKey|$normalizedAlbum")
}

internal fun CurrentMediaInfo.lyricsLookupRequestKey(nonce: String? = null): LyricsLookupRequestKey {
    val playbackKey = playbackLyricsKey()
    return LyricsLookupRequestKey(
        listOfNotNull(playbackKey.value, spotifyTrackId?.let { "spotify:$it" }, nonce).joinToString("|")
    )
}

internal fun FloatingLyricsService.scheduleCurrentMediaRestore() {
    syncHandler.removeCallbacks(mediaRestoreRunnable)
    mediaRestoreAttempt = 0
    syncHandler.post(mediaRestoreRunnable)
}

internal fun FloatingLyricsService.restoreCurrentMediaOrRetry() {
    if (!currentMedia.isEmpty) return
    if (!MediaSourceStore.isDetectionEnabled(this)) return
    if (!QuickFloatingStore.isDesiredVisible(this)) return
    if (!isWindowControllerReady() || !windowController.isVisible) return
    if (selectedSourcePackage.isNullOrBlank()) return

    val restored = readSelectedCurrentMediaInfo()
        ?.let(::applyCurrentMediaInfo)
        ?: false

    if (restored) return

    if (mediaRestoreAttempt == 0) {
        requestNotificationListenerRebind()
    }

    val delay = FloatingLyricsService.MEDIA_RESTORE_RETRY_DELAYS_MS
        .getOrNull(mediaRestoreAttempt++)
        ?: return

    syncHandler.postDelayed(mediaRestoreRunnable, delay)
}

internal fun FloatingLyricsService.readSelectedCurrentMediaInfo(): CurrentMediaInfo? {
    return CurrentMediaReader.readSelectedCurrentMedia(
        context = this,
        selectedPackage = selectedSourcePackage
    )
}

internal fun FloatingLyricsService.requestNotificationListenerRebind() {
    val component = ComponentName(
        this,
        MediaNotificationListenerService::class.java
    )

    runCatching {
        NotificationListenerService.requestRebind(component)
    }
}

internal fun FloatingLyricsService.handleMediaSourceLost(sourcePackage: String) {
    if (sourcePackage.isBlank()) return
    if (sourcePackage != selectedSourcePackage) return
    detachOverlayTimeline()
    cancelRuleFallback()
    if (currentMedia.isEmpty || currentMedia.sourcePackage != sourcePackage) return

    currentMedia = currentMedia.copy(
        isPlaying = false,
        positionMs = playbackClock.pause()
    )
    renderer.refresh()
    reevaluateAutoHide()
}

internal fun FloatingLyricsService.syncSelectedMediaSource() {
    val packageName = MediaSourceStore.getSelectedPackage(this)
    if (selectedSourcePackage == packageName) return
    detachOverlayTimeline()

    cancelRuleFallback()
    selectedSourcePackage = packageName
    syncHandler.removeCallbacks(mediaRestoreRunnable)
    mediaRestoreAttempt = 0
    currentMedia = CurrentMediaInfo.Empty
    playbackClock.reset()
    renderer.setLyricsOffset(0L)

    clearLyricsState {
        getString(
            if (packageName == null) {
                R.string.ui_no_media_source_status
            } else {
                R.string.ui_media_source_waiting_status
            }
        )
    }

    startSelectedMediaObservation()
    if (packageName != null && isWindowControllerReady() &&
        windowController.isVisible && currentMedia.isEmpty
    ) {
        scheduleCurrentMediaRestore()
    }
}

private fun FloatingLyricsService.shouldAcceptMediaUpdate(sourcePackage: String): Boolean {
    if (sourcePackage.isBlank() || !MediaSourceStore.isDetectionEnabled(this)) return false

    val selectedPackage = selectedSourcePackage ?: return false
    return sourcePackage == selectedPackage
}
