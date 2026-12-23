package jp.neco222.dynamiclyrics.floating

/** A visible overlay already owns lyric lookup, including unsaved and manually selected results. */
internal fun interface OverlayPlaybackObserver {
    fun onOverlayTimeline(service: FloatingLyricsService, active: Boolean)
}

internal fun FloatingLyricsService.publishOverlayTimeline() {
    (application as? OverlayPlaybackObserver)?.onOverlayTimeline(this, shouldObserveSelectedMedia())
}

internal fun FloatingLyricsService.detachOverlayTimeline() {
    (application as? OverlayPlaybackObserver)?.onOverlayTimeline(this, false)
}
