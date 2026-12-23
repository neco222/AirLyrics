package jp.neco222.dynamiclyrics.i18n

import android.content.Context
import android.content.Intent
import android.content.IntentFilter

internal object LanguageChangedBroadcast {
    private const val ACTION_LANGUAGE_CHANGED = "jp.neco222.dynamiclyrics.LANGUAGE_CHANGED"

    fun filter() = IntentFilter(ACTION_LANGUAGE_CHANGED)

    fun intent(context: Context) = Intent(ACTION_LANGUAGE_CHANGED).setPackage(context.packageName)
}
