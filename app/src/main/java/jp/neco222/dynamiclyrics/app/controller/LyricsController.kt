package jp.neco222.dynamiclyrics.app.controller

import android.content.Context
import android.net.Uri
import android.util.Log
import jp.neco222.dynamiclyrics.app.contracts.MediaControllerProvider
import jp.neco222.dynamiclyrics.app.state.LyricsImportType
import jp.neco222.dynamiclyrics.app.state.PendingLyricsOverwrite
import jp.neco222.dynamiclyrics.core.model.SongIdentity
import jp.neco222.dynamiclyrics.lyrics.LyricsChangedPublisher
import jp.neco222.dynamiclyrics.lyrics.importer.LyricsImportValidator
import jp.neco222.dynamiclyrics.lyrics.storage.LyricsStorage
import jp.neco222.dynamiclyrics.media.CurrentMediaReader
import jp.neco222.dynamiclyrics.media.MediaSourceStore
import jp.neco222.dynamiclyrics.media.model.CurrentMediaInfo
import jp.neco222.dynamiclyrics.media.toSongIdentity

internal sealed interface LyricsDocumentValidation {
    data object Valid : LyricsDocumentValidation
    data object UnsupportedFormat : LyricsDocumentValidation
    data object TooLarge : LyricsDocumentValidation
}

internal data class LyricsImportAvailability(
    val plainImportEnabled: Boolean,
    val wordByWordImportEnabled: Boolean
)

internal sealed interface LyricsImportOutcome {
    data class ConfirmationRequired(
        val request: PendingLyricsOverwrite
    ) : LyricsImportOutcome

    data class Finished(
        val result: LyricsStorage.ImportLyricsResult,
        val importAsWordByWord: Boolean
    ) : LyricsImportOutcome
}

