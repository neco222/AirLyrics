package jp.neco222.dynamiclyrics.media

import jp.neco222.dynamiclyrics.core.model.SongIdentity
import jp.neco222.dynamiclyrics.media.model.CurrentMediaInfo

internal val CurrentMediaInfo.displayText: String
    get() = formatSongDisplayText(title, artist)

internal val SongIdentity.displayText: String
    get() = formatSongDisplayText(title, artist)

private fun formatSongDisplayText(title: String, artist: String): String {
    return if (artist.isBlank()) title else "$title - $artist"
}
