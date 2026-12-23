package jp.neco222.dynamiclyrics.media

import android.content.ComponentName
import android.content.Context
import android.media.MediaMetadata
import android.media.session.MediaController
import android.media.session.MediaSessionManager
import android.media.session.PlaybackState
import android.os.SystemClock
import jp.neco222.dynamiclyrics.core.model.SpotifyTrackId
import jp.neco222.dynamiclyrics.media.bluetooth.BluetoothLyricsSession
import jp.neco222.dynamiclyrics.media.model.CurrentMediaInfo
import jp.neco222.dynamiclyrics.media.model.MediaSnapshotSequencer

object CurrentMediaReader {
    internal data class ControllerCandidate<T>(
        val value: T,
        val packageName: String,
        val hasMetadata: Boolean,
        val hasPlaybackState: Boolean,
        val hasMediaTitle: Boolean,
        val isPlaying: Boolean,
        val canResume: Boolean = false
    )

    fun getActiveControllers(context: Context): List<MediaController> {
        if (!MediaSourceStore.isDetectionEnabled(context)) return emptyList()
        return try {
            val mediaSessionManager =
                context.getSystemService(Context.MEDIA_SESSION_SERVICE) as MediaSessionManager
            val component = ComponentName(context, MediaNotificationListenerService::class.java)
            inputControllers(context, mediaSessionManager.getActiveSessions(component))
        } catch (_: Exception) {
            emptyList()
        }
    }

    // The proxy publishes lyrics as titles. Feeding those titles back into lookup would loop.
    internal fun inputControllers(context: Context, controllers: List<MediaController>) =
        controllers.filterNot { BluetoothLyricsSession.isOutput(context, it) }

    fun readSelectedCurrentMedia(context: Context, selectedPackage: String?): CurrentMediaInfo? {
        if (selectedPackage.isNullOrBlank()) return null

        return selectedController(getActiveControllers(context), selectedPackage)
            ?.toCurrentMediaInfo()
    }

    fun selectedController(
        controllers: List<MediaController>,
        selectedPackage: String?
    ): MediaController? {
        if (selectedPackage.isNullOrBlank()) return null
        val matches = controllers.filter { it.packageName == selectedPackage }
        return selectedCandidate(matches.map { it.toCandidate() }, selectedPackage)?.value
    }

    fun selectedControllersByPackage(
        controllers: List<MediaController>
    ): Map<String, MediaController> {
        return controllers
            .filter { it.packageName.isNotBlank() }
            .groupBy { it.packageName }
            .mapNotNull { (packageName, packageControllers) ->
                selectedController(packageControllers, packageName)?.let { packageName to it }
            }
            .toMap()
    }

    internal fun reconcileDetection(
        context: Context,
        controllersByPackage: Map<String, MediaController>
    ): MediaController? {
        if (!MediaSourceStore.isDetectionEnabled(context)) return null
        val detected = detectedCandidate(
            controllersByPackage.values.map { it.toCandidate() },
            MediaSourceStore.getSelectedPackage(context)
        )
        MediaSourceStore.saveSelectedPackage(context, detected?.packageName)
        return detected?.value
    }

    fun currentMediaFromController(
        controller: MediaController,
        state: PlaybackState? = controller.playbackState,
        metadata: MediaMetadata? = controller.metadata
    ): CurrentMediaInfo? {
        return controller.toCurrentMediaInfo(state, metadata)
    }

    private fun MediaController.toCandidate(): ControllerCandidate<MediaController> {
        val data = metadata
        val playback = playbackState
        return ControllerCandidate(
            value = this,
            packageName = packageName,
            hasMetadata = data != null,
            hasPlaybackState = playback != null,
            hasMediaTitle = !resolveMediaSongMetadata(packageName, data).title.isNullOrBlank(),
            isPlaying = playback?.state == PlaybackState.STATE_PLAYING,
            canResume = when (playback?.state) {
                PlaybackState.STATE_PAUSED, PlaybackState.STATE_BUFFERING,
                PlaybackState.STATE_CONNECTING, PlaybackState.STATE_FAST_FORWARDING,
                PlaybackState.STATE_REWINDING, PlaybackState.STATE_SKIPPING_TO_NEXT,
                PlaybackState.STATE_SKIPPING_TO_PREVIOUS, PlaybackState.STATE_SKIPPING_TO_QUEUE_ITEM -> true
                else -> false
            }
        )
    }

