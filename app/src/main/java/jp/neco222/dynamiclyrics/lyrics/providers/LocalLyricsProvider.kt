package jp.neco222.dynamiclyrics.lyrics.providers

import jp.neco222.dynamiclyrics.lyrics.storage.ManualLyricsSelectionStore
import jp.neco222.dynamiclyrics.core.model.SongIdentity
import jp.neco222.dynamiclyrics.lyrics.LyricsProviderResult
import jp.neco222.dynamiclyrics.lyrics.LyricsProvider
import jp.neco222.dynamiclyrics.lyrics.LyricsLookupRequest
import jp.neco222.dynamiclyrics.lyrics.storage.LyricsStorage

object LocalLyricsProvider : LyricsProvider {
    override val id: String = "local"
    override val name: String = "Local lyrics"

    override fun fetch(request: LyricsLookupRequest): Result<LyricsProviderResult?> = runCatching {
        LyricsStorage.withStorageLock {
            request.cancellationToken?.throwIfCancellationRequested()
            val song = SongIdentity(request.title, request.artist, request.album, request.durationMs)
            ManualLyricsSelectionStore.read(request.context, song)?.let { return@withStorageLock it.result }
            val info = LyricsStorage.readLyricsTextInfo(request.context, request.title, request.artist, request.durationMs)
            if (info?.providerId == "spicy" && info.indexKey.startsWith("spicy:")) {
                return@withStorageLock jp.neco222.dynamiclyrics.lyrics.storage.SpicyLyricsCache.forContext(request.context)
                    .read(info.indexKey.removePrefix("spicy:"))
            }
            val lyricsText = LyricsStorage.readLyricsText(
                context = request.context,
                title = request.title,
                artist = request.artist,
                durationMs = request.durationMs,
            ) ?: return@withStorageLock null
            request.cancellationToken?.throwIfCancellationRequested()

            LyricsProviderResult(
                providerId = id,
                providerName = name,
                lineLrc = if (info?.isUntimed == true) "" else lyricsText,
                untimedLyrics = if (info?.isUntimed == true) jp.neco222.dynamiclyrics.lyrics.UntimedLyrics(lyricsText, info.untimedTranslation) else null,
                matchedTitle = info?.matchedTitle?.takeIf { it.isNotBlank() } ?: request.title,
                matchedArtist = info?.matchedArtist?.takeIf { it.isNotBlank() } ?: request.artist,
                matchedAlbum = request.album,
                matchedDurationMs = request.durationMs,
                manualLocal = info?.provenance != LyricsStorage.PROVENANCE_DOWNLOADED,
                unisonOrigin = info?.unisonOrigin,
            )
        }
    }
}
