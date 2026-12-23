package jp.neco222.dynamiclyrics.lyrics

import android.content.Context
import jp.neco222.dynamiclyrics.core.model.LyricsSearchMode
import jp.neco222.dynamiclyrics.core.model.SongIdentity
import jp.neco222.dynamiclyrics.lyrics.providers.LocalLyricsProvider
import jp.neco222.dynamiclyrics.lyrics.storage.LyricsStorage
import jp.neco222.dynamiclyrics.lyrics.storage.ManualLyricsSelectionStore
import jp.neco222.dynamiclyrics.lyrics.storage.LyricsTextStorageOps

internal class LyricsResultCommitter(context: Context) {
    private val context = context.applicationContext
    private val publisher = BroadcastLyricsChangedPublisher(this.context)

    fun commitLookup(
        lease: LyricsSearchCoordinator.Lease,
        target: SongIdentity,
        request: LyricsLookupRequest,
        result: LyricsProviderResult,
        saveLyricsText: Boolean,
        wordByWordEnabled: Boolean,
    ): LyricsProviderResult {
        val committed = commit(lease, LyricsChange.libraryChanged()) {
            localResultAfterFetch(request, target, wordByWordEnabled)?.let {
                return@commit ManualLyricsSelectionStore.CommitResult(it, saved = false)
            }
            ManualLyricsSelectionStore.commit(
                context, target, request.searchMode, result, manual = false, saveLyricsText = saveLyricsText,
            )
        }
        return checkNotNull(committed).lyrics
    }

    fun applySelection(
        target: SongIdentity,
        result: LyricsProviderResult,
        token: LyricsLookupCancellationToken,
        approvedRevision: String?,
    ): Boolean {
        val mode = LyricsSearchMode.Original
        return LyricsSearchCoordinator.begin(target, token, LyricsSearchOrigin.Manual, mode).use { lease ->
            commit(lease, LyricsChange.updated(target)) {
                require(result.access?.isExpired() != true) { "Preview expired" }
                val revision = protectedRevision(target)
                if (revision != null && revision != approvedRevision) return@commit null
                ManualLyricsSelectionStore.commit(context, target, mode, result, manual = true, saveLyricsText = true)
            } != null
        }
    }

    fun protectedRevision(target: SongIdentity): String? {
        val info = LyricsStorage.withStorageLock {
            LyricsTextStorageOps.readLyricsTextInfo(context, target.title, target.artist, target.durationMs)
        } ?: return null
        if (info.provenance !in protectedSources) return null
        return "${info.indexKey}:${info.updatedAt}:${info.provenance}"
    }

    private fun localResultAfterFetch(
        request: LyricsLookupRequest,
        target: SongIdentity,
        wordByWordEnabled: Boolean,
    ): LyricsProviderResult? {
        val local = LocalLyricsProvider.fetch(request).getOrNull() ?: return null
        if (!wordByWordEnabled) return local
        val words = LyricsStorage.readPlaybackWords(context, target.title, target.artist, target.durationMs, local.unisonOrigin)
        return if (words.isEmpty()) local else local.copy(wordByWordLines = words)
    }

    private fun commit(
        lease: LyricsSearchCoordinator.Lease,
        change: LyricsChange,
        write: () -> ManualLyricsSelectionStore.CommitResult?,
    ): ManualLyricsSelectionStore.CommitResult? {
        val committed = lease.commit {
            LyricsStorage.withStorageLock {
                lease.token.throwIfCancellationRequested()
                write()
            }
        }
        if (committed?.saved == true) publisher.publish(change)
        return committed
    }

    private companion object {
        val protectedSources = setOf(
            LyricsStorage.PROVENANCE_MANUAL_IMPORT,
            LyricsStorage.PROVENANCE_MANUAL_EDIT,
            LyricsStorage.PROVENANCE_LEGACY,
            LyricsStorage.PROVENANCE_WORD_BY_WORD_FALLBACK
        )
    }
}
