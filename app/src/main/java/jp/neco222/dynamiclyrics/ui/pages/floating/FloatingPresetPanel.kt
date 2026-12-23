package jp.neco222.dynamiclyrics.ui.pages.floating

import android.graphics.Rect
import android.text.Layout
import android.view.View
import android.widget.TextView
import androidx.core.view.ViewCompat
import androidx.core.view.accessibility.AccessibilityNodeInfoCompat.AccessibilityActionCompat
import androidx.core.view.doOnLayout
import jp.neco222.dynamiclyrics.R
import jp.neco222.dynamiclyrics.core.model.FloatingLyricsPreset
import jp.neco222.dynamiclyrics.design.tokens.AirUiTokens
import jp.neco222.dynamiclyrics.ui.components.LiveOptionGrid
import jp.neco222.dynamiclyrics.ui.components.applyAirTonalButtonStyle
import jp.neco222.dynamiclyrics.ui.components.beginFloatingPanelContentReplacement
import jp.neco222.dynamiclyrics.ui.components.canAnimateFloatingControl
import jp.neco222.dynamiclyrics.ui.components.floatingPanelEaseOut
import jp.neco222.dynamiclyrics.ui.components.setAirStartIcon
import jp.neco222.dynamiclyrics.ui.components.showAirDialog
import jp.neco222.dynamiclyrics.ui.model.KeyedOptionItem
import jp.neco222.dynamiclyrics.ui.theme.bindAppearance
import jp.neco222.dynamiclyrics.ui.theme.colorAccentText
import kotlin.math.ceil

internal fun FloatingPageScope.presetGrid(): LiveOptionGrid {
    val grid = LiveOptionGrid(host)

    fun addPreset(preset: FloatingLyricsPreset, selected: Boolean): TextView {
        val label = localizedPresetTitle(preset.key)
        val button = grid.addOption(
            KeyedOptionItem(preset.key, label, selected) {
                host.applyFloatingPreset(preset.key)
                refreshFloatingPreview()
            },
        )
        if (preset is FloatingLyricsPreset.Saved) {
            button.setOnLongClickListener {
                host.showAirDialog(
                    title = host.getString(R.string.ui_delete_preset_confirm, label),
                    message = host.getString(R.string.ui_delete_preset_message),
                    positiveText = host.getString(R.string.ui_delete),
                    negativeText = host.getString(R.string.ui_cancel),
                    revealFrom = button,
                    onPositive = {
                        host.removeFloatingPreset(preset)
                        grid.beginFloatingPanelContentReplacement()
                        grid.removeOption(preset.key)
                        val current = style().presetName
                        grid.select(current)
                        refreshPresetTile(current)
                    },
                )
                true
            }
            ViewCompat.replaceAccessibilityAction(
                button, AccessibilityActionCompat.ACTION_LONG_CLICK, host.getString(R.string.ui_delete),
            ) { view, _ -> view.performLongClick() }
        }
        return button
    }

    val current = style().presetName
    host.floatingPresets().forEach { addPreset(it, it.key == current) }
    lateinit var create: TextView
    create = grid.addAction(host.getString(R.string.ui_new_preset)) {
        val moveFocus = create.hasFocus()
        val saved = host.saveFloatingPreset()
        grid.beginFloatingPanelContentReplacement()
        val option = addPreset(saved, selected = false)
        option.accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
        grid.select(saved.key)
        refreshPresetTile(saved.key)
        option.doOnLayout {
            if (!it.isSelected) return@doOnLayout
            if (create.canAnimateFloatingControl()) {
                create.animate().cancel()
                if (create.alpha == 1f) {
                    create.alpha = 0f
                    create.translationY = host.dp(6).toFloat()
                }
                create.animate().alpha(1f).translationY(0f)
                    .setDuration(AirUiTokens.Motion.LayoutChangeMs)
                    .setInterpolator(floatingPanelEaseOut)
                    .start()
            }
            if (moveFocus) {
                it.isFocusableInTouchMode = it.isInTouchMode
                it.requestFocus()
            }
            it.requestRectangleOnScreen(Rect(0, 0, it.width, it.height), true)
        }
    }
    create.contentDescription = host.getString(R.string.ui_save_current_preset)
    create.setAirStartIcon(host, R.drawable.ic_air_add, host.colorAccentText)
    val sample = host.getString(R.string.ui_saved_preset_name, 1)
    // Before layout, compound padding can still exclude the start drawable.
    val iconWidth = create.compoundDrawablesRelative[0].bounds.width()
    create.minimumWidth = create.paddingStart + create.paddingEnd + iconWidth +
        create.compoundDrawablePadding + ceil(Layout.getDesiredWidth(sample, create.paint)).toInt()
    host.bindAppearance(create) {
        host.applyAirTonalButtonStyle(it)
        it.compoundDrawablesRelative[0]?.setTint(host.colorAccentText)
    }
    return grid
}
