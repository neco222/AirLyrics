package jp.neco222.dynamiclyrics.ui.pages.floating

import android.view.View
import jp.neco222.dynamiclyrics.ui.model.MainUiHost

internal fun createFloatingPage(activity: MainUiHost): View {
    return FloatingPageScope(activity).createView()
}
