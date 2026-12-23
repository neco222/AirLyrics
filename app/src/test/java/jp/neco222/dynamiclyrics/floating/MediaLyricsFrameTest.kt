package jp.neco222.dynamiclyrics.floating

import jp.neco222.dynamiclyrics.core.model.LyricsAttribution
import jp.neco222.dynamiclyrics.core.model.LyricsContentDisplayMode
import jp.neco222.dynamiclyrics.core.model.LyricsCredit
import jp.neco222.dynamiclyrics.lyrics.LyricsAccess
import jp.neco222.dynamiclyrics.lyrics.WordByWordLine
import jp.neco222.dynamiclyrics.lyrics.WordByWordSegment
import jp.neco222.dynamiclyrics.media.PlaybackClock
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class MediaLyricsFrameTest {
    private var mode = LyricsContentDisplayMode.ORIGINAL_WITH_TRANSLATION
    private val renderer by lazy {
        FloatingLyricsRenderer(
            textViewProvider = { null },
            playbackClock = PlaybackClock { 0L },
            contentModeProvider = { mode },
            wordByWordLyricsEnabledProvider = { true },
        )
    }

    private fun checkFrame(
        position: Long,
        previous: String?,
        current: String?,
        next: String?,
        timestamp: Long?,
        delay: Long?,
    ) {
        val frame = renderer.mediaFrame(position)
        val bluetooth = renderer.bluetoothFrame(position)
        val expected = FloatingLyricsRenderer.MediaFrame(previous, current, next, timestamp, delay)
        assertEquals("Timeline at $position ms", expected, frame)
        assertEquals("Bluetooth line at $position ms", frame.current, bluetooth.line)
        assertEquals("Bluetooth deadline at $position ms", frame.delayMs, bluetooth.nextDelayMs)
    }

    @Test
    fun introBlankTimestampsOutroAndBackwardSeeksKeepTheRightNeighbors() {
        renderer.parseAndShow(
            "[00:01.234]最初\n[00:02.500]\n[00:03.250]次の行\n[00:04.000]最後",
            emptyText = "No lyrics",
        )
        checkFrame(0, null, null, "最初", null, 1_234)
        checkFrame(1_233, null, null, "最初", null, 1)
        checkFrame(1_234, null, "最初", "次の行", 1_234, 1_266)
        checkFrame(2_499, null, "最初", "次の行", 1_234, 1)
        checkFrame(2_500, "最初", "", "次の行", 2_500, 750)
        checkFrame(3_249, "最初", "", "次の行", 2_500, 1)
        checkFrame(3_250, "最初", "次の行", "最後", 3_250, 750)
        checkFrame(99_000, "次の行", "最後", null, 4_000, null)
        checkFrame(1_235, null, "最初", "次の行", 1_234, 1_265)
    }

    @Test
    fun positiveAndNegativeOffsetsShiftDeadlinesButKeepTheOriginalLineTimestamp() {
        renderer.parseAndShow("[00:00.000]One\n[00:00.999]Two", emptyText = "No lyrics")
        renderer.setLyricsOffset(-1_500)
        checkFrame(0, null, null, "One", null, 1_500)
        checkFrame(1_499, null, null, "One", null, 1)
        checkFrame(1_500, null, "One", "Two", 0, 999)
        checkFrame(2_499, "One", "Two", null, 999, null)
        renderer.setLyricsOffset(350)
        checkFrame(648, null, "One", "Two", 0, 1)
        checkFrame(649, "One", "Two", null, 999, null)
    }

    @Test
    fun metadataAndSameTimeBlanksDoNotDisplaceRepeatedChorusLines() {
        renderer.parseAndShow(
            "[ti:Song]\n[00:01]Again\n[00:01]\n[00:02]Again\n[00:03]",
            emptyText = "No lyrics",
        )
        val intro = renderer.mediaFrame(500)
        assertNull(intro.previous)
        assertNull(intro.current)
        assertEquals("Again", intro.next)
        checkFrame(1_000, null, "Again", "Again", 1_000, 1_000)
        checkFrame(2_000, "Again", "Again", null, 2_000, 1_000)
        checkFrame(3_000, "Again", "", null, 3_000, null)
    }

    @Test
    fun translatedNeighborsFollowTheSameDisplayPreferenceAsTheCurrentLine() {
        renderer.parseAndShow(
            lineLrc = "[00:01]First\n[00:02]Middle\n[00:03]Last",
            translatedLrc = "[00:01]前\n[00:02]現在\n[00:03]後",
            emptyText = "No lyrics",
        )
        checkFrame(2_500, "First", "Middle", "Last", 2_000, 500)
        mode = LyricsContentDisplayMode.TRANSLATION_ONLY
        checkFrame(2_500, "前", "現在", "後", 2_000, 500)
        checkFrame(3_000, "現在", "後", null, 3_000, null)
    }

    @Test
    fun wordOnlyLyricsUseWholeLeadLinesAndSkipBackgroundVoices() {
        fun lead(start: Long, text: String) = WordByWordLine(
            start, start + 900, text, listOf(WordByWordSegment(text, start, start + 900))
        )
        renderer.parseAndShow(
            lineLrc = "",
            wordByWordLines = listOf(
                lead(1_000, "Lead"),
                lead(1_300, "Background").copy(isBackground = true),
                lead(2_000, "Chorus"),
                lead(4_000, "Outro"),
            ),
            emptyText = "No lyrics",
        )
        checkFrame(999, null, null, "Lead", null, 1)
        checkFrame(1_300, null, "Lead", "Chorus", 1_000, 700)
        checkFrame(2_500, "Lead", "Chorus", "Outro", 2_000, 1_500)
        checkFrame(5_000, "Chorus", "Outro", null, 4_000, null)
        mode = LyricsContentDisplayMode.TRANSLATION_ONLY
        for (position in listOf(0L, 2_500L, 5_000L)) {
            val frame = renderer.mediaFrame(position)
            assertNull(frame.previous)
            assertNull(frame.current)
            assertNull(frame.next)
            assertNull(renderer.bluetoothFrame(position).line)
        }
    }

    @Test
    fun creditAndSharingFollowAccessWhileExpiredOrClearedLyricsLeaveNoCachedLines() {
        val access = LyricsAccess(0L, Long.MAX_VALUE, "test", LyricsAttribution("Source", listOf(LyricsCredit("Editor"))))
        renderer.setLyricsAccess(access)
        renderer.parseAndShow("[00:00]A\n[00:01]B\n[00:02]C", emptyText = "No lyrics")
        val frame = renderer.mediaFrame(1_000)
        assertEquals("Source · Editor", frame.credit)
        assertEquals("B", frame.current)
        assertFalse(frame.shareable)
        renderer.setLyricsAccess(access.copy(allowExport = true))
        assertTrue(renderer.mediaFrame(1_000).shareable)
        renderer.setLyricsAccess(access.copy(expiresAtMs = 1L))
        assertEquals(FloatingLyricsRenderer.MediaFrame(shareable = false), renderer.mediaFrame(1_000))
        renderer.show("Loading")
        checkFrame(1_000, null, null, null, null, null)
        renderer.parseAndShow("Untimed text", emptyText = "No timestamps")
        checkFrame(1_000, null, null, null, null, null)
        renderer.clear()
        checkFrame(1_000, null, null, null, null, null)
    }
}
