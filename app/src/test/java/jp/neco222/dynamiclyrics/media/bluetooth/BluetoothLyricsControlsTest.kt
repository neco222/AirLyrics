package jp.neco222.dynamiclyrics.media.bluetooth

import android.content.Context
import android.content.Intent
import android.media.MediaMetadata
import android.media.session.MediaController
import android.media.session.MediaSession
import android.media.session.PlaybackState
import android.os.Looper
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
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.Implementation
import org.robolectric.annotation.Implements
import org.robolectric.shadow.api.Shadow
import org.robolectric.shadows.ShadowMediaController
import org.robolectric.shadows.ShadowSystemClock
import org.robolectric.shadows.ShadowTransportControls
import org.robolectric.util.ReflectionHelpers
import java.time.Duration

@RunWith(RobolectricTestRunner::class)
@Config(shadows = [BluetoothLyricsControlsTest.Player::class, BluetoothLyricsControlsTest.Controls::class])
class BluetoothLyricsControlsTest {
    @Implements(MediaController::class)
    class Player : ShadowMediaController() {
        val keys = mutableListOf<Pair<Int, Int>>()
        var accepts = true
        var failAfterDispatch = false

        @Implementation
        protected fun dispatchMediaButtonEvent(event: KeyEvent): Boolean {
            keys += event.keyCode to event.action
            check(!failAfterDispatch)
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
        setTrack("track-one")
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

    private fun setTrack(id: String) {
        player.setMetadata(MediaMetadata.Builder().putString(MediaMetadata.METADATA_KEY_TITLE, media.title)
            .putString(MediaMetadata.METADATA_KEY_MEDIA_ID, id).build())
    }

    private fun state(status: Int, actions: Long, queueId: Long = 1L) {
        player.setPlaybackState(PlaybackState.Builder().setActions(actions).setActiveQueueItemId(queueId)
            .setState(status, 400, if (status == PlaybackState.STATE_PLAYING) 1f else 0f).build())
    }

    private fun press(key: Int, action: Int, repeat: Int = 0) = callback.onMediaButtonEvent(
        Intent(Intent.ACTION_MEDIA_BUTTON).putExtra(Intent.EXTRA_KEY_EVENT, KeyEvent(10, 10, action, key, repeat))
    )

    private fun click(key: Int) {
        assertTrue(press(key, KeyEvent.ACTION_DOWN))
        assertTrue(press(key, KeyEvent.ACTION_UP))
    }

    private fun pair(key: Int) = listOf(key to KeyEvent.ACTION_DOWN, key to KeyEvent.ACTION_UP)

    private fun waitForResponse() = shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(1_100))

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
        assertEquals(listOf("pause", "play", "next", "previous"), controls.commands)
        assertTrue(player.keys.isEmpty())
    }

    @Test
    fun advertisedButtonsSendOnePressAndReleaseToTheSourceWithoutAnExtraCommand() {
        state(PlaybackState.STATE_PLAYING, PlaybackState.ACTION_PLAY or PlaybackState.ACTION_PAUSE or
            PlaybackState.ACTION_SKIP_TO_NEXT or PlaybackState.ACTION_SKIP_TO_PREVIOUS)
        click(KeyEvent.KEYCODE_MEDIA_PAUSE)
        click(KeyEvent.KEYCODE_MEDIA_PLAY)
        click(KeyEvent.KEYCODE_MEDIA_NEXT)
        click(KeyEvent.KEYCODE_MEDIA_PREVIOUS)
        waitForResponse()
        assertTrue(controls.commands.isEmpty())
        assertEquals(pair(KeyEvent.KEYCODE_MEDIA_PAUSE) + pair(KeyEvent.KEYCODE_MEDIA_PLAY) +
            pair(KeyEvent.KEYCODE_MEDIA_NEXT) + pair(KeyEvent.KEYCODE_MEDIA_PREVIOUS), player.keys)
    }

    @Test
    fun repeatedDedicatedPausesCannotBecomeADoubleTapToSkipOnToggleOnlyPlayers() {
        state(PlaybackState.STATE_PLAYING, PlaybackState.ACTION_PLAY_PAUSE or PlaybackState.ACTION_SKIP_TO_NEXT)
        click(KeyEvent.KEYCODE_MEDIA_PAUSE)
        click(KeyEvent.KEYCODE_MEDIA_PAUSE)
        state(PlaybackState.STATE_PAUSED, PlaybackState.ACTION_PLAY_PAUSE)
        click(KeyEvent.KEYCODE_MEDIA_PLAY)
        waitForResponse()
        assertTrue(player.keys.isEmpty())
        assertEquals(listOf("pause", "pause", "play"), controls.commands)
    }

    @Test
    fun deliveredSkipsAreNeverRetriedEvenWhenTheSongDoesNotChange() {
        state(PlaybackState.STATE_PLAYING, BLUETOOTH_TRANSPORT_ACTIONS)
        assertTrue(press(KeyEvent.KEYCODE_MEDIA_NEXT, KeyEvent.ACTION_DOWN))
        assertTrue(press(KeyEvent.KEYCODE_MEDIA_NEXT, KeyEvent.ACTION_DOWN, repeat = 2))
        assertTrue(press(KeyEvent.KEYCODE_MEDIA_NEXT, KeyEvent.ACTION_UP))
        waitForResponse()
        click(KeyEvent.KEYCODE_MEDIA_NEXT)
        callback.onSkipToPrevious()
        waitForResponse()
        assertEquals(pair(KeyEvent.KEYCODE_MEDIA_NEXT) + pair(KeyEvent.KEYCODE_MEDIA_NEXT) +
            pair(KeyEvent.KEYCODE_MEDIA_PREVIOUS), player.keys)
        assertTrue(controls.commands.isEmpty())
    }

