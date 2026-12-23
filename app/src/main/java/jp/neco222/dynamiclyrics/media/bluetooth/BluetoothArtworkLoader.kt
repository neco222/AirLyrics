package jp.neco222.dynamiclyrics.media.bluetooth

import android.content.Context
import android.graphics.Bitmap
import android.media.MediaMetadata
import androidx.annotation.MainThread
import jp.neco222.dynamiclyrics.media.MediaArtwork
import jp.neco222.dynamiclyrics.media.mediaArtwork
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** One in-memory thumbnail for the active song. The relay clears it on a song or source change. */
@MainThread
internal class BluetoothArtworkLoader(
    private val app: Context,
    private val io: CoroutineDispatcher = Dispatchers.IO,
    private val decode: (Context, MediaArtwork) -> Bitmap? = ::decodeBluetoothArtwork,
    private val onReady: () -> Unit,
) : AutoCloseable {
    private data class Key(val mediaId: String?, val image: String)

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private var pending: Job? = null
    private var key: Key? = null
    private var thumbnail: Bitmap? = null
    private var iconKey: String? = null
    private var pendingIcon: MediaArtwork.BitmapImage? = null
    private var uriFailed = false
    private var retried = false

    fun current(metadata: MediaMetadata): Bitmap? {
        val source = try {
            metadata.mediaArtwork()
        } catch (_: RuntimeException) {
            null
        }
        if (source == null) {
            clear()
            return null
        }
        // Android may return a new Bitmap for every read of the same song.
        val next = Key(metadata.getString(MediaMetadata.METADATA_KEY_MEDIA_ID), source.refreshKey)
        if (next != key) clear()
        if (thumbnail != null && !uriFailed) return thumbnail

        // Only the display icon from this snapshot can stand in for a local artwork URI.
        val icon = if (source is MediaArtwork.UriImage) metadata.displayIcon() else null
        if (next == key && iconKey == icon?.refreshKey) return thumbnail
        iconKey = icon?.refreshKey
        pendingIcon = icon
        // An updated icon must not restart a URI read already in progress.
        if (next == key && !uriFailed) return null
        pending?.cancel()
        thumbnail = null
        key = next
        pending = scope.launch {
            var result = if (uriFailed) null else read(source)
            val fallback = pendingIcon
            pendingIcon = null
            if (result == null && source is MediaArtwork.UriImage) {
                uriFailed = true
                result = fallback?.let { read(it) }
                if (result == null && !retried) {
                    delay(1_000L)
                    retried = true
                    result = read(source)
                    uriFailed = result == null
                }
            }
            // A URI provider can finish after a skip, disconnect or permission change.
            if (key !== next || result == null) return@launch
            thumbnail = result
            // Revalidate the source, route and current lyric before publishing anything.
            onReady()
        }
        return null
    }

    private fun MediaMetadata.displayIcon() = try {
        getBitmap(MediaMetadata.METADATA_KEY_DISPLAY_ICON)?.takeUnless { it.isRecycled }
            ?.let { MediaArtwork.BitmapImage(it) }
    } catch (_: RuntimeException) {
        null
    }

    private suspend fun read(source: MediaArtwork) = withContext(io) {
        try {
            decode(app, source)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            null
        }
    }

    fun clear() {
        pending?.cancel()
        pending = null
        key = null
        thumbnail = null
        iconKey = null
        pendingIcon = null
        uriFailed = false
        retried = false
    }

    override fun close() {
        clear()
        scope.cancel()
    }
}
