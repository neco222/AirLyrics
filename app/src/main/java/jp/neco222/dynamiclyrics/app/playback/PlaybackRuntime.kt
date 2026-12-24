package jp.neco222.dynamiclyrics.app.playback

import android.content.Context
import android.media.MediaMetadata
import android.media.session.MediaController
import android.media.session.MediaSession
import android.media.session.PlaybackState
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import jp.neco222.dynamiclyrics.discord.DiscordFrame
import jp.neco222.dynamiclyrics.floating.BluetoothLyricsRelay
import jp.neco222.dynamiclyrics.floating.BluetoothPlaybackClock
import jp.neco222.dynamiclyrics.floating.FloatingLyricsRenderer
import jp.neco222.dynamiclyrics.floating.FloatingLyricsService
import jp.neco222.dynamiclyrics.floating.PlaybackLyricsKey
import jp.neco222.dynamiclyrics.floating.playbackLyricsKey
import jp.neco222.dynamiclyrics.floating.shouldObserveSelectedMedia
import jp.neco222.dynamiclyrics.media.CurrentMediaReader
import jp.neco222.dynamiclyrics.media.MediaArtwork
import jp.neco222.dynamiclyrics.media.MediaSourceStore
import jp.neco222.dynamiclyrics.media.bluetooth.BluetoothArtworkLoader
import jp.neco222.dynamiclyrics.media.bluetooth.decodeBluetoothArtwork
import jp.neco222.dynamiclyrics.media.model.CurrentMediaInfo
import jp.neco222.dynamiclyrics.ui.model.NowPlayingUi
import java.util.UUID
import kotlin.math.ceil
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

/**
 * One playback clock per application. Only the notification listener supplies sessions. A window
 * can lend us its exact rendered timeline, but closing a window never owns a Bluetooth or Discord
 * connection. No receiver, token or third-party session is needed to render a local lyrics file.
 */
internal class PlaybackRuntime(private val app: Context) {
    private val main = Handler(Looper.getMainLooper())
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private val display = MutableStateFlow(NowPlayingUi())
    val nowPlaying = display.asStateFlow()
    private val refresh = Runnable { sync() }
    private val tick = Runnable { render() }
    private val headless = PlaybackLyrics(app, main, ::invalidate)
    private var overlay: FloatingLyricsService? = null
    private var controllers = emptyMap<String, MediaController>()
    private var current: Snapshot? = null
    private val clock = BluetoothPlaybackClock()
    private val bluetooth = BluetoothLyricsRelay(app, main, ::invalidate)
    val discord = DiscordController(app, scope, onChanged = ::invalidate)
    private var artwork: BluetoothArtworkLoader? = null
    private var lastBluetoothCheck = 0L

    private class Snapshot(
        val key: PlaybackLyricsKey,
        val token: MediaSession.Token,
        val id: String,
        val media: CurrentMediaInfo,
        val state: PlaybackState,
        val metadata: MediaMetadata,
        val timeline: FloatingLyricsRenderer?,
        val loading: Boolean,
    )

    init {
        // Both stores have process lifetime. A background listener may outlive every Activity.
        MediaSourceStore.observe {
            val enabled = MediaSourceStore.isDetectionEnabled(app)
            discord.systemChanged(enabled)
            if (!enabled) {
                controllers = emptyMap()
                stop()
            } else invalidate()
        }
        scope.launch {
            display.subscriptionCount.map { it > 0 }.distinctUntilChanged().collect { invalidate() }
        }
    }

    fun controllersChanged(value: Map<String, MediaController>) {
        controllers = value
        if (value.isEmpty()) stop() else invalidate()
    }

    fun overlayChanged(service: FloatingLyricsService, active: Boolean) {
        if (active) {
            overlay = service
            headless.suspendLookup()
        } else if (overlay === service) {
            overlay = null
        }
        invalidate()
    }

    fun reloadLyrics() = headless.reload()

    fun offsetChanged() {
        headless.updateOffset()
        invalidate()
    }

    fun invalidate() {
        main.removeCallbacks(refresh)
        main.post(refresh)
    }

