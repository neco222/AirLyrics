package jp.neco222.dynamiclyrics.app.playback

import android.app.Application
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import jp.neco222.dynamiclyrics.discord.DiscordApiException
import jp.neco222.dynamiclyrics.discord.DiscordArtwork
import jp.neco222.dynamiclyrics.discord.DiscordCredentials
import jp.neco222.dynamiclyrics.discord.DiscordFrame
import jp.neco222.dynamiclyrics.discord.DiscordPayload
import jp.neco222.dynamiclyrics.discord.DiscordStatus
import jp.neco222.dynamiclyrics.discord.DiscordTransport
import jp.neco222.dynamiclyrics.media.MediaSourceStore
import jp.neco222.dynamiclyrics.ui.model.DiscordUiState
import jp.neco222.dynamiclyrics.ui.model.DiscordUiStatus
import javax.crypto.KeyGenerator
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class DiscordControllerTest {
    private lateinit var app: Context
    private lateinit var credentials: DiscordCredentials
    private val preferences get() = app.getSharedPreferences("discord", Context.MODE_PRIVATE)
    private val relay = FakeRelay()
    private var changes = 0
    private val frame = DiscordFrame(
        trackId = "one",
        title = "曲名",
        artist = "歌手",
        album = "アルバム",
        positionMs = 1200,
        durationMs = 180_000,
        isPlaying = true,
        currentLyric = "一行目",
        artwork = null,
    )

    @Before
    fun setUp() {
        app = ApplicationProvider.getApplicationContext()
        val key = KeyGenerator.getInstance("AES").apply { init(256) }.generateKey()
        credentials = DiscordCredentials(app) { key }
        reset()
    }

    @After
    fun reset() {
        credentials.erase()
        preferences.edit().clear().commit()
        MediaSourceStore.setDetectionEnabled(app, true)
    }

    private fun TestScope.createController(store: DiscordCredentials = credentials): DiscordController {
        val controller = DiscordController(
            app = app,
            scope = backgroundScope,
            credentials = store,
            transport = relay,
            io = StandardTestDispatcher(testScheduler),
            nowMs = { testScheduler.currentTime },
            onChanged = { changes++ },
        )
        runCurrent()
        return controller
    }

    private fun TestScope.enabledController(): DiscordController {
        val controller = createController()
        controller.saveToken(TOKEN)
        runCurrent()
        controller.setEnabled(true)
        runCurrent()
        assertTrue(controller.canPublish)
        assertEquals(DiscordUiStatus.Ready, controller.state.value.status)
        return controller
    }

    @Test
    fun enablingOrRestoringSharingDoesNotSendAnAlreadyPausedTrack() = runTest {
        val enabled = enabledController()
        val paused = frame.copy(isPlaying = false)
        val restarted = createController()
        for (controller in listOf(enabled, restarted)) {
            assertTrue(controller.canPublish)
            assertFalse(controller.shouldShare(isPlaying = false))
            controller.update(paused)
            controller.update(paused.copy(trackId = "changed", positionMs = 42_000))
            advanceTimeBy(220_000)
            runCurrent()
            assertEquals(DiscordUiStatus.Ready, controller.state.value.status)
            assertTrue(controller.shouldShare(isPlaying = true))
            controller.stop()
        }
        runCurrent()
        assertEquals(listOf("status", "status"), relay.calls)
    }

    @Test
    fun pauseTimeoutReturnsToReadyWithoutDisablingOrDeletingAndResumesImmediately() = runTest {
        val controller = enabledController()
        controller.update(frame)
        runCurrent()
        val paused = frame.copy(isPlaying = false)
        controller.update(paused)
        runCurrent()
        val initialChanges = changes
        advanceTimeBy(179_999)
        assertTrue(controller.shouldShare(false))
        assertEquals(DiscordUiStatus.Updated, controller.state.value.status)
        advanceTimeBy(1)
        runCurrent()
        assertFalse(controller.shouldShare(false))
        assertTrue(controller.canPublish)
        assertTrue(preferences.getBoolean("enabled", false))
        assertEquals(DiscordUiStatus.Ready, controller.state.value.status)
        assertEquals(initialChanges + 1, changes)
        controller.update(paused.copy(positionMs = 9_000))
        advanceTimeBy(180_000)
        runCurrent()
        assertEquals(listOf("status", "status", "publish", "publish"), relay.calls)
        controller.update(frame)
        runCurrent()
        assertEquals(3, relay.trackIds.size)
        assertEquals(DiscordUiStatus.Updated, controller.state.value.status)
        assertFalse("clear" in relay.calls)
    }

    @Test
    fun resumingBeforeTheDeadlineCancelsTheOldTimerAndTheNextPauseGetsThreeMinutes() = runTest {
        val controller = enabledController()
        val paused = frame.copy(isPlaying = false)
        controller.update(frame)
        runCurrent()
        controller.update(paused)
        runCurrent()
        advanceTimeBy(179_999)
        controller.update(frame)
        runCurrent()
        advanceTimeBy(60_000)
        assertTrue(controller.shouldShare(false))
        controller.update(paused)
        runCurrent()
        advanceTimeBy(179_999)
        assertTrue(controller.shouldShare(false))
        advanceTimeBy(1)
        runCurrent()
        assertFalse(controller.shouldShare(false))
        assertFalse("clear" in relay.calls)
        assertEquals(4, relay.trackIds.size)
    }

    @Test
    fun explicitDisableCanClearTheRetainedPresenceAfterThePauseTimerGoesQuiet() = runTest {
        val controller = enabledController()
        controller.update(frame)
        runCurrent()
        controller.update(frame.copy(isPlaying = false))
        runCurrent()
        advanceTimeBy(180_000)
        runCurrent()
        assertFalse("clear" in relay.calls)
        controller.setEnabled(false)
        controller.stop()
        runCurrent()
        assertEquals(1, relay.calls.count { it == "clear" })
        assertFalse(controller.state.value.enabled)
    }

    @Test
    fun startupIsPrivateAndInvalidInputNeverReachesTheRelay() = runTest {
        val controller = createController()
        assertEquals(DiscordUiState(), controller.state.value)
        controller.setEnabled(true)
        controller.checkConnection()
        controller.update(frame)
        controller.saveToken("invalid\nheader")
        runCurrent()
        assertEquals(DiscordUiStatus.InvalidToken, controller.state.value.status)
        assertFalse(controller.canPublish)
        assertNull(credentials.read())
        assertTrue(relay.calls.isEmpty())
    }

    @Test
    fun savingChecksTheTrimmedCredentialWithoutOptingInAndRemovalErasesIt() = runTest {
        val controller = createController()
        val gate = CompletableDeferred<Unit>()
        relay.verifying = gate
        controller.saveToken("  $TOKEN  ")
        runCurrent()
        assertEquals(DiscordUiStatus.Checking, controller.state.value.status)
        assertEquals(TOKEN, credentials.read())
        assertTrue(controller.state.value.hasToken)
        assertFalse(controller.canPublish)
        controller.checkConnection()
        controller.update(frame)
        gate.complete(Unit)
        runCurrent()
        assertEquals(listOf("status"), relay.calls)
        assertEquals(DiscordUiStatus.Ready, controller.state.value.status)
        assertFalse(controller.state.value.enabled)
        assertFalse(controller.state.value.toString().contains(TOKEN))
        assertTrue(preferences.all.values.none { it == TOKEN })
        controller.removeToken()
        runCurrent()
        assertNull(credentials.read())
        assertEquals(DiscordUiState(), controller.state.value)
        assertEquals(listOf("status"), relay.calls)
    }

    @Test
    fun unlinkedAccountNeedsAuthorizationAndARecheckAloneDoesNotEnableSharing() = runTest {
        relay.connected = false
        val controller = createController()
        controller.saveToken(TOKEN)
        runCurrent()
        assertEquals(DiscordUiStatus.NeedsAuthorization, controller.state.value.status)
        controller.setEnabled(true)
        runCurrent()
        assertFalse(controller.canPublish)
        assertTrue(controller.state.value.hasToken)
        relay.connected = true
        controller.checkConnection()
        runCurrent()
        assertEquals(DiscordUiStatus.Ready, controller.state.value.status)
        assertFalse(controller.canPublish)
        controller.setEnabled(true)
        runCurrent()
        assertTrue(controller.canPublish)
        assertTrue(preferences.getBoolean("enabled", false))
        assertTrue(relay.calls.all { it == "status" })
    }

    @Test
    fun explicitDisableClearsOnceKeepsTheCredentialAndSurvivesRestart() = runTest {
        val controller = enabledController()
        controller.update(frame)
        runCurrent()
        assertEquals(DiscordUiStatus.Updated, controller.state.value.status)
        controller.setEnabled(false)
        controller.stop()
        controller.update(frame)
        runCurrent()
        assertEquals(listOf("status", "status", "publish", "clear"), relay.calls)
        assertFalse(controller.canPublish)
        assertEquals(DiscordUiStatus.Idle, controller.state.value.status)
        assertEquals(TOKEN, credentials.read())
        assertFalse(preferences.getBoolean("enabled", true))
        assertTrue(changes >= 2)
        val restarted = createController()
        assertTrue(restarted.state.value.hasToken)
        assertFalse(restarted.canPublish)
        assertEquals(DiscordUiStatus.Idle, restarted.state.value.status)
    }

    @Test
    fun systemSwitchBlocksAllPlaybackAndResumesAnExistingOptIn() = runTest {
        val controller = enabledController()
        controller.update(frame)
        runCurrent()
        controller.systemChanged(false)
        controller.systemChanged(false)
        controller.update(frame.copy(trackId = "two"))
        runCurrent()
        assertFalse(controller.canPublish)
        assertFalse(controller.state.value.systemEnabled)
        assertTrue(controller.state.value.enabled)
        assertTrue(preferences.getBoolean("enabled", false))
        assertEquals(listOf("status", "status", "publish", "clear"), relay.calls)
        controller.systemChanged(true)
        controller.update(frame.copy(trackId = "three"))
        runCurrent()
        assertTrue(controller.canPublish)
        assertEquals(listOf("one", "three"), relay.trackIds)
        assertEquals(DiscordUiStatus.Updated, controller.state.value.status)
    }

    @Test
    fun restoredOptInStaysSilentWhenTheSystemIsInitiallyOff() = runTest {
        credentials.save(TOKEN)
        preferences.edit().putBoolean("enabled", true).commit()
        MediaSourceStore.setDetectionEnabled(app, false)
        val controller = createController()
        assertTrue(controller.state.value.enabled)
        assertFalse(controller.canPublish)
        controller.update(frame)
        runCurrent()
        assertTrue(relay.calls.isEmpty())
        MediaSourceStore.setDetectionEnabled(app, true)
        controller.systemChanged(true)
        controller.update(frame)
        runCurrent()
        assertEquals(listOf("one"), relay.trackIds)
    }

    @Test
    fun invalidAndExpiredCredentialsBlockNewUpdatesAndClearPublishedPresence() = runTest {
        relay.statusError = 401
        val controller = createController()
        controller.saveToken(TOKEN)
        runCurrent()
        assertEquals(DiscordUiStatus.InvalidToken, controller.state.value.status)
        assertFalse(controller.canPublish)
        relay.statusError = null
        controller.setEnabled(true)
        runCurrent()
        relay.publishError = 403
        controller.update(frame)
        runCurrent()
        assertEquals(DiscordUiStatus.InvalidToken, controller.state.value.status)
        assertFalse(controller.canPublish)
        assertFalse(preferences.getBoolean("enabled", true))
        controller.update(frame.copy(trackId = "blocked"))
        runCurrent()
        assertEquals(listOf("one"), relay.trackIds)
        assertEquals("clear", relay.calls.last())
    }

    @Test
    fun revokedDiscordAuthorizationDisablesDeliveryWithoutDiscardingTheToken() = runTest {
        val controller = enabledController()
        relay.connected = false
        controller.update(frame)
        runCurrent()
        assertEquals(DiscordUiStatus.NeedsAuthorization, controller.state.value.status)
        assertFalse(controller.canPublish)
        assertTrue(controller.state.value.hasToken)
        assertEquals(TOKEN, credentials.read())
        assertEquals("clear", relay.calls.last())
    }

    @Test
    fun workerAndTransientNetworkErrorsAreDistinctAndRecoverWithoutAnotherOptIn() = runTest {
        val controller = enabledController()
        relay.workerState = "pending"
        controller.update(frame)
        runCurrent()
        assertEquals(DiscordUiStatus.Sending, controller.state.value.status)
        relay.workerState = "updated"
        controller.checkConnection()
        runCurrent()
        assertEquals(DiscordUiStatus.Updated, controller.state.value.status)
        relay.workerState = "error"
        controller.update(frame.copy(currentLyric = "二行目"))
        runCurrent()
        assertEquals(DiscordUiStatus.WorkerError, controller.state.value.status)
        relay.publishError = 503
        controller.update(frame.copy(currentLyric = "三行目"))
        runCurrent()
        assertEquals(DiscordUiStatus.ConnectionError, controller.state.value.status)
        assertTrue(controller.canPublish)
        relay.publishError = null
        relay.workerState = "updated"
        controller.update(frame.copy(currentLyric = "四行目"))
        runCurrent()
        assertEquals(DiscordUiStatus.Updated, controller.state.value.status)
        controller.stop()
        runCurrent()
        assertEquals(DiscordUiStatus.Ready, controller.state.value.status)
    }

    @Test
    fun disablingDuringVerificationPreventsALateOptIn() = runTest {
        val controller = createController()
        controller.saveToken(TOKEN)
        runCurrent()
        val gate = CompletableDeferred<Unit>()
        relay.verifying = gate
        controller.setEnabled(true)
        runCurrent()
        assertEquals(DiscordUiStatus.Checking, controller.state.value.status)
        controller.setEnabled(false)
        gate.complete(Unit)
        runCurrent()
        controller.update(frame)
        runCurrent()
        assertFalse(controller.canPublish)
        assertEquals(DiscordUiStatus.Idle, controller.state.value.status)
        assertTrue(relay.trackIds.isEmpty())
    }

    @Test
    fun aSlowStatusCheckCannotOverwriteANewerPostOrBlockTheNextCheck() = runTest {
        val controller = enabledController()
        controller.update(frame)
        runCurrent()
        val gate = CompletableDeferred<Unit>()
        relay.verifying = gate
        relay.statusError = 401
        controller.checkConnection()
        runCurrent()
        assertEquals(DiscordUiStatus.Checking, controller.state.value.status)
        controller.update(frame.copy(currentLyric = "二行目"))
        runCurrent()
        assertEquals(DiscordUiStatus.Updated, controller.state.value.status)
        relay.verifying = null
        relay.statusError = null
        relay.workerState = "error"
        controller.checkConnection()
        runCurrent()
        gate.complete(Unit)
        runCurrent()
        assertTrue(controller.canPublish)
        assertEquals(DiscordUiStatus.WorkerError, controller.state.value.status)
        assertEquals(4, relay.calls.count { it == "status" })
        assertFalse("clear" in relay.calls)
    }

    @Test
    fun aLateSuccessfulCheckCannotUndoRevocationAndCredentialRemoval() = runTest {
        val controller = enabledController()
        controller.update(frame)
        runCurrent()
        val gate = CompletableDeferred<Unit>()
        relay.verifying = gate
        controller.checkConnection()
        runCurrent()
        relay.connected = false
        controller.update(frame.copy(currentLyric = "二行目"))
        runCurrent()
        assertEquals(DiscordUiStatus.NeedsAuthorization, controller.state.value.status)
        controller.removeToken()
        runCurrent()
        gate.complete(Unit)
        runCurrent()
        assertEquals(DiscordUiState(), controller.state.value)
        assertNull(credentials.read())
        assertEquals(1, relay.calls.count { it == "clear" })
    }

    @Test
    fun aQueuedLyricCannotHideAnExpiredCredential() = runTest {
        val controller = enabledController()
        val gate = CompletableDeferred<Unit>()
        relay.posting = gate
        relay.publishError = 401
        controller.update(frame)
        runCurrent()
        controller.update(frame.copy(currentLyric = "二行目"))
        relay.publishError = null
        gate.complete(Unit)
        runCurrent()
        assertFalse(controller.canPublish)
        assertEquals(DiscordUiStatus.InvalidToken, controller.state.value.status)
        assertEquals(listOf("status", "status", "publish", "clear"), relay.calls)
    }

    @Test
    fun revokedAccessDuringTrackChangeStopsBeforeTheQueuedSong() = runTest {
        val controller = enabledController()
        val gate = CompletableDeferred<Unit>()
        relay.posting = gate
        relay.connected = false
        controller.update(frame)
        runCurrent()
        controller.update(frame.copy(trackId = "two"))
        relay.connected = true
        gate.complete(Unit)
        runCurrent()
        assertFalse(controller.canPublish)
        assertEquals(DiscordUiStatus.NeedsAuthorization, controller.state.value.status)
        assertEquals(listOf("one"), relay.trackIds)
        assertEquals("clear", relay.calls.last())
    }

    @Test
    fun rapidSystemRestartClearsBeforeResumingAndIgnoresTheOldRejection() = runTest {
        val controller = enabledController()
        val gate = CompletableDeferred<Unit>()
        relay.posting = gate
        relay.publishError = 403
        controller.update(frame)
        runCurrent()
        controller.systemChanged(false)
        controller.stop()
        controller.systemChanged(true)
        controller.update(frame.copy(trackId = "two"))
        relay.publishError = null
        gate.complete(Unit)
        runCurrent()
        assertTrue(controller.canPublish)
        assertEquals(DiscordUiStatus.Updated, controller.state.value.status)
        assertEquals(listOf("status", "status", "publish", "clear", "publish"), relay.calls)
        assertEquals(listOf("one", "two"), relay.trackIds)
    }

    @Test
    fun anUnavailableStorageKeyNeverStartsPlaybackDelivery() = runTest {
        credentials.save(TOKEN)
        preferences.edit().putBoolean("enabled", true).commit()
        val controller = createController(DiscordCredentials(app) { error("Storage key unavailable") })
        assertEquals(DiscordUiStatus.StorageError, controller.state.value.status)
        assertFalse(controller.canPublish)
        assertFalse(controller.state.value.hasToken)
        assertTrue(relay.calls.isEmpty())
    }

    private class FakeRelay : DiscordTransport {
        val calls = mutableListOf<String>()
        val trackIds = mutableListOf<String>()
        var connected = true
        var workerState: String? = "updated"
        var statusError: Int? = null
        var publishError: Int? = null
        var verifying: CompletableDeferred<Unit>? = null
        var posting: CompletableDeferred<Unit>? = null

        override suspend fun status(token: String): DiscordStatus {
            assertEquals(TOKEN, token)
            calls.add("status")
            val error = statusError
            val response = DiscordStatus(trackIds.isNotEmpty(), connected, workerState)
            // Simulate a response already received by the transport when the UI cancels the check.
            verifying?.let { gate -> withContext(NonCancellable) { gate.await() } }
            error?.let { throw DiscordApiException(it) }
            return response
        }

        override suspend fun publish(token: String, payload: DiscordPayload): DiscordStatus {
            assertEquals(TOKEN, token)
            calls.add("publish")
            trackIds.add(payload.trackId)
            val error = publishError
            val response = DiscordStatus(true, connected, workerState)
            posting?.await()
            error?.let { throw DiscordApiException(it) }
            return response
        }

        override suspend fun clear(token: String) {
            assertEquals(TOKEN, token)
            calls.add("clear")
        }

        override suspend fun uploadArtwork(token: String, bytes: ByteArray, mimeType: String): DiscordArtwork =
            error("No artwork supplied")
    }

    private companion object {
        const val TOKEN = "dr_synthetic_controller_test"
    }
}
