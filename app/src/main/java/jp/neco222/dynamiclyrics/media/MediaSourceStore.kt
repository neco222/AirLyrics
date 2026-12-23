package jp.neco222.dynamiclyrics.media

import android.content.Context
import jp.neco222.dynamiclyrics.core.prefs.prefs

object MediaSourceStore {
    private const val PREFS_NAME = "media_source"
    private const val KEY_SELECTED_PACKAGE = "selected_package"
    private const val KEY_DETECTION_ENABLED = "detection_enabled"
    private val listeners = mutableSetOf<() -> Unit>()

    private fun store(context: Context) = prefs(context, PREFS_NAME)

    fun isDetectionEnabled(context: Context): Boolean =
        store(context).getBoolean(KEY_DETECTION_ENABLED, true)

    fun setDetectionEnabled(context: Context, enabled: Boolean) {
        if (isDetectionEnabled(context) == enabled) return
        store(context).edit {
            putBoolean(KEY_DETECTION_ENABLED, enabled)
            remove(KEY_SELECTED_PACKAGE)
        }
        listeners.toList().forEach { it() }
    }

    fun getSelectedPackage(context: Context): String? {
        if (!isDetectionEnabled(context)) return null
        return store(context).getString(KEY_SELECTED_PACKAGE)
    }

    internal fun saveSelectedPackage(context: Context, packageName: String?) {
        if (!isDetectionEnabled(context) || getSelectedPackage(context) == packageName) return
        store(context).setString(KEY_SELECTED_PACKAGE, packageName)
        listeners.toList().forEach { it() }
    }

    // Selection and playback callbacks are delivered on the main thread.
    fun observe(listener: () -> Unit): AutoCloseable {
        listeners += listener
        return AutoCloseable { listeners -= listener }
    }
}