    private fun sync() {
        main.removeCallbacks(tick)
        val source = MediaSourceStore.getSelectedPackage(app)
        val controller = controllers[source] ?: return stop()
        val (metadata, state) = try {
            (controller.metadata ?: return stop()) to (controller.playbackState ?: return stop())
        } catch (_: RuntimeException) {
            return stop()
        }
        if (state.state == PlaybackState.STATE_NONE || state.state == PlaybackState.STATE_STOPPED ||
            state.state == PlaybackState.STATE_ERROR) return stop()
        val media = CurrentMediaReader.currentMediaFromController(controller, state, metadata) ?: return stop()
        val key = media.playbackLyricsKey()
        val previous = current?.takeIf { it.key == key && it.token == controller.sessionToken }
        if (previous == null) {
            clearArtwork()
            clock.reset()
        }
        val mirror = overlay?.takeIf { it.shouldObserveSelectedMedia() && it.selectedSourcePackage == source }
        val needsLyrics = bluetooth.isPublishing || discord.shouldShare(media.isPlaying) ||
            display.subscriptionCount.value > 0
        headless.track(media, needsLookup = mirror == null && needsLyrics)
        val timeline: FloatingLyricsRenderer?
        val loading: Boolean
        if (mirror != null) {
            // Metadata and the matching overlay broadcast can arrive in either order.
            timeline = mirror.renderer.takeIf { mirror.currentMedia.playbackLyricsKey() == key }
            loading = timeline == null || mirror.activeLyricsLookupRequestKey != null
        } else if (needsLyrics) {
            timeline = headless.renderer
            loading = headless.loading
        } else {
            timeline = null
            loading = false
        }
        // An opaque, stable recording ID avoids transmitting player-specific URIs and local paths.
        val id = previous?.id ?: UUID.nameUUIDFromBytes(key.value.toByteArray()).toString()
        current = Snapshot(key, controller.sessionToken, id, media, state, metadata, timeline, loading)
        bluetooth.update(media, timeline, controller.sessionToken)
        lastBluetoothCheck = SystemClock.elapsedRealtime()
        render()
    }

    private fun render() {
        main.removeCallbacks(tick)
        val snapshot = current ?: return
        val media = snapshot.media
        if (MediaSourceStore.getSelectedPackage(app) != media.sourcePackage) return stop()
        val state = snapshot.state
        val duration = media.durationMs.coerceAtLeast(0)
        val sample = clock.sample(state, SystemClock.elapsedRealtime())
        val position = (sample ?: 0L).let { if (duration > 0) it.coerceAtMost(duration) else it }
        val ended = duration > 0 && position >= duration
        val speed = state.playbackSpeed.takeIf { it.isFinite() && it > 0f } ?: 1f
        val frame = snapshot.timeline?.takeUnless { sample == null }
            ?.mediaFrame(position)
        val onScreen = display.subscriptionCount.value > 0
        if (onScreen) {
            display.value = NowPlayingUi(
                media.sourcePackage, media.title, media.album, media.isPlaying && !ended, position,
                duration, snapshot.loading, frame?.previous, frame?.current, frame?.next, frame?.credit,
                artist = media.artist,
            )
        } else display.value = NowPlayingUi()
        if (!ended && discord.shouldShare(media.isPlaying)) {
            val loader = artwork ?: publicArtworkLoader(media.sourcePackage).also { artwork = it }
            discord.update(
                DiscordFrame(
                    snapshot.id, media.title, media.artist, media.album, position, duration, media.isPlaying,
                    frame?.takeIf { it.shareable }?.current, loader.current(snapshot.metadata), speed, frame?.timestampMs,
                )
            )
        } else {
            clearArtwork()
            // An expired pause goes quiet without clearing the server's last update.
            if (ended || !discord.canPublish) discord.stop()
        }
        if (ended) {
            bluetooth.stop()
            return
        }
        val watchBluetooth = bluetooth.isPublishing && media.isPlaying
        val watchDiscord = discord.shouldShare(media.isPlaying)
        if (!onScreen && !watchDiscord && !watchBluetooth) return
        if (watchBluetooth && SystemClock.elapsedRealtime() - lastBluetoothCheck >= 2_000L) {
            bluetooth.update(media, snapshot.timeline, snapshot.token)
            lastBluetoothCheck = SystemClock.elapsedRealtime()
        }
        val nextPoll = when {
            onScreen && media.isPlaying -> 250L
            watchDiscord -> 1_000L
            watchBluetooth -> 2_000L
            else -> return
        }
        val boundary = if (media.isPlaying && sample != null) {
            listOfNotNull(frame?.delayMs, (duration - position).takeIf { it > 0 }).minOrNull()
                ?.let { ceil(it / speed.toDouble()).toLong().coerceAtLeast(1L) }
        } else null
        main.postDelayed(tick, minOf(nextPoll, boundary ?: nextPoll))
    }

    private fun publicArtworkLoader(player: String) = BluetoothArtworkLoader(
        app,
        decode = { context, image ->
            // A foreign session must not turn a file path or another provider's private URI
            // into a public upload. The thumbnail is re-encoded without source metadata.
            val owned = when (image) {
                is MediaArtwork.BitmapImage -> true
                is MediaArtwork.UriImage -> when (image.uri.scheme) {
                    "android.resource" -> image.uri.authority == player
                    "content" -> image.uri.authority?.let {
                        context.packageManager.resolveContentProvider(it, 0)?.packageName == player
                    } == true
                    else -> false
                }
            }
            if (owned) decodeBluetoothArtwork(context, image) else null
        },
        onReady = ::invalidate,
    )

    private fun clearArtwork() {
        artwork?.close()
        artwork = null
    }

    private fun stop() {
        main.removeCallbacks(tick)
        main.removeCallbacks(refresh)
        current = null
        clock.reset()
        headless.clear()
        clearArtwork()
        bluetooth.stop()
        discord.stop()
        display.value = NowPlayingUi()
    }
}
