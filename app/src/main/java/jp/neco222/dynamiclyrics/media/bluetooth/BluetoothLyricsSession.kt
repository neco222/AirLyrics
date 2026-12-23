package jp.neco222.dynamiclyrics.media.bluetooth

import android.content.Context
import android.graphics.Bitmap
import android.media.AudioAttributes
import android.media.AudioDeviceInfo
import android.media.AudioFormat
import android.media.AudioRouting
import android.media.AudioTrack
import android.media.MediaDescription
import android.media.MediaMetadata
import android.media.session.MediaController
import android.media.session.MediaSession
import android.media.session.MediaSessionManager
import android.media.session.PlaybackState
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import androidx.annotation.MainThread
import jp.neco222.dynamiclyrics.media.model.CurrentMediaInfo

/** The owner checks the actual audio route before publishing any song information. */
@MainThread
internal class BluetoothLyricsSession(
    context: Context,
    private val onRouteChanged: () -> Unit,
) : AutoCloseable {
    private val app = context.applicationContext
    private val mainHandler = Handler(Looper.getMainLooper())
    private val attributes = AudioAttributes.Builder()
        .setUsage(AudioAttributes.USAGE_MEDIA)
        .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
        .build()

    private var audio: AudioTrack? = null
    private var proxy: MediaSession? = null
    private var controls: BluetoothLyricsCallback? = null
    private var outputIds = emptySet<Int>()
    private var sourceToken: MediaSession.Token? = null
    private var metadata: BluetoothLyricsMetadata? = null
    private var rejectedArtwork: Bitmap? = null
    private var playback: PlaybackState? = null
    private var itemId = 0L
    val isPublished: Boolean get() = proxy?.isActive == true

    fun isPublishingTo(devices: List<AudioDeviceInfo>): Boolean =
        isPublished && outputIds.isNotEmpty() && outputIds == devices.map { it.id }.toSet()

    /** Drop the previous song without discarding media keys waiting on the main looper. */
    fun clearTrack(): Boolean {
        val session = proxy ?: return false
        if (metadata == null) return false
        controls?.observePlayback(null, songChanged = true)
        metadata = null
        rejectedArtwork = null
        session.setMetadata(null)
        session.setQueue(null)
        return true
    }

    fun ownsMediaKeys(): Boolean {
        val token = proxy?.sessionToken ?: return false
        if (Build.VERSION.SDK_INT < 33) return false
        return runCatching {
            app.getSystemService(MediaSessionManager::class.java)?.mediaKeyEventSession == token
        }.getOrDefault(false)
    }

    private val routeListener = AudioRouting.OnRoutingChangedListener { routing ->
        // Discard callbacks queued before close() or a track replacement.
        if (routing === audio) {
            // A new listener also reports the existing route. Keep its session and button
            // callback until the output really changes. The owner rechecks the full filter.
            val current = routedDevices().map { it.id }.toSet()
            if (current.isEmpty() || current != outputIds) releaseSession()
            onRouteChanged()
        }
    }

    fun startAudio(restart: Boolean = false): Boolean {
        try {
            val current = audio
            if (current != null && current.isRunning()) {
                if (!restart) return true
                // Rapid pause/play on one track may be coalesced by AudioPlayerStateMonitor.
                // Give the new playback start its own player ID while retaining the controls.
                releaseAudio()
            } else close()
            // Static PCM loops in the audio system. No focus request, volume or route changes.
            val frames = 16_000
            val silence = ByteArray(frames * Short.SIZE_BYTES)
            val format = AudioFormat.Builder()
                .setSampleRate(frames)
                .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                .build()
            val track = AudioTrack.Builder()
                .setAudioAttributes(attributes)
                .setAudioFormat(format)
                .setTransferMode(AudioTrack.MODE_STATIC)
                .setBufferSizeInBytes(silence.size)
                .build()
            audio = track
            // MODE_STATIC is not initialized until the first successful write.
            check(track.write(silence, 0, silence.size) == silence.size)
            check(track.setLoopPoints(0, frames, -1) == AudioTrack.SUCCESS)
            track.addOnRoutingChangedListener(routeListener, mainHandler)
            track.play()
            check(track.isRunning())
            return true
        } catch (_: RuntimeException) {
            close()
            return false
        }
    }

    private fun AudioTrack.isRunning() =
        state == AudioTrack.STATE_INITIALIZED && playState == AudioTrack.PLAYSTATE_PLAYING

    fun routedDevices(): List<AudioDeviceInfo> {
        val track = audio ?: return emptyList()
        return try {
            check(track.isRunning())
            if (Build.VERSION.SDK_INT >= 36) {
                track.routedDevices
            } else {
                listOfNotNull(track.routedDevice)
            }
        } catch (_: RuntimeException) {
            close()
            emptyList()
        }
    }

    fun publish(
        controller: MediaController,
        media: CurrentMediaInfo,
        lyric: String?,
        sourceState: PlaybackState? = controller.playbackState,
        artwork: Bitmap? = null,
        devices: List<AudioDeviceInfo> = routedDevices(),
    ) {
        try {
            if (audio?.isRunning() != true || controller.packageName != media.sourcePackage ||
                media.sourcePackage == app.packageName || media.isEmpty
            ) {
                close()
                return
            }
            if (sourceToken != controller.sessionToken) releaseSession()
            val session = proxy ?: createSession(controller)
            outputIds = devices.map { it.id }.toSet()
            if (artwork !== rejectedArtwork) rejectedArtwork = null
            val next = BluetoothLyricsMetadata.from(media, lyric, artwork.takeIf { rejectedArtwork == null })
            controls?.observePlayback(
                sourceState,
                songChanged = metadata?.artist != next.artist || metadata?.album != next.album ||
                    metadata?.durationMs != next.durationMs,
            )
            if (next != metadata) {
                itemId++
                metadata = try {
                    session.writeItem(next)
                } catch (error: RuntimeException) {
                    // A failed queue write can follow a successful metadata write. Replace both
                    // under the same ID and avoid retrying this bitmap on every lyric tick.
                    rejectedArtwork = next.artwork ?: throw error
                    session.writeItem(next.copy(artwork = null))
                }
            }
            val state = bluetoothPlaybackState(media, sourceState, itemId)
            if (!state.matches(playback)) {
                session.setPlaybackState(state)
                playback = state
            }
            if (!session.isActive) session.isActive = true
        } catch (_: RuntimeException) {
            // A disappearing controller or failed framework call must not leave stale lyrics.
            close()
        }
    }

    private fun MediaSession.writeItem(item: BluetoothLyricsMetadata): BluetoothLyricsMetadata {
        setMetadata(item.asMetadata(itemId))
        setQueue(listOf(item.asQueueItem(itemId)))
        return item
    }

    private fun createSession(controller: MediaController): MediaSession {
        val session = MediaSession(app, "DynamicLyrics Bluetooth")
        proxy = session
        sourceToken = controller.sessionToken
        session.setExtras(Bundle().apply { putBoolean(PROXY_MARKER, true) })
        session.setPlaybackToLocal(attributes)
        controls = BluetoothLyricsCallback(controller) { proxy === session && session.isActive }
        session.setCallback(controls, mainHandler)
        return session
    }

    internal fun releaseSession() {
        val session = proxy ?: return
        proxy = null
        controls?.close()
        controls = null
        outputIds = emptySet()
        sourceToken = null
        metadata = null
        rejectedArtwork = null
        playback = null
        runCatching { session.isActive = false }
        runCatching { session.setCallback(null) }
        runCatching { session.release() }
    }

    override fun close() {
        releaseSession()
        releaseAudio()
    }

    private fun releaseAudio() {
        val track = audio ?: return
        audio = null
        runCatching { track.removeOnRoutingChangedListener(routeListener) }
        runCatching { if (track.isRunning()) track.stop() }
        runCatching { track.release() }
    }

    companion object {
        internal const val PROXY_MARKER = "bluetoothLyricsOutput"

        fun isOutput(context: Context, controller: MediaController): Boolean =
            controller.packageName == context.packageName && runCatching {
                controller.extras?.getBoolean(PROXY_MARKER) == true
            }.getOrDefault(true)
    }
}

