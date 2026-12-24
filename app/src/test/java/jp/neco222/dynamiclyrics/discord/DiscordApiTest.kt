package jp.neco222.dynamiclyrics.discord

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.json.JSONObject
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DiscordApiTest {
    private val payload = DiscordPayload(
        trackId = "one",
        title = "曲名",
        artist = "歌手",
        album = "アルバム",
        positionMs = 1234,
        durationMs = 4567,
        isPlaying = true,
        sessionId = "session",
        sequence = 1,
        currentLyric = "歌詞",
    )

    @Test
    fun allRequestsUseTheFixedOriginAndOnlySendCredentialsInTheHeader() = runBlocking {
        val calls = mutableListOf<Stub>()
        val api: DiscordTransport = DiscordApi { url ->
            val body = when (calls.size) {
                2 -> """{"ok":true,"artwork_url":"https://example.invalid/cover","expires_in":86400}"""
                3 -> """{"ok":true,"active":false}"""
                else -> STATUS
            }
            Stub(url, body = body).also(calls::add)
        }
        val expected = DiscordStatus(active = true, connected = true, workerState = "updated")
        assertEquals(expected, api.status("  $TOKEN  "))
        assertEquals(expected, api.publish(TOKEN, payload))
        val bytes = byteArrayOf(0xff.toByte(), 0xd8.toByte(), 0xff.toByte(), 1, 2, 3, 0xff.toByte(), 0xd9.toByte())
        val image = api.uploadArtwork(TOKEN, bytes, "image/jpeg")
        assertEquals(DiscordArtwork("https://example.invalid/cover", 86_400), image)
        api.clear(TOKEN)
        assertEquals(listOf("GET", "POST", "POST", "DELETE"), calls.map { it.requestMethod })
        calls.forEachIndexed { index, call ->
            val path = if (index == 2) "/api/now-playing/artwork" else "/api/now-playing"
            assertEquals("https", call.url.protocol)
            assertEquals(DiscordEndpoint.ORIGIN + path, call.url.toExternalForm())
            assertEquals("Bearer $TOKEN", call.getRequestProperty("Authorization"))
            assertEquals("identity", call.getRequestProperty("Accept-Encoding"))
            assertFalse(call.instanceFollowRedirects)
            assertFalse(call.useCaches)
            assertTrue(call.connectTimeout > 0 && call.readTimeout > 0)
            assertTrue(call.disconnected)
            assertFalse(call.written.toString("UTF-8").contains(TOKEN))
        }
        assertFalse(calls[0].doOutput)
        assertFalse(calls[3].doOutput)
        assertEquals("application/json; charset=utf-8", calls[1].getRequestProperty("Content-Type"))
        val json = JSONObject(calls[1].written.toString("UTF-8"))
        assertEquals("DynamicLyrics", json.getString("source_app"))
        assertEquals(payload.title, json.getJSONObject("track").getString("title"))
        assertEquals(payload.artist, json.getJSONObject("track").getString("artist"))
        assertEquals("歌詞", json.getString("current_lyric"))
        assertTrue(json.getBoolean("is_playing"))
        assertEquals("image/jpeg", calls[2].getRequestProperty("Content-Type"))
        assertArrayEquals(bytes, calls[2].written.toByteArray())
        assertEquals(calls[1].written.size(), calls[1].streamLength)
        assertEquals(bytes.size, calls[2].streamLength)
    }

    @Test
    fun inactivePlaybackAndAnUnlinkedAccountAreIndependent() = runBlocking {
        val body = """{"ok":true,"active":false,"social":{"connected":true}}"""
        val linked = DiscordApi { Stub(it, body = body) }.status(TOKEN)
        assertEquals(DiscordStatus(false, true, null), linked)
        val unlinked = DiscordApi { Stub(it, body = """{"ok":true,"active":true,"social":{"connected":false}}""") }
        assertEquals(DiscordStatus(true, false, null), unlinked.status(TOKEN))
    }

    @Test
    fun redirectsAndHttpErrorsAreNeverRetriedOrExposedAsRawText() = runBlocking {
        for (status in listOf(301, 302, 303, 307, 308, 401, 403, 409, 429, 503)) {
            val calls = mutableListOf<Stub>()
            val api = DiscordApi { Stub(it, status, TOKEN).also(calls::add) }
            val error = failure { api.publish(TOKEN, payload) }
            assertEquals(status, error.httpStatus)
            val call = calls.single()
            assertFalse(call.instanceFollowRedirects)
            assertFalse(call.requestedResponse)
            assertTrue(call.disconnected)
        }
    }

    @Test
    fun invalidRequestsDoNotOpenAnyConnection() = runBlocking {
        var count = 0
        val api = DiscordApi { count++; Stub(it) }
        for (invalid in listOf("", "   ", "a\r\nOther: bad", "a\t", "日本語", "a".repeat(4097))) {
            assertNull(failure { api.status(invalid) }.httpStatus)
        }
        assertNull(failure { api.publish(TOKEN, payload.copy(title = "")) }.httpStatus)
        assertNull(failure { api.uploadArtwork(TOKEN, ByteArray(0), "image/png") }.httpStatus)
        assertNull(failure { api.uploadArtwork(TOKEN, ByteArray(2 * 1024 * 1024 + 1), "image/png") }.httpStatus)
        assertNull(failure { api.uploadArtwork(TOKEN, byteArrayOf(1), "image/svg+xml") }.httpStatus)
        assertEquals(0, count)
    }

    @Test
    fun rejectsInvalidOrOversizedResponsesWithoutLeakingDetails() = runBlocking {
        val invalid = listOf(
            """{"ok":false,"active":true,"message":"$TOKEN"}""",
            """{"ok":true}""",
            "not-json $TOKEN",
            STATUS + " ".repeat(1024 * 1024),
        )
        for (body in invalid) {
            assertNull(failure { DiscordApi { Stub(it, body = body) }.status(TOKEN) }.httpStatus)
        }
        lateinit var call: Stub
        val api = DiscordApi { Stub(it, length = 1024 * 1024 + 1L).also { request -> call = request } }
        assertNull(failure { api.status(TOKEN) }.httpStatus)
        assertFalse(call.requestedResponse)
        assertTrue(call.disconnected)
        assertNull(failure { DiscordApi { throw IOException(TOKEN) }.status(TOKEN) }.httpStatus)
    }

    @Test
    fun artworkResponsesMustBeUsableByTheRelay() = runBlocking {
        for (url in listOf("http://example.invalid/cover", "https://user@example.invalid/cover", "/cover")) {
            val api = DiscordApi { Stub(it, body = """{"ok":true,"artwork_url":"$url","expires_in":86400}""") }
            assertNull(failure { api.uploadArtwork(TOKEN, byteArrayOf(1), "image/webp") }.httpStatus)
        }
    }

    @Test
    fun cancellingAnOutstandingRequestDisconnectsTheTransport() = runBlocking {
        val started = CompletableDeferred<Unit>()
        val released = CountDownLatch(1)
        val api = DiscordApi { url ->
            object : Stub(url) {
                override fun getResponseCode(): Int {
                    started.complete(Unit)
                    released.await(10, TimeUnit.SECONDS)
                    return 200
                }

                override fun disconnect() {
                    released.countDown()
                    super.disconnect()
                }
            }
        }
        val request = launch { api.status(TOKEN) }
        withTimeout(5_000) { started.await() }
        request.cancelAndJoin()
        assertTrue(released.await(5, TimeUnit.SECONDS))
        assertTrue(request.isCancelled)
    }

    @Test
    fun cancellationWhileOpeningTheOutputStreamPreventsWritingTheBody() = runBlocking {
        val opening = CompletableDeferred<Unit>()
        val release = CountDownLatch(1)
        val closed = CompletableDeferred<Unit>()
        val stream = object : ByteArrayOutputStream() {
            override fun close() {
                super.close()
                closed.complete(Unit)
            }
        }
        val api = DiscordApi { url ->
            object : Stub(url) {
                override fun getOutputStream(): ByteArrayOutputStream {
                    opening.complete(Unit)
                    check(release.await(10, TimeUnit.SECONDS))
                    return stream
                }
            }
        }
        val request = launch { api.uploadArtwork(TOKEN, byteArrayOf(1, 2, 3), "image/jpeg") }
        try {
            withTimeout(5_000) { opening.await() }
            request.cancelAndJoin()
        } finally {
            release.countDown()
        }
        withTimeout(5_000) { closed.await() }
        assertEquals(0, stream.size())
    }

    private suspend fun failure(call: suspend () -> Any?): DiscordApiException {
        try {
            call()
        } catch (error: DiscordApiException) {
            assertNull(error.cause)
            assertFalse(error.toString().contains(TOKEN))
            return error
        }
        throw AssertionError("Expected DiscordApiException")
    }

    private open class Stub(
        url: URL,
        private val status: Int = 200,
        private val body: String = STATUS,
        private val length: Long = -1,
    ) : HttpURLConnection(url) {
        val written = ByteArrayOutputStream()
        val streamLength get() = fixedContentLength
        var disconnected = false
        var requestedResponse = false

        override fun connect() = Unit
        override fun usingProxy() = false
        override fun disconnect() { disconnected = true }
        override fun getResponseCode() = status
        override fun getContentLengthLong() = length
        override fun getOutputStream() = written
        override fun getHeaderField(name: String?) = "https://example.invalid/redirect".takeIf { name == "Location" }
        override fun getInputStream(): ByteArrayInputStream {
            requestedResponse = true
            return ByteArrayInputStream(body.toByteArray(Charsets.UTF_8))
        }
    }

    private companion object {
        const val TOKEN = "dr_test_legacy"
        const val STATUS = """{"ok":true,"active":true,"social":{"connected":true,"worker":{"state":"updated"}}}"""
    }
}
