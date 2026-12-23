package jp.neco222.dynamiclyrics.ui.pages.settings

import android.os.Parcelable
import android.text.InputType
import android.util.SparseArray
import android.view.View
import android.view.ViewGroup
import android.view.autofill.AutofillValue
import android.view.inputmethod.EditorInfo
import android.widget.EditText
import android.widget.TextView
import androidx.appcompat.widget.SwitchCompat
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import jp.neco222.dynamiclyrics.R
import jp.neco222.dynamiclyrics.app.MainActivity
import jp.neco222.dynamiclyrics.app.update.AppUpdateChecker
import jp.neco222.dynamiclyrics.app.update.AppUpdateModel
import jp.neco222.dynamiclyrics.testutil.awaitUiCondition
import jp.neco222.dynamiclyrics.testutil.descendants
import jp.neco222.dynamiclyrics.ui.model.DiscordUi
import jp.neco222.dynamiclyrics.ui.model.DiscordUiState
import jp.neco222.dynamiclyrics.ui.model.DiscordUiStatus
import jp.neco222.dynamiclyrics.ui.navigation.Page
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowDialog
import org.robolectric.shadows.ShadowLooper
import java.util.concurrent.TimeUnit

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "ja-rJP-w320dp-h700dp-mdpi")
class DiscordSettingsCardTest {
    @Test
    fun settingsHomeOpensDiscordWithoutEnablingSharing() {
        activityController().use { controller ->
            val activity = controller.get()
            val host = activity.graph.uiHost
            activity.graph.viewModel.selectPage(Page.SETTINGS)
            fun entry() = descendants(activity.window.decorView).filterIsInstance<TextView>()
                .firstOrNull { it.text == host.getString(R.string.ui_discord_summary) && it.isShown }
            awaitUiCondition { entry() != null }
            val card = generateSequence<View>(requireNotNull(entry())) { it.parent as? View }.first { it.isClickable }
            assertTrue(card.performClick())
            val root = host.auxiliaryDialogs.getValue(DISCORD_DIALOG).window!!.decorView
            val toggle = descendants(root).filterIsInstance<SwitchCompat>().single()
            assertFalse(toggle.isChecked)
            assertFalse(toggle.isEnabled)
            assertFalse(requireNotNull(host.discordUi).state.value.enabled)
        }
    }

    @Test
    fun savingChecksTheConnectionButSharingRequiresAnExplicitSwitch() {
        val ui = FakeDiscord()
        activityController().use { controller ->
            val activity = controller.get()
            val root = activity.openDiscord(ui)
            val input = descendants(root).filterIsInstance<EditText>().single()
            val toggle = descendants(root).filterIsInstance<SwitchCompat>().single()
            val save = root.label(R.string.ui_save)
            val check = root.label(R.string.ui_discord_check)
            assertFalse(toggle.isChecked)
            assertFalse(toggle.isEnabled)
            assertFalse(check.isEnabled)
            assertFalse(save.isEnabled)
            assertTrue(descendants(root).indexOf(root.label(R.string.ui_discord_disclosure)) < descendants(root).indexOf(toggle))
            assertTrue(root.label(R.string.ui_discord_my_page).performClick())
            assertEquals(ui.myPageUrl, shadowOf(activity).nextStartedActivity.dataString)

            input.setText("sample")
            assertTrue(save.isEnabled)
            assertTrue(save.performClick())
            awaitUiCondition { toggle.isEnabled }
            assertEquals(1, ui.saved)
            assertTrue(input.text.isEmpty())
            assertTrue(ui.toggles.isEmpty())
            assertTrue(check.performClick())
            assertEquals(1, ui.checked)
            assertTrue(root.label(R.string.ui_discord_ready).isShown)

            ui.state.value = ui.state.value.copy(systemEnabled = false)
            toggle.performClick()
            awaitUiCondition { root.label(R.string.ui_discord_system_wait).isShown }
            assertTrue(toggle.isChecked)
            assertFalse(input.isShown)
            assertFalse(root.label(R.string.ui_delete).isShown)
            ui.state.value = ui.state.value.copy(systemEnabled = true, status = DiscordUiStatus.Sending)
            awaitUiCondition { !root.label(R.string.ui_discord_system_wait).isShown }
            assertTrue(root.label(R.string.ui_discord_sending).isShown)
            ui.state.value = ui.state.value.copy(status = DiscordUiStatus.Updated)
            ShadowLooper.idleMainLooper()
            assertTrue(root.label(R.string.ui_discord_updated).isShown)

            toggle.performClick()
            awaitUiCondition { input.isShown }
            assertEquals(listOf(true, false), ui.toggles)
            assertTrue(root.label(R.string.ui_delete).performClick())
            assertEquals(0, ui.removed)
            val confirm = requireNotNull(ShadowDialog.getLatestDialog()).window!!.decorView
            assertTrue(confirm.label(R.string.ui_delete).performClick())
            awaitUiCondition { !toggle.isEnabled }
            assertEquals(1, ui.removed)
        }
    }

