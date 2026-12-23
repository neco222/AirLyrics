package jp.neco222.dynamiclyrics.media.bluetooth

import android.content.Intent
import android.media.session.MediaController
import android.media.session.MediaSession
import android.media.session.PlaybackState
import android.view.KeyEvent
import androidx.core.content.IntentCompat

internal val BLUETOOTH_TRANSPORT_ACTIONS = PlaybackState.ACTION_PLAY or PlaybackState.ACTION_PAUSE or
    PlaybackState.ACTION_PLAY_PAUSE or PlaybackState.ACTION_SKIP_TO_NEXT or PlaybackState.ACTION_SKIP_TO_PREVIOUS

/** Send only to the selected player's token. Global key dispatch would route back to this session. */
internal class BluetoothLyricsCallback(
    private val controller: MediaController,
    private val isCurrent: () -> Boolean,
) : MediaSession.Callback() {
    private val forwardedKeys = mutableSetOf<Int>()

    override fun onMediaButtonEvent(mediaButtonIntent: Intent): Boolean {
        if (!isCurrent() || mediaButtonIntent.action != Intent.ACTION_MEDIA_BUTTON) return false
        val event = IntentCompat.getParcelableExtra(
            mediaButtonIntent, Intent.EXTRA_KEY_EVENT, KeyEvent::class.java
        ) ?: return false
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
            // A pause may already have changed the actions since the key went down.
            if (forwardedKeys.remove(key)) sendKey(event)
            return true
        }
        if (event.action != KeyEvent.ACTION_DOWN) return false
        val seekKey = action == PlaybackState.ACTION_FAST_FORWARD || action == PlaybackState.ACTION_REWIND
        if (event.repeatCount > 0) {
            if (seekKey && key in forwardedKeys) sendKey(event)
            return true
        }
        forwardedKeys.remove(key)
        if (action == PlaybackState.ACTION_PLAY_PAUSE || seekKey) {
            val state = runCatching { controller.playbackState }.getOrNull() ?: return false
            val playing = state.state == PlaybackState.STATE_PLAYING
            val toggle = if (playing) PlaybackState.ACTION_PAUSE else PlaybackState.ACTION_PLAY
            val supported = if (seekKey) action else action or toggle
            // Preserve headset multi-tap and held seek gestures when supported by the player.
            if (state.actions and supported != 0L && sendKey(event)) {
                forwardedKeys.add(key)
            } else if (seekKey) {
                if (action == PlaybackState.ACTION_FAST_FORWARD) onFastForward() else onRewind()
            } else if (playing) {
                onPause()
            } else if (state.state == PlaybackState.STATE_PAUSED) {
                onPlay()
            }
            return true
        }
        // A successful key dispatch only confirms delivery to Android. Use the player's
        // dedicated command once, even if its action mask is temporarily incomplete.
        when (action) {
            PlaybackState.ACTION_PLAY -> onPlay()
            PlaybackState.ACTION_PAUSE -> onPause()
            PlaybackState.ACTION_SKIP_TO_NEXT -> onSkipToNext()
            PlaybackState.ACTION_SKIP_TO_PREVIOUS -> onSkipToPrevious()
            PlaybackState.ACTION_STOP -> onStop()
        }
        return true
    }

    private fun sendKey(event: KeyEvent) =
        runCatching { controller.dispatchMediaButtonEvent(event) }.getOrDefault(false)

    private inline fun forward(command: MediaController.TransportControls.() -> Unit) {
        if (isCurrent()) runCatching { controller.transportControls.command() }
    }

    override fun onPlay() = forward { play() }
    override fun onPause() = forward { pause() }
    override fun onSkipToNext() = forward { skipToNext() }
    override fun onSkipToPrevious() = forward { skipToPrevious() }
    override fun onSeekTo(pos: Long) = forward { seekTo(pos.coerceAtLeast(0)) }
    override fun onStop() = forward { stop() }
    override fun onFastForward() = forward { fastForward() }
    override fun onRewind() = forward { rewind() }
}
