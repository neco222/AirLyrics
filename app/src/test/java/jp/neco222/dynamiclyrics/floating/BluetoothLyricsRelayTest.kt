package jp.neco222.dynamiclyrics.floating

import android.Manifest
import android.bluetooth.BluetoothA2dp
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Color
import android.media.AudioAttributes
import android.media.AudioDeviceInfo
import android.media.MediaMetadata
import android.media.session.MediaController
import android.media.session.MediaSession
import android.media.session.MediaSessionManager
import android.media.session.PlaybackState
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.KeyEvent
import jp.neco222.dynamiclyrics.media.CurrentMediaReader
import jp.neco222.dynamiclyrics.media.MediaSourceStore
import jp.neco222.dynamiclyrics.media.PlaybackClock
import jp.neco222.dynamiclyrics.media.bluetooth.BluetoothLyricsMetadata
import jp.neco222.dynamiclyrics.media.bluetooth.BluetoothLyricsSession
import jp.neco222.dynamiclyrics.media.model.CurrentMediaInfo
import jp.neco222.dynamiclyrics.settings.store.BluetoothLyricsStore
import jp.neco222.dynamiclyrics.settings.store.QuickFloatingStore
import jp.neco222.dynamiclyrics.testutil.awaitUiCondition
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.Implementation
import org.robolectric.annotation.Implements
import org.robolectric.annotation.LooperMode
import org.robolectric.shadow.api.Shadow
import org.robolectric.shadows.AudioDeviceInfoBuilder
import org.robolectric.shadows.PlaybackInfoBuilder
import org.robolectric.shadows.ShadowAudioTrack
import org.robolectric.shadows.ShadowBluetoothA2dp
import org.robolectric.shadows.ShadowSettings
import org.robolectric.util.ReflectionHelpers
import java.time.Duration

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
@LooperMode(LooperMode.Mode.PAUSED)
class BluetoothLyricsRelayTest {
    private val apple = BluetoothLyricsRelay.APPLE_MUSIC
    private val car = "A0:B1:C2:D3:E4:F5"
    private val app = RuntimeEnvironment.getApplication()

    @Test
    fun acceptsOnlyTheCurrentLocalAppleMusicRecording() {
        val showing = CurrentMediaInfo(apple, "Song", "Artist", "Album", 103_000, true, 300)
        val local = MediaController.PlaybackInfo.PLAYBACK_TYPE_LOCAL
        val playing = PlaybackState.STATE_PLAYING
        fun accepts(live: CurrentMediaInfo = showing, type: Int? = local, state: Int? = playing) =
            BluetoothLyricsRelay.canPublish(showing, live, type, state)
        assertTrue(accepts())
        assertTrue(accepts(showing.copy(isPlaying = false), state = PlaybackState.STATE_PAUSED))
        assertFalse(accepts(showing.copy(title = "Track after a skip")))
        assertFalse(accepts(showing.copy(artist = "Other artist")))
        assertFalse(accepts(showing.copy(sourcePackage = "other.player")))
        assertFalse(accepts(type = MediaController.PlaybackInfo.PLAYBACK_TYPE_REMOTE))
        assertFalse(accepts(type = null))
        assertFalse(accepts(state = PlaybackState.STATE_STOPPED))
        assertFalse(accepts(state = PlaybackState.STATE_NONE))
    }

    @Test
    fun missingPositionsRetainTheLastClockUntilTheSongChanges() {
        val clock = BluetoothPlaybackClock()
        fun playing(position: Long, time: Long) = PlaybackState.Builder()
            .setState(PlaybackState.STATE_PLAYING, position, 1.5f, time).build()
        val unknown = PlaybackState.PLAYBACK_POSITION_UNKNOWN
        assertNull(clock.sample(playing(unknown, 50), 50))
        assertEquals(1_150L, clock.sample(playing(1_000, 100), 200))
        assertEquals(1_300L, clock.sample(playing(unknown, 300), 300))
        val pause = PlaybackState.Builder().setState(PlaybackState.STATE_PAUSED, unknown, 0f, 400).build()
        assertEquals(1_450L, clock.sample(pause, 400))
        assertEquals(1_450L, clock.sample(pause, 4_000))
        assertEquals(1_450L, clock.sample(playing(unknown, 5_000), 5_000))
        assertEquals(1_600L, clock.sample(playing(unknown, 5_100), 5_100))
        assertEquals(900L, clock.sample(playing(900, 0), 5_200))
        assertEquals(1_050L, clock.sample(playing(900, 0), 5_300))
        assertEquals(800L, clock.sample(playing(800, 5_400), 5_400))
        clock.reset()
        assertNull(clock.sample(pause, 9_000))
    }

