package jp.neco222.dynamiclyrics.ui.pages.media

import android.content.Context
import android.media.MediaMetadata
import android.media.session.MediaController
import android.media.session.MediaSession
import android.media.session.MediaSessionManager
import android.media.session.PlaybackState
import android.widget.ProgressBar
import android.widget.TextView
import androidx.test.core.app.ApplicationProvider
import jp.neco222.dynamiclyrics.R
import jp.neco222.dynamiclyrics.app.DynamicLyricsApplication
import jp.neco222.dynamiclyrics.app.MainActivity
import jp.neco222.dynamiclyrics.core.model.SongIdentity
import jp.neco222.dynamiclyrics.media.MediaSourceStore
import jp.neco222.dynamiclyrics.settings.store.BluetoothLyricsStore
import jp.neco222.dynamiclyrics.settings.store.LyricsOffsetStore
import jp.neco222.dynamiclyrics.settings.store.LyricsSettingsStore
import jp.neco222.dynamiclyrics.settings.store.QuickFloatingStore
import jp.neco222.dynamiclyrics.testutil.awaitUiCondition
import jp.neco222.dynamiclyrics.testutil.descendants
import jp.neco222.dynamiclyrics.testutil.resetLyricsStorage
import jp.neco222.dynamiclyrics.testutil.seedPlainLyrics
import jp.neco222.dynamiclyrics.ui.model.NowPlayingUi
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.android.controller.ActivityController
import org.robolectric.annotation.Config
import org.robolectric.annotation.LooperMode
import org.robolectric.shadows.ShadowLooper
import java.util.concurrent.TimeUnit

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
@LooperMode(LooperMode.Mode.PAUSED)
class NowPlayingSectionTest {
    private val firstSong = SongIdentity("Shared title", "First artist", durationMs = 60_000L)
    private val secondSong = SongIdentity("Shared title", "Second artist", durationMs = 90_000L)

    @Test
    fun playbackTimeTruncatesFractionsAndKeepsHours() {
        assertEquals("0:00", playbackTime(-1))
        assertEquals("0:59", playbackTime(59_999))
        assertEquals("1:00", playbackTime(60_000))
        assertEquals("59:59", playbackTime(3_599_999))
        assertEquals("1:00:00", playbackTime(3_600_000))
        assertEquals("12:03:04", playbackTime(43_384_999))
    }

    @Test
    fun switchesPlayersWithoutShowingAStaleTimelineForTheSameTitle() = withPlayback {
        val mounted = section()
        assertEquals(first.packageName, now.source)
        assertProgress(25, "0:15", "1:00", R.string.ui_playing)
        assertTrue(labels().containsAll(listOf("First before", "First current", "First after")))

        // The page can see the new controller before the playback runtime receives its snapshot.
        first.playback(PlaybackState.STATE_PAUSED, 15_000)
        second.playback(PlaybackState.STATE_PLAYING, 45_000)
        host.refreshMediaContent()
        assertEquals(second.packageName, MediaSourceStore.getSelectedPackage(app))
        assertSame(mounted, section())
        assertTrue(host.getString(R.string.ui_loading) in labels())
        assertFalse(labels().any { it.startsWith("First ") })
        assertEquals(0, progress().progress)

        publish()
        awaitUiCondition("Second player lyrics") { "Second current" in labels() }
        assertEquals(second.packageName, now.source)
        assertTrue(labels().containsAll(listOf("Second before", "Second current", "Second after")))
        assertFalse(labels().any { it.startsWith("First ") })
        assertProgress(50, "0:45", "1:30", R.string.ui_playing)

        second.playback(PlaybackState.STATE_PAUSED, 45_000)
        publish()
        ShadowLooper.idleMainLooper(2, TimeUnit.SECONDS)
        assertEquals(second.packageName, MediaSourceStore.getSelectedPackage(app))
        assertProgress(50, "0:45", "1:30", R.string.ui_paused)
        assertEquals("Second current", now.current)
    }

