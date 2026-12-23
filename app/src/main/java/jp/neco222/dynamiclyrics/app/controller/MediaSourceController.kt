package jp.neco222.dynamiclyrics.app.controller

import jp.neco222.dynamiclyrics.R

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.session.MediaController
import android.media.session.PlaybackState
import androidx.annotation.StringRes
import jp.neco222.dynamiclyrics.app.contracts.FloatingSourceNotifier
import jp.neco222.dynamiclyrics.app.contracts.MediaControllerProvider
import jp.neco222.dynamiclyrics.media.CurrentMediaBroadcast
import jp.neco222.dynamiclyrics.media.CurrentMediaReader
import jp.neco222.dynamiclyrics.media.MediaSourceStore

internal class MediaSourceController(
    private val context: Context,
    private val floatingSourceNotifier: FloatingSourceNotifier
) : MediaControllerProvider {
    fun isMediaStatusBroadcast(intent: Intent): Boolean {
        return CurrentMediaBroadcast.isMediaStatusIntent(intent)
    }

    fun setDetectionEnabled(enabled: Boolean) {
        if (MediaSourceStore.isDetectionEnabled(context) == enabled) return
        MediaSourceStore.setDetectionEnabled(context, enabled)
        if (enabled) {
            CurrentMediaReader.reconcileDetection(
                context, CurrentMediaReader.selectedControllersByPackage(getActiveControllers())
            )
        }
        floatingSourceNotifier.syncMediaSourceIfDesiredVisible()
    }

    override fun getActiveControllers(): List<MediaController> {
        return CurrentMediaReader.getActiveControllers(context)
    }

    fun getAppName(packageName: String): String {
        return try {
            val appInfo = context.packageManager.getApplicationInfo(packageName, 0)
            context.packageManager.getApplicationLabel(appInfo).toString()
        } catch (_: PackageManager.NameNotFoundException) {
            packageName
        }
    }

    fun getPlaybackStateText(state: Int?): String {
        return context.getString(playbackStateTextRes(state))
    }

    @StringRes
    private fun playbackStateTextRes(state: Int?): Int = when (state) {
        PlaybackState.STATE_PLAYING -> R.string.ui_playing
        PlaybackState.STATE_PAUSED -> R.string.ui_paused
        PlaybackState.STATE_STOPPED -> R.string.ui_stopped
        PlaybackState.STATE_BUFFERING -> R.string.ui_buffering
        PlaybackState.STATE_CONNECTING -> R.string.ui_connecting
        PlaybackState.STATE_FAST_FORWARDING -> R.string.ui_fast_forwarding
        PlaybackState.STATE_REWINDING -> R.string.ui_rewinding
        PlaybackState.STATE_SKIPPING_TO_NEXT -> R.string.ui_skipping_next
        PlaybackState.STATE_SKIPPING_TO_PREVIOUS -> R.string.ui_skipping_previous
        PlaybackState.STATE_SKIPPING_TO_QUEUE_ITEM -> R.string.ui_skipping_queue
        PlaybackState.STATE_NONE -> R.string.ui_no_playback_state
        PlaybackState.STATE_ERROR -> R.string.ui_playback_error
        else -> R.string.ui_unknown_status
    }
}
