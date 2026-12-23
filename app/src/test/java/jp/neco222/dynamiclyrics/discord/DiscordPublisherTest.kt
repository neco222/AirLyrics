package jp.neco222.dynamiclyrics.discord

import android.graphics.Bitmap
import java.util.UUID
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.GraphicsMode

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
class DiscordPublisherTest {
    private val song = DiscordFrame(
        trackId = "one",
        title = "曲名",
        artist = "歌手",
        album = "アルバム",
        positionMs = 1000,
        durationMs = 180_000,
        isPlaying = true,
        currentLyric = "一行目",
        artwork = null,
        lineKey = 1000,
    )
    private val transport = FakeTransport()
    private val reports = mutableListOf<Result<DiscordStatus>>()

    private fun TestScope.publisher() = DiscordPublisher(
        scope = backgroundScope,
        transport = transport,
        onStatus = { reports.add(it) },
        nowMs = { testScheduler.currentTime },
        io = StandardTestDispatcher(testScheduler),
    )

    @Test
    fun normalProgressIsQuietWhileSeekPauseAndSimultaneousLineChangesAreSent() = runTest {
        val publisher = publisher()
        val fast = song.copy(speed = 1.5f)
        publisher.update("A", fast)
        runCurrent()
        advanceTimeBy(1000)
        publisher.update("A", fast.copy(positionMs = 2500))
        runCurrent()
        assertEquals(1, transport.posts.size)
        val sought = fast.copy(positionMs = 42_000)
        val paused = sought.copy(isPlaying = false)
        val repeatedLine = paused.copy(lineKey = 42_000)
        val newLine = repeatedLine.copy(currentLyric = "二行目")
        val back = newLine.copy(positionMs = 41_990)
        for (frame in listOf(sought, paused, repeatedLine, newLine, back, back.copy(isPlaying = true))) {
            publisher.update("A", frame)
            runCurrent()
        }
        val posts = transport.posts
        assertEquals(7, posts.size)
        assertEquals(42_000L, posts[1].positionMs)
        assertFalse(posts[2].isPlaying)
        assertEquals("一行目", posts[3].currentLyric)
        assertEquals("二行目", posts[4].currentLyric)
        assertEquals(41_990L, posts[5].positionMs)
        assertTrue(posts.last().isPlaying)
        assertEquals(1, posts.map { it.sessionId }.distinct().size)
        assertEquals(4, UUID.fromString(posts.first().sessionId).version())
        assertTrue(posts.zipWithNext().all { (before, after) -> after.sequence > before.sequence })
    }

    @Test
    fun heartbeatIsBasedOnLastAttemptEvenWhilePaused() = runTest {
        val publisher = publisher()
        val paused = song.copy(isPlaying = false)
        publisher.update("A", paused)
        runCurrent()
        advanceTimeBy(29_999)
        publisher.update("A", paused)
        runCurrent()
        assertEquals(1, transport.posts.size)
        advanceTimeBy(1)
        publisher.update("A", paused)
        runCurrent()
        assertEquals(2, transport.posts.size)
        assertFalse(transport.posts.last().isPlaying)
        publisher.update("A", song)
        runCurrent()
        advanceTimeBy(30_000)
        publisher.update("A", song.copy(positionMs = 31_000))
        runCurrent()
        assertEquals(4, transport.posts.size)
        assertEquals(31_000L, transport.posts.last().positionMs)
    }

    @Test
    fun onlyTheLatestTrackAndLineSurviveAnOutstandingPost() = runTest {
        val publisher = publisher()
        val blocked = CompletableDeferred<Unit>()
        transport.postGate = blocked
        publisher.update("A", song)
        runCurrent()
        publisher.update("A", song.copy(trackId = "two"))
        publisher.update("A", song.copy(trackId = "three"))
        publisher.update("A", song.copy(trackId = "three", currentLyric = "latest"))
        runCurrent()
        assertEquals(listOf("publish:A:one"), transport.operations)
        blocked.complete(Unit)
        runCurrent()
        assertEquals(listOf("publish:A:one", "publish:A:three"), transport.operations)
        assertEquals("latest", transport.posts.last().currentLyric)
        assertEquals(DiscordStatus(true, true, "updated"), reports.single().getOrThrow())
        assertEquals(1, transport.maxConcurrent)
    }

