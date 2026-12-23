package jp.neco222.dynamiclyrics.ui.model

internal data class NowPlayingUi(
    val source: String = "",
    val title: String = "",
    val album: String = "",
    val playing: Boolean = false,
    val positionMs: Long = 0L,
    val durationMs: Long = 0L,
    val loading: Boolean = false,
    val previous: String? = null,
    val current: String? = null,
    val next: String? = null,
    val credit: String? = null,
    val artist: String = "",
)