    @Test
    fun rejectedKeysUseOneCommandAndDoNotRetryWhenTheKeyIsReleased() {
        state(PlaybackState.STATE_PLAYING, BLUETOOTH_TRANSPORT_ACTIONS)
        player.accepts = false
        click(KeyEvent.KEYCODE_MEDIA_NEXT)
        click(KeyEvent.KEYCODE_MEDIA_PREVIOUS)
        click(KeyEvent.KEYCODE_MEDIA_PAUSE)
        waitForResponse()
        assertEquals(listOf("next", "previous", "pause"), controls.commands)
        assertEquals(listOf(KeyEvent.KEYCODE_MEDIA_NEXT, KeyEvent.KEYCODE_MEDIA_PREVIOUS,
            KeyEvent.KEYCODE_MEDIA_PAUSE).map { it to KeyEvent.ACTION_DOWN }, player.keys)
    }

    @Test
    fun uncertainDeliveryOrRejectedReleaseNeverIssuesASecondSkip() {
        state(PlaybackState.STATE_PLAYING, BLUETOOTH_TRANSPORT_ACTIONS)
        assertTrue(press(KeyEvent.KEYCODE_MEDIA_NEXT, KeyEvent.ACTION_DOWN))
        player.accepts = false
        assertTrue(press(KeyEvent.KEYCODE_MEDIA_NEXT, KeyEvent.ACTION_UP))
        player.failAfterDispatch = true
        callback.onSkipToPrevious()
        waitForResponse()
        assertEquals(pair(KeyEvent.KEYCODE_MEDIA_NEXT) +
            (KeyEvent.KEYCODE_MEDIA_PREVIOUS to KeyEvent.ACTION_DOWN), player.keys)
        assertTrue(controls.commands.isEmpty())
    }

    @Test
    fun aSlowPauseMayFallBackOnceWithoutChangingHowSubsequentButtonsAreSent() {
        state(PlaybackState.STATE_PLAYING, BLUETOOTH_TRANSPORT_ACTIONS)
        click(KeyEvent.KEYCODE_MEDIA_PAUSE)
        assertTrue(controls.commands.isEmpty())
        waitForResponse()
        assertEquals(listOf("pause"), controls.commands)
        state(PlaybackState.STATE_PAUSED, BLUETOOTH_TRANSPORT_ACTIONS)
        output.publish(controller, media.copy(isPlaying = false), "line")
        click(KeyEvent.KEYCODE_MEDIA_PLAY)
        click(KeyEvent.KEYCODE_MEDIA_NEXT)
        waitForResponse()
        assertEquals(listOf("pause"), controls.commands)
        assertEquals(pair(KeyEvent.KEYCODE_MEDIA_PAUSE) + pair(KeyEvent.KEYCODE_MEDIA_PLAY) +
            pair(KeyEvent.KEYCODE_MEDIA_NEXT), player.keys)
    }

    @Test
    fun elapsedDeadlineAndLiveTrackChangesCancelFallbackEvenBeforeTheDisplayRefreshes() {
        state(PlaybackState.STATE_PLAYING, BLUETOOTH_TRANSPORT_ACTIONS)
        callback.onPause()
        setTrack("another-song-with-the-same-title")
        waitForResponse()
        callback.onPause()
        state(PlaybackState.STATE_PLAYING, BLUETOOTH_TRANSPORT_ACTIONS, queueId = 2)
        waitForResponse()
        callback.onPause()
        ShadowSystemClock.advanceBy(Duration.ofSeconds(20))
        waitForResponse()
        assertTrue(controls.commands.isEmpty())
    }

    @Test
    fun playCanFallBackOnlyIfTheSameSessionIsStillPaused() {
        state(PlaybackState.STATE_PAUSED, BLUETOOTH_TRANSPORT_ACTIONS)
        callback.onPlay()
        waitForResponse()
        waitForResponse()
        assertEquals(listOf("play"), controls.commands)
        callback.onPlay()
        callback.onRewind()
        waitForResponse()
        callback.onPlay()
        callback.onFastForward()
        waitForResponse()
        assertEquals(listOf("play"), controls.commands)
    }

    @Test
    fun aNewLineDoesNotCancelTheCheckButTheNextSongAndDisconnectionDo() {
        state(PlaybackState.STATE_PLAYING, BLUETOOTH_TRANSPORT_ACTIONS)
        click(KeyEvent.KEYCODE_MEDIA_PAUSE)
        output.publish(controller, media, "second")
        waitForResponse()
        assertEquals(listOf("pause"), controls.commands)
        click(KeyEvent.KEYCODE_MEDIA_PAUSE)
        output.publish(controller, media.copy(title = "Next"), "third")
        waitForResponse()
        click(KeyEvent.KEYCODE_MEDIA_PAUSE)
        output.close()
        waitForResponse()
        assertEquals(listOf("pause"), controls.commands)
    }

    @Test
    fun delayedStateUpdateAndAnInterveningSkipNeverPauseTheWrongSong() {
        state(PlaybackState.STATE_PLAYING, BLUETOOTH_TRANSPORT_ACTIONS)
        callback.onPause()
        state(PlaybackState.STATE_PAUSED, BLUETOOTH_TRANSPORT_ACTIONS)
        waitForResponse()
        callback.onPlay()
        click(KeyEvent.KEYCODE_MEDIA_NEXT)
        waitForResponse()
        assertEquals(pair(KeyEvent.KEYCODE_MEDIA_PAUSE) + pair(KeyEvent.KEYCODE_MEDIA_PLAY) +
            pair(KeyEvent.KEYCODE_MEDIA_NEXT), player.keys)
        assertTrue(controls.commands.isEmpty())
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
