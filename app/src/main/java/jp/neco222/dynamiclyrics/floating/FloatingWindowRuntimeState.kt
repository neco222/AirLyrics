package jp.neco222.dynamiclyrics.floating

internal object FloatingWindowRuntimeState {
    @Volatile
    private var latestState: FloatingWindowStateBroadcast.State? = null

    fun update(state: FloatingWindowStateBroadcast.State) {
        latestState = state
    }

    fun snapshot(): FloatingWindowStateBroadcast.State? = latestState
}
