package jp.neco222.dynamiclyrics.media.bluetooth

import android.content.Intent
import android.media.MediaMetadata
import android.media.session.MediaController
import android.media.session.MediaSession
import android.media.session.PlaybackState
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.KeyEvent
import androidx.core.content.IntentCompat

internal val BLUETOOTH_TRANSPORT_ACTIONS = PlaybackState.ACTION_PLAY or PlaybackState.ACTION_PAUSE or
    PlaybackState.ACTION_PLAY_PAUSE or PlaybackState.ACTION_SKIP_TO_NEXT or PlaybackState.ACTION_SKIP_TO_PREVIOUS

/** Forward to the source token only. Global key dispatch would select the lyrics session again. */
internal class BluetoothLyricsCallback(
    private val controller: MediaController,
    private val isCurrent: () -> Boolean,
) : MediaSession.Callback() {
    private val handler = Handler(Looper.getMainLooper())
    private val held = mutableSetOf<Int>()
    private var pending: PlaybackCheck? = null

    // Delivery to the session does not confirm playback. Only the explicit play/pause
    // operations are idempotent. Never repeat a toggle, next or previous on a timeout.
    private data class PlaybackCheck(
        val requestedAt: Long,
        val before: Int,
        val queueId: Long,
        val track: Track,
    )

    // Keep only the source identity during the check, never the album art or a lyric line.
    private data class Track(
        val id: String?,
        val title: String?,
        val artist: String?,
        val album: String?,
        val duration: Long,
    )

    private fun track() = runCatching {
        controller.metadata?.let {
            Track(
                it.getString(MediaMetadata.METADATA_KEY_MEDIA_ID),
                it.getString(MediaMetadata.METADATA_KEY_TITLE),
                it.getString(MediaMetadata.METADATA_KEY_ARTIST),
                it.getString(MediaMetadata.METADATA_KEY_ALBUM),
                it.getLong(MediaMetadata.METADATA_KEY_DURATION),
            )
        }
    }.getOrNull()

    private val checkPlayback = Runnable {
        val check = pending ?: return@Runnable
        pending = null
        // Handler delays can span screen-off sleep. Never resume or pause an old request.
        if (!isCurrent() || SystemClock.elapsedRealtime() - check.requestedAt > 2 * RESPONSE_MS) return@Runnable
        val live = playback() ?: return@Runnable
        if (live.state != check.before || live.activeQueueItemId != check.queueId || track() != check.track) {
            return@Runnable
        }
        if (live.state == PlaybackState.STATE_PLAYING) forward { pause() } else forward { play() }
    }

    fun observePlayback(state: PlaybackState?, songChanged: Boolean) {
        val check = pending ?: return
        if (songChanged || state?.state != check.before || state.activeQueueItemId != check.queueId) cancelCheck()
    }

    private fun cancelCheck() {
        handler.removeCallbacks(checkPlayback)
        pending = null
    }

    fun close() {
        cancelCheck()
        held.clear()
    }

    override fun onMediaButtonEvent(mediaButtonIntent: Intent): Boolean {
        if (!isCurrent() || mediaButtonIntent.action != Intent.ACTION_MEDIA_BUTTON) return false
        val event = IntentCompat.getParcelableExtra(
            mediaButtonIntent, Intent.EXTRA_KEY_EVENT, KeyEvent::class.java
        ) ?: return false
        return handle(event)
    }

    private fun handle(event: KeyEvent): Boolean {
        val key = event.keyCode
        val action = when (key) {
            KeyEvent.KEYCODE_MEDIA_PLAY -> PlaybackState.ACTION_PLAY
            KeyEvent.KEYCODE_MEDIA_PAUSE -> PlaybackState.ACTION_PAUSE
            KeyEvent.KEYCODE_HEADSETHOOK, KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE -> PlaybackState.ACTION_PLAY_PAUSE
            KeyEvent.KEYCODE_MEDIA_NEXT -> PlaybackState.ACTION_SKIP_TO_NEXT
            KeyEvent.KEYCODE_MEDIA_PREVIOUS -> PlaybackState.ACTION_SKIP_TO_PREVIOUS
            KeyEvent.KEYCODE_MEDIA_STOP -> PlaybackState.ACTION_STOP
            KeyEvent.KEYCODE_MEDIA_FAST_FORWARD -> PlaybackState.ACTION_FAST_FORWARD
            KeyEvent.KEYCODE_MEDIA_REWIND -> PlaybackState.ACTION_REWIND
            else -> return false
        }
        if (event.action == KeyEvent.ACTION_UP) {
            // Match the actual DOWN even if the actions changed while the button was held.
            if (held.remove(key)) sendKey(event)
            return true
        }
        if (event.action != KeyEvent.ACTION_DOWN) return false
        val seekKey = action == PlaybackState.ACTION_FAST_FORWARD || action == PlaybackState.ACTION_REWIND
        if (event.repeatCount > 0) {
            if (seekKey && key in held) sendKey(event)
            return true
        }
        held.remove(key)
        cancelCheck()
        val state = playback()
        val playing = state?.state == PlaybackState.STATE_PLAYING
        val paused = state?.state == PlaybackState.STATE_PAUSED
        val toggle = action == PlaybackState.ACTION_PLAY_PAUSE
        if (toggle && !playing && !paused) return false

        val actions = state?.actions ?: 0L
        val direction = if (playing) PlaybackState.ACTION_PAUSE else PlaybackState.ACTION_PLAY
        val supported = if (toggle) action or direction else action
        // A pair of explicit PAUSE presses must not become two toggles. Android can
        // interpret those as a double-tap to skip a song. Only pass through real toggles.
        if (action != PlaybackState.ACTION_STOP && actions and supported != 0L) {
            val changing = (paused && action == PlaybackState.ACTION_PLAY) ||
                (playing && action == PlaybackState.ACTION_PAUSE)
            val check = if (changing) track()?.let {
                PlaybackCheck(SystemClock.elapsedRealtime(), state.state, state.activeQueueItemId, it)
            } else null
            when (sendKey(event)) {
                true -> {
                    held.add(key)
                    if (check != null) {
                        pending = check
                        handler.postDelayed(checkPlayback, RESPONSE_MS)
                    }
                    return true
                }
                null -> return true // Unknown delivery. Do not risk a second skip.
                false -> Unit
            }
        }
        // The player does not advertise this key or Android rejected delivery synchronously.
        // Use exactly one explicit command, never an extra command on UP or a repeated DOWN.
        forward {
            when (action) {
                PlaybackState.ACTION_PLAY -> play()
                PlaybackState.ACTION_PAUSE -> pause()
                PlaybackState.ACTION_PLAY_PAUSE -> if (playing) pause() else play()
                PlaybackState.ACTION_SKIP_TO_NEXT -> skipToNext()
                PlaybackState.ACTION_SKIP_TO_PREVIOUS -> skipToPrevious()
                PlaybackState.ACTION_STOP -> stop()
                PlaybackState.ACTION_FAST_FORWARD -> fastForward()
                PlaybackState.ACTION_REWIND -> rewind()
            }
        }
        return true
    }

    private fun playback() = runCatching { controller.playbackState }.getOrNull()

    private fun sendKey(event: KeyEvent) =
        runCatching { controller.dispatchMediaButtonEvent(event) }.getOrNull()

    private inline fun forward(command: MediaController.TransportControls.() -> Unit) {
        if (isCurrent()) runCatching { controller.transportControls.command() }
    }

    // Some Bluetooth stacks invoke a transport callback instead of a media button callback.
    private fun click(key: Int) {
        if (!isCurrent()) return
        val now = SystemClock.uptimeMillis()
        val down = KeyEvent(now, now, KeyEvent.ACTION_DOWN, key, 0)
        handle(down)
        handle(KeyEvent.changeAction(down, KeyEvent.ACTION_UP))
    }

    override fun onPlay() = click(KeyEvent.KEYCODE_MEDIA_PLAY)
    override fun onPause() = click(KeyEvent.KEYCODE_MEDIA_PAUSE)
    override fun onSkipToNext() = click(KeyEvent.KEYCODE_MEDIA_NEXT)
    override fun onSkipToPrevious() = click(KeyEvent.KEYCODE_MEDIA_PREVIOUS)
    override fun onSeekTo(pos: Long) {
        cancelCheck()
        forward { seekTo(pos.coerceAtLeast(0)) }
    }
    override fun onStop() = click(KeyEvent.KEYCODE_MEDIA_STOP)
    override fun onFastForward() {
        cancelCheck()
        forward { fastForward() }
    }
    override fun onRewind() {
        cancelCheck()
        forward { rewind() }
    }

    private companion object {
        const val RESPONSE_MS = 1_000L
    }
}
