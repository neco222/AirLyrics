package jp.neco222.dynamiclyrics.floating

import android.content.Intent
import android.provider.Settings
import jp.neco222.dynamiclyrics.R
import jp.neco222.dynamiclyrics.media.MediaSourceStore
import jp.neco222.dynamiclyrics.settings.store.FloatingLyricsStyleStore
import jp.neco222.dynamiclyrics.settings.store.QuickFloatingStore

internal fun FloatingLyricsService.handleCommand(intent: Intent?, startId: Int) {
    // Delayed show/restore commands must not undo a newer system-wide stop.
    if (!MediaSourceStore.isDetectionEnabled(this)) {
        suspendOverlayForSystemStop()
        stopSelf(startId)
        return
    }
    when (val command = FloatingServiceCommand.fromIntent(intent)) {
        null -> Unit
        FloatingServiceCommand.Restore -> restoreFromDesiredState()
        FloatingServiceCommand.Show -> {
            if (QuickFloatingStore.isDesiredVisible(this)) {
                syncSelectedMediaSource()
                showLyrics(manual = true)
            }
        }
        FloatingServiceCommand.Hide -> {
            if (!QuickFloatingStore.isDesiredVisible(this)) {
                hideLyrics()
                stopSelf(startId)
            }
        }
        FloatingServiceCommand.Lock -> setLocked(locked = true)
        FloatingServiceCommand.Unlock -> setLocked(locked = false)
        FloatingServiceCommand.ClickThroughOn -> setClickThrough(clickThrough = true)
        FloatingServiceCommand.ClickThroughOff -> setClickThrough(clickThrough = false)
        FloatingServiceCommand.ToggleVisibleFromNotification -> toggleVisibleFromNotification()
        FloatingServiceCommand.ToggleAdjustModeFromNotification -> toggleAdjustModeFromNotification()
        FloatingServiceCommand.ApplyAutoHideSettings -> applyAutoHideSettings()
        FloatingServiceCommand.ApplyDisplayScope -> applyDisplayScopeSetting()
        FloatingServiceCommand.RefreshText -> {
            renderer.refresh()
            scheduleNextLyricsSync()
        }
        FloatingServiceCommand.ApplyStyle -> {
            val applied = windowController.applyStyle()
            if (applied) renderer.refresh()
            refreshQuickControls(if (applied) null else getString(R.string.ui_overlay_update_failed))
        }
        FloatingServiceCommand.ReloadLyrics -> reloadCurrentLyrics()
        is FloatingServiceCommand.ApplyLyricsOffset -> applyLyricsOffset(command.offsetMs)
        FloatingServiceCommand.SyncMediaSource -> syncSelectedMediaSource()
    }
}

internal fun FloatingLyricsService.suspendOverlayForSystemStop() {
    syncSelectedMediaSource()
    hideLyrics()
}

internal fun FloatingLyricsService.restoreFromDesiredState() {
    syncSelectedMediaSource()
    if (!MediaSourceStore.isDetectionEnabled(this) || !QuickFloatingStore.isDesiredVisible(this) ||
        !Settings.canDrawOverlays(this)
    ) {
        hideLyrics()
    } else {
        reevaluateAutoHide()
    }
}

internal fun FloatingLyricsService.showLyrics(manual: Boolean): Boolean {
    if (!MediaSourceStore.isDetectionEnabled(this)) return false
    if (manual) suppressAutoHideForManualShow()
    startDisplayScopeObservation()
    if (isDisplayScopeBlockingWindow()) {
        hideLyricsForDisplayScope()
        return false
    }
    val shown = runCatching { windowController.show() }.getOrElse {
        windowController.hide()
        false
    }
    if (!shown) {
        broadcastWindowVisibility(false)
    } else {
        startSelectedMediaObservation()
        startLyricsSync()
        if (currentMedia.isEmpty) {
            scheduleCurrentMediaRestore()
        }
        reevaluateAutoHide()
    }
    refreshQuickControls()
    return shown
}

internal fun FloatingLyricsService.hideLyrics() {
    clearAutoHideVisibilityState()
    autoHiddenForDisplayScope = false
    displayScopeBlockReason = null
    stopDisplayScopeObservation()
    val hidden = !isWindowControllerReady() ||
        runCatching { windowController.hide(notifyVisibilityChanged = false) }.getOrDefault(false)
    val stillVisible = isWindowControllerReady() && windowController.isVisible
    if (hidden || !stillVisible) {
        syncHandler.removeCallbacks(mediaRestoreRunnable)
        mediaRestoreAttempt = 0
        stopLyricsSync()
        stopSelectedMediaObservation()
        broadcastWindowVisibility(false)
    }
    refreshQuickControls()
}

internal fun FloatingLyricsService.setLocked(locked: Boolean): Boolean {
    val updated = windowController.setLocked(locked)
    refreshQuickControls(if (updated) null else getString(R.string.ui_overlay_update_failed))
    return updated
}

internal fun FloatingLyricsService.setClickThrough(clickThrough: Boolean): Boolean {
    val updated = windowController.setClickThrough(clickThrough)
    refreshQuickControls(if (updated) null else getString(R.string.ui_overlay_update_failed))
    return updated
}

internal fun FloatingLyricsService.toggleVisibleFromNotification() {
    val desiredVisible = !QuickFloatingStore.isDesiredVisible(this)
    QuickFloatingStore.setDesiredVisible(this, desiredVisible)
    if (desiredVisible) {
        if (!Settings.canDrawOverlays(this)) {
            refreshQuickControls(getString(R.string.ui_overlay_permission_required))
            showQuickFeedback(R.string.ui_enable_overlay_permission_first)
            return
        }
        syncSelectedMediaSource()
        showLyrics(manual = true)
    } else {
        hideLyrics()
    }
}

internal fun FloatingLyricsService.toggleAdjustModeFromNotification() {
    val currentlyEditing = !FloatingLyricsStyleStore.isLocked(this) &&
        !FloatingLyricsStyleStore.isClickThrough(this)
    val nextEditing = !currentlyEditing

    val lockedUpdated = windowController.setLocked(!nextEditing)
    val clickThroughUpdated = windowController.setClickThrough(!nextEditing)

    if (!lockedUpdated || !clickThroughUpdated) {
        refreshQuickControls(getString(R.string.ui_overlay_update_failed))
    } else {
        refreshQuickControls()
    }
}
