package jp.neco222.dynamiclyrics.media.bluetooth

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import android.net.Uri
import androidx.test.core.app.ApplicationProvider
import jp.neco222.dynamiclyrics.media.MediaArtwork
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.GraphicsMode
import java.io.ByteArrayOutputStream
import java.io.FileNotFoundException

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class BluetoothArtworkDecoderTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val uri = Uri.parse("content://player.test/current")

    @Test
    fun smallArtworkKeepsItsPixelsAndSizeWithoutSharingThePlayersBitmap() {
        val original = Bitmap.createBitmap(23, 17, Bitmap.Config.ARGB_8888)
        original.setPixel(3, 8, Color.MAGENTA)
        val image = MediaArtwork.BitmapImage(original)
        val copy = requireNotNull(decodeBluetoothArtwork(context, image))
        assertNotSame(original, copy)
        assertFalse(original.isRecycled)
        assertEquals(Color.MAGENTA, original.getPixel(3, 8))
        original.eraseColor(Color.GREEN)
        assertThumbnail(copy, 23, 17)
        assertEquals(Color.MAGENTA, copy.getPixel(3, 8))
        assertEquals(Color.TRANSPARENT, copy.getPixel(0, 0))
        original.recycle()
        assertNull(decodeBluetoothArtwork(context, image))
    }

    @Test
    fun scalesTheLongerEdgeAndConvertsRgb565ToSoftwareArgb() {
        val source = Bitmap.createBitmap(301, 800, Bitmap.Config.RGB_565)
        source.eraseColor(Color.BLUE)
        val result = requireNotNull(decodeBluetoothArtwork(context, MediaArtwork.BitmapImage(source)))
        assertThumbnail(result, 75, 200)
        assertEquals(Color.BLUE, result.getPixel(37, 100))
        assertFalse(source.isRecycled)
        assertEquals(Bitmap.Config.RGB_565, source.config)
    }

    @Test
    fun hardwareArtworkCanBeReadBackWithoutChangingItsOwner() {
        val software = Bitmap.createBitmap(400, 240, Bitmap.Config.ARGB_8888)
        software.eraseColor(Color.RED)
        val source = requireNotNull(software.copy(Bitmap.Config.HARDWARE, false))
        val result = requireNotNull(decodeBluetoothArtwork(context, MediaArtwork.BitmapImage(source)))
        assertThumbnail(result, 200, 120)
        assertEquals(Color.RED, result.getPixel(100, 60))
        assertFalse(source.isRecycled)
    }

    @Test
    fun localArtworkUsesOriginalAspectRatioAndReturnsIndependentPixels() {
        val data = png(2_403, 307)
        var opens = 0
        shadowOf(context.contentResolver).registerInputStreamSupplier(uri) {
            opens++
            data.inputStream()
        }
        val result = requireNotNull(decodeBluetoothArtwork(context, MediaArtwork.UriImage(uri)))
        assertEquals(2, opens)
        assertThumbnail(result, 200, 26)
        assertEquals(Color.CYAN, result.getPixel(100, 13))
    }

    @Test
    fun panoramicArtworkStillHasAtLeastOnePixelOnTheShortEdge() {
        val data = png(8_192, 32)
        shadowOf(context.contentResolver).registerInputStreamSupplier(uri) { data.inputStream() }
        val result = requireNotNull(decodeBluetoothArtwork(context, MediaArtwork.UriImage(uri)))
        assertThumbnail(result, 200, 1)
        assertEquals(Color.CYAN, result.getPixel(0, 0))
    }

    @Test
    fun excessiveWidthIsRejectedAfterOnlyTheBoundsRead() {
        val data = png(32_769, 1)
        var opens = 0
        shadowOf(context.contentResolver).registerInputStreamSupplier(uri) {
            opens++
            data.inputStream()
        }
        assertNull(decodeBluetoothArtwork(context, MediaArtwork.UriImage(uri)))
        assertEquals(1, opens)
    }

    @Test
    fun unreadableCorruptAndRevokedImagesAreOptional() {
        val resolver = shadowOf(context.contentResolver)
        val image = MediaArtwork.UriImage(uri)
        resolver.registerInputStreamSupplier(uri) { throw FileNotFoundException() }
        assertNull(decodeBluetoothArtwork(context, image))
        resolver.registerInputStreamSupplier(uri) { byteArrayOf(1, 2, 3).inputStream() }
        assertNull(decodeBluetoothArtwork(context, image))
        val data = png(20, 10)
        var opens = 0
        resolver.registerInputStreamSupplier(uri) {
            if (++opens == 2) throw SecurityException("Read access revoked")
            data.inputStream()
        }
        assertNull(decodeBluetoothArtwork(context, image))
        assertEquals(2, opens)
    }

    @Test
    fun neverOpensNetworkOrUnsupportedUris() {
        var opens = 0
        for (value in listOf("https://example.org/art", "http://example.org/art", "file://remote/art", "data:,image")) {
            val remote = Uri.parse(value)
            shadowOf(context.contentResolver).registerInputStreamSupplier(remote) {
                opens++
                byteArrayOf().inputStream()
            }
            assertNull(decodeBluetoothArtwork(context, MediaArtwork.UriImage(remote)))
        }
        assertEquals(0, opens)
    }

    private fun png(width: Int, height: Int): ByteArray {
        val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        bitmap.eraseColor(Color.CYAN)
        return ByteArrayOutputStream().use { output ->
            check(bitmap.compress(Bitmap.CompressFormat.PNG, 100, output))
            output.toByteArray()
        }
    }

    private fun assertThumbnail(image: Bitmap, width: Int, height: Int) {
        assertEquals(Bitmap.Config.ARGB_8888, image.config)
        assertEquals(width, image.width)
        assertEquals(height, image.height)
    }
}
