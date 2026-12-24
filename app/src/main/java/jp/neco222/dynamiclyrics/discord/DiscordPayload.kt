package jp.neco222.dynamiclyrics.discord

import java.net.URI
import org.json.JSONObject

internal data class DiscordPayload(
    val trackId: String,
    val title: String,
    val artist: String,
    val album: String,
    val positionMs: Long,
    val durationMs: Long,
    val isPlaying: Boolean,
    val sessionId: String,
    val sequence: Long,
    val currentLyric: String? = null,
    val artworkUrl: String? = null,
    val lyrics: String? = null,
) {
    internal fun encode(): ByteArray {
        require(trackId.isField(256) && title.isField(512) && title.isNotBlank())
        require(artist.isField(512) && album.isField(512))
        require(sessionId.isField(128) && sessionId.isNotBlank() && sequence >= 0)
        require(positionMs in 0..MAX_TIME_MS && durationMs in 0..MAX_TIME_MS)
        require(durationMs == 0L || positionMs <= durationMs)
        currentLyric?.let { require(it.fitsUtf8(4096)) }
        artworkUrl?.let { require(it.isDiscordArtworkUrl()) }
        lyrics?.let {
            require(it.fitsUtf8(128 * 1024))
            val lines = it.count { ch -> ch == '\n' } + if (it.isEmpty() || it.endsWith('\n')) 0 else 1
            require(lines <= 5000)
        }

        val track = JSONObject()
            .put("id", trackId)
            .put("title", title)
            .put("artist", artist)
            .put("album", album)
        val json = JSONObject()
            .put("source_app", "DynamicLyrics")
            .put("track", track)
            .put("position_ms", positionMs)
            .put("duration_ms", durationMs)
            .put("is_playing", isPlaying)
            .put("session_id", sessionId)
            .put("sequence", sequence)
        // The relay preserves omitted fields for the same track. Empty lines are explicit updates.
        currentLyric?.let { json.put("current_lyric", it) }
        artworkUrl?.let { json.put("artwork_url", it) }
        lyrics?.let { json.put("lyrics", it) }
        return json.toString().toByteArray(Charsets.UTF_8).also { require(it.size <= 192 * 1024) }
    }

    override fun toString(): String = "DiscordPayload(redacted)"

    private companion object {
        const val MAX_TIME_MS = 7L * 24 * 60 * 60 * 1000
    }
}

internal data class DiscordStatus(
    val active: Boolean,
    val connected: Boolean?,
    val workerState: String?,
)

internal data class DiscordArtwork(val url: String, val expiresInSeconds: Long) {
    override fun toString(): String = "DiscordArtwork(redacted)"
}

private fun String.isField(maxChars: Int): Boolean =
    codePointCount(0, length) <= maxChars && none { it.isISOControl() } && Charsets.UTF_8.newEncoder().canEncode(this)

private fun String.fitsUtf8(limit: Int): Boolean =
    length <= limit && toByteArray(Charsets.UTF_8).size <= limit && Charsets.UTF_8.newEncoder().canEncode(this)

internal fun String.isDiscordArtworkUrl(): Boolean {
    if (!fitsUtf8(300) || any { it.isISOControl() || it.isWhitespace() }) return false
    val uri = runCatching { URI(this) }.getOrNull() ?: return false
    return uri.scheme.equals("https", ignoreCase = true) && !uri.host.isNullOrEmpty() && uri.rawUserInfo == null
}
