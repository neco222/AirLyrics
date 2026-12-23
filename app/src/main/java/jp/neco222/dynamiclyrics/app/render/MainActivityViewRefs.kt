package jp.neco222.dynamiclyrics.app.render

import android.view.View
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import jp.neco222.dynamiclyrics.ui.refs.FloatingPageRefs
import jp.neco222.dynamiclyrics.ui.navigation.Page
import jp.neco222.dynamiclyrics.ui.widgets.WaterTabHighlightView

internal class MainActivityViewRefs {
    var contentContainer: FrameLayout? = null
    var feedbackAnchor: View? = null
    val tabViews: MutableMap<Page, TextView> = mutableMapOf()
    var tabRow: LinearLayout? = null
    var tabHighlight: WaterTabHighlightView? = null
    var floatingPanelBackHandler: (() -> Boolean)? = null
    var floatingPageRefs: FloatingPageRefs? = null
    var lyricsSettingsContentRefresh: (() -> Unit)? = null

    fun clearPageRefs() {
        floatingPageRefs?.clear()
        floatingPageRefs = null
        lyricsSettingsContentRefresh = null
    }
}
