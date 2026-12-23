package jp.neco222.dynamiclyrics.settings.store

import android.content.Context
import jp.neco222.dynamiclyrics.core.prefs.prefs

internal object BluetoothLyricsStore {
    private const val PREFS = "bluetooth_lyrics"
    private const val ENABLED = "enabled"
    private const val ALLOW_LIST = "allow_list"
    private const val ALLOWED = "devices"
    private const val EXCLUDED = "excluded_devices"
    private val addressPattern = Regex("(?:[0-9A-F]{2}:){5}[0-9A-F]{2}")
    private val listeners = mutableSetOf<() -> Unit>()

    data class DeviceFilter(
        val enabled: Boolean,
        val allowList: Boolean,
        val selected: Set<String>,
    ) {
        fun allows(address: String) = enabled && (address.uppercase() in selected) == allowList
    }

    fun isEnabled(context: Context) = prefs(context, PREFS).getBoolean(ENABLED, true)

    fun filter(context: Context): DeviceFilter {
        val settings = prefs(context, PREFS)
        // Older versions only supported explicit recipients. Preserve that restriction on upgrade.
        val allowList = settings.getBoolean(ALLOW_LIST, settings.contains(ALLOWED))
        return DeviceFilter(
            isEnabled(context),
            allowList,
            settings.getStringSet(if (allowList) ALLOWED else EXCLUDED)
        )
    }

    fun setEnabled(context: Context, enabled: Boolean) {
        if (enabled == isEnabled(context)) return
        prefs(context, PREFS).setBoolean(ENABLED, enabled)
        listeners.toList().forEach { it() }
    }

    fun setAllowList(context: Context, enabled: Boolean) {
        if (enabled == filter(context).allowList) return
        prefs(context, PREFS).setBoolean(ALLOW_LIST, enabled)
        listeners.toList().forEach { it() }
    }

    fun setDeviceSelected(context: Context, address: String, selected: Boolean) {
        val id = address.uppercase()
        if (!addressPattern.matches(id)) return
        val filter = filter(context)
        val previous = filter.selected
        if ((id in previous) == selected) return
        prefs(context, PREFS).setStringSet(
            if (filter.allowList) ALLOWED else EXCLUDED,
            if (selected) previous + id else previous - id
        )
        listeners.toList().forEach { it() }
    }

    // The settings pages and the relay use the main thread.
    fun observe(listener: () -> Unit): AutoCloseable {
        listeners += listener
        return AutoCloseable { listeners -= listener }
    }
}