    @Test
    fun clearFollowsTheInflightPostAndPrecedesAllWorkForTheNewCredential() = runTest {
        val publisher = publisher()
        val post = CompletableDeferred<Unit>()
        val clear = CompletableDeferred<Unit>()
        transport.postGate = post
        transport.clearGate = clear
        publisher.update("A", song)
        runCurrent()
        publisher.update("B", song.copy(trackId = "two"))
        post.complete(Unit)
        runCurrent()
        assertEquals(listOf("publish:A:one", "clear:A"), transport.operations)
        assertTrue(reports.isEmpty())
        publisher.update("B", song.copy(trackId = "three"))
        clear.complete(Unit)
        runCurrent()
        assertEquals(listOf("publish:A:one", "clear:A", "publish:B:three"), transport.operations)
        assertEquals(1, transport.maxConcurrent)
        assertEquals(1, reports.size)
    }

    @Test
    fun aRejectedOldTokenCannotStopTheNewTokenOrResetItsPausedHeartbeat() = runTest {
        val publisher = publisher()
        val gate = CompletableDeferred<Unit>()
        transport.postGate = gate
        transport.postFailure = DiscordApiException(401)
        publisher.update("A", song)
        runCurrent()
        val paused = song.copy(trackId = "two", isPlaying = false)
        publisher.update("B", paused)
        transport.postFailure = null
        gate.complete(Unit)
        runCurrent()
        assertEquals(listOf("publish:A:one", "clear:A", "publish:B:two"), transport.operations)
        assertEquals("updated", reports.single().getOrThrow().workerState)
        advanceTimeBy(29_999)
        publisher.update("B", paused)
        runCurrent()
        assertEquals(2, transport.posts.size)
        advanceTimeBy(1)
        publisher.update("B", paused)
        runCurrent()
        assertEquals(3, transport.posts.size)
        assertEquals("publish:B:two", transport.operations.last())
        assertFalse(transport.posts.last().isPlaying)
        assertEquals(1, transport.maxConcurrent)
    }

    @Test
    fun repeatedStopsAndEndOfTrackClearOnceBeforeSameTokenCanResume() = runTest {
        val publisher = publisher()
        val clear = CompletableDeferred<Unit>()
        transport.clearGate = clear
        publisher.update("A", song)
        runCurrent()
        publisher.update("A", song.copy(positionMs = song.durationMs))
        publisher.stop()
        publisher.stop()
        runCurrent()
        publisher.update("A", song.copy(trackId = "two"))
        runCurrent()
        assertEquals(listOf("publish:A:one", "clear:A"), transport.operations)
        clear.complete(Unit)
        runCurrent()
        assertEquals(listOf("publish:A:one", "clear:A", "publish:A:two"), transport.operations)
        publisher.stop()
        publisher.stop()
        runCurrent()
        assertEquals(2, transport.operations.count { it == "clear:A" })
    }

    @Test
    fun serverErrorsAreReportedWithoutAnImmediateRetryLoop() = runTest {
        val publisher = publisher()
        transport.postFailure = DiscordApiException(401)
        publisher.update("A", song)
        runCurrent()
        publisher.update("A", song)
        runCurrent()
        assertEquals(1, transport.posts.size)
        assertEquals(401, (reports.single().exceptionOrNull() as DiscordApiException).httpStatus)
        transport.postFailure = null
        advanceTimeBy(30_000)
        publisher.update("A", song.copy(positionMs = 31_000))
        runCurrent()
        assertEquals("updated", reports.last().getOrThrow().workerState)
        assertTrue(transport.posts.last().sequence > transport.posts.first().sequence)
    }

