package jp.neco222.dynamiclyrics.app.platform

import android.content.Context
import android.content.Intent
import androidx.core.net.toUri

internal object AppNavigator {
    fun openUrl(context: Context, url: String) {
        context.startActivity(Intent(Intent.ACTION_VIEW, url.toUri()))
    }
}