    @Test
    fun passwordIsNeverRestoredAndTheSwitchReflectsConfirmedState() {
        val ui = FakeDiscord().apply {
            state.value = DiscordUiState(hasToken = true, status = DiscordUiStatus.NeedsAuthorization)
            rejectChange = true
        }
        activityController().use { controller ->
            val root = controller.get().openDiscord(ui)
            val input = descendants(root).filterIsInstance<EditText>().single()
            val toggle = descendants(root).filterIsInstance<SwitchCompat>().single()
            assertTrue(root.label(R.string.ui_discord_authorization).isShown)
            toggle.performClick()
            assertFalse(toggle.isChecked)
            assertEquals(listOf(true), ui.toggles)
            assertTrue(input.text.isEmpty())
            assertEquals(InputType.TYPE_TEXT_VARIATION_PASSWORD, input.inputType and InputType.TYPE_MASK_VARIATION)
            assertTrue(input.imeOptions and EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING != 0)
            assertEquals(View.IMPORTANT_FOR_AUTOFILL_NO_EXCLUDE_DESCENDANTS, input.importantForAutofill)
            assertEquals(View.AUTOFILL_TYPE_NONE, input.autofillType)
            assertFalse(input.isSaveEnabled)
            assertFalse(input.isSaveFromParentEnabled)
            assertFalse(input.freezesText)
            input.autofill(AutofillValue.forText("sample"))
            assertTrue(input.text.isEmpty())
            input.id = View.generateViewId()
            input.setText("sample")
            assertNull(input.autofillValue)
            val saved = SparseArray<Parcelable>()
            root.saveHierarchyState(saved)
            assertNull(saved[input.id])
            controller.recreate()
            assertTrue(input.text.isEmpty())
            val reopened = controller.get().openDiscord(ui)
            assertTrue(descendants(reopened).filterIsInstance<EditText>().single().text.isEmpty())
            assertEquals(0, ui.saved)
        }
    }

    private fun activityController() = Robolectric.buildActivity(MainActivity::class.java).apply {
        // Keep this test offline even when the GitHub updater is enabled.
        val app = get().applicationContext
        ViewModelProvider(get(), viewModelFactory {
            initializer { AppUpdateModel(app, AppUpdateChecker(app) { null }) }
        })[AppUpdateModel::class.java]
    }.setup().visible()

    private fun MainActivity.openDiscord(ui: DiscordUi): View {
        val host = graph.uiHost
        val card = host.discordSettingsCard(ui)
        findViewById<ViewGroup>(android.R.id.content).addView(card)
        assertTrue(descendants(card).first { it.isClickable }.performClick())
        ShadowLooper.idleMainLooper(400, TimeUnit.MILLISECONDS)
        return host.auxiliaryDialogs.getValue(DISCORD_DIALOG).window!!.decorView
    }

    private fun View.label(id: Int): TextView = descendants(this).filterIsInstance<TextView>()
        .single { it.text.toString() == resources.getString(id) }

    private class FakeDiscord : DiscordUi {
        override val state = MutableStateFlow(DiscordUiState())
        override val myPageUrl = "https://example.invalid/my-page"
        val toggles = mutableListOf<Boolean>()
        var rejectChange = false
        var saved = 0
        var removed = 0
        var checked = 0

        override fun saveToken(value: String) {
            check(value == "sample")
            saved++
            state.value = state.value.copy(hasToken = true, status = DiscordUiStatus.Ready)
        }

        override fun removeToken() {
            removed++
            state.value = DiscordUiState()
        }

        override fun setEnabled(enabled: Boolean) {
            toggles.add(enabled)
            if (!rejectChange) state.value = state.value.copy(enabled = enabled)
        }

        override fun checkConnection() { checked++ }
    }
}
