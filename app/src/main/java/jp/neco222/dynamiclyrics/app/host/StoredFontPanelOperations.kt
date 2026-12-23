package jp.neco222.dynamiclyrics.app.host

import jp.neco222.dynamiclyrics.settings.store.FloatingLyricsFontStore
import jp.neco222.dynamiclyrics.ui.model.MainUiHost
import jp.neco222.dynamiclyrics.ui.pages.floating.FontPanelOperations

internal class StoredFontPanelOperations(private val host: MainUiHost) : FontPanelOperations {
    override val changes get() = FloatingLyricsFontStore.changes

    override fun fonts() = FloatingLyricsFontStore.fonts(host)
    override fun collections() = FloatingLyricsFontStore.collections(host)
    override fun selectedId() = host.floatingStyle().fontId
    override fun previewTypeface(id: String) =
        FloatingLyricsFontStore.resolvePreviewTypeface(host, id, host.floatingStyle().fontWeight)

    override fun select(id: String) = FloatingLyricsFontStore.selectFont(host, id)
    override fun remove(id: String) = FloatingLyricsFontStore.removeFont(host, id)
    override fun removeCollection(id: String) = FloatingLyricsFontStore.removeCollection(host, id)

    override suspend fun download(id: String, onProgress: (Int) -> Unit) =
        FloatingLyricsFontStore.downloadFont(host.applicationContext, id, onProgress)
}
