package jp.neco222.dynamiclyrics.ui.model

import jp.neco222.dynamiclyrics.ui.pages.settings.LanguageTextMotion
import jp.neco222.dynamiclyrics.ui.state.forgetAuxiliaryDialog
import android.content.ContextWrapper
import androidx.appcompat.app.AppCompatActivity
import jp.neco222.dynamiclyrics.ui.navigation.Page
import jp.neco222.dynamiclyrics.ui.navigation.SettingsSubPage

internal abstract class MainUiHost(
    val activity: AppCompatActivity,
    private val uiStateProvider: () -> MainUiState,
) : ContextWrapper(activity),
    MainChromeHost,
    MainRuntimeHost,
    MediaUiHost,
    OptionControlsHost,
    FloatingUiHost,
    SettingsUiHost {
    val appearance by lazy { jp.neco222.dynamiclyrics.ui.theme.AppearanceTransition(this) }
    val languageTextMotion = LanguageTextMotion(this)
    private val currentLoad = jp.neco222.dynamiclyrics.ui.async.LatestUiTaskRunner()
    private val recentLoad = jp.neco222.dynamiclyrics.ui.async.LatestUiTaskRunner()
    private val savedLoad = jp.neco222.dynamiclyrics.ui.async.LatestUiTaskRunner()
    open fun loadCurrentLyrics(force: Boolean, deliver: (CurrentLyricsUiState, Boolean) -> Unit) =
        currentLoad.submit(this, { currentLyricsState() }) { state -> deliver(state, true) }
    open fun loadRecentLyrics(force: Boolean, deliver: (RecentLyricsUiState, Boolean) -> Unit) =
        recentLoad.submit(this, { recentLyricsState(8) }) { state -> deliver(state, true) }
    open fun loadSavedLyrics(force: Boolean, deliver: (SavedLyricsUiState) -> Unit) =
        savedLoad.submit(this, { savedLyricsState() }, deliver)

    abstract val readerContent: ReaderContent
    abstract val confirmations: OperationConfirmations
    val auxiliaryDialogs = mutableMapOf<String, android.app.Dialog>()
    var auxiliaryRestoreJob: kotlinx.coroutines.Job? = null
    var activeConfirmationId: String? = null
    var windowLayout = jp.neco222.dynamiclyrics.ui.layout.WindowLayoutSpec(0f, 0f, 1f)
    open val interactions by lazy { jp.neco222.dynamiclyrics.ui.state.MainInteractionState() }
    open val discordUi: DiscordUi? get() = null
    open val nowPlaying: kotlinx.coroutines.flow.StateFlow<NowPlayingUi>? get() = null
    @Suppress("SameReturnValue")
    open val appUpdates: AppUpdateUi? get() = null
    val windowGeneration = kotlinx.coroutines.flow.MutableStateFlow(0L)
    var savedLyricsSelectionBackHandler: (() -> Boolean)? = null
    var savedLyricsDeletionPending: Set<String>? = null
    var savedLyricsDeletionRefresh: ((Set<String>) -> Unit)? = null
    val interactionUi = jp.neco222.dynamiclyrics.ui.state.InteractionUiRegistry()

    init {
        activity.lifecycle.addObserver(
            object : androidx.lifecycle.DefaultLifecycleObserver {
                override fun onStop(owner: androidx.lifecycle.LifecycleOwner) {
                    interactionUi.capture()
                    onInteractionsStopped()
                }
                override fun onDestroy(owner: androidx.lifecycle.LifecycleOwner) {
                    auxiliaryRestoreJob?.cancel()
                    interactionUi.destroy()
                    auxiliaryDialogs.clear()
                    if (activity.isFinishing) {
                        interactions.read("aux.order")?.getStringArrayList("items")?.toList()?.forEach { forgetAuxiliaryDialog(it) }
                    }
                    languageTextMotion.finish()
                    appearance.dispose()
                    onInteractionsDestroyed(activity.isFinishing)
                }
            },
        )
    }

    protected open fun onInteractionsStopped() = Unit
    protected open fun onInteractionsDestroyed(finishing: Boolean) = Unit

    abstract val actions: MainUiActions
    val uiActions: MainUiActions
        get() = actions
    val uiState: MainUiState
        get() = uiStateProvider()

    val currentPage: Page
        get() = uiState.currentPage
    val settingsSubPage: SettingsSubPage
        get() = uiState.settingsSubPage
    val savedLyricsSearchOpen: Boolean
        get() = uiState.savedLyricsSearchOpen
    val savedLyricsSearchQuery: String
        get() = uiState.savedLyricsSearchQuery
    val quickFloatingDesiredVisible: Boolean
        get() = uiState.quickFloatingDesiredVisible
    val overlayPermissionGranted: Boolean
        get() = uiState.overlayPermissionGranted
    val mediaRefreshState: RefreshState
        get() = uiState.mediaRefreshState
}
