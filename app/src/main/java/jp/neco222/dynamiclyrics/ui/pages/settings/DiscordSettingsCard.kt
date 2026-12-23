package jp.neco222.dynamiclyrics.ui.pages.settings

import android.content.res.ColorStateList
import android.os.Build
import android.text.InputType
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.view.autofill.AutofillValue
import android.view.inputmethod.EditorInfo
import android.widget.FrameLayout
import android.widget.LinearLayout
import com.google.android.material.materialswitch.MaterialSwitch
import androidx.core.view.doOnAttach
import androidx.core.view.doOnDetach
import androidx.core.view.isVisible
import androidx.core.widget.doAfterTextChanged
import com.google.android.material.button.MaterialButton
import com.google.android.material.textfield.TextInputEditText
import com.google.android.material.textfield.TextInputLayout
import jp.neco222.dynamiclyrics.R
import jp.neco222.dynamiclyrics.design.tokens.AirUiTokens
import jp.neco222.dynamiclyrics.ui.components.AdaptiveGridLayout
import jp.neco222.dynamiclyrics.ui.components.AirTonalButtonTone
import jp.neco222.dynamiclyrics.ui.components.normalText
import jp.neco222.dynamiclyrics.ui.components.showAirDialog
import jp.neco222.dynamiclyrics.ui.components.smallHint
import jp.neco222.dynamiclyrics.ui.components.styleAirTonalButton
import jp.neco222.dynamiclyrics.ui.model.DiscordUi
import jp.neco222.dynamiclyrics.ui.model.DiscordUiStatus
import jp.neco222.dynamiclyrics.ui.model.MainUiHost
import jp.neco222.dynamiclyrics.ui.state.isAuxiliaryDialogShowing
import jp.neco222.dynamiclyrics.ui.theme.applyAirThemeTint
import jp.neco222.dynamiclyrics.ui.theme.colorAccentText
import jp.neco222.dynamiclyrics.ui.theme.colorTextMuted
import jp.neco222.dynamiclyrics.ui.theme.colorTextStrong

internal const val DISCORD_DIALOG = "discordSettings"

internal fun MainUiHost.discordSettingsCard(ui: DiscordUi): View {
    val container = FrameLayout(this)
    var previous = 0
    bindAppUpdateState(container, ui.state) { state ->
        val summary = when {
            !state.enabled -> R.string.ui_off
            !state.systemEnabled -> R.string.ui_discord_system_wait
            else -> R.string.ui_on
        }
        if (previous == summary) return@bindAppUpdateState
        previous = summary
        container.removeAllViews()
        container.addView(settingsCategoryCard(
            title = getString(R.string.ui_discord_title),
            subtitle = getString(R.string.ui_discord_summary),
            status = getString(summary),
            iconRes = R.drawable.ic_air_chat_bubble
        ) { showDiscordSettings(ui) })
    }
    return container
}

