package jp.neco222.dynamiclyrics.media

import jp.neco222.dynamiclyrics.core.model.SongIdentity
import jp.neco222.dynamiclyrics.media.model.CurrentMediaInfo

fun CurrentMediaInfo.toSongIdentity(): SongIdentity {
    return SongIdentity(
        title = title,
        artist = artist,
        album = album,
        durationMs = durationMs
    )
}
