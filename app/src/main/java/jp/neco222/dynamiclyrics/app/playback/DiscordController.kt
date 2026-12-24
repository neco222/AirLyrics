package jp.neco222.dynamiclyrics.app.playback

import android.content.Context
import android.os.SystemClock
import androidx.core.content.edit
import jp.neco222.dynamiclyrics.discord.DiscordApi
import jp.neco222.dynamiclyrics.discord.DiscordApiException
import jp.neco222.dynamiclyrics.discord.DiscordCredentials
import jp.neco222.dynamiclyrics.discord.DiscordEndpoint
import jp.neco222.dynamiclyrics.discord.DiscordFrame
import jp.neco222.dynamiclyrics.discord.DiscordPublisher
import jp.neco222.dynamiclyrics.discord.DiscordStatus
import jp.neco222.dynamiclyrics.discord.DiscordTransport
import jp.neco222.dynamiclyrics.media.MediaSourceStore
import jp.neco222.dynamiclyrics.ui.model.DiscordUi
import jp.neco222.dynamiclyrics.ui.model.DiscordUiState
import jp.neco222.dynamiclyrics.ui.model.DiscordUiStatus
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** User authorization and playback delivery have separate lifecycles. Nothing is sent by default. */
internal class DiscordController(
    private val app: Context,
    private val scope: CoroutineScope,
    private val credentials: DiscordCredentials = DiscordCredentials(app),
    private val transport: DiscordTransport = DiscordApi(),
    private val io: CoroutineDispatcher = Dispatchers.IO,
    nowMs: () -> Long = SystemClock::elapsedRealtime,
    private val onChanged: () -> Unit,
) : DiscordUi {
    private val preferences = app.getSharedPreferences("discord", Context.MODE_PRIVATE)
    private val model = MutableStateFlow(DiscordUiState(systemEnabled = MediaSourceStore.isDetectionEnabled(app)))
    override val state = model.asStateFlow()
    override val myPageUrl = DiscordEndpoint.MY_PAGE
    private var token: String? = null
    private var checking: Job? = null
    private var statusGeneration = 0L
    private val delivery = DiscordPublisher(
        scope, transport, onStatus = ::onDelivery, nowMs = nowMs,
        onPauseExpired = {
            playbackFinished()
            onChanged()
        },
    )
    private val active get() = delivery.hasPlayback
    val canPublish get() = model.value.enabled && model.value.systemEnabled && token != null
    fun shouldShare(isPlaying: Boolean) = canPublish && (isPlaying || active)

    init {
        storage {
            token = withContext(io) { credentials.read() }
            val enabled = token != null && preferences.getBoolean(ENABLED, false)
            model.value = model.value.copy(
                hasToken = token != null, enabled = enabled,
                status = if (enabled) DiscordUiStatus.Ready else DiscordUiStatus.Idle,
            )
            if (enabled) onChanged()
        }
    }

    override fun saveToken(value: String) {
        if (model.value.enabled || checking?.isActive == true) return
        val candidate = value.trim()
        if (!DiscordCredentials.isRecoveryToken(candidate)) {
            status(DiscordUiStatus.InvalidToken)
            return
        }
        storage {
            withContext(io) { credentials.save(candidate) }
            token = candidate
            model.value = model.value.copy(hasToken = true)
            verify(candidate, enable = false)
        }
    }

    override fun removeToken() {
        if (model.value.enabled || checking?.isActive == true) return
        stop()
        preferences.edit { putBoolean(ENABLED, false) }
        storage {
            withContext(io) { credentials.erase() }
            token = null
            model.value = DiscordUiState(systemEnabled = model.value.systemEnabled)
        }
    }

    override fun checkConnection() {
        val current = token ?: return
        if (checking?.isActive == true) return
        storage { verify(current, enable = false) }
    }

    override fun setEnabled(enabled: Boolean) {
        if (!enabled) {
            if (!model.value.enabled && !model.value.hasToken) return
            checking?.cancel()
            disable(DiscordUiStatus.Idle)
            return
        }
        val current = token ?: return
        if (model.value.enabled || checking?.isActive == true) return
        storage { verify(current, enable = true) }
    }

    fun systemChanged(enabled: Boolean) {
        model.value = model.value.copy(systemEnabled = enabled)
        if (!enabled) stop()
    }

    fun update(frame: DiscordFrame) {
        val current = token
        if (!canPublish || current == null) return stop()
        delivery.update(current, frame)
    }

    fun stop() {
        val wasActive = active
        delivery.stop()
        if (wasActive) playbackFinished()
    }

    private fun playbackFinished() {
        invalidatePlaybackCheck()
        if (model.value.enabled && model.value.status in setOf(
                DiscordUiStatus.Updated, DiscordUiStatus.Sending, DiscordUiStatus.Checking
            )
        ) {
            status(DiscordUiStatus.Ready)
        }
    }

    private fun storage(action: suspend () -> Unit) {
        checking = scope.launch {
            status(DiscordUiStatus.Checking)
            try {
                action()
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (_: Exception) {
                status(DiscordUiStatus.StorageError)
            }
        }
    }

    private suspend fun verify(credential: String, enable: Boolean) {
        // A delayed status response must never overwrite a later POST or a disabled account.
        val generation = ++statusGeneration
        val remote = try {
            transport.status(credential)
        } catch (cancel: CancellationException) {
            throw cancel
        } catch (error: Exception) {
            if (generation == statusGeneration) handleFailure(error)
            return
        }
        if (generation != statusGeneration || token != credential) return
        if (remote.connected != true) {
            disable(DiscordUiStatus.NeedsAuthorization)
            return
        }
        if (enable) {
            preferences.edit { putBoolean(ENABLED, true) }
            model.value = model.value.copy(enabled = true)
            onChanged()
        }
        status(if (active) remote.uiStatus() else DiscordUiStatus.Ready)
    }

    private fun disable(reason: DiscordUiStatus) {
        statusGeneration++
        preferences.edit { putBoolean(ENABLED, false) }
        model.value = model.value.copy(enabled = false, status = reason)
        stop()
        onChanged()
    }

    private fun onDelivery(result: Result<DiscordStatus>) {
        if (!canPublish || !active) return
        invalidatePlaybackCheck()
        val remote = result.getOrElse { handleFailure(it); return }
        if (remote.connected == false) disable(DiscordUiStatus.NeedsAuthorization)
        else status(remote.uiStatus())
    }

    private fun invalidatePlaybackCheck() {
        statusGeneration++
        // Only a manual status check can run during playback. Release its UI lock immediately.
        if (model.value.enabled) checking?.cancel()
    }

    private fun handleFailure(error: Throwable) {
        if (error is DiscordApiException && error.accessDenied) disable(DiscordUiStatus.InvalidToken)
        else status(DiscordUiStatus.ConnectionError)
    }

    private fun DiscordStatus.uiStatus() = when {
        workerState == "error" -> DiscordUiStatus.WorkerError
        workerState == "updated" && active -> DiscordUiStatus.Updated
        else -> DiscordUiStatus.Sending
    }

    private fun status(value: DiscordUiStatus) {
        model.value = model.value.copy(status = value)
    }

    private companion object {
        const val ENABLED = "enabled"
    }
}
