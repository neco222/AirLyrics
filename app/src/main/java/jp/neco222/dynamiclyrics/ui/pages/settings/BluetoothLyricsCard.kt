package jp.neco222.dynamiclyrics.ui.pages.settings

import android.content.res.ColorStateList
import android.view.View
import android.widget.LinearLayout
import androidx.appcompat.widget.AppCompatCheckBox
import com.google.android.material.materialswitch.MaterialSwitch
import androidx.appcompat.widget.SwitchCompat
import androidx.core.view.children
import jp.neco222.dynamiclyrics.R
import jp.neco222.dynamiclyrics.design.tokens.AirUiTokens
import jp.neco222.dynamiclyrics.ui.components.actionButton
import jp.neco222.dynamiclyrics.ui.components.card
import jp.neco222.dynamiclyrics.ui.components.normalText
import jp.neco222.dynamiclyrics.ui.components.smallHint
import jp.neco222.dynamiclyrics.ui.model.BluetoothLyricsUiState
import jp.neco222.dynamiclyrics.ui.model.KeyedOptionItem
import jp.neco222.dynamiclyrics.ui.model.MainUiHost
import jp.neco222.dynamiclyrics.ui.theme.applyAirThemeTint
import jp.neco222.dynamiclyrics.ui.theme.bindAppearance
import jp.neco222.dynamiclyrics.ui.theme.colorAccent
import jp.neco222.dynamiclyrics.ui.theme.colorText
import jp.neco222.dynamiclyrics.ui.theme.colorTextStrong

private object BluetoothLyricsSwitch
private object BluetoothDeviceOptions

internal fun bluetoothLyricsCard(host: MainUiHost): View = with(host) {
    val devices = LinearLayout(host).apply {
        orientation = LinearLayout.VERTICAL
        tag = BluetoothDeviceOptions
    }
    card(host) {
        addView(MaterialSwitch(host).apply {
            tag = BluetoothLyricsSwitch
            setText(R.string.ui_bluetooth_lyrics)
            textSize = AirUiTokens.TextSize.Body
            minimumHeight = dp(AirUiTokens.Layout.IconTouchSize)
            switchPadding = dp(AirUiTokens.Space.Xl)
            bindAppearance(this) {
                it.setTextColor(colorTextStrong)
                it.applyAirThemeTint(host)
            }
            bindBluetoothLyrics(host, devices)
        })
        addView(devices)
    }
}

internal fun MainUiHost.refreshBluetoothLyricsCard() {
    val container = contentContainer ?: return
    // Both pages may be attached while a permission result arrives during a tab transition.
    for (page in container.children) {
        val toggle = page.findViewWithTag<SwitchCompat>(BluetoothLyricsSwitch) ?: continue
        val devices = page.findViewWithTag<LinearLayout>(BluetoothDeviceOptions) ?: continue
        toggle.bindBluetoothLyrics(this, devices)
    }
}

private fun SwitchCompat.bindBluetoothLyrics(host: MainUiHost, devices: LinearLayout) {
    val state = host.bluetoothLyricsState()
    setOnCheckedChangeListener(null)
    isChecked = state.enabled
    devices.renderOptions(host, state)
    setOnCheckedChangeListener { _, enabled ->
        host.setBluetoothLyricsEnabled(enabled)
        devices.renderOptions(host, host.bluetoothLyricsState())
    }
}

private fun LinearLayout.renderOptions(host: MainUiHost, state: BluetoothLyricsUiState) {
    removeAllViews()
    visibility = if (state.enabled) View.VISIBLE else View.GONE
    if (!state.enabled) return
    addView(smallHint(host, host.getString(R.string.ui_bluetooth_lyrics_hint)))
    val choices = LinearLayout(host).apply { orientation = LinearLayout.VERTICAL }
    fun chooseMode(allowList: Boolean) {
        host.setBluetoothLyricsAllowList(allowList)
        choices.renderDevices(host, host.bluetoothLyricsState())
    }
    addView(host.liveOptionGrid(listOf(
        KeyedOptionItem("block", host.getString(R.string.ui_bluetooth_block_list), !state.allowList) {
            chooseMode(false)
        },
        KeyedOptionItem("allow", host.getString(R.string.ui_bluetooth_allow_list), state.allowList) {
            chooseMode(true)
        }
    )))
    choices.renderDevices(host, state)
    addView(choices)
}

private fun LinearLayout.renderDevices(host: MainUiHost, state: BluetoothLyricsUiState) {
    removeAllViews()
    val hint = if (state.allowList) R.string.ui_bluetooth_allow_list_hint else R.string.ui_bluetooth_block_list_hint
    addView(smallHint(host, host.getString(hint)))
    if (!state.hasPermission) {
        addView(actionButton(host, host.getString(R.string.ui_bluetooth_allow)) {
            host.requestBluetoothAccess()
        })
        return
    }
    if (state.devices.isEmpty()) {
        addView(smallHint(host, host.getString(R.string.ui_bluetooth_no_devices)))
        return
    }
    addView(normalText(host, host.getString(R.string.ui_bluetooth_devices)))
    val counts = state.devices.groupingBy { it.name }.eachCount()
    for (device in state.devices) {
        addView(AppCompatCheckBox(host).apply {
            text = if (counts[device.name] == 1) device.name else "${device.name} · ${device.address.takeLast(5)}"
            textSize = AirUiTokens.TextSize.Body
            minimumHeight = host.dp(AirUiTokens.Layout.IconTouchSize)
            host.bindAppearance(this) {
                it.setTextColor(host.colorText)
                it.buttonTintList = ColorStateList.valueOf(host.colorAccent)
            }
            isChecked = device.selected
            setOnCheckedChangeListener { _, selected -> host.setBluetoothLyricsDevice(device.address, selected) }
        })
    }
}
