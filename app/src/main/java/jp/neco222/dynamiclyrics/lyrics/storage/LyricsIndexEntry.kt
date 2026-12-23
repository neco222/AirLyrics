package jp.neco222.dynamiclyrics.lyrics.storage

import jp.neco222.dynamiclyrics.core.model.SongIdentity
import jp.neco222.dynamiclyrics.lyrics.UnisonLyricsOrigin

internal data class LyricsIndexEntry(
    val key: String,
    val title: String,
    val artist: String,
    val album: String,
    val durationMs: Long,
    val lyricsTextFile: String,
    val wordByWordFile: String = "",
    val provenance: String,
    val providerId: String,
    val wordByWordProviderId: String = "",
    val createdAt: Long,
    val updatedAt: Long,
    val matchedTitle: String = "",
    val matchedArtist: String = "",
    val matchedDurationMs: Long = 0L,
    val isUntimed: Boolean = false,
    val untimedTranslation: String? = null,
    val unisonOrigin: UnisonLyricsOrigin? = null,
    val wordByWordUnisonOrigin: UnisonLyricsOrigin? = null,
)

internal fun LyricsIndexEntry.toSongIdentity(): SongIdentity {
    return SongIdentity(
        title = title,
        artist = artist,
        album = album,
        durationMs = durationMs
    )
}
