package jp.neco222.dynamiclyrics.app.viewmodel

import android.content.Context
import android.provider.Settings
import jp.neco222.dynamiclyrics.app.platform.PermissionHelper
import jp.neco222.dynamiclyrics.floating.FloatingWindowRuntimeState
import jp.neco222.dynamiclyrics.lyrics.storage.LyricsStorage
import jp.neco222.dynamiclyrics.media.CurrentMediaReader
import jp.neco222.dynamiclyrics.media.resolveMediaSongMetadata
import jp.neco222.dynamiclyrics.media.mediaArtwork
import jp.neco222.dynamiclyrics.settings.store.FloatingLyricsStyleStore
import jp.neco222.dynamiclyrics.settings.store.QuickFloatingStore

internal fun interface ForegroundSnapshotReader {
    fun read(): ForegroundUiSnapshot
}

internal class MainForegroundStateReader(
    context: Context,
    private val mediaPlayerOrder: MediaPlayerOrder = MediaPlayerOrder()
) : ForegroundSnapshotReader {
    private val appContext = context.applicationContext

    override fun read(): ForegroundUiSnapshot {
        return ForegroundUiSnapshot(
            permissions = PermissionUiSnapshot(
                overlayGranted = Settings.canDrawOverlays(appContext),
                postNotificationsGranted =
                    PermissionHelper.hasPostNotificationsPermission(appContext),
                notificationListenerGranted =
                    PermissionHelper.hasNotificationListenerAccess(appContext),
                usageStatsGranted = PermissionHelper.hasUsageStatsAccess(appContext)
            ),
            floating = FloatingUiSnapshot(
                visible = FloatingWindowRuntimeState.snapshot()?.visible ?: false,
                desiredVisible = QuickFloatingStore.isDesiredVisible(appContext),
                locked = FloatingLyricsStyleStore.isLocked(appContext),
                clickThrough = FloatingLyricsStyleStore.isClickThrough(appContext)
            ),
            media = readMediaSnapshot(),
            lyricsRevision = LyricsStorage.currentRevision()
        )
    }

    private fun readMediaSnapshot(): MediaUiSnapshot {
        val controllersByPackage = CurrentMediaReader
            .selectedControllersByPackage(CurrentMediaReader.getActiveControllers(appContext))
        val controllers = mediaPlayerOrder.reconcile(controllersByPackage)
        val detected = CurrentMediaReader.reconcileDetection(appContext, controllersByPackage)
        return MediaUiSnapshot(
            selectedPackage = detected?.packageName,
            selectedArtworkKey = detected?.metadata.mediaArtwork()?.refreshKey,
            players = controllers.map { controller ->
                val song = resolveMediaSongMetadata(controller.packageName, controller.metadata)
                MediaPlayerUiSnapshot(
                    packageName = controller.packageName,
                    title = song.title.orEmpty(),
                    artist = song.artist.orEmpty(),
                    playbackState = controller.playbackState?.state
                )
            }
        )
    }
}