    @Test
    fun invalidTimesAndMetadataAreBoundedWithoutSplittingUnicodeCharacters() = runTest {
        val publisher = publisher()
        val note = "🎵"
        val frame = song.copy(
            trackId = note.repeat(300),
            title = note.repeat(600),
            artist = "one\ntwo",
            album = "x".repeat(700),
            currentLyric = note.repeat(1024) + "extra",
            positionMs = -20,
            durationMs = Long.MAX_VALUE,
        )
        publisher.update("A", frame)
        runCurrent()
        val sent = transport.posts.single()
        assertEquals(note.repeat(256), sent.trackId)
        assertEquals(note.repeat(512), sent.title)
        assertEquals("one two", sent.artist)
        assertEquals("x".repeat(512), sent.album)
        assertEquals(note.repeat(1024), sent.currentLyric)
        assertEquals(0L, sent.positionMs)
        assertEquals(604_800_000L, sent.durationMs)
        assertFalse(frame.toString().contains(note))
        assertTrue(sent.encode().isNotEmpty())
    }

    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    fun jpegIsReusedUntilExpiryAndUpdatesUseTheLatestLineDuringUpload() = runTest {
        val publisher = publisher()
        val frame = song.copy(artwork = Bitmap.createBitmap(200, 200, Bitmap.Config.ARGB_8888))
        val upload = CompletableDeferred<Unit>()
        transport.imageGate = upload
        publisher.update("A", frame)
        runCurrent()
        assertEquals(listOf("upload:A"), transport.operations)
        val bytes = transport.uploads.single()
        assertEquals(0xff.toByte(), bytes[0])
        assertEquals(0xd8.toByte(), bytes[1])
        val latest = frame.copy(currentLyric = "latest", positionMs = 2500)
        publisher.update("A", latest)
        upload.complete(Unit)
        runCurrent()
        assertEquals("latest", transport.posts.single().currentLyric)
        assertEquals(2500L, transport.posts.single().positionMs)
        assertEquals("https://example.invalid/cover/1", transport.posts.single().artworkUrl)
        advanceTimeBy(30_000)
        publisher.update("A", latest.copy(positionMs = 32_500))
        runCurrent()
        assertEquals(1, transport.uploads.size)
        assertEquals(2, transport.posts.size)
        advanceTimeBy(30_000)
        publisher.update("A", latest.copy(positionMs = 62_500))
        runCurrent()
        assertEquals(2, transport.uploads.size)
        assertEquals("https://example.invalid/cover/2", transport.posts.last().artworkUrl)
        assertEquals(1, transport.maxConcurrent)
    }

    @Test
    fun stopDuringUploadDoesNotSendOldTextOrReuseTheClearedImage() = runTest {
        val publisher = publisherWithFakeJpeg()
        val frame = song.copy(artwork = Bitmap.createBitmap(2, 2, Bitmap.Config.ARGB_8888))
        val upload = CompletableDeferred<Unit>()
        transport.imageGate = upload
        publisher.update("A", frame)
        runCurrent()
        publisher.stop()
        publisher.stop()
        publisher.update("A", frame.copy(trackId = "two"))
        upload.complete(Unit)
        runCurrent()
        assertEquals(listOf("upload:A", "clear:A", "upload:A", "publish:A:two"), transport.operations)
        assertEquals("https://example.invalid/cover/2", transport.posts.single().artworkUrl)
        assertEquals(1, transport.maxConcurrent)
    }

