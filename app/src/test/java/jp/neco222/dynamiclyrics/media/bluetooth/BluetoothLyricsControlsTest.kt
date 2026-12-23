package jp.neco222.dynamiclyrics.media.bluetooth

import android.content.Context
import android.content.Intent
import android.media.session.MediaController
import android.media.session.MediaSession
import android.media.session.PlaybackState
import android.view.KeyEvent
import androidx.test.core.app.ApplicationProvider
import jp.neco222.dynamiclyrics.media.model.CurrentMediaInfo
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.Implementation
import org.robolectric.annotation.Implements
import org.robolectric.shadow.api.Shadow
import org.robolectric.shadows.ShadowMediaController
import org.robolectric.shadows.ShadowTransportControls
import org.robolectric.util.ReflectionHelpers

@RunWith(RobolectricTestRunner::class)
@Config(shadows = [BluetoothLyricsControlsTest.Player::class, BluetoothLyricsControlsTest.Controls::class])
class BluetoothLyricsControlsTest {
    @Implements(MediaController::class)
    class Player : ShadowMediaController() {
        val keys = mutableListOf<Pair<Int, Int>>()
        var accepts = true

        @Implementation
        protected fun dispatchMediaButtonEvent(event: KeyEvent): Boolean {
            keys += event.keyCode to event.action
            return accepts
        }
    }

    @Implements(MediaController.TransportControls::class)
    class Controls : ShadowTransportControls() {
        val commands = mutableListOf<String>()

        @Implementation override fun play() { commands += "play" }
        @Implementation override fun pause() { commands += "pause" }
        @Implementation override fun skipToNext() { commands += "next" }
        @Implementation override fun skipToPrevious() { commands += "previous" }
        @Implementation override fun stop() { commands += "stop" }
    }

    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val apple = MediaSession(context, "testApple")
    private val controller = MediaController(context, apple.sessionToken)
    private val player = Shadow.extract<Player>(controller)
    private val controls = Shadow.extract<Controls>(controller.transportControls)
    private val output = BluetoothLyricsSession(context) {}
    private val media = CurrentMediaInfo("com.apple.android.music", "Song", "Artist", "Album", 50_000, true, 400)
    private lateinit var callback: MediaSession.Callback

    @Before
    fun start() {
        player.setPackageName(media.sourcePackage)
        state(PlaybackState.STATE_PLAYING, 0L)
        assertTrue(output.startAudio())
        output.publish(controller, media, "line")
        val proxy = ReflectionHelpers.getField<MediaSession>(output, "proxy")
        val handler = ReflectionHelpers.getField<Any>(proxy, "mCallback")
        callback = ReflectionHelpers.getField(handler, "mCallback")
    }

    @After
    fun close() {
        output.close()
        apple.release()
    }

    private fun state(status: Int, actions: Long) {
        player.setPlaybackState(PlaybackState.Builder().setActions(actions)
            .setState(status, 400, if (status == PlaybackState.STATE_PLAYING) 1f else 0f).build())
    }

    private fun press(key: Int, action: Int, repeat: Int = 0) = callback.onMediaButtonEvent(
        Intent(Intent.ACTION_MEDIA_BUTTON).putExtra(Intent.EXTRA_KEY_EVENT, KeyEvent(10, 10, action, key, repeat))
    )

    private fun click(key: Int) {
        assertTrue(press(key, KeyEvent.ACTION_DOWN))
        assertTrue(press(key, KeyEvent.ACTION_UP))
    }

    @Test
    fun advertisesDedicatedButtonsEvenWhenThePlayerProvidesNoMask() {
        val state = ReflectionHelpers.getField<PlaybackState>(output, "playback")
        for (action in listOf(PlaybackState.ACTION_PLAY, PlaybackState.ACTION_PAUSE, PlaybackState.ACTION_PLAY_PAUSE,
            PlaybackState.ACTION_SKIP_TO_NEXT, PlaybackState.ACTION_SKIP_TO_PREVIOUS)) {
            assertEquals(action, state.actions and action)
        }
        assertEquals(0L, state.actions and PlaybackState.ACTION_SEEK_TO)
    }

    @Test
    fun dedicatedButtonsIssueOneTargetedCommandPerPressWithIncompleteActions() {
        click(KeyEvent.KEYCODE_MEDIA_PAUSE)
        click(KeyEvent.KEYCODE_MEDIA_PLAY)
        assertTrue(press(KeyEvent.KEYCODE_MEDIA_NEXT, KeyEvent.ACTION_DOWN))
        assertTrue(press(KeyEvent.KEYCODE_MEDIA_NEXT, KeyEvent.ACTION_DOWN, repeat = 1))
        assertTrue(press(KeyEvent.KEYCODE_MEDIA_NEXT, KeyEvent.ACTION_UP))
        click(KeyEvent.KEYCODE_MEDIA_PREVIOUS)
        state(PlaybackState.STATE_PLAYING, PlaybackState.ACTION_PLAY_PAUSE)
        click(KeyEvent.KEYCODE_MEDIA_PAUSE)
        assertEquals(listOf("pause", "play", "next", "previous", "pause"), controls.commands)
        assertTrue(player.keys.isEmpty())
    }