    internal fun <T> selectedCandidate(
        candidates: List<ControllerCandidate<T>>,
        selectedPackage: String?
    ): ControllerCandidate<T>? {
        if (selectedPackage.isNullOrBlank()) return null

        val selectedCandidates = candidates.filter {
            it.packageName == selectedPackage &&
                (it.hasMetadata || it.hasPlaybackState)
        }

        return selectedCandidates.firstOrNull { it.hasMediaTitle && it.isPlaying }
            ?: selectedCandidates.firstOrNull { it.hasMediaTitle }
            ?: selectedCandidates.firstOrNull { it.isPlaying }
            ?: selectedCandidates.firstOrNull { it.hasMetadata }
            ?: selectedCandidates.firstOrNull()
    }

    internal fun <T> detectedCandidate(
        candidates: List<ControllerCandidate<T>>,
        selectedPackage: String?
    ): ControllerCandidate<T>? {
        val usable = candidates.filter { it.hasMetadata && it.hasPlaybackState && it.hasMediaTitle }
        val previous = usable.firstOrNull { it.packageName == selectedPackage }
        // A still-playing session wins ties. A paused session may only retain the current selection.
        return previous?.takeIf { it.isPlaying }
            ?: usable.firstOrNull { it.isPlaying }
            ?: previous?.takeIf { it.canResume }
    }

    fun MediaController.toCurrentMediaInfo(
        state: PlaybackState? = playbackState,
        metadata: MediaMetadata? = this.metadata
    ): CurrentMediaInfo? {
        metadata ?: return null
        var ruleFallback = false
        val song = resolveMediaSongMetadata(packageName, metadata) { ruleFallback = true }
        val title = song.title.orEmpty().trim()
        if (title.isBlank()) return null

        val artist = song.artist.orEmpty()
        return CurrentMediaInfo(
            sourcePackage = this.packageName,
            isRuleFallback = ruleFallback,
            title = title,
            artist = artist,
            album = metadata.getString(MediaMetadata.METADATA_KEY_ALBUM).orEmpty(),
            durationMs = metadata.getLong(MediaMetadata.METADATA_KEY_DURATION),
            isPlaying = state?.state == PlaybackState.STATE_PLAYING,
            positionMs = estimatedPositionMs(state),
            snapshotSequence = MediaSnapshotSequencer.next(),
            spotifyTrackId = SpotifyTrackId.fromMediaSession(
                packageName,
                metadata.getString(MediaMetadata.METADATA_KEY_MEDIA_ID),
                metadata.getString(MediaMetadata.METADATA_KEY_MEDIA_URI)
            )
        )
    }

    fun estimatedPositionMs(state: PlaybackState?): Long {
        return estimatedPositionMs(state, SystemClock.elapsedRealtime())
    }

    internal fun estimatedPositionMs(state: PlaybackState?, elapsedRealtimeMs: Long): Long {
        if (state == null || state.position == PlaybackState.PLAYBACK_POSITION_UNKNOWN) {
            return 0L
        }

        val basePositionMs = state.position.coerceAtLeast(0L)
        if (state.state != PlaybackState.STATE_PLAYING || state.lastPositionUpdateTime <= 0L) {
            return basePositionMs
        }

        val elapsedMs = (elapsedRealtimeMs - state.lastPositionUpdateTime)
            .coerceAtLeast(0L)
        val speed = state.playbackSpeed.takeIf { it > 0f } ?: 1f
        return (basePositionMs + (elapsedMs * speed).toLong()).coerceAtLeast(0L)
    }
}
