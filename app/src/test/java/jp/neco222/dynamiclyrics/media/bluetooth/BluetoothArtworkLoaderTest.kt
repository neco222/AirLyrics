package jp.neco222.dynamiclyrics.media.bluetooth

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import android.media.MediaMetadata
import android.os.Looper
import androidx.test.core.app.ApplicationProvider
import jp.neco222.dynamiclyrics.media.MediaArtwork
import jp.neco222.dynamiclyrics.testutil.awaitUiCondition
import kotlinx.coroutines.test.StandardTestDispatcher
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.GraphicsMode
import org.robolectric.annotation.LooperMode
import org.robolectric.shadows.ShadowLooper
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference

@RunWith(RobolectricTestRunner::class)
@LooperMode(LooperMode.Mode.PAUSED)
class BluetoothArtworkLoaderTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val io = StandardTestDispatcher()
    private var decodes = 0
    private var deliveries = 0

    @Test
    fun decodesOffMainAndReusesTheThumbnailWhenThePlayerParcelsAnotherBitmap() {
        val worker = AtomicReference<Thread>()
        val calls = AtomicInteger()
        var callback: Thread? = null
        val thumbnail = image(Color.BLUE)
        BluetoothArtworkLoader(context, decode = { _, _ ->
            worker.set(Thread.currentThread())
            calls.incrementAndGet()
            thumbnail
        }, onReady = { callback = Thread.currentThread() }).use { loader ->
            assertNull(loader.current(song("A", image(Color.RED))))
            assertNull(loader.current(song("A", image(Color.RED))))
            awaitUiCondition { callback != null }
            assertNotSame(Looper.getMainLooper().thread, worker.get())
            assertSame(Looper.getMainLooper().thread, callback)
            assertSame(thumbnail, loader.current(song("A", image(Color.RED))))
            assertEquals(1, calls.get())
        }
    }

    @Test
    fun skipBeforeDeliveryInvalidatesTheOldResultEvenForIdenticalArtwork() {
        val next = song("B", image(Color.RED))
        queuedLoader().use { loader ->
            assertNull(loader.current(song("A", image(Color.RED))))
            decodeBeforeDelivery()
            assertEquals(1, decodes)
            assertNull(loader.current(next))
            decodeBeforeDelivery()
            assertEquals(0, deliveries)
            ShadowLooper.idleMainLooper()
            assertEquals(2, decodes)
            assertEquals(1, deliveries)
            assertEquals(Color.RED, requireNotNull(loader.current(next)).getPixel(0, 0))
        }
    }

    @Test
    fun clearAndCloseDiscardQueuedResultsAndClosePreventsFurtherWork() {
        val song = song("A", image(Color.GREEN))
        val loader = queuedLoader()
        try {
            assertNull(loader.current(song))
            decodeBeforeDelivery()
            loader.clear()
            assertNull(loader.current(song))
            decodeBeforeDelivery()
            assertEquals(2, decodes)
            assertEquals(0, deliveries)
        } finally {
            loader.close()
        }
        ShadowLooper.idleMainLooper()
        assertNull(loader.current(song))
        finishDecode()
        assertEquals(2, decodes)
        assertEquals(0, deliveries)
    }

    @Test
    fun missingAndLateArtworkNeverShowThePreviousThumbnail() {
        val missing = song("A")
        val first = song("A", image(Color.RED))
        val replacement = song("A", image(Color.BLUE))
        queuedLoader().use { loader ->
            assertNull(loader.current(missing))
            assertNull(loader.current(first))
            finishDecode()
            assertEquals(Color.RED, requireNotNull(loader.current(first)).getPixel(0, 0))
            assertNull(loader.current(replacement))
            finishDecode()
            assertEquals(Color.BLUE, requireNotNull(loader.current(replacement)).getPixel(0, 0))
            assertNull(loader.current(missing))
            assertNull(loader.current(replacement))
            finishDecode()
            assertEquals(3, deliveries)
        }
    }

    @Test
    fun badUrisDoNotRetryOnEveryLyricOrPreventTheNextCover() {
        queuedLoader().use { loader ->
            for (path in listOf("broken", "denied")) {
                val invalid = song("A", uri = "content://player.test/$path")
                assertNull(loader.current(invalid))
                finishDecode()
                assertNull(loader.current(invalid))
                finishDecode()
            }
            assertEquals(2, decodes)
            assertEquals(0, deliveries)
            val valid = song("A", image(Color.RED))
            assertNull(loader.current(valid))
            finishDecode()
            assertEquals(1, deliveries)
            assertEquals(Color.RED, requireNotNull(loader.current(valid)).getPixel(0, 0))
        }
    }

    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    fun unreadableUriUsesOnlyTheCurrentSnapshotsIconAndTracksReplacements() {
        val uri = "content://player.test/denied"
        fun withIcon(color: Int) = song("A", uri = uri, icon = image(color, 400, 200))
        queuedLoader().use { loader ->
            assertNull(loader.current(withIcon(Color.RED)))
            finishDecode() // Denied URI.
            finishDecode() // Display icon.
            val red = requireNotNull(loader.current(withIcon(Color.RED)))
            assertEquals(200, red.width)
            assertEquals(100, red.height)
            assertEquals(Color.RED, red.getPixel(100, 50))
            assertSame(red, loader.current(withIcon(Color.RED)))
            assertNull(loader.current(withIcon(Color.BLUE)))
            finishDecode()
            assertEquals(Color.BLUE, requireNotNull(loader.current(withIcon(Color.BLUE))).getPixel(100, 50))
            ShadowLooper.idleMainLooper(2, TimeUnit.SECONDS)
            finishDecode()
            assertEquals(3, decodes)
            assertEquals(2, deliveries)
            assertNull(loader.current(song("A", uri = uri)))
        }
    }

    @Test
    fun iconUpdateDuringTheUriReadUsesTheLatestIconWithoutReopeningTheUri() {
        val uri = "content://player.test/denied"
        val updated = song("A", uri = uri, icon = image(Color.BLUE))
        queuedLoader().use { loader ->
            assertNull(loader.current(song("A", uri = uri, icon = image(Color.RED))))
            decodeBeforeDelivery()
            assertNull(loader.current(updated))
            finishDecode()
            assertEquals(Color.BLUE, requireNotNull(loader.current(updated)).getPixel(0, 0))
            assertEquals(2, decodes)
            assertEquals(1, deliveries)
        }
    }

    @Test
    fun lateIconCancelsThePendingUriRetry() {
        val uri = "content://player.test/broken"
        val updated = song("A", uri = uri, icon = image(Color.BLUE))
        queuedLoader().use { loader ->
            assertNull(loader.current(song("A", uri = uri)))
            finishDecode()
            assertNull(loader.current(updated))
            finishDecode()
            ShadowLooper.idleMainLooper(2, TimeUnit.SECONDS)
            finishDecode()
            assertEquals(Color.BLUE, requireNotNull(loader.current(updated)).getPixel(0, 0))
            assertEquals(2, decodes)
            assertEquals(1, deliveries)
        }
    }

    @Test
    fun retriesAfterOneSecondAndKeepsTheRecoveredUriOverAnIcon() {
        val uri = "content://player.test/late"
        val source = song("A", uri = uri)
        queuedLoader().use { loader ->
            assertNull(loader.current(source))
            finishDecode()
            ShadowLooper.idleMainLooper(999, TimeUnit.MILLISECONDS)
            assertNull(loader.current(source))
            finishDecode()
            assertEquals(1, decodes)
            ShadowLooper.idleMainLooper(1, TimeUnit.MILLISECONDS)
            finishDecode()
            val recovered = requireNotNull(loader.current(source))
            assertEquals(Color.GREEN, recovered.getPixel(0, 0))
            assertSame(recovered, loader.current(song("A", uri = uri, icon = image(Color.RED))))
            assertEquals(2, decodes)
            assertEquals(1, deliveries)
        }
    }

    @Test
    fun permanentFailureStopsAfterOneRetryEvenAcrossLyricUpdates() {
        val invalid = song("A", uri = "content://player.test/denied")
        queuedLoader().use { loader ->
            repeat(6) {
                assertNull(loader.current(invalid))
                finishDecode()
                ShadowLooper.idleMainLooper(1, TimeUnit.SECONDS)
            }
            finishDecode()
            assertEquals(2, decodes)
            assertEquals(0, deliveries)
        }
    }

    @Test
    fun clearAndSongChangesCancelDelayedRetries() {
        val uri = "content://player.test/broken"
        queuedLoader().use { loader ->
            assertNull(loader.current(song("A", uri = uri)))
            finishDecode()
            loader.clear()
            ShadowLooper.idleMainLooper(2, TimeUnit.SECONDS)
            finishDecode()
            assertEquals(1, decodes)
            assertNull(loader.current(song("B", uri = uri)))
            finishDecode()
            assertNull(loader.current(song("C", image(Color.BLUE))))
            finishDecode()
            ShadowLooper.idleMainLooper(2, TimeUnit.SECONDS)
            finishDecode()
            assertEquals(3, decodes)
            assertEquals(1, deliveries)
        }
    }

    private fun queuedLoader() = BluetoothArtworkLoader(context, io, decode = { app, source ->
        decodes++
        when (source) {
            is MediaArtwork.BitmapImage -> decodeBluetoothArtwork(app, source)
            is MediaArtwork.UriImage -> when (source.uri.lastPathSegment) {
                "denied" -> throw SecurityException()
                "late" -> if (decodes == 2) image(Color.GREEN) else null
                else -> null
            }
        }
    }, onReady = { deliveries++ })

    // Let the decoder finish while keeping its main-thread delivery queued.
    private fun decodeBeforeDelivery() {
        ShadowLooper.idleMainLooper()
        io.scheduler.runCurrent()
    }

    private fun finishDecode() {
        decodeBeforeDelivery()
        ShadowLooper.idleMainLooper()
    }

    private fun image(color: Int, width: Int = 8, height: Int = 8) =
        Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888).apply { eraseColor(color) }

    private fun song(id: String, bitmap: Bitmap? = null, uri: String? = null, icon: Bitmap? = null) =
        MediaMetadata.Builder().apply {
            putString(MediaMetadata.METADATA_KEY_MEDIA_ID, id)
            bitmap?.let { putBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART, it) }
            uri?.let { putString(MediaMetadata.METADATA_KEY_ART_URI, it) }
            icon?.let { putBitmap(MediaMetadata.METADATA_KEY_DISPLAY_ICON, it) }
        }.build()
}
