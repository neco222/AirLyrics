package jp.neco222.dynamiclyrics.discord

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Test

class DiscordPayloadTest {
    private val track = DiscordPayload(
        trackId = "track-1",
        title = "曲名",
        artist = "歌手",
        album = "アルバム",
        positionMs = 12_500,
        durationMs = 210_000,
        isPlaying = false,
        sessionId = "session-1",
        sequence = 7,
    )

    @Test
    fun aPausedTrackKeepsItsMetadataAndMillisecondPosition() {
        val json = track.json()
        assertEquals(
            setOf("source_app", "track", "position_ms", "duration_ms", "is_playing", "session_id", "sequence"),
            json.keys().asSequence().toSet(),
        )
        assertEquals("DynamicLyrics", json.getString("source_app"))
        val metadata = json.getJSONObject("track")
        assertEquals(setOf("id", "title", "artist", "album"), metadata.keys().asSequence().toSet())
        assertEquals(track.trackId, metadata.getString("id"))
        assertEquals(track.title, metadata.getString("title"))
        assertEquals(track.artist, metadata.getString("artist"))
        assertEquals(track.album, metadata.getString("album"))
        assertEquals(track.positionMs, json.getLong("position_ms"))
        assertEquals(track.durationMs, json.getLong("duration_ms"))
        assertFalse(json.getBoolean("is_playing"))
        assertEquals(track.sessionId, json.getString("session_id"))
        assertEquals(track.sequence, json.getLong("sequence"))
    }

    @Test
    fun optionalFieldsDistinguishAnOmittedLineFromAnEmptyLine() {
        val payload = track.copy(
            currentLyric = "",
            artworkUrl = "https://example.invalid/cover",
            lyrics = "[00:00.00]一行目\n[00:12.50]二行目",
        )
        val json = payload.json()
        assertEquals("", json.getString("current_lyric"))
        assertEquals(payload.artworkUrl, json.getString("artwork_url"))
        assertEquals(payload.lyrics, json.getString("lyrics"))
        assertFalse(payload.toString().contains("一行目"))
        assertFalse(payload.toString().contains(track.title))
    }

    @Test
    fun trackLimitsUseUnicodeCodePointsAndLyricsLimitsUseUtf8Bytes() {
        val note = "🎵"
        val payload = track.copy(
            title = note.repeat(512),
            trackId = note.repeat(256),
            sessionId = note.repeat(128),
            currentLyric = note.repeat(1024),
            lyrics = note.repeat(32 * 1024),
        )
        assertEquals(payload.title, payload.json().getJSONObject("track").getString("title"))
        reject(payload.copy(title = payload.title + note))
        reject(payload.copy(trackId = payload.trackId + note))
        reject(payload.copy(sessionId = payload.sessionId + note))
        reject(payload.copy(currentLyric = payload.currentLyric + "a"))
        reject(payload.copy(lyrics = payload.lyrics + "a"))
        reject(track.copy(title = "\uD800"))
    }

    @Test
    fun invalidValuesCannotBecomeAnUpdate() {
        val maxTime = 7L * 24 * 60 * 60 * 1000
        track.copy(positionMs = maxTime, durationMs = 0, sequence = 0).encode()
        track.copy(positionMs = maxTime, durationMs = maxTime).encode()
        reject(track.copy(positionMs = -1))
        reject(track.copy(durationMs = -1))
        reject(track.copy(durationMs = maxTime + 1))
        reject(track.copy(positionMs = maxTime + 1, durationMs = 0))
        reject(track.copy(positionMs = track.durationMs + 1))
        reject(track.copy(sequence = -1))
        reject(track.copy(title = " "))
        reject(track.copy(sessionId = ""))
        reject(track.copy(artist = "artist\nartist"))
        reject(track.copy(album = "a".repeat(513)))
    }

    @Test
    fun lyricsAreBoundedByLinesAndFinalEncodedRequestSize() {
        val lines = "line\r\n".repeat(5000)
        track.copy(lyrics = lines).encode()
        reject(track.copy(lyrics = lines + "next"))
        reject(track.copy(lyrics = "\u0000".repeat(33_000)))
    }

    @Test
    fun artworkMustHaveAnAbsoluteHttpsUrlWithoutCredentials() {
        val prefix = "https://example.invalid/"
        val limit = prefix + "a".repeat(300 - prefix.length)
        track.copy(artworkUrl = limit).encode()
        reject(track.copy(artworkUrl = limit + "a"))
        reject(track.copy(artworkUrl = prefix + "例".repeat(100)))
        reject(track.copy(artworkUrl = "http://example.invalid/cover"))
        reject(track.copy(artworkUrl = "https://example.invalid/a b"))
        reject(track.copy(artworkUrl = "https://name:password@example.invalid/cover"))
        reject(track.copy(artworkUrl = "/cover"))
    }

    private fun DiscordPayload.json() = JSONObject(encode().toString(Charsets.UTF_8))

    private fun reject(payload: DiscordPayload) {
        assertThrows(IllegalArgumentException::class.java) { payload.encode() }
    }
}
