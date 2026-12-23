package jp.neco222.dynamiclyrics.app

import android.app.Application
import android.content.Context
import android.media.session.MediaController
import jp.neco222.dynamiclyrics.app.playback.PlaybackRuntime
import jp.neco222.dynamiclyrics.floating.FloatingLyricsService
import jp.neco222.dynamiclyrics.floating.OverlayPlaybackObserver
import jp.neco222.dynamiclyrics.media.PlaybackObserver
import jp.neco222.dynamiclyrics.app.platform.AppNightMode
import jp.neco222.dynamiclyrics.i18n.LanguageSettingsStore
import jp.neco222.dynamiclyrics.settings.store.ThemeSettingsStore
import jp.neco222.dynamiclyrics.ui.theme.AppearancePreferences
import jp.neco222.dynamiclyrics.ui.theme.AppearancePreferencesProvider

internal class DynamicLyricsApplication : Application(), AppearancePreferencesProvider, PlaybackObserver, OverlayPlaybackObserver {
    internal val playback by lazy { PlaybackRuntime(this) }

    override fun onControllersChanged(controllers: Map<String, MediaController>) {
        playback.controllersChanged(controllers)
    }

    override fun onOverlayTimeline(service: FloatingLyricsService, active: Boolean) {
        playback.overlayChanged(service, active)
    }

    override fun appearancePreferences(context: Context) = AppearancePreferences(
        isDark = ThemeSettingsStore.isDark(context),
        accent = ThemeSettingsStore.getAccent(context),
        buttonStyle = ThemeSettingsStore.getButtonStyle(context)
    )

    override fun onCreate() {
        super.onCreate()
        jp.neco222.dynamiclyrics.core.text.ChineseText.ensureLoaded(this)
        LanguageSettingsStore.initialize(this)
        jp.neco222.dynamiclyrics.media.MediaRules.load(this)
        AppNightMode.applyStoredMode(this)
        jp.neco222.dynamiclyrics.lyrics.storage.LyricsStorage.scheduleCacheMaintenance(this)
        jp.neco222.dynamiclyrics.settings.store.FloatingLyricsFontStore.scheduleRetiredFontCleanup(this)
    }
}