    @Test
    fun dedicatedButtonsDoNotDependOnWhetherThePlayerHandlesRawKeys() {
        state(PlaybackState.STATE_PLAYING, PlaybackState.ACTION_PLAY or PlaybackState.ACTION_PAUSE or
            PlaybackState.ACTION_SKIP_TO_NEXT or PlaybackState.ACTION_SKIP_TO_PREVIOUS)
        click(KeyEvent.KEYCODE_MEDIA_PAUSE)
        click(KeyEvent.KEYCODE_MEDIA_PLAY)
        click(KeyEvent.KEYCODE_MEDIA_NEXT)
        click(KeyEvent.KEYCODE_MEDIA_PREVIOUS)
        assertEquals(listOf("pause", "play", "next", "previous"), controls.commands)
        assertTrue(player.keys.isEmpty())
    }

    @Test
    fun headsetTogglesFollowTheSourceStateWhileTheProxyStillSaysPlaying() {
        click(KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE)
        state(PlaybackState.STATE_PAUSED, 0L)
        click(KeyEvent.KEYCODE_HEADSETHOOK)
        assertEquals(listOf("pause", "play"), controls.commands)
    }

    @Test
    fun supportedKeysPreserveDownAndUpEvenWhenPausingChangesTheAvailableActions() {
        state(PlaybackState.STATE_PLAYING, PlaybackState.ACTION_PAUSE)
        assertTrue(press(KeyEvent.KEYCODE_HEADSETHOOK, KeyEvent.ACTION_DOWN))
        state(PlaybackState.STATE_PAUSED, PlaybackState.ACTION_PLAY)
        assertTrue(press(KeyEvent.KEYCODE_HEADSETHOOK, KeyEvent.ACTION_UP))
        assertEquals(listOf(KeyEvent.KEYCODE_HEADSETHOOK to KeyEvent.ACTION_DOWN,
            KeyEvent.KEYCODE_HEADSETHOOK to KeyEvent.ACTION_UP), player.keys)
        assertTrue(controls.commands.isEmpty())
    }

    @Test
    fun declinedKeyFallsBackOnlyOnTheFirstDownAndNeverReachesTheProxy() {
        state(PlaybackState.STATE_PLAYING, PlaybackState.ACTION_PLAY_PAUSE)
        player.accepts = false
        click(KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE)
        assertEquals(listOf(KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE to KeyEvent.ACTION_DOWN), player.keys)
        assertEquals(listOf("pause"), controls.commands)
        val session = ReflectionHelpers.getField<MediaSession>(output, "proxy")
        assertTrue(Shadow.extract<Player>(session.controller).keys.isEmpty())
        assertTrue(Shadow.extract<Controls>(session.controller.transportControls).commands.isEmpty())
    }

    @Test
    fun heldSeekKeysKeepTheirRepeatEventsAndTheirRelease() {
        state(PlaybackState.STATE_PLAYING, PlaybackState.ACTION_FAST_FORWARD)
        val key = KeyEvent.KEYCODE_MEDIA_FAST_FORWARD
        assertTrue(press(key, KeyEvent.ACTION_DOWN))
        assertTrue(press(key, KeyEvent.ACTION_DOWN, repeat = 1))
        assertTrue(press(key, KeyEvent.ACTION_UP))
        assertEquals(listOf(key to KeyEvent.ACTION_DOWN, key to KeyEvent.ACTION_DOWN,
            key to KeyEvent.ACTION_UP), player.keys)
    }

    @Test
    fun toggleWithMissingStateCannotRestartPlayback() {
        player.setPlaybackState(null)
        assertFalse(press(KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE, KeyEvent.ACTION_DOWN))
        assertTrue(controls.commands.isEmpty())
        assertTrue(player.keys.isEmpty())
    }

    @Test
    fun ignoresForeignKeysAndStaleEventsAfterDisconnect() {
        assertFalse(press(KeyEvent.KEYCODE_VOLUME_UP, KeyEvent.ACTION_DOWN))
        assertFalse(callback.onMediaButtonEvent(Intent(Intent.ACTION_MEDIA_BUTTON)))
        assertFalse(callback.onMediaButtonEvent(Intent(Intent.ACTION_VIEW)))
        output.close()
        assertFalse(press(KeyEvent.KEYCODE_MEDIA_NEXT, KeyEvent.ACTION_DOWN))
        callback.onPause()
        assertTrue(controls.commands.isEmpty())
        assertTrue(player.keys.isEmpty())
    }
}