    @Test
    fun anImageFailureStillPublishesAndRetriesOnTheNextHeartbeat() = runTest {
        val publisher = publisherWithFakeJpeg()
        val frame = song.copy(artwork = Bitmap.createBitmap(2, 2, Bitmap.Config.ARGB_8888))
        transport.imageFailure = DiscordApiException(503)
        publisher.update("A", frame)
        runCurrent()
        publisher.update("A", frame.copy(currentLyric = "next"))
        runCurrent()
        assertEquals(1, transport.uploads.size)
        assertEquals(2, transport.posts.size)
        assertNull(transport.posts.last().artworkUrl)
        transport.imageFailure = null
        advanceTimeBy(30_000)
        publisher.update("A", frame.copy(positionMs = 31_000, currentLyric = "next"))
        runCurrent()
        assertEquals(2, transport.uploads.size)
        assertEquals("https://example.invalid/cover/2", transport.posts.last().artworkUrl)
    }

    @Test
    fun artworkAccessDeniedBlocksTextEvenIfANewLineIsQueued() = runTest {
        val publisher = publisherWithFakeJpeg()
        val frame = song.copy(artwork = Bitmap.createBitmap(2, 2, Bitmap.Config.ARGB_8888))
        val gate = CompletableDeferred<Unit>()
        transport.imageGate = gate
        transport.imageFailure = DiscordApiException(403)
        publisher.update("A", frame)
        runCurrent()
        publisher.update("A", frame.copy(currentLyric = "二行目"))
        gate.complete(Unit)
        runCurrent()
        assertEquals(listOf("upload:A"), transport.operations)
        assertEquals(403, (reports.single().exceptionOrNull() as DiscordApiException).httpStatus)
        publisher.stop()
        runCurrent()
        assertEquals(listOf("upload:A", "clear:A"), transport.operations)
    }

    @Test
    fun aSongChangeDuringEncodingSuppressesTheStaleUploadAndPost() = runTest {
        lateinit var publisher: DiscordPublisher
        publisher = publisherWithFakeJpeg {
            publisher.update("A", song.copy(trackId = "two"))
            byteArrayOf(1)
        }
        publisher.update("A", song.copy(artwork = Bitmap.createBitmap(2, 2, Bitmap.Config.ARGB_8888)))
        runCurrent()
        assertEquals(listOf("publish:A:two"), transport.operations)
        assertNull(transport.posts.single().artworkUrl)
    }

    private fun TestScope.publisherWithFakeJpeg(encoder: (Bitmap) -> ByteArray? = { byteArrayOf(1) }) =
        DiscordPublisher(
            scope = backgroundScope,
            transport = transport,
            onStatus = { reports.add(it) },
            nowMs = { testScheduler.currentTime },
            io = StandardTestDispatcher(testScheduler),
            encodeArtwork = encoder,
        )

    private class FakeTransport : DiscordTransport {
        val operations = mutableListOf<String>()
        val posts = mutableListOf<DiscordPayload>()
        val uploads = mutableListOf<ByteArray>()
        var postGate: CompletableDeferred<Unit>? = null
        var clearGate: CompletableDeferred<Unit>? = null
        var imageGate: CompletableDeferred<Unit>? = null
        var postFailure: Exception? = null
        var imageFailure: Exception? = null
        var maxConcurrent = 0
        private var active = 0

        private suspend fun <T> call(name: String, action: suspend () -> T): T {
            operations.add(name)
            active++
            maxConcurrent = maxOf(maxConcurrent, active)
            return try { action() } finally { active-- }
        }

        override suspend fun status(token: String): DiscordStatus = error("Unexpected status lookup")

        override suspend fun publish(token: String, payload: DiscordPayload): DiscordStatus =
            call("publish:$token:${payload.trackId}") {
                posts.add(payload)
                val error = postFailure
                postGate?.await()
                error?.let { throw it }
                DiscordStatus(true, true, "updated")
            }

        override suspend fun clear(token: String) {
            call("clear:$token") { clearGate?.await() }
        }

        override suspend fun uploadArtwork(token: String, bytes: ByteArray, mimeType: String): DiscordArtwork =
            call("upload:$token") {
                assertEquals("image/jpeg", mimeType)
                uploads.add(bytes)
                imageGate?.await()
                imageFailure?.let { throw it }
                DiscordArtwork("https://example.invalid/cover/${uploads.size}", 60)
            }
    }
}
