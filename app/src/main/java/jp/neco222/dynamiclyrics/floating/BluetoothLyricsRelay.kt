package jp.neco222.dynamiclyrics.floating

import android.content.Context
import android.media.session.MediaController
import android.media.session.MediaSession
import android.media.session.MediaSessionManager
import android.media.session.PlaybackState
import android.os.Build
import android.os.Handler
import android.os.SystemClock
import jp.neco222.dynamiclyrics.media.CurrentMediaReader
import jp.neco222.dynamiclyrics.media.MediaSourceStore
import jp.neco222.dynamiclyrics.media.bluetooth.BluetoothArtworkLoader
import jp.neco222.dynamiclyrics.media.bluetooth.BluetoothLyricsRoutePolicy
import jp.neco222.dynamiclyrics.media.bluetooth.BluetoothLyricsRoutes
import jp.neco222.dynamiclyrics.media.bluetooth.BluetoothLyricsSession
import jp.neco222.dynamiclyrics.media.model.CurrentMediaInfo
import jp.neco222.dynamiclyrics.settings.store.BluetoothLyricsStore

/**
 * The notification listener supplies the real player, independent of the overlay window.
 * A receiver must pass both the device filter and an independent check of the actual audio route.
 */
internal class BluetoothLyricsRelay(
    private val context: Context,
    private val handler: Handler,
    private val onPublicationChanged: () -> Unit = {},
) : AutoCloseable {
    private var currentMedia = CurrentMediaInfo.Empty
    private var displayedSource: MediaSession.Token? = null
    private var renderer: FloatingLyricsRenderer? = null

    fun update(media: CurrentMediaInfo, lyrics: FloatingLyricsRenderer?, sourceToken: MediaSession.Token) {
        currentMedia = media
        displayedSource = sourceToken
        renderer = lyrics
        refresh()
    }

    private var filter = BluetoothLyricsStore.filter(context)
    private val observation = BluetoothLyricsStore.observe {
        filter = BluetoothLyricsStore.filter(context)
        refresh()
    }
    private val retry = Runnable { refresh() }
    private val expireTransition = Runnable { stopPublishing() }
    private var attempts = 0
    private var routes: BluetoothLyricsRoutes? = null
    private var session: BluetoothLyricsSession? = null
    private var publishedRoutes: BluetoothLyricsRoutePolicy.ActiveRoutes? = null
    private var publishedOutputs: Set<String>? = null
    private var publishedSource: MediaSession.Token? = null
    private var publishedSong: PlaybackLyricsKey? = null
        set(value) {
            val changed = (field == null) != (value == null)
            field = value
            if (changed) onPublicationChanged()
        }
    val isPublishing: Boolean get() = publishedSong != null
    private var wasPlaying = false
    private var checkPriorityAfter: Long? = null
    private val clock = BluetoothPlaybackClock()
    private val artwork = BluetoothArtworkLoader(context.applicationContext, onReady = ::refresh)

    fun refresh() {
        handler.removeCallbacks(retry)
        if (currentMedia.sourcePackage != APPLE_MUSIC ||
            MediaSourceStore.getSelectedPackage(context) != APPLE_MUSIC
        ) {
            stop()
            return
        }
        if (!filter.enabled || (filter.allowList && filter.selected.isEmpty()) ||
            !BluetoothLyricsRoutes.hasPermission(context)
        ) return releaseRoutes()
        try {
            val monitor = routes ?: BluetoothLyricsRoutes(context, ::refresh).also { routes = it }
            monitor.start()
            val active = monitor.activeRoutes(filter::allows) ?: return stopPublishing()
            val controllers = CurrentMediaReader.getActiveControllers(context)
            // Two Apple Music sessions can have identical metadata. Only the displayed session
            // may receive controls, even if the ordering of active controllers has changed.
            val source = controllers.firstOrNull {
                it.packageName == APPLE_MUSIC && it.sessionToken == displayedSource
            } ?: return stopPublishing()
            // A2DP can belong to another app when a phone supports separate audio outputs.
            if (controllers.any { it.isCompetingPlayer() }) return stopPublishing()
            val continuing = publishedRoutes == active && publishedSource == source.sessionToken
            if (publishedRoutes != null && !continuing) stopPublishing()
            val initial = source.playbackState ?: return stopPublishing()
            if (source.playbackInfo?.playbackType != MediaController.PlaybackInfo.PLAYBACK_TYPE_LOCAL ||
                (initial.state != PlaybackState.STATE_PLAYING &&
                    !(continuing && initial.state == PlaybackState.STATE_PAUSED))
            ) return stopPublishing()
            // The source can acquire a new AudioTrack on resume or track change. Re-establish
            // the proxy once then, never on every lyric or when another player has taken over.
            val song = currentMedia.playbackLyricsKey()
            val output = session ?: BluetoothLyricsSession(context, ::refresh).also { session = it }
            val restarting = attempts == 0 && continuing && initial.state == PlaybackState.STATE_PLAYING &&
                (((!wasPlaying || song != publishedSong) && !output.ownsMediaKeys()) || sourceRegainedPriority(source))
            if (!output.startAudio(restart = restarting)) return stopPublishing()
            val devices = output.routedDevices()
            // A new AudioTrack can take a few mixer cycles to report its output. Do not expose
            // metadata during that interval, and never wait with an old session still published.
            if (devices.isEmpty() && (restarting || !output.isPublished) && attempts++ < 8) {
                output.releaseSession()
                handler.postDelayed(retry, 60L)
                return
            }
            val outputs = monitor.routedAddresses(active, filter::allows, devices) ?: return stopPublishing()
            attempts = 0
            // Audio setup can cross a timestamp or track boundary. Read one final player
            // snapshot for the text, the deadline and the state exposed to Android.
            val playback = source.playbackState ?: return stopPublishing()
            // Take the artwork and the song identity from the same snapshot across rapid skips.
            val snapshot = source.metadata ?: return stopPublishing()
            val media = CurrentMediaReader.currentMediaFromController(source, playback, snapshot) ?: return stopPublishing()
            val type = source.playbackInfo?.playbackType
            val sameOutput = continuing && publishedOutputs == outputs
            if (!media.isPlaying && !sameOutput) return stopPublishing()
            if (!canPublish(currentMedia, media, type, playback.state)) {
                // A skip can update the player's track before the notification observer runs.
                // Removing the session here would also remove queued button presses. Keep its
                // controls only for the exact same validated player and physical outputs.
                if (!sameOutput || !output.isPublishingTo(devices) || !eligibleSource(media, type, playback.state)) {
                    return stopPublishing()
                }
                if (output.clearTrack()) {
                    clock.reset()
                    artwork.clear()
                    handler.postDelayed(expireTransition, 1_000L)
                    onPublicationChanged()
                }
                return
            }
            handler.removeCallbacks(expireTransition)
            if (song != publishedSong) {
                clock.reset()
                artwork.clear()
            }
            val cover = artwork.current(snapshot)
            val now = SystemClock.elapsedRealtime()
            val position = clock.sample(playback, now)
            val frame = position?.let { renderer?.bluetoothFrame(it) }
            output.publish(source, media.copy(positionMs = position ?: 0L), frame?.line, playback, cover, devices)
            if (!output.isPublished) return stopPublishing()
            if (media.isPlaying && (!wasPlaying || song != publishedSong)) checkPriorityAfter = now + 400L
            publishedRoutes = active
            publishedOutputs = outputs
            publishedSource = source.sessionToken
            publishedSong = song
            wasPlaying = media.isPlaying
            // Check a delayed player restart even during an instrumental intro or a long line.
            if (media.isPlaying) {
                val speed = playback.playbackSpeed.takeIf { it.isFinite() && it > 0f } ?: 1f
                val delay = listOfNotNull(
                    frame?.nextDelayMs?.let { kotlin.math.ceil(it / speed.toDouble()).toLong() },
                    checkPriorityAfter?.minus(now),
                ).minOrNull() ?: return
                val spent = SystemClock.elapsedRealtime() - now
                handler.postDelayed(retry, (delay - spent).coerceIn(1L, 60_000L))
            }
        } catch (_: RuntimeException) {
            // The selected session, permission or adapter can disappear during a binder call.
            stop()
        }
    }

    // Apple Music can start its own track after sending a track change. Check once,
    // without trying to displace a different app or repeatedly restarting the proxy.
    private fun sourceRegainedPriority(source: MediaController): Boolean {
        val deadline = checkPriorityAfter ?: return false
        if (SystemClock.elapsedRealtime() < deadline) return false
        checkPriorityAfter = null
        if (Build.VERSION.SDK_INT < 33) return false
        return runCatching {
            context.getSystemService(MediaSessionManager::class.java)?.mediaKeyEventSession == source.sessionToken
        }.getOrDefault(false)
    }

    private fun stopPublishing() {
        handler.removeCallbacks(retry)
        handler.removeCallbacks(expireTransition)
        artwork.clear()
        attempts = 0
        session?.close()
        session = null
        publishedRoutes = null
        publishedOutputs = null
        publishedSource = null
        publishedSong = null
        wasPlaying = false
        checkPriorityAfter = null
        clock.reset()
    }

    private fun releaseRoutes() {
        stopPublishing()
        routes?.close()
        routes = null
    }

    fun stop() {
        releaseRoutes()
        currentMedia = CurrentMediaInfo.Empty
        displayedSource = null
        renderer = null
    }

    override fun close() {
        observation.close()
        stop()
        artwork.close()
    }

    companion object {
        const val APPLE_MUSIC = "com.apple.android.music"

        internal fun MediaController.isCompetingPlayer() = packageName != APPLE_MUSIC &&
            playbackState?.state == PlaybackState.STATE_PLAYING &&
            playbackInfo?.playbackType != MediaController.PlaybackInfo.PLAYBACK_TYPE_REMOTE

        internal fun canPublish(
            displayed: CurrentMediaInfo,
            live: CurrentMediaInfo,
            playbackType: Int?,
            state: Int?,
        ): Boolean = displayed.sourcePackage == APPLE_MUSIC && eligibleSource(live, playbackType, state) &&
            displayed.playbackLyricsKey() == live.playbackLyricsKey()

        private fun eligibleSource(live: CurrentMediaInfo, playbackType: Int?, state: Int?): Boolean =
            live.sourcePackage == APPLE_MUSIC && !live.isEmpty &&
            playbackType == MediaController.PlaybackInfo.PLAYBACK_TYPE_LOCAL &&
            (state == PlaybackState.STATE_PLAYING || state == PlaybackState.STATE_PAUSED)
    }
}

/** Use every timestamped position, including small seeks. Some players omit positions on pause. */
internal class BluetoothPlaybackClock {
    private var anchor: PlaybackState? = null
    private var untimedPosition: Long? = null

    fun sample(state: PlaybackState, now: Long): Long? {
        val previous = anchor
        val untimed = state.position >= 0L && state.lastPositionUpdateTime <= 0L &&
            state.state == PlaybackState.STATE_PLAYING
        val current = when {
            state.position >= 0L && !untimed -> state
            state.position < 0L && previous == null -> return null
            previous != null && previous.state == state.state && previous.playbackSpeed == state.playbackSpeed &&
                (state.position < 0L || untimedPosition == state.position) -> previous
            else -> {
                val position = state.position.takeIf { it >= 0L }
                    ?: CurrentMediaReader.estimatedPositionMs(previous, now)
                PlaybackState.Builder(state).setState(state.state, position, state.playbackSpeed, now).build()
            }
        }
        anchor = current
        untimedPosition = state.position.takeIf { untimed }
        return CurrentMediaReader.estimatedPositionMs(current, now)
    }

    fun reset() {
        anchor = null
        untimedPosition = null
    }
}
