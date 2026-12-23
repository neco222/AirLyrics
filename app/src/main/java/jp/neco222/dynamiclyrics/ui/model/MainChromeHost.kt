package jp.neco222.dynamiclyrics.ui.model

import android.os.Handler
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import jp.neco222.dynamiclyrics.core.model.ButtonStyle
import jp.neco222.dynamiclyrics.core.model.ThemeAccent
import jp.neco222.dynamiclyrics.ui.navigation.Page
import jp.neco222.dynamiclyrics.ui.refs.FloatingPageRefs
import jp.neco222.dynamiclyrics.ui.widgets.WaterTabHighlightView

internal interface MainChromeHost {
    val tabViews: MutableMap<Page, TextView>
    var tabRow: LinearLayout?
    var tabHighlight: WaterTabHighlightView?
    var floatingPanelBackHandler: (() -> Boolean)?
    var contentContainer: FrameLayout?
    var floatingPageRefs: FloatingPageRefs?
    var lyricsSettingsContentRefresh: (() -> Unit)?
    val mediaRefreshHandler: Handler

    fun refreshMediaContent()

    fun rebuildMainView()
    fun dp(value: Int): Int
    fun isDarkTheme(): Boolean
    fun themeAccent(): ThemeAccent
    fun buttonStyle(): ButtonStyle
}
