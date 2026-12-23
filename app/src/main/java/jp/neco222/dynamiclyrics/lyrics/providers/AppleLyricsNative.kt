package jp.neco222.dynamiclyrics.lyrics.providers

object AppleLyricsNative {
    init {
        LyricsNativeLibrary.ensureLoaded()
    }

    external fun requestManualJson(
        request: String,
        mediaUserToken: String,
        developerToken: String,
        storefront: String,
        lookupId: Long
    ): String

    external fun fetchLyricsJson(
        title: String,
        artist: String,
        album: String,
        durationMs: Long,
        mediaUserToken: String,
        developerToken: String,
        storefront: String,
        lookupId: Long
    ): String
}
