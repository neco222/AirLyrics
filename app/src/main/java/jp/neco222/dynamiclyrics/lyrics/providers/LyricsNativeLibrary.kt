package jp.neco222.dynamiclyrics.lyrics.providers

internal object LyricsNativeLibrary {
    private const val LIBRARY_NAME = "dynamiclyrics_lyrics"

    init {
        System.loadLibrary(LIBRARY_NAME)
    }

    fun ensureLoaded() = Unit
}