    @Test
    @Suppress("UsePropertyAccessSyntax")
    fun samePlayerAndTitleRejectThePreviousRecordingWhenOnlyTheArtistChanges() = withPlayback {
        val alternate = firstSong.copy(artist = "Alternate singer")
        assertTrue(seedPlainLyrics(app, alternate.title, alternate.artist, alternate.durationMs,
            "[00:05]Alternate before\n[00:10]Alternate current\n[00:30]Alternate after"))
        first.playback(PlaybackState.STATE_PAUSED, 15_000)
        publish()
        val mounted = section()
        assertEquals("First current", now.current)
        assertProgress(25, "0:15", "1:00", R.string.ui_paused)
        shadowOf(first).setMetadata(metadata(alternate))
        host.refreshMediaContent()
        assertEquals(first.packageName, MediaSourceStore.getSelectedPackage(app))
        assertEquals(alternate.artist, host.mediaPageState().selectedArtist)
        assertSame(mounted, section())
        assertTrue(host.getString(R.string.ui_loading) in labels())
        assertFalse(labels().any { it.startsWith("First ") })
        assertEquals(0, progress().progress)

        publish()
        awaitUiCondition("Lyrics for the alternate recording") { "Alternate current" in labels() }
        assertTrue(labels().containsAll(listOf("Alternate before", "Alternate current", "Alternate after")))
        assertFalse(labels().any { it.startsWith("First ") })
        assertProgress(25, "0:15", "1:00", R.string.ui_paused)
    }

    @Test
    fun untimestampedPlaybackAdvancesAtTheLineBoundaryAndSeeksBackwards() = withPlayback {
        first.playback(PlaybackState.STATE_PLAYING, 9_900)
        publish()
        assertEquals("First before", now.current)
        ShadowLooper.idleMainLooper(99, TimeUnit.MILLISECONDS)
        assertEquals("First before", now.current)
        ShadowLooper.idleMainLooper(1, TimeUnit.MILLISECONDS)
        assertEquals("First current", now.current)
        assertTrue("0:10" in labels())

        first.playback(PlaybackState.STATE_PAUSED, 1_234)
        publish()
        assertNull(now.previous)
        assertNull(now.current)
        assertEquals("First before", now.next)
        assertEquals(1_234L, now.positionMs)
        assertTrue("0:01" in labels())
        assertFalse(host.getString(R.string.ui_lyrics_not_found) in labels())
        first.playback(PlaybackState.STATE_PLAYING, 100_000)
        publish()
        assertProgress(100, "1:00", "1:00", R.string.ui_paused)
        assertFalse(now.playing)
        assertEquals("First after", now.current)
    }

    @Test
    fun liveOffsetChangesMoveLyricsWithoutMovingThePausedPosition() = withPlayback {
        first.playback(PlaybackState.STATE_PAUSED, 15_000)
        publish()
        fun offset(ms: Long) {
            LyricsOffsetStore.setOffsetMs(app, firstSong, ms, first.packageName)
            app.playback.offsetChanged()
            ShadowLooper.idleMainLooper()
            assertProgress(25, "0:15", "1:00", R.string.ui_paused)
        }
        offset(5_000)
        assertEquals("First current", now.previous)
        assertEquals("", now.current)
        assertEquals("First after", now.next)
        assertFalse(host.getString(R.string.ui_lyrics_not_found) in labels())
        offset(-11_000)
        assertNull(now.current)
        assertEquals("First before", now.next)
        offset(0)
        assertEquals("First current", now.current)
    }

    @Test
    fun stoppingTheActivityUnsubscribesAndTheSystemSwitchClearsAllPlayback() = withPlayback {
        activity.pause().stop()
        ShadowLooper.idleMainLooper()
        assertEquals(NowPlayingUi(), now)
        activity.start().resume()
        awaitUiCondition("Timeline subscribes again after resume") { now.current == "First current" }
        host.setMediaDetectionEnabled(false)
        ShadowLooper.idleMainLooper()
        assertEquals(NowPlayingUi(), now)
        assertNull(MediaSourceStore.getSelectedPackage(app))
        assertTrue(descendants(requireNotNull(host.contentContainer)).none { it is NowPlayingSection })
    }

