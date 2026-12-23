package jp.neco222.dynamiclyrics.ui.model

import android.graphics.Bitmap
import android.media.session.MediaController
import android.view.View

internal interface MediaUiHost {
    fun isMediaDetectionEnabled(): Boolean
    fun setMediaDetectionEnabled(enabled: Boolean)
    fun getActiveMediaControllers(): List<MediaController>
    fun mediaPageState(): MediaPageState
    fun mediaArtworkRefreshKey(bitmap: Bitmap, contentKey: String): String
    fun getAppName(packageName: String): String
    fun getPlaybackStateText(state: Int?): String

    fun refreshMediaButton(): View
    fun mediaSourceCard(controller: MediaController, selected: Boolean): MediaSourceCardBinding
}

internal interface MediaSourceCardBinding {
    val view: View
    val packageName: String
    fun update(controller: MediaController, selected: Boolean)
    fun finish()
}
