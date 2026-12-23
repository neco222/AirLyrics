package jp.neco222.dynamiclyrics.ui.model

import kotlinx.coroutines.flow.StateFlow

internal interface DiscordUi {
    val state: StateFlow<DiscordUiState>
    val myPageUrl: String
    fun saveToken(value: String)
    fun removeToken()
    fun setEnabled(enabled: Boolean)
    fun checkConnection()
}

internal data class DiscordUiState(
    val enabled: Boolean = false,
    val hasToken: Boolean = false,
    val systemEnabled: Boolean = true,
    val status: DiscordUiStatus = DiscordUiStatus.Idle
)

internal enum class DiscordUiStatus {
    Idle, Checking, Ready, Sending, Updated, NeedsAuthorization, InvalidToken, ConnectionError, StorageError, WorkerError
}