    private class Fixture(
        val activity: ActivityController<MainActivity>,
        val app: DynamicLyricsApplication,
        val first: MediaController,
        val second: MediaController,
    ) {
        val host get() = activity.get().graph.uiHost
        val now get() = app.playback.nowPlaying.value

        fun section() = descendants(requireNotNull(host.contentContainer)).filterIsInstance<NowPlayingSection>().single()
        fun labels() = descendants(section()).filterIsInstance<TextView>().filter { it.isShown }.map { it.text.toString() }
        fun progress() = descendants(section()).filterIsInstance<ProgressBar>().single()

        fun assertProgress(percent: Int, elapsed: String, total: String, status: Int) {
            val bar = progress()
            assertFalse(bar.isClickable)
            val snapshot = now
            val expectedStart = snapshot.durationMs * percent / 100
            if (snapshot.playing) {
                // A source switch can animate while the local LRC is being read. Compare against
                // the live frame and verify it is still in the requested second.
                assertTrue(snapshot.positionMs in expectedStart until expectedStart + 1_000)
                val expected = snapshot.positionMs * bar.max / snapshot.durationMs
                assertEquals(expected.toDouble(), bar.progress.toDouble(), 1.0)
            } else {
                assertEquals(expectedStart, snapshot.positionMs)
                assertEquals(bar.max * percent / 100, bar.progress)
            }
            val visible = labels()
            assertTrue("Missing time or status in $visible", visible.containsAll(listOf(elapsed, total, host.getString(status))))
        }

        fun publish() {
            host.refreshMediaContent()
            app.onControllersChanged(listOf(first, second).associateBy { it.packageName })
            ShadowLooper.idleMainLooper()
        }
    }

    private fun MediaController.playback(state: Int, position: Long) {
        val speed = if (state == PlaybackState.STATE_PLAYING) 1f else 0f
        shadowOf(this).setPlaybackState(PlaybackState.Builder().setState(state, position, speed, 0L).build())
    }

    private fun metadata(song: SongIdentity) = MediaMetadata.Builder()
        .putString(MediaMetadata.METADATA_KEY_TITLE, song.title)
        .putString(MediaMetadata.METADATA_KEY_ARTIST, song.artist)
        .putLong(MediaMetadata.METADATA_KEY_DURATION, song.durationMs)
        .build()

    @Suppress("UsePropertyAccessSyntax")
    private fun withPlayback(test: Fixture.() -> Unit) {
        val app = ApplicationProvider.getApplicationContext<DynamicLyricsApplication>()
        val manager = shadowOf(app.getSystemService(Context.MEDIA_SESSION_SERVICE) as MediaSessionManager)
        LyricsSettingsStore.setAutoSearchOnlineEnabled(app, false)
        LyricsSettingsStore.setWordByWordLyricsEnabled(app, false)
        QuickFloatingStore.setDesiredVisible(app, false)
        BluetoothLyricsStore.setEnabled(app, false)
        resetLyricsStorage(app)
        val sessions = mutableListOf<MediaSession>()
        fun player(name: String, song: SongIdentity, lyrics: String): MediaController {
            assertTrue(seedPlainLyrics(app, song.title, song.artist, song.durationMs, lyrics))
            val session = MediaSession(app, name)
            sessions += session
            val controller = MediaController(app, session.sessionToken)
            shadowOf(controller).setPackageName(name)
            shadowOf(controller).setMetadata(metadata(song))
            manager.addController(controller)
            return controller
        }
        try {
            val first = player("test.first", firstSong,
                "[00:05]First before\n[00:10]First current\n[00:20]\n[00:30]First after")
            val second = player("test.second", secondSong,
                "[00:10]Second before\n[00:40]Second current\n[00:50]Second after")
            first.playback(PlaybackState.STATE_PLAYING, 15_000)
            second.playback(PlaybackState.STATE_PAUSED, 45_000)
            Robolectric.buildActivity(MainActivity::class.java).setup().visible().use { activity ->
                val fixture = Fixture(activity, app, first, second)
                fixture.publish()
                awaitUiCondition("Local timed lyrics visible without an overlay") { "First current" in fixture.labels() }
                fixture.test()
            }
        } finally {
            app.onControllersChanged(emptyMap())
            manager.clearControllers()
            sessions.forEach { it.release() }
            ShadowLooper.idleMainLooper()
            resetLyricsStorage(app)
        }
    }
}
