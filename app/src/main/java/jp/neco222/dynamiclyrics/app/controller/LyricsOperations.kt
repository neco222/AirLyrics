package jp.neco222.dynamiclyrics.app.controller

import android.net.Uri
import jp.neco222.dynamiclyrics.core.model.SongIdentity
import jp.neco222.dynamiclyrics.lyrics.storage.LyricsStorage
import jp.neco222.dynamiclyrics.media.model.CurrentMediaInfo

internal interface LyricsOperations {
    fun validatePickedDocument(uri: Uri): LyricsDocumentValidation

    fun importAvailability(target: SongIdentity): LyricsImportAvailability

    fun importLyricsForTarget(
        uri: Uri,
        target: SongIdentity,
        overwrite: Boolean,
        importAsWordByWord: Boolean = false
    ): LyricsImportOutcome

    fun deleteLyricsForCurrentMedia(
        media: CurrentMediaInfo,
        mode: LyricsStorage.DeleteMode
    ): LyricsStorage.DeleteLocalLyricsItemResult

    fun deleteAllSavedLyrics(): LyricsStorage.DeleteAllSavedLyricsResult

    fun getCurrentMediaInfo(): CurrentMediaInfo?

    fun lyricsDirectoryPath(): String

    fun setLyricsDirectory(uri: Uri, checkActive: () -> Unit = {}): LyricsStorage.DirectoryChangeResult
}
