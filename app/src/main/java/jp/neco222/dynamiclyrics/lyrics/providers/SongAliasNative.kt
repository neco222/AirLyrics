package jp.neco222.dynamiclyrics.lyrics.providers

object SongAliasNative {
    init {
        LyricsNativeLibrary.ensureLoaded()
    }

    external fun registerJson(json: String): Boolean
}
