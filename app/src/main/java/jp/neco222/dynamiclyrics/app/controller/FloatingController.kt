package jp.neco222.dynamiclyrics.app.controller

import android.content.Context
import android.content.Intent
import android.provider.Settings
import jp.neco222.dynamiclyrics.app.contracts.MainServiceStarter
import jp.neco222.dynamiclyrics.app.state.MainFloatingState
import jp.neco222.dynamiclyrics.core.model.FloatingLyricsStyle
import jp.neco222.dynamiclyrics.floating.FloatingServiceCommand
import jp.neco222.dynamiclyrics.media.MediaSourceStore
import jp.neco222.dynamiclyrics.settings.store.FloatingLyricsStyleStore
import jp.neco222.dynamiclyrics.settings.store.QuickFloatingStore

internal enum class FloatingVisibilityOutcome {
    SUCCESS,
    PERMISSION_REQUIRED,
    COMMAND_FAILED
}

internal class FloatingController(
    context: Context,
    private val state: MainFloatingState,
    private val serviceStarter: MainServiceStarter
) {
    private val appContext = context.applicationContext

    fun reloadLyrics() {
        (appContext as? jp.neco222.dynamiclyrics.app.DynamicLyricsApplication)?.playback?.reloadLyrics()
        if (state.quickFloatingDesiredVisible) {
            sendFloatingCommand(FloatingServiceCommand.ReloadLyrics)
        }
    }

    fun applyLyricsOffset(offsetMs: Long) {
        (appContext as? jp.neco222.dynamiclyrics.app.DynamicLyricsApplication)?.playback?.offsetChanged()
        if (state.quickFloatingDesiredVisible) {
            sendFloatingCommand(FloatingServiceCommand.ApplyLyricsOffset(offsetMs))
        }
    }

    fun showLyrics(): FloatingVisibilityOutcome {
        setDesiredVisible(true)
        if (!updateOverlayPermissionGranted()) {
            return FloatingVisibilityOutcome.PERMISSION_REQUIRED
        }

        if (!sendFloatingCommand(FloatingServiceCommand.Show)) {
            return FloatingVisibilityOutcome.COMMAND_FAILED
        }
        return FloatingVisibilityOutcome.SUCCESS
    }

    fun hideLyrics(): FloatingVisibilityOutcome {
        setDesiredVisible(false)
        if (!sendFloatingCommand(FloatingServiceCommand.Hide)) {
            return FloatingVisibilityOutcome.COMMAND_FAILED
        }
        return FloatingVisibilityOutcome.SUCCESS
    }

    fun restoreWindowFromDesiredState() {
        if (!QuickFloatingStore.isDesiredVisible(appContext)) return
        if (!updateOverlayPermissionGranted()) return
        startFloatingService()
    }

    fun toggleLyrics(): FloatingVisibilityOutcome {
        // Without overlay access the bottom action is "Permit", even when visibility defaults to on.
        return if (QuickFloatingStore.isDesiredVisible(appContext) && Settings.canDrawOverlays(appContext)) {
            hideLyrics()
        } else {
            showLyrics()
        }
    }

    private fun updateOverlayPermissionGranted(): Boolean {
        val granted = Settings.canDrawOverlays(appContext)
        state.updateFloatingState(overlayGranted = granted)
        return granted
    }

    private fun setDesiredVisible(visible: Boolean) {
        QuickFloatingStore.setDesiredVisible(appContext, visible)
        state.updateFloatingState(desiredVisible = visible)
    }

    fun notifyDisplayScopeChanged() {
        if (QuickFloatingStore.isDesiredVisible(appContext)) {
            sendFloatingCommand(FloatingServiceCommand.ApplyDisplayScope)
        }
    }

    fun toggleLock(): Boolean {
        val nextLocked = !state.locked
        if (!state.quickFloatingVisible) {
            updateLocalLocked(nextLocked, persist = true)
            return true
        }

        val command = if (nextLocked) {
            FloatingServiceCommand.Lock
        } else {
            FloatingServiceCommand.Unlock
        }
        if (!sendFloatingCommand(command)) return false
        updateLocalLocked(nextLocked, persist = false)
        return true
    }

    fun toggleClickThrough(): Boolean {
        val nextClickThrough = !state.clickThrough
        if (!state.quickFloatingVisible) {
            updateLocalClickThrough(nextClickThrough, persist = true)
            return true
        }

        val command = if (nextClickThrough) {
            FloatingServiceCommand.ClickThroughOn
        } else {
            FloatingServiceCommand.ClickThroughOff
        }
        if (!sendFloatingCommand(command)) return false
        updateLocalClickThrough(nextClickThrough, persist = false)
        return true
    }

    fun setAutoHideWhenPaused(enabled: Boolean) {
        FloatingLyricsStyleStore.setAutoHideWhenPaused(appContext, enabled)
        notifyAutoHideSettingsChanged()
    }

    fun setAutoHideWhenLyricsUnavailable(enabled: Boolean) {
        FloatingLyricsStyleStore.setAutoHideWhenLyricsUnavailable(appContext, enabled)
        notifyAutoHideSettingsChanged()
    }

    private fun notifyAutoHideSettingsChanged() {
        if (QuickFloatingStore.isDesiredVisible(appContext)) {
            sendFloatingCommand(FloatingServiceCommand.ApplyAutoHideSettings)
        }
    }

    private fun updateLocalLocked(locked: Boolean, persist: Boolean) {
        if (persist) FloatingLyricsStyleStore.setLocked(appContext, locked)
        state.updateFloatingState(
            locked = locked,
            clickThrough = if (persist) FloatingLyricsStyleStore.isClickThrough(appContext) else null
        )
    }

    private fun updateLocalClickThrough(clickThrough: Boolean, persist: Boolean) {
        state.updateFloatingState(clickThrough = clickThrough)
        if (persist) {
            FloatingLyricsStyleStore.setClickThrough(appContext, clickThrough)
        }
    }

    fun applyPreset(preset: String) {
        FloatingLyricsStyleStore.applyPreset(appContext, preset)
        notifyStyleChanged()
    }

    fun applyStyle(style: FloatingLyricsStyle) {
        FloatingLyricsStyleStore.setStyle(appContext, style)
        notifyStyleChanged()
    }

    fun applyTextSize(textSizeSp: Float) {
        FloatingLyricsStyleStore.setTextSize(appContext, textSizeSp)
        notifyStyleChanged()
    }

    fun applyTextColor(color: Int) {
        FloatingLyricsStyleStore.setTextColor(appContext, color)
        notifyStyleChanged()
    }

    fun applyTextAlpha(alpha: Int) {
        FloatingLyricsStyleStore.setTextAlpha(appContext, alpha)
        notifyStyleChanged()
    }

    fun applyBackgroundColor(color: Int) {
        FloatingLyricsStyleStore.setBackgroundColor(appContext, color)
        notifyStyleChanged()
    }

    fun applyBackgroundEnabled(enabled: Boolean) {
        FloatingLyricsStyleStore.setBackgroundEnabled(appContext, enabled)
        notifyStyleChanged()
    }

    fun applyBackgroundAlpha(alpha: Int) {
        FloatingLyricsStyleStore.setBackgroundAlpha(appContext, alpha)
        notifyStyleChanged()
    }

    fun applyBackgroundBlurPercent(percent: Int) {
        FloatingLyricsStyleStore.setBackgroundBlurPercent(appContext, percent)
        notifyStyleChanged()
    }

    fun applyGravity(gravity: Int) {
        FloatingLyricsStyleStore.setGravity(appContext, gravity)
        notifyStyleChanged()
    }

    fun applyShadowRadius(radius: Float) {
        FloatingLyricsStyleStore.setShadowRadius(appContext, radius)
        notifyStyleChanged()
    }

    fun applyShadowColor(color: Int) {
        FloatingLyricsStyleStore.setShadowColor(appContext, color)
        notifyStyleChanged()
    }

    fun applyMaxWidthPercent(percent: Int) {
        FloatingLyricsStyleStore.setMaxWidthPercent(appContext, percent)
        notifyStyleChanged()
    }

    fun applyPaddingHorizontal(paddingDp: Int) {
        FloatingLyricsStyleStore.setPaddingHorizontal(appContext, paddingDp)
        notifyStyleChanged()
    }

    fun applyPaddingVertical(paddingDp: Int) {
        FloatingLyricsStyleStore.setPaddingVertical(appContext, paddingDp)
        notifyStyleChanged()
    }

    fun applyCornerRadius(radiusDp: Int) {
        FloatingLyricsStyleStore.setCornerRadius(appContext, radiusDp)
        notifyStyleChanged()
    }

    fun applyWordByWordHighlightColor(color: Int) {
        FloatingLyricsStyleStore.setWordByWordHighlightColor(appContext, color)
        notifyStyleChanged()
    }

    fun notifyStyleChanged() {
        if (state.quickFloatingVisible) {
            sendFloatingCommand(FloatingServiceCommand.ApplyStyle)
        }
    }

    /** Re-render the lyric text without re-applying the window layout, which avoids a flash. */
    fun notifyTextChanged() {
        if (state.quickFloatingVisible) {
            sendFloatingCommand(FloatingServiceCommand.RefreshText)
        }
    }

    fun syncMediaSourceIfDesiredVisible() {
        if (QuickFloatingStore.isDesiredVisible(appContext)) {
            sendFloatingCommand(FloatingServiceCommand.SyncMediaSource)
        }
    }

    private fun sendFloatingCommand(command: FloatingServiceCommand): Boolean {
        return startFloatingService(command.toIntent(appContext))
    }

    private fun startFloatingService(
        intent: Intent = FloatingServiceCommand.Restore.toIntent(appContext)
    ): Boolean {
        // Preserve individual settings while the system is disabled, without starting a foreground service.
        if (!MediaSourceStore.isDetectionEnabled(appContext)) return true
        if (!Settings.canDrawOverlays(appContext) && !state.quickFloatingVisible) return true
        return serviceStarter.startLyricsServiceSafely(intent)
    }
}
