package jp.neco222.dynamiclyrics.app.playback

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Handler
import android.os.SystemClock
import androidx.core.content.ContextCompat
import jp.neco222.dynamiclyrics.core.model.LyricsSettings
import jp.neco222.dynamiclyrics.floating.FloatingLyricsRenderer
import jp.neco222.dynamiclyrics.floating.PlaybackLyricsKey
import jp.neco222.dynamiclyrics.floating.playbackLyricsKey
import jp.neco222.dynamiclyrics.floating.ruleMetadataWaitMs
import jp.neco222.dynamiclyrics.i18n.lyrics.localizedUnisonAttributionTitle
import jp.neco222.dynamiclyrics.lyrics.LyricsChangeKind
import jp.neco222.dynamiclyrics.lyrics.LyricsChangedBroadcast
import jp.neco222.dynamiclyrics.lyrics.LyricsLookupCancellationToken
import jp.neco222.dynamiclyrics.lyrics.LyricsLookupRunner
import jp.neco222.dynamiclyrics.lyrics.LyricsProviderResult
import jp.neco222.dynamiclyrics.lyrics.LyricsRepository
import jp.neco222.dynamiclyrics.lyrics.LyricsSearchCoordinator
import jp.neco222.dynamiclyrics.lyrics.isLyricsNetworkFailure
import jp.neco222.dynamiclyrics.lyrics.lyricsAttribution
import jp.neco222.dynamiclyrics.media.PlaybackClock
import jp.neco222.dynamiclyrics.media.model.CurrentMediaInfo
import jp.neco222.dynamiclyrics.media.toSongIdentity
import jp.neco222.dynamiclyrics.settings.store.LyricsOffsetStore
import jp.neco222.dynamiclyrics.settings.store.LyricsSettingsStore

/** Only runs if a consumer needs lyrics and the floating window isn't already loading them. */
internal class PlaybackLyrics(
    private val app: Context,
    private val handler: Handler,
    private val changed: () -> Unit,
    private val find: (LyricsSettings, CurrentMediaInfo, LyricsLookupCancellationToken) -> Result<LyricsProviderResult?> =
        { settings, song, token ->
            LyricsRepository.lookupLyricsForPlayback(
                context = app,
                settings = settings,
                title = song.title,
                artist = song.artist,
                album = song.album,
                durationMs = song.durationMs,
                cancellationToken = token,
                spotifyTrackId = song.spotifyTrackId,
            )
        },
) {
    private val lookup = LyricsLookupRunner("DynamicLyrics-Playback")
    private var generation = 0L
    private var media: CurrentMediaInfo? = null
    private var key: PlaybackLyricsKey? = null
    private var suppressed: PlaybackLyricsKey? = null
    private var searches: AutoCloseable? = null
    private var observing = false
    private var running = false
    private var waitingForRule = false
    private val fallback = Runnable {
        waitingForRule = false
        reload()
    }
    var loading = false
        private set

    val renderer = FloatingLyricsRenderer(
        textViewProvider = { null },
        playbackClock = PlaybackClock(SystemClock::elapsedRealtime),
        contentModeProvider = { LyricsSettingsStore.getContentDisplayMode(app) },
        scriptPreferenceProvider = { LyricsSettingsStore.getScriptPreference(app) },
        wordByWordLyricsEnabledProvider = { LyricsSettingsStore.isWordByWordLyricsEnabled(app) },
        durationMsProvider = { media?.durationMs ?: 0L },
    )

    private val changes = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent?) {
            val song = media?.toSongIdentity() ?: return
            val change = LyricsChangedBroadcast.readChange(intent) ?: return
            if (change.target?.let { !song.matchesRecording(it) } == true) return
            when (change.kind) {
                LyricsChangeKind.DELETED -> suppressed = key
                LyricsChangeKind.UPDATED -> suppressed = null
                LyricsChangeKind.LIBRARY_CHANGED -> return
            }
            reload()
        }
    }

    // Continue to remember explicit deletions while the tab is hidden or the overlay owns
    // the lookup. Returning to the same song must not silently download it again.
    fun track(value: CurrentMediaInfo, needsLookup: Boolean) {
        val id = value.playbackLyricsKey()
        val sameSource = media?.sourcePackage == value.sourcePackage
        val sameSong = key == id
        val idArrived = value.spotifyTrackId != null && media?.spotifyTrackId != value.spotifyTrackId
        if (!observing) {
            ContextCompat.registerReceiver(app, changes, LyricsChangedBroadcast.lyricsChangedFilter(), ContextCompat.RECEIVER_NOT_EXPORTED)
            searches = LyricsSearchCoordinator.observe { song ->
                handler.post {
                    if (media?.toSongIdentity()?.matchesRecording(song) == true) reload()
                }
            }
            observing = true
        }
        if (!sameSong) suppressed = null
        key = id
        media = value
        if (!needsLookup) return suspendLookup()
        if (running && sameSong && !idArrived && (!waitingForRule || value.isRuleFallback)) return
        // Radio players can publish several provisional titles. Use one deadline per stream.
        if (waitingForRule && sameSource && value.isRuleFallback) return
        val wait = value.isRuleFallback && (!running || !sameSong)
        suspendLookup()
        running = true
        if (wait) {
            waitingForRule = true
            loading = true
            handler.postDelayed(fallback, value.ruleMetadataWaitMs())
            return
        }
        load()
    }

    private val retry = Runnable { if (running && !waitingForRule) load(retried = true) }

    fun reload() {
        if (running && !waitingForRule) {
            load()
            changed()
        }
    }

    fun updateOffset() {
        val song = media ?: return
        renderer.setLyricsOffset(LyricsOffsetStore.getOffsetMs(app, song.toSongIdentity(), song.sourcePackage))
    }

    private fun load(retried: Boolean = false) {
        val song = media ?: return
        val current = ++generation
        handler.removeCallbacks(retry)
        lookup.cancelActive()
        renderer.clear()
        loading = true
        updateOffset()
        if (LyricsSearchCoordinator.manualMode(song.toSongIdentity()) != null) return
        val settings = LyricsSettingsStore.getSettings(app).let {
            if (key == suppressed) it.copy(autoSearchOnline = false, lyricsSearchSources = emptyList()) else it
        }
        lookup.submit(
            requestKey = "playback-$current",
            lookup = { token -> find(settings, song, token) },
            callback = { _, result ->
                if (current != generation) return@submit
                loading = false
                val data = result.getOrNull()
                if (data != null && !data.isUntimed && data.access?.isExpired() != true) {
                    renderer.setLyricsAccess(data.access, lyricsAttribution(data.unisonOrigin, data.access) {
                        app.localizedUnisonAttributionTitle()
                    })
                    renderer.parseAndShow(data.lineLrc, data.translatedLrc, data.wordByWordLines, "")
                } else if (!retried && settings.autoSearchOnline && result.exceptionOrNull()?.isLyricsNetworkFailure() == true) {
                    handler.postDelayed(retry, 15_000L)
                }
                changed()
            },
        )
    }

    fun suspendLookup() {
        if (!running) return
        running = false
        waitingForRule = false
        generation++
        handler.removeCallbacks(retry)
        handler.removeCallbacks(fallback)
        lookup.cancelActive()
        renderer.clear()
        loading = false
    }

    fun clear() {
        suspendLookup()
        if (observing) app.unregisterReceiver(changes)
        searches?.close()
        searches = null
        observing = false
        media = null
        key = null
        suppressed = null
    }
}
