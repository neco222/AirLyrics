package jp.neco222.dynamiclyrics.ui.model

internal interface ReaderContent {
    fun save(id: String, text: String)
    suspend fun load(id: String): String?
    fun discard(id: String)
}
