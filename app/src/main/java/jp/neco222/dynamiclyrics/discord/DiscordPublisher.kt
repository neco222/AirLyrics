package jp.neco222.dynamiclyrics.discord

import android.graphics.Bitmap
import android.os.SystemClock
import androidx.annotation.MainThread
import java.io.ByteArrayOutputStream
import java.util.UUID
import java.util.concurrent.atomic.AtomicLong
import kotlin.math.abs
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

internal data class DiscordFrame(
    val trackId: String,
    val title: String,
    val artist: String,
    val album: String,
    val positionMs: Long,
    val durationMs: Long,
    val isPlaying: Boolean,
    val currentLyric: String?,
    val artwork: Bitmap?,
    val speed: Float = 1f,
    val lineKey: Long? = null,
) {
    override fun toString(): String = "DiscordFrame(redacted)"
}

/** One publisher in the application's main scope so stopping a service can still clear its presence. */
internal class DiscordPublisher(
    private val scope: CoroutineScope,
    private val transport: DiscordTransport,
    private val onStatus: (Result<DiscordStatus>) -> Unit,
    private val nowMs: () -> Long = SystemClock::elapsedRealtime,
    private val io: CoroutineDispatcher = Dispatchers.IO,
    private val encodeArtwork: (Bitmap) -> ByteArray? = ::encodeJpeg,
    private val onPauseExpired: () -> Unit = {},
) {
    private class Track(val token: String, var frame: DiscordFrame, var sampledAt: Long) {
        var dirty = true
        var lastAttempt: Long? = null
        var imageVersion = frame.artwork?.generationId
        var imageUrl: String? = null
        var refreshImageAt: Long? = null
    }

    private var current: Track? = null
    val hasPlayback: Boolean get() = current != null
    // Keep the deadline independent of the track. Seeking or choosing another song while
    // paused must not extend it. An explicit stop may still clear a retained presence.
    private var pauseUntil: Long? = null
    private var pauseTimeout: Job? = null
    private var sending: Job? = null
    private var sharedToken: String? = null
    private val pendingClears = linkedSetOf<String>()
    private var draining = false

    @MainThread
    fun update(token: String, frame: DiscordFrame) {
        if (token.isBlank() || frame.title.none { !it.isWhitespace() && !it.isISOControl() } ||
            (frame.durationMs > 0 && frame.positionMs >= frame.durationMs)
        ) {
            stop()
            return
        }
        if (sharedToken != null && sharedToken != token) stop()
        val now = nowMs()
        if (frame.isPlaying) {
            cancelPauseTimeout()
        } else {
            // Android can restore an old paused session on startup or when sharing is enabled.
            if (current == null || expirePauseIfDue(now)) return
            if (pauseUntil == null) {
                pauseUntil = now + PAUSE_LIMIT_MS
                pauseTimeout = scope.launch {
                    delay(PAUSE_LIMIT_MS)
                    expirePauseIfDue(nowMs())
                }
            }
        }
        sharedToken = token
        val previous = current
        if (previous == null || !previous.frame.sameTrack(frame)) {
            current = Track(token, frame, now)
        } else {
            val before = previous.frame
            val version = frame.artwork?.generationId
            if (before.artwork !== frame.artwork || previous.imageVersion != version) {
                previous.imageVersion = version
                previous.imageUrl = null
                previous.refreshImageAt = null
                previous.dirty = true
            }
            if (before.isPlaying != frame.isPlaying || before.speed != frame.speed ||
                before.durationMs != frame.durationMs || before.currentLyric != frame.currentLyric ||
                before.lineKey != frame.lineKey || frame.hasSeekedFrom(before, now - previous.sampledAt) ||
                previous.lastAttempt?.let { now - it >= HEARTBEAT_MS } == true ||
                previous.refreshImageAt?.let { now >= it } == true
            ) {
                previous.dirty = true
            }
            previous.frame = frame
            previous.sampledAt = now
            if (!previous.dirty) return
        }
        schedule()
    }

    @MainThread
    fun stop() {
        val token = sharedToken ?: return
        cancelPauseTimeout()
        current = null
        sharedToken = null
        pendingClears.add(token)
        schedule()
    }

    private fun cancelPauseTimeout() {
        pauseTimeout?.cancel()
        pauseTimeout = null
        pauseUntil = null
    }

    // Use elapsed time as well as the delayed callback. A sleeping phone or slow image
    // upload must not allow a queued POST through after the deadline.
    private fun expirePauseIfDue(now: Long): Boolean {
        val deadline = pauseUntil ?: return false
        if (now < deadline) return false
        cancelPauseTimeout()
        current = null
        // Cancel a pending artwork upload or POST, never the serialized DELETE queue.
        sending?.cancel()
        // Let LRCHub expire the last update. Do not enqueue a DELETE for a pause.
        onPauseExpired()
        return true
    }

    private fun schedule() {
        if (draining) return
        draining = true
        scope.launch {
            try {
                while (true) {
                    val token = pendingClears.firstOrNull()
                    if (token != null) {
                        // Finish an in-flight POST before DELETE, then admit the next track or credential.
                        val result = attempt { transport.clear(token) }
                        pendingClears.remove(token)
                        if (current == null && pendingClears.isEmpty()) {
                            result.exceptionOrNull()?.let { onStatus(Result.failure(it)) }
                        }
                        continue
                    }
                    val track = current?.takeIf { it.dirty } ?: break
                    val job = launch(start = CoroutineStart.LAZY) {
                        if (current === track && !expirePauseIfDue(nowMs())) publishLatest(track)
                    }
                    sending = job
                    try {
                        job.join()
                    } finally {
                        sending = null
                    }
                }
            } finally {
                draining = false
            }
        }
    }

    private suspend fun publishLatest(track: Track) {
        val bitmap = track.frame.artwork
        val version = track.imageVersion
        val now = nowMs()
        if (bitmap != null && (track.refreshImageAt ?: Long.MIN_VALUE) <= now) {
            val bytes = attempt { withContext(io) { encodeArtwork(bitmap) } }.getOrNull()
            if (!isCurrent(track, bitmap, version)) return
            val image = bytes?.let {
                val upload = attempt { transport.uploadArtwork(track.token, it, "image/jpeg") }
                currentCoroutineContext().ensureActive()
                if (expirePauseIfDue(nowMs())) return
                val failure = upload.exceptionOrNull() as? DiscordApiException
                if (failure?.accessDenied == true) {
                    rejectAccess(track, Result.failure(failure))
                    return
                }
                upload.getOrNull()
            }
            if (!isCurrent(track, bitmap, version)) return
            track.imageUrl = image?.url
            // A failed image should not block text or trigger another upload on every lyric.
            val ttlMs = image?.expiresInSeconds?.coerceIn(1L, 86_400L)?.times(1000L) ?: HEARTBEAT_MS
            track.refreshImageAt = now + ttlMs
        }

        // The position and line can change while an image is being prepared or uploaded.
        if (expirePauseIfDue(nowMs())) return
        val latest = track.frame
        track.dirty = false
        track.lastAttempt = nowMs()
        val result = attempt { transport.publish(track.token, latest.payload(track.imageUrl)) }
        currentCoroutineContext().ensureActive()
        if (expirePauseIfDue(nowMs())) return
        if ((result.exceptionOrNull() as? DiscordApiException)?.accessDenied == true ||
            result.getOrNull()?.connected == false
        ) {
            rejectAccess(track, result)
        } else if (current === track && !track.dirty) {
            onStatus(result)
        }
    }

    private fun rejectAccess(track: Track, result: Result<DiscordStatus>) {
        val active = current ?: return
        // A rejection applies across lines and songs, but never across a stop or token switch.
        // The serialized drain cannot remove a pending DELETE until this request returns.
        if (active.token != track.token || track.token in pendingClears) return
        active.dirty = false
        active.lastAttempt = nowMs()
        onStatus(result)
    }

    private fun isCurrent(track: Track, bitmap: Bitmap, version: Int?): Boolean =
        current === track && track.frame.artwork === bitmap && track.imageVersion == version &&
            !expirePauseIfDue(nowMs())

    private fun DiscordFrame.sameTrack(other: DiscordFrame): Boolean =
        trackId == other.trackId && title == other.title && artist == other.artist && album == other.album

    private fun DiscordFrame.hasSeekedFrom(previous: DiscordFrame, elapsedMs: Long): Boolean {
        if (positionMs == previous.positionMs) return false
        if (!isPlaying || positionMs < previous.positionMs) return true
        val expected = previous.positionMs.toDouble() + elapsedMs.coerceAtLeast(0) * previous.speed.toDouble()
        return abs(positionMs - expected) >= SEEK_THRESHOLD_MS
    }

    private fun DiscordFrame.payload(imageUrl: String?) = DiscordPayload(
        trackId = trackId.limited(256),
        title = title.limited(512),
        artist = artist.limited(512),
        album = album.limited(512),
        positionMs = positionMs.coerceIn(0L, MAX_TIME_MS),
        durationMs = durationMs.coerceIn(0L, MAX_TIME_MS),
        isPlaying = isPlaying,
        sessionId = processSession,
        sequence = processSequence.incrementAndGet(),
        currentLyric = currentLyric?.limited(4096, countBytes = true),
        artworkUrl = imageUrl,
    )

    private suspend fun <T> attempt(block: suspend () -> T): Result<T> = try {
        Result.success(block())
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (error: Exception) {
        Result.failure(error as? DiscordApiException ?: DiscordApiException())
    }

    private companion object {
        val processSession = UUID.randomUUID().toString()
        val processSequence = AtomicLong()
        const val HEARTBEAT_MS = 30_000L
        const val PAUSE_LIMIT_MS = 3 * 60_000L
        const val SEEK_THRESHOLD_MS = 500L
        const val MAX_TIME_MS = 7L * 24 * 60 * 60 * 1000
    }
}

private fun encodeJpeg(bitmap: Bitmap): ByteArray? {
    if (bitmap.isRecycled) return null
    val output = ByteArrayOutputStream()
    return if (bitmap.compress(Bitmap.CompressFormat.JPEG, 90, output)) output.toByteArray() else null
}

/** Metadata is limited in Unicode code points, while current_lyric is limited in UTF-8 bytes. */
private fun String.limited(limit: Int, countBytes: Boolean = false): String {
    val out = StringBuilder(minOf(length, limit))
    var remaining = limit
    var offset = 0
    while (offset < length && remaining > 0) {
        val cp = codePointAt(offset)
        offset += Character.charCount(cp)
        val clean = when {
            cp in 0xD800..0xDFFF -> 0xFFFD
            !countBytes && Character.isISOControl(cp) -> ' '.code
            else -> cp
        }
        remaining -= when {
            !countBytes || clean < 0x80 -> 1
            clean < 0x800 -> 2
            clean < 0x10000 -> 3
            else -> 4
        }
        if (remaining < 0) break
        out.appendCodePoint(clean)
    }
    return out.toString()
}