    @Test
    fun aSecondLocalPlayerBlocksPublishingButAnIdleOrRemoteSessionDoesNot() {
        val other = MediaSession(app, "other")
        try {
            val controller = MediaController(app, other.sessionToken)
            val input = shadowOf(controller)
            input.setPackageName("other.player")
            fun competes(state: Int, type: Int): Boolean {
                input.setPlaybackState(PlaybackState.Builder().setState(state, 100L, 1f).build())
                input.setPlaybackInfo(PlaybackInfoBuilder.newBuilder().setVolumeType(type)
                    .setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).build()).build())
                return with(BluetoothLyricsRelay) { controller.isCompetingPlayer() }
            }
            assertTrue(competes(PlaybackState.STATE_PLAYING, MediaController.PlaybackInfo.PLAYBACK_TYPE_LOCAL))
            assertFalse(competes(PlaybackState.STATE_PAUSED, MediaController.PlaybackInfo.PLAYBACK_TYPE_LOCAL))
            assertFalse(competes(PlaybackState.STATE_PLAYING, MediaController.PlaybackInfo.PLAYBACK_TYPE_REMOTE))
        } finally {
            other.release()
        }
    }

    @Test
    fun proxyMetadataNeverFeedsBackIntoTheMusicPicker() {
        val input = MediaSession(app, "music")
        val proxy = MediaSession(app, "lyrics")
        try {
            val player = MediaController(app, input.sessionToken)
            val mirror = MediaController(app, proxy.sessionToken)
            shadowOf(player).setPackageName(apple)
            shadowOf(mirror).setPackageName(app.packageName)
            shadowOf(mirror).setExtras(Bundle().apply { putBoolean(BluetoothLyricsSession.PROXY_MARKER, true) })
            assertEquals(listOf(player), CurrentMediaReader.inputControllers(app, listOf(mirror, player)))
        } finally {
            input.release()
            proxy.release()
        }
    }

    @Implements(BluetoothA2dp::class)
    class PlayingDevice : ShadowBluetoothA2dp() {
        @Implementation
        protected fun isA2dpPlaying(device: BluetoothDevice) = device in getConnectedDevices()
    }

    @Implements(AudioDeviceInfo::class)
    class CarOutput {
        @Implementation protected fun isSink() = true
        @Implementation protected fun getAddress() = "A0:B1:C2:D3:E4:F5"
    }

    @Suppress("UsePropertyAccessSyntax")
    private fun connectCar(): Triple<BluetoothAdapter, BluetoothA2dp, AudioDeviceInfo> {
        shadowOf(app).grantPermissions(Manifest.permission.BLUETOOTH_CONNECT)
        val adapter = requireNotNull(app.getSystemService(BluetoothManager::class.java).adapter)
        shadowOf(adapter).setState(BluetoothAdapter.STATE_ON)
        val device = adapter.getRemoteDevice(car)
        val profile = Shadow.newInstanceOf(BluetoothA2dp::class.java)
        shadowOf(profile).addDevice(device, BluetoothProfile.STATE_CONNECTED)
        shadowOf(adapter).setProfileProxy(BluetoothProfile.A2DP, profile)
        val route = AudioDeviceInfoBuilder.newBuilder().setType(AudioDeviceInfo.TYPE_BLUETOOTH_A2DP).build()
        ShadowAudioTrack.setRoutedDevice(route)
        return Triple(adapter, profile, route)
    }

    private fun callbackOf(relay: BluetoothLyricsRelay): MediaSession.Callback {
        val session = ReflectionHelpers.getField<BluetoothLyricsSession>(relay, "session")
        val proxy = ReflectionHelpers.getField<MediaSession>(session, "proxy")
        val handler = ReflectionHelpers.getField<Any>(proxy, "mCallback")
        return ReflectionHelpers.getField(handler, "mCallback")
    }

    @Test
    @Config(shadows = [PlayingDevice::class, CarOutput::class])
    fun controlsFollowTheDisplayedTokenAndStopWhenOnlyAnIdenticalAppleSessionRemains() {
        connectCar()
        MediaSourceStore.saveSelectedPackage(app, apple)
        val manager = shadowOf(app.getSystemService(Context.MEDIA_SESSION_SERVICE) as MediaSessionManager)
        val relay = BluetoothLyricsRelay(app, Handler(Looper.getMainLooper()))
        val displayed = MediaSession(app, "displayed")
        val other = MediaSession(app, "otherApple")
        fun controllerFor(session: MediaSession) = MediaController(app, session.sessionToken).also {
            val input = shadowOf(it)
            input.setPackageName(apple)
            input.setMetadata(MediaMetadata.Builder().putString(MediaMetadata.METADATA_KEY_TITLE, "Song")
                .putString(MediaMetadata.METADATA_KEY_ARTIST, "Artist").build())
            input.setPlaybackInfo(PlaybackInfoBuilder.newBuilder()
                .setVolumeType(MediaController.PlaybackInfo.PLAYBACK_TYPE_LOCAL)
                .setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).build()).build())
            input.setPlaybackState(PlaybackState.Builder().setState(PlaybackState.STATE_PLAYING, 100L, 1f).build())
        }
        try {
            val source = controllerFor(displayed)
            val sibling = controllerFor(other)
            manager.addController(sibling)
            manager.addController(source)
            val media = requireNotNull(CurrentMediaReader.currentMediaFromController(source))
            val siblingControls = shadowOf(sibling.transportControls)
            val untouched = siblingControls.lastPerformedAction
            relay.update(media, null, source.sessionToken)
            shadowOf(Looper.getMainLooper()).idle()
            assertTrue(relay.isPublishing)
            val callback = callbackOf(relay)
            callback.onPause()
            assertEquals(PlaybackState.ACTION_PAUSE, shadowOf(source.transportControls).lastPerformedAction)
            assertEquals(untouched, siblingControls.lastPerformedAction)

            manager.clearControllers()
            manager.addController(sibling)
            relay.refresh()
            assertFalse(relay.isPublishing)
            callback.onSkipToNext()
            assertEquals(PlaybackState.ACTION_PAUSE, shadowOf(source.transportControls).lastPerformedAction)
            assertEquals(untouched, siblingControls.lastPerformedAction)

            // A new display snapshot explicitly selecting the sibling may start a new relay.
            relay.update(media, null, sibling.sessionToken)
            shadowOf(Looper.getMainLooper()).idle()
            assertTrue(relay.isPublishing)
            callbackOf(relay).onSkipToNext()
            assertEquals(PlaybackState.ACTION_SKIP_TO_NEXT, siblingControls.lastPerformedAction)
        } finally {
            relay.close()
            manager.clearControllers()
            displayed.release()
            other.release()
            ShadowAudioTrack.setRoutedDevice(null)
            MediaSourceStore.saveSelectedPackage(app, null)
        }
    }

    @Test
    @Config(shadows = [PlayingDevice::class, CarOutput::class])
    @Suppress("UsePropertyAccessSyntax")
    fun followsTimestampsAndFiltersWithoutAnOverlayAndStopsOnOutputOrPermissionLoss() {
        val main = shadowOf(Looper.getMainLooper())
        val (adapter, profile, route) = connectCar()
        ShadowSettings.setCanDrawOverlays(false)
        MediaSourceStore.saveSelectedPackage(app, apple)
        QuickFloatingStore.setDesiredVisible(app, false)
        val renderer = FloatingLyricsRenderer({ null }, PlaybackClock(SystemClock::uptimeMillis))
        val relay = BluetoothLyricsRelay(app, Handler(Looper.getMainLooper()))
        val source = MediaSession(app, "testApple")
        val controller = MediaController(app, source.sessionToken)
        val input = shadowOf(controller)
        input.setPackageName(apple)
        val track = MediaMetadata.Builder().putString(MediaMetadata.METADATA_KEY_TITLE, "Song")
            .putString(MediaMetadata.METADATA_KEY_ARTIST, "Artist").build()
        input.setMetadata(track)
        input.setPlaybackInfo(PlaybackInfoBuilder.newBuilder()
            .setVolumeType(MediaController.PlaybackInfo.PLAYBACK_TYPE_LOCAL)
            .setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).build()).build())
        shadowOf(app.getSystemService(Context.MEDIA_SESSION_SERVICE) as MediaSessionManager).addController(controller)
        fun playback(state: Int, position: Long) {
            input.setPlaybackState(PlaybackState.Builder().setState(state, position, 1f).build())
            val media = requireNotNull(CurrentMediaReader.currentMediaFromController(controller))
            relay.update(media, renderer, controller.sessionToken)
            main.idle()
        }
        fun output(): BluetoothLyricsMetadata? {
            val session = ReflectionHelpers.getField<BluetoothLyricsSession?>(relay, "session")
            return session?.let { ReflectionHelpers.getField(it, "metadata") }
        }
        fun remoteKey(code: Int) {
            val callback = callbackOf(relay)
            for (action in listOf(KeyEvent.ACTION_DOWN, KeyEvent.ACTION_UP)) {
                assertTrue(callback.onMediaButtonEvent(Intent(Intent.ACTION_MEDIA_BUTTON)
                    .putExtra(Intent.EXTRA_KEY_EVENT, KeyEvent(action, code))))
            }
        }
        try {
            renderer.parseAndShow("[00:00.50]first\n[00:01.00]second", emptyText = "empty")
            playback(PlaybackState.STATE_PAUSED, 0)
            assertNull(output())
            playback(PlaybackState.STATE_PLAYING, 0)
            assertEquals("", output()?.title)
            assertEquals("Song・Artist", output()?.artist)
            assertNull(output()?.artwork)
            val cover = Bitmap.createBitmap(360, 360, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.BLUE) }
            input.setMetadata(MediaMetadata.Builder(track)
                .putBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART, cover).build())
            relay.refresh()
            awaitUiCondition { output()?.artwork != null }
            val sent = requireNotNull(output()?.artwork)
            assertEquals(200, sent.width)
            assertEquals("", output()?.title)
            main.idleFor(Duration.ofMillis(510))
            assertEquals("first", output()?.title)
            assertSame(sent, output()?.artwork)
            remoteKey(KeyEvent.KEYCODE_MEDIA_PAUSE)
            assertEquals(PlaybackState.ACTION_PAUSE, shadowOf(controller.transportControls).lastPerformedAction)
            playback(PlaybackState.STATE_PAUSED, 550)
            main.idleFor(Duration.ofMillis(600))
            assertEquals("first", output()?.title)
            assertSame(sent, output()?.artwork)
            remoteKey(KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE)
            assertEquals(PlaybackState.ACTION_PLAY, shadowOf(controller.transportControls).lastPerformedAction)
            playback(PlaybackState.STATE_PLAYING, 1_100)
            assertEquals("second", output()?.title)
            assertSame(sent, output()?.artwork)
            playback(PlaybackState.STATE_PAUSED, PlaybackState.PLAYBACK_POSITION_UNKNOWN)
            assertEquals("second", output()?.title)
            playback(PlaybackState.STATE_PLAYING, PlaybackState.PLAYBACK_POSITION_UNKNOWN)
            assertEquals("second", output()?.title)
            playback(PlaybackState.STATE_PLAYING, 650)
            assertEquals("first", output()?.title)
            playback(PlaybackState.STATE_PLAYING, 1_100)
            assertEquals("second", output()?.title)
            ShadowAudioTrack.setRoutedDevice(null)
            main.idle()
            assertNull(output())
            ShadowAudioTrack.setRoutedDevice(route)
            main.idleFor(Duration.ofMillis(90))
            assertEquals("second", output()?.title)
            BluetoothLyricsStore.setDeviceSelected(app, car, true)
            main.idle()
            assertNull(output())
            BluetoothLyricsStore.setDeviceSelected(app, car, false)
            main.idle()
            assertEquals("second", output()?.title)

            // New recipients must wait for playback even when allowed by the current filter.
            playback(PlaybackState.STATE_PAUSED, 1_100)
            assertEquals("second", output()?.title)
            val other = adapter.getRemoteDevice("10:20:30:40:50:60")
            shadowOf(profile).addDevice(other, BluetoothProfile.STATE_CONNECTED)
            relay.refresh()
            assertNull(output())
            playback(PlaybackState.STATE_PLAYING, 1_100)
            assertEquals("second", output()?.title)
            BluetoothLyricsStore.setDeviceSelected(app, other.address, true)
            assertNull(output())
            BluetoothLyricsStore.setDeviceSelected(app, other.address, false)
            assertEquals("second", output()?.title)
            BluetoothLyricsStore.setAllowList(app, true)
            assertNull(output())
            shadowOf(adapter).setProfileProxy(BluetoothProfile.A2DP, profile)
            BluetoothLyricsStore.setDeviceSelected(app, car, true)
            main.idle()
            assertNull(output())
            BluetoothLyricsStore.setDeviceSelected(app, other.address, true)
            main.idle()
            assertEquals("second", output()?.title)
            BluetoothLyricsStore.setEnabled(app, false)
            assertNull(output())
            shadowOf(adapter).setProfileProxy(BluetoothProfile.A2DP, profile)
            BluetoothLyricsStore.setEnabled(app, true)
            main.idle()
            assertEquals("second", output()?.title)
            // A live track change can precede DynamicLyrics' observer callback.
            val beforeSkip = callbackOf(relay)
            remoteKey(KeyEvent.KEYCODE_MEDIA_NEXT)
            assertEquals(PlaybackState.ACTION_SKIP_TO_NEXT, shadowOf(controller.transportControls).lastPerformedAction)
            input.setMetadata(MediaMetadata.Builder().putString(MediaMetadata.METADATA_KEY_TITLE, "Next")
                .putString(MediaMetadata.METADATA_KEY_ARTIST, "Artist").build())
            relay.refresh()
            assertNull(output())
            assertSame(beforeSkip, callbackOf(relay))
            // A second button queued before the observer ran must still reach the same player.
            beforeSkip.onSkipToPrevious()
            assertEquals(PlaybackState.ACTION_SKIP_TO_PREVIOUS, shadowOf(controller.transportControls).lastPerformedAction)
            renderer.show("No timed lyrics")
            playback(PlaybackState.STATE_PLAYING, 0)
            main.idleFor(Duration.ofMillis(1_100))
            assertSame(beforeSkip, callbackOf(relay))
            assertEquals("", output()?.title)
            assertEquals("Next・Artist", output()?.artist)
            assertNull(output()?.artwork)
            // A missing observer must not keep a controls-only session alive forever.
            input.setMetadata(track)
            relay.refresh()
            assertTrue(relay.isPublishing)
            main.idleFor(Duration.ofMillis(800))
            relay.refresh()
            main.idleFor(Duration.ofMillis(300))
            assertFalse(relay.isPublishing)
            beforeSkip.onSkipToNext()
            assertEquals(PlaybackState.ACTION_SKIP_TO_PREVIOUS, shadowOf(controller.transportControls).lastPerformedAction)
            playback(PlaybackState.STATE_PLAYING, 0)
            assertTrue(relay.isPublishing)
            input.setMetadata(MediaMetadata.Builder(track).putString(MediaMetadata.METADATA_KEY_TITLE, "Third").build())
            relay.refresh()
            shadowOf(app).denyPermissions(Manifest.permission.BLUETOOTH_CONNECT)
            relay.refresh()
            assertFalse(relay.isPublishing)
            assertNull(output())
        } finally {
            relay.close()
            source.release()
            ShadowAudioTrack.setRoutedDevice(null)
            MediaSourceStore.saveSelectedPackage(app, null)
        }
    }
}