private fun MainUiHost.showDiscordSettings(ui: DiscordUi) {
    if (isAuxiliaryDialogShowing(DISCORD_DIALOG)) return
    val host = this
    val gap = dp(AirUiTokens.Space.Xl)
    fun button(label: Int, tone: AirTonalButtonTone = AirTonalButtonTone.DEFAULT, click: () -> Unit) =
        MaterialButton(host).apply {
            setText(label)
            isAllCaps = false
            minimumHeight = dp(AirUiTokens.Layout.IconTouchSize)
            cornerRadius = dp(AirUiTokens.Radius.Pill)
            styleAirTonalButton(tone)
            setOnClickListener { if (isEnabled) click() }
        }

    val input = object : TextInputEditText(host) {
        override fun getFreezesText() = false
        override fun getAutofillType() = View.AUTOFILL_TYPE_NONE
        override fun getAutofillValue(): AutofillValue? = null
        override fun autofill(value: AutofillValue) = Unit
    }.apply {
        setSingleLine()
        inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD or
            InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
        imeOptions = EditorInfo.IME_ACTION_DONE or EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING
        isSaveEnabled = false
        isSaveFromParentEnabled = false
        importantForAutofill = View.IMPORTANT_FOR_AUTOFILL_NO_EXCLUDE_DESCENDANTS
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            importantForContentCapture = View.IMPORTANT_FOR_CONTENT_CAPTURE_NO_EXCLUDE_DESCENDANTS
        }
        setTextColor(colorTextStrong)
        setPaddingRelative(gap * 2, gap * 2, gap * 2, gap * 2)
        doOnAttach { doOnDetach { setText("") } }
    }
    val field = TextInputLayout(host).apply {
        hint = getString(R.string.ui_discord_token)
        boxBackgroundMode = TextInputLayout.BOX_BACKGROUND_OUTLINE
        boxStrokeColor = colorAccentText
        hintTextColor = ColorStateList.valueOf(colorAccentText)
        defaultHintTextColor = ColorStateList.valueOf(colorTextMuted)
        importantForAutofill = View.IMPORTANT_FOR_AUTOFILL_NO_EXCLUDE_DESCENDANTS
        isSaveFromParentEnabled = false
        addView(input)
    }
    val save = button(R.string.ui_save, AirTonalButtonTone.PRIMARY) {
        val value = input.text?.toString().orEmpty()
        if (value.isNotBlank() && !ui.state.value.enabled) {
            input.setText("")
            input.clearFocus()
            ui.saveToken(value)
        }
    }
    val remove = button(R.string.ui_delete, AirTonalButtonTone.DANGER) {
        showAirDialog(
            title = getString(R.string.ui_discord_remove_confirm),
            positiveText = getString(R.string.ui_delete),
            negativeText = getString(R.string.ui_cancel),
            onPositive = {
                input.setText("")
                if (!ui.state.value.enabled) ui.removeToken()
            }
        )
    }
    val actions = AdaptiveGridLayout(host, 2, gap, gap).apply {
        addView(save)
        addView(remove)
    }
    val saved = smallHint(host, "")
    val saveHint = smallHint(host, getString(R.string.ui_discord_save_hint))
    val status = normalText(host, "").apply { accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE }
    val check = button(R.string.ui_discord_check) { ui.checkConnection() }
    val waiting = smallHint(host, getString(R.string.ui_discord_system_wait))
    val toggle = MaterialSwitch(host).apply {
        setText(R.string.ui_discord_enable)
        setTextColor(colorTextStrong)
        textSize = AirUiTokens.TextSize.Button
        minimumHeight = dp(AirUiTokens.SettingsPanel.SwitchMinHeight)
        switchPadding = gap
        applyAirThemeTint(host)
        setOnCheckedChangeListener { view, enabled ->
            val current = ui.state.value
            if (enabled != current.enabled && (!enabled || current.hasToken)) ui.setEnabled(enabled)
            view.isChecked = ui.state.value.enabled
        }
    }
    input.doAfterTextChanged { save.isEnabled = !it.isNullOrBlank() && input.isEnabled }
    bindAppUpdateState(toggle, ui.state) { state ->
        val checking = state.status == DiscordUiStatus.Checking
        toggle.isChecked = state.enabled
        toggle.isEnabled = state.enabled || (state.hasToken && !checking)
        waiting.isVisible = state.enabled && !state.systemEnabled
        if (state.enabled && !input.text.isNullOrEmpty()) input.setText("")
        field.isVisible = !state.enabled
        field.isEnabled = !state.enabled && !checking
        save.isEnabled = field.isEnabled && !input.text.isNullOrBlank()
        remove.isVisible = state.hasToken
        remove.isEnabled = !checking
        actions.isVisible = !state.enabled
        saveHint.isVisible = !state.enabled
        saved.isVisible = state.hasToken
        saved.setText(if (state.enabled) R.string.ui_discord_token_locked else R.string.ui_discord_token_saved)
        check.isEnabled = state.hasToken && !checking
        status.setText(state.status.label())
    }
    auxiliaryDialogs[DISCORD_DIALOG] = showAirDialog(
        title = getString(R.string.ui_discord_title),
        positiveText = null,
        showCloseButton = true,
        onUserDismiss = { auxiliaryDialogs.remove(DISCORD_DIALOG) },
        body = {
            addView(normalText(host, getString(R.string.ui_discord_setup)))
            addView(button(R.string.ui_discord_my_page) { openUrl(ui.myPageUrl) })
            addView(saved)
            addView(field, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = gap })
            addView(saveHint)
            addView(actions)
            addView(status)
            addView(check)
            addView(normalText(host, getString(R.string.ui_discord_disclosure)))
            addView(smallHint(host, getString(R.string.ui_discord_independent)))
            addView(toggle)
            addView(waiting)
        }
    )
}

private fun DiscordUiStatus.label() = when (this) {
    DiscordUiStatus.Idle -> R.string.ui_discord_idle
    DiscordUiStatus.Checking -> R.string.ui_discord_checking
    DiscordUiStatus.Ready -> R.string.ui_discord_ready
    DiscordUiStatus.Sending -> R.string.ui_discord_sending
    DiscordUiStatus.Updated -> R.string.ui_discord_updated
    DiscordUiStatus.NeedsAuthorization -> R.string.ui_discord_authorization
    DiscordUiStatus.InvalidToken -> R.string.ui_discord_invalid
    DiscordUiStatus.ConnectionError -> R.string.ui_discord_connection_error
    DiscordUiStatus.StorageError -> R.string.ui_discord_storage_error
    DiscordUiStatus.WorkerError -> R.string.ui_discord_worker_error
}