/** A seek, pause or position tick alone does not make a new AVRCP track. */
internal data class BluetoothLyricsMetadata(
    val title: String,
    val artist: String,
    val album: String,
    val durationMs: Long,
    val artwork: Bitmap? = null,
) {
    companion object {
        fun from(media: CurrentMediaInfo, lyric: String?, artwork: Bitmap? = null) = BluetoothLyricsMetadata(
            title = lyric.orEmpty(),
            artist = listOf(media.title, media.artist).filter { it.isNotBlank() }.joinToString("・"),
            album = media.album,
            durationMs = media.durationMs.coerceAtLeast(0),
            artwork = artwork?.takeUnless { it.isRecycled },
        )
    }

    fun asMetadata(id: Long): MediaMetadata = MediaMetadata.Builder()
        .putString(MediaMetadata.METADATA_KEY_MEDIA_ID, id.toString())
        .putString(MediaMetadata.METADATA_KEY_TITLE, title)
        .putString(MediaMetadata.METADATA_KEY_DISPLAY_TITLE, title)
        .putString(MediaMetadata.METADATA_KEY_ARTIST, artist)
        .putString(MediaMetadata.METADATA_KEY_DISPLAY_SUBTITLE, artist)
        .putString(MediaMetadata.METADATA_KEY_ALBUM, album)
        .putLong(MediaMetadata.METADATA_KEY_DURATION, durationMs)
        .apply {
            artwork?.let {
                putBitmap(MediaMetadata.METADATA_KEY_ART, it)
                putBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART, it)
            }
        }
        .build()

    // MediaMetadata.description can substitute the artist for an intentionally empty title.
    fun asQueueItem(id: Long) = MediaSession.QueueItem(
        MediaDescription.Builder()
            .setMediaId(id.toString())
            .setTitle(title)
            .setSubtitle(artist)
            .setDescription(album)
            .apply { artwork?.let { setIconBitmap(it) } }
            // Android's Bluetooth stack compares the queue item with the active metadata.
            .setExtras(Bundle().apply { putLong(MediaMetadata.METADATA_KEY_DURATION, durationMs) })
            .build(),
        id,
    )
}

internal fun bluetoothPlaybackState(
    media: CurrentMediaInfo,
    source: PlaybackState?,
    itemId: Long,
): PlaybackState {
    // A controller can advertise only a toggle or briefly report no actions at all.
    // Keep the remote's dedicated keys available while the relay can forward them.
    val optional = PlaybackState.ACTION_SEEK_TO or PlaybackState.ACTION_STOP or
        PlaybackState.ACTION_FAST_FORWARD or PlaybackState.ACTION_REWIND
    val speed = if (media.isPlaying) source?.playbackSpeed?.takeIf { it > 0f } ?: 1f else 0f
    return PlaybackState.Builder()
        .setActiveQueueItemId(itemId)
        .setActions(BLUETOOTH_TRANSPORT_ACTIONS or ((source?.actions ?: 0L) and optional))
        .setState(
            if (media.isPlaying) PlaybackState.STATE_PLAYING else PlaybackState.STATE_PAUSED,
            media.positionMs.coerceAtLeast(0),
            speed,
        )
        .build()
}

private fun PlaybackState.matches(other: PlaybackState?) =
    other != null && state == other.state && position == other.position &&
        playbackSpeed == other.playbackSpeed && actions == other.actions &&
        activeQueueItemId == other.activeQueueItemId
