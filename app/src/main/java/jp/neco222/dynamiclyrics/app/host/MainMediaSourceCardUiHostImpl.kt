package jp.neco222.dynamiclyrics.app.host

import android.content.pm.PackageManager
import android.media.session.MediaController
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import jp.neco222.dynamiclyrics.media.MediaRules
import jp.neco222.dynamiclyrics.media.resolveMediaSongMetadata
import jp.neco222.dynamiclyrics.R
import jp.neco222.dynamiclyrics.ui.components.expandableText
import jp.neco222.dynamiclyrics.ui.components.bigText
import jp.neco222.dynamiclyrics.ui.components.card
import jp.neco222.dynamiclyrics.ui.components.enableSoftPressFeedback
import jp.neco222.dynamiclyrics.ui.components.label
import jp.neco222.dynamiclyrics.ui.components.normalText
import jp.neco222.dynamiclyrics.ui.components.smallHint
import jp.neco222.dynamiclyrics.ui.model.MainUiHost
import jp.neco222.dynamiclyrics.ui.model.MediaSourceCardBinding
import jp.neco222.dynamiclyrics.ui.pages.media.MediaStatusMotion
import jp.neco222.dynamiclyrics.ui.pages.media.MediaRollingTextSlot
import jp.neco222.dynamiclyrics.ui.theme.colorAccentText
import jp.neco222.dynamiclyrics.ui.theme.colorTextMuted
import jp.neco222.dynamiclyrics.design.tokens.AirUiTokens

internal fun MainUiHost.mediaSourceCardImpl(controller: MediaController, selected: Boolean): MediaSourceCardBinding {
    val activity = this
    fun songInfo(source: MediaController): Pair<String, String> {
        val song = resolveMediaSongMetadata(source.packageName, source.metadata)
        val title = song.title.orEmpty().ifBlank { getString(R.string.ui_unknown_song) }
        val artist = song.artist ?: getString(R.string.ui_unknown_artist)
        return title to artist
    }
    var currentController = controller
    var shownSong = songInfo(controller)
    lateinit var selectionView: TextView
    lateinit var songView: MediaRollingTextSlot
    lateinit var stateView: TextView
    val tune = ImageButton(activity).apply {
        tag = "media_rule:${controller.packageName}"
        setImageResource(R.drawable.ic_media_tune)
        background = null
        scaleType = ImageView.ScaleType.CENTER_INSIDE
        val touchSize = dp(AirUiTokens.Layout.IconTouchSize)
        val inset = (touchSize - dp(16)) / 2
        setPadding(inset, inset, inset, inset)
        layoutParams = LinearLayout.LayoutParams(touchSize, touchSize).apply {
            marginEnd = dp(AirUiTokens.Space.Sm)
        }
        contentDescription = getString(R.string.media_rule, getAppName(controller.packageName))
        tooltipText = contentDescription
        enableSoftPressFeedback(AirUiTokens.Motion.DefaultPressScale)
    }
    fun updateRuleIcon() {
        tune.isSelected = MediaRules[controller.packageName] != null
        tune.setColorFilter(if (tune.isSelected) colorAccentText else colorTextMuted)
    }
    updateRuleIcon()
    tune.setOnClickListener { activity.showMediaRule(currentController, tune, ::updateRuleIcon) }
    val root = card(activity) {
        setPaddingRelative(dp(AirUiTokens.Space.CardH), 0, 0, 0)
        val appName = getAppName(controller.packageName)
        val state = getPlaybackStateText(controller.playbackState?.state)
        val appIcon = try {
            packageManager.getApplicationIcon(controller.packageName)
        } catch (_: PackageManager.NameNotFoundException) {
            packageManager.defaultActivityIcon
        } catch (_: RuntimeException) {
            packageManager.defaultActivityIcon
        }

        addView(LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            )

            addView(LinearLayout(activity).apply {
                orientation = LinearLayout.VERTICAL
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                val textInset = dp(AirUiTokens.Space.CardV)
                setPadding(0, textInset, 0, textInset)
                selectionView = label(activity, getString(if (selected) R.string.ui_connected else R.string.ui_available), if (selected) colorAccentText else colorTextMuted).apply {
                    tag = "media_source_status:${controller.packageName}"
                }
                addView(selectionView)
                addView(expandableText(bigText(activity, appName)))
                songView = MediaRollingTextSlot(activity,
                    normalText(activity, "${shownSong.first} - ${shownSong.second}"))
                addView(songView)
                stateView = smallHint(activity, state)
                addView(stateView)
            })
            addView(LinearLayout(activity).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.TOP or Gravity.END
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    ViewGroup.LayoutParams.MATCH_PARENT,
                ).apply {
                    marginStart = dp(AirUiTokens.Space.Xxl)
                }
                addView(tune)
                addView(ImageView(activity).apply {
                    setImageDrawable(appIcon)
                    scaleType = ImageView.ScaleType.FIT_CENTER
                    importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
                    layoutParams = LinearLayout.LayoutParams(dp(40), dp(40)).apply {
                        marginEnd = dp(AirUiTokens.Space.CardH)
                        bottomMargin = dp(AirUiTokens.Space.CardV)
                    }
                })
            })
        })
    }
    val stateMotion = MediaStatusMotion(activity, stateView)
    val selectionMotion = MediaStatusMotion(activity, selectionView, textFadeFloor = 0f)
    var shownSelected = selected
    return object : MediaSourceCardBinding {
        override val view: View = root
        override val packageName: String = controller.packageName

        override fun update(controller: MediaController, selected: Boolean) {
            require(controller.packageName == packageName)
            currentController = controller
            val nextSong = songInfo(controller)
            songView.show("${nextSong.first} - ${nextSong.second}", delayMs = 30L,
                stablePrefix = if (shownSong.first == nextSong.first) "${nextSong.first} - " else null,
                stableSuffix = if (shownSong.second == nextSong.second) " - ${nextSong.second}" else null)
            shownSong = nextSong
            stateMotion.show(getPlaybackStateText(controller.playbackState?.state))
            if (shownSelected != selected) {
                shownSelected = selected
                selectionMotion.show(
                    getString(if (selected) R.string.ui_connected else R.string.ui_available),
                    foreground = if (selected) colorAccentText else colorTextMuted,
                )
            }
        }

        override fun finish() {
            songView.finish()
            stateMotion.finish()
            selectionMotion.finish()
        }
    }
}
