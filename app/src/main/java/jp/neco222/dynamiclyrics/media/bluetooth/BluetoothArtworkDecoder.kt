package jp.neco222.dynamiclyrics.media.bluetooth

import android.content.ContentResolver
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Rect
import android.net.Uri
import androidx.annotation.WorkerThread
import androidx.core.graphics.createBitmap
import jp.neco222.dynamiclyrics.media.MediaArtwork
import kotlin.math.roundToInt

private const val MAX_EDGE = 200
private const val MAX_ENCODED_EDGE = 32_768
private const val MAX_ENCODED_PIXELS = 64L * 1024 * 1024

/** The caller owns the thumbnail. A player-owned bitmap must never be modified or recycled. */
@WorkerThread
internal fun decodeBluetoothArtwork(context: Context, source: MediaArtwork): Bitmap? = try {
    when (source) {
        is MediaArtwork.BitmapImage -> source.bitmap.takeUnless { it.isRecycled }?.thumbnail()
        is MediaArtwork.UriImage -> context.contentResolver.decodeLocalArtwork(source.uri)
    }
} catch (_: Exception) {
    // The provider can revoke access or replace the artwork between reads.
    null
}

private fun ContentResolver.decodeLocalArtwork(uri: Uri): Bitmap? {
    when (uri.scheme) {
        ContentResolver.SCHEME_CONTENT, ContentResolver.SCHEME_ANDROID_RESOURCE -> Unit
        ContentResolver.SCHEME_FILE -> if (!uri.authority.isNullOrEmpty()) return null
        else -> return null
    }
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    val input = openInputStream(uri) ?: return null
    input.use { BitmapFactory.decodeStream(it, null, bounds) }
    val width = bounds.outWidth
    val height = bounds.outHeight
    if (width !in 1..MAX_ENCODED_EDGE || height !in 1..MAX_ENCODED_EDGE ||
        width.toLong() * height > MAX_ENCODED_PIXELS
    ) return null

    // Sample by the longer edge, including panoramas. Bound the decode buffer even if
    // the provider supplies a different, larger file on the second open.
    val options = BitmapFactory.Options().apply {
        inScaled = false
        inSampleSize = Integer.highestOneBit(maxOf(width, height) / MAX_EDGE).coerceAtLeast(1)
        inBitmap = createBitmap(
            minOf(width, MAX_EDGE * 2), minOf(height, MAX_EDGE * 2), Bitmap.Config.ARGB_8888
        )
    }
    return try {
        openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, options) }
            ?.thumbnail(width, height)
    } finally {
        options.inBitmap?.recycle()
    }
}

private fun Bitmap.thumbnail(originalWidth: Int = width, originalHeight: Int = height): Bitmap? {
    val factor = (MAX_EDGE.toDouble() / maxOf(originalWidth, originalHeight)).coerceAtMost(1.0)
    val w = (originalWidth * factor).roundToInt().coerceAtLeast(1)
    val h = (originalHeight * factor).roundToInt().coerceAtLeast(1)
    if (width == w && height == h) return copy(Bitmap.Config.ARGB_8888, false)

    // A software Canvas cannot draw hardware pixels directly. Limit the readback to 16 MiB.
    val pixels = if (config == Bitmap.Config.HARDWARE) {
        if (width.toLong() * height > 4L * 1024 * 1024) return null
        copy(Bitmap.Config.ARGB_8888, false) ?: return null
    } else this
    return try {
        val result = createBitmap(w, h, Bitmap.Config.ARGB_8888)
        Canvas(result).drawBitmap(pixels, null, Rect(0, 0, w, h), Paint(Paint.FILTER_BITMAP_FLAG))
        result
    } finally {
        if (pixels !== this) pixels.recycle()
    }
}
