package jp.neco222.dynamiclyrics.app.playback

import android.app.Application
import android.content.Context
import android.os.Handler
import android.os.Looper
import androidx.test.core.app.ApplicationProvider
import jp.neco222.dynamiclyrics.core.model.LyricsSettings
import jp.neco222.dynamiclyrics.lyrics.LyricsChangeKind
import jp.neco222.dynamiclyrics.lyrics.LyricsChangedBroadcast
import jp.neco222.dynamiclyrics.media.model.CurrentMediaInfo
import jp.neco222.dynamiclyrics.media.toSongIdentity
import jp.neco222.dynamiclyrics.settings.store.LyricsSettingsStore
import java.time.Duration
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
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
import org.robolectric.annotation.LooperMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
@LooperMode(LooperMode.Mode.PAUSED)
class PlaybackLyricsTest {
    private val sample = CurrentMediaInfo("player", "Song", "Artist", "Album", 180_000, true, 100)
    private val requests = LinkedBlockingQueue<Pair<CurrentMediaInfo, LyricsSettings>>()
    private val main get() = shadowOf(Looper.getMainLooper())
    private lateinit var app: Context
    private lateinit var headless: PlaybackLyrics

    @Before
    fun setUp() {
        app = ApplicationProvider.getApplicationContext()
        LyricsSettingsStore.setAutoSearchOnlineEnabled(app, true)
        headless = PlaybackLyrics(app, Handler(Looper.getMainLooper()), {}) { settings, media, _ ->
            requests.add(media to settings)
            Result.success(null)
        }
    }

    @After
    fun tearDown() {
        headless.clear()
        main.idle()
    }

    private fun nextRequest() = requireNotNull(requests.poll(3, TimeUnit.SECONDS))

    private fun notifyChange(kind: LyricsChangeKind, song: CurrentMediaInfo = sample) {
        app.sendBroadcast(requireNotNull(LyricsChangedBroadcast.lyricsChangedIntent(app, song.toSongIdentity(), kind)))
        main.idle()
    }

    @Test
    fun hiddenTabRemembersDeletionWithoutDownloadingAnyLyrics() {
        headless.track(sample, needsLookup = false)
        notifyChange(LyricsChangeKind.DELETED)
        notifyChange(LyricsChangeKind.UPDATED, sample.copy(title = "Different"))
        assertFalse(headless.loading)
        assertTrue(requests.isEmpty())

        headless.track(sample.copy(positionMs = 1_000), needsLookup = true)
        val restricted = nextRequest().second
        assertFalse(restricted.autoSearchOnline)
        assertTrue(restricted.lyricsSearchSources.isEmpty())
        headless.track(sample, needsLookup = false)
        headless.track(sample, needsLookup = true)
        assertFalse(nextRequest().second.autoSearchOnline)
        notifyChange(LyricsChangeKind.UPDATED)
        assertTrue(nextRequest().second.autoSearchOnline)
    }

    @Test
    fun radioUsesLastProvisionalTitleAtTheFirstDeadline() {
        val station = sample.copy(isRuleFallback = true, artist = "", durationMs = 0)
        headless.track(station, needsLookup = true)
        main.idleFor(Duration.ofMillis(3_000))
        headless.track(station.copy(title = "Last title"), needsLookup = true)
        main.idleFor(Duration.ofMillis(499))
        assertTrue(requests.isEmpty())
        main.idleFor(Duration.ofMillis(1))
        assertEquals("Last title", nextRequest().first.title)
    }

    @Test
    fun sameMetadataCanResolveBeforeFallbackExpires() {
        headless.track(sample.copy(isRuleFallback = true), needsLookup = true)
        main.idleFor(Duration.ofMillis(200))
        assertTrue(requests.isEmpty())
        headless.track(sample, needsLookup = true)
        assertFalse(nextRequest().first.isRuleFallback)
        main.idleFor(Duration.ofMillis(800))
        assertTrue(requests.isEmpty())
    }

    @Test
    fun suspendAndStopCancelFallbackAndDropAllOldCallbacks() {
        val track = sample.copy(isRuleFallback = true)
        headless.track(track, needsLookup = true)
        headless.suspendLookup()
        main.idleFor(Duration.ofMillis(900))
        assertFalse(headless.loading)
        assertTrue(requests.isEmpty())
        headless.track(track, needsLookup = true)
        main.idleFor(Duration.ofMillis(750))
        assertEquals(track, nextRequest().first)
        headless.track(track.copy(title = "Next"), needsLookup = true)
        headless.clear()
        notifyChange(LyricsChangeKind.DELETED)
        main.idleFor(Duration.ofMillis(900))
        assertFalse(headless.loading)
        assertTrue(requests.isEmpty())
    }
}