/** Blocking lyrics operations. Callers own coroutine dispatching and UI outcomes. */
internal class LyricsController(
    private val context: Context,
    private val mediaControllerProvider: MediaControllerProvider,
    private val lyricsChangedPublisher: LyricsChangedPublisher,
    private val lyricsImportGateway: LyricsImportGateway = StorageLyricsImportGateway(),
) : LyricsOperations {
    override fun validatePickedDocument(
        uri: Uri
    ): LyricsDocumentValidation {
        if (!LyricsImportValidator.isLikelyLyricsDocument(context, uri)) {
            return LyricsDocumentValidation.UnsupportedFormat
        }
        if (LyricsImportValidator.isLyricsDocumentTooLarge(context, uri)) {
            return LyricsDocumentValidation.TooLarge
        }
        return LyricsDocumentValidation.Valid
    }

    override fun importAvailability(target: SongIdentity): LyricsImportAvailability {
        val localInfo = LyricsStorage.readLyricsTextInfo(
            context = context,
            title = target.title,
            artist = target.artist,
            durationMs = target.durationMs
        )
        val hasWordByWordLyrics = LyricsStorage.hasWordByWordLyrics(
            context = context,
            title = target.title,
            artist = target.artist,
            durationMs = target.durationMs
        )
        return LyricsImportAvailability(
            plainImportEnabled = localInfo?.provenance == LyricsStorage.PROVENANCE_PROVIDER_CACHE || !hasWordByWordLyrics,
            wordByWordImportEnabled = localInfo == null || localInfo.provenance == LyricsStorage.PROVENANCE_PROVIDER_CACHE ||
                localInfo.provenance == LyricsStorage.PROVENANCE_WORD_BY_WORD_FALLBACK
        )
    }

    override fun importLyricsForTarget(
        uri: Uri,
        target: SongIdentity,
        overwrite: Boolean,
        importAsWordByWord: Boolean
    ): LyricsImportOutcome {
        val blockedImportResult = blockedImportResult(target, importAsWordByWord)
        if (blockedImportResult != null) {
            return LyricsImportOutcome.Finished(blockedImportResult, importAsWordByWord)
        }

        if (!overwrite && hasLyricsForTarget(target, importAsWordByWord)) {
            return LyricsImportOutcome.ConfirmationRequired(
                PendingLyricsOverwrite(
                    uri = uri,
                    target = target,
                    type = if (importAsWordByWord) {
                        LyricsImportType.WORD_BY_WORD
                    } else {
                        LyricsImportType.PLAIN
                    }
                )
            )
        }

        val result = if (importAsWordByWord) {
            lyricsImportGateway.importWordByWordLyrics(
                context = context,
                uri = uri,
                target = target,
                overwrite = overwrite
            )
        } else {
            lyricsImportGateway.importPlainLyrics(
                context = context,
                uri = uri,
                target = target,
                overwrite = overwrite
            )
        }

        if (result == LyricsStorage.ImportLyricsResult.Saved) {
            lyricsChangedPublisher.publish(target)
        }
        if (result is LyricsStorage.ImportLyricsResult.RollbackFailed) {
            Log.e(
                "LyricsController",
                "Word-by-word lyrics import rollback failed after " +
                    "${result.originalFailureStep} (${result.originalFailureCause}); " +
                    "failed steps=${result.failedRollbackSteps}"
            )
        }
        return LyricsImportOutcome.Finished(result, importAsWordByWord)
    }

    override fun deleteLyricsForCurrentMedia(
        media: CurrentMediaInfo,
        mode: LyricsStorage.DeleteMode
    ): LyricsStorage.DeleteLocalLyricsItemResult {
        val result = LyricsStorage.deleteLocalLyrics(context, media.toSongIdentity(), mode)
        if (result is LyricsStorage.DeleteLocalLyricsItemResult.Deleted) {
            lyricsChangedPublisher.publishDeleted(result.target)
        }
        return result
    }

    override fun deleteAllSavedLyrics(): LyricsStorage.DeleteAllSavedLyricsResult {
        val result = LyricsStorage.deleteAllSavedLyrics(context)
        if (result == LyricsStorage.DeleteAllSavedLyricsResult.DELETED) {
            lyricsChangedPublisher.publishDeleted()
        }
        return result
    }

    override fun getCurrentMediaInfo(): CurrentMediaInfo? {
        val selectedPackage = MediaSourceStore.getSelectedPackage(context)
        val selectedController = CurrentMediaReader.selectedController(
            controllers = mediaControllerProvider.getActiveControllers(),
            selectedPackage = selectedPackage
        )
        return selectedController?.let(CurrentMediaReader::currentMediaFromController)
    }

    override fun lyricsDirectoryPath(): String = LyricsStorage.getLyricsDirRawPath(context)

    override fun setLyricsDirectory(uri: Uri, checkActive: () -> Unit): LyricsStorage.DirectoryChangeResult =
        LyricsStorage.changeDirectory(context, uri, checkActive)

    private fun blockedImportResult(
        target: SongIdentity,
        importAsWordByWord: Boolean
    ): LyricsStorage.ImportLyricsResult? {
        if (LyricsStorage.readLyricsTextInfo(context, target.title, target.artist, target.durationMs)?.provenance == LyricsStorage.PROVENANCE_PROVIDER_CACHE) return null
        return if (importAsWordByWord) {
            val localInfo = LyricsStorage.readLyricsTextInfo(
                context = context,
                title = target.title,
                artist = target.artist,
                durationMs = target.durationMs
            )
            if (localInfo != null &&
                localInfo.provenance != LyricsStorage.PROVENANCE_WORD_BY_WORD_FALLBACK
            ) {
                LyricsStorage.ImportLyricsResult.PlainLyricsAlreadyExists
            } else {
                null
            }
        } else if (
            LyricsStorage.hasWordByWordLyrics(
                context = context,
                title = target.title,
                artist = target.artist,
                durationMs = target.durationMs
            )
        ) {
            LyricsStorage.ImportLyricsResult.WordByWordLyricsAlreadyExists
        } else {
            null
        }
    }

    private fun hasLyricsForTarget(
        target: SongIdentity,
        importAsWordByWord: Boolean
    ): Boolean {
        return if (importAsWordByWord) {
            LyricsStorage.hasWordByWordLyrics(
                context = context,
                title = target.title,
                artist = target.artist,
                durationMs = target.durationMs
            )
        } else {
            LyricsStorage.hasLyricsText(
                context = context,
                title = target.title,
                artist = target.artist,
                durationMs = target.durationMs
            )
        }
    }
}
