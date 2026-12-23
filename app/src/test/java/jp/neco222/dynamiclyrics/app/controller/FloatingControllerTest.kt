package jp.neco222.dynamiclyrics.app.controller

import android.content.Context
import android.content.Intent
import androidx.test.core.app.ApplicationProvider
import jp.neco222.dynamiclyrics.app.state.MainFloatingState
import jp.neco222.dynamiclyrics.floating.FloatingServiceCommand
import jp.neco222.dynamiclyrics.media.MediaSourceStore
import jp.neco222.dynamiclyrics.settings.store.FloatingLyricsStyleStore
import jp.neco222.dynamiclyrics.settings.store.QuickFloatingStore
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.shadows.ShadowSettings

@RunWith(RobolectricTestRunner::class)
class FloatingControllerTest {
    private lateinit var context: Context

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        MediaSourceStore.setDetectionEnabled(context, true)
        QuickFloatingStore.setDesiredVisible(context, false)
        FloatingLyricsStyleStore.setAutoHideWhenPaused(context, false)
        FloatingLyricsStyleStore.setAutoHideWhenLyricsUnavailable(context, false)
        ShadowSettings.setCanDrawOverlays(false)
    }

    @After
    fun tearDown() {
        MediaSourceStore.setDetectionEnabled(context, true)
        QuickFloatingStore.setDesiredVisible(context, false)
        FloatingLyricsStyleStore.setAutoHideWhenPaused(context, false)
        FloatingLyricsStyleStore.setAutoHideWhenLyricsUnavailable(context, false)
        ShadowSettings.setCanDrawOverlays(false)
    }

    @Test
    fun showWithoutPermission_recordsIntentButDoesNotStartService() {
        val state = FakeFloatingState(overlayPermissionGranted = true)
        val commands = mutableListOf<Intent>()
        val controller = controller(state, commands)

        val outcome = controller.showLyrics()

        assertEquals(FloatingVisibilityOutcome.PERMISSION_REQUIRED, outcome)
        assertFalse(state.overlayPermissionGranted)
        assertFalse(state.quickFloatingVisible)
        assertTrue(state.quickFloatingDesiredVisible)
        assertTrue(QuickFloatingStore.isDesiredVisible(context))
        assertTrue(commands.isEmpty())
    }

    @Test
    fun showWithPermission_waitsForServiceToReportActualState() {
        ShadowSettings.setCanDrawOverlays(true)
        val state = FakeFloatingState()
        val commands = mutableListOf<Intent>()
        val controller = controller(state, commands)

        val outcome = controller.showLyrics()

        assertEquals(FloatingVisibilityOutcome.SUCCESS, outcome)
        assertTrue(state.overlayPermissionGranted)
        assertFalse(state.quickFloatingVisible)
        assertTrue(state.quickFloatingDesiredVisible)
        assertEquals(
            FloatingServiceCommand.Show,
            FloatingServiceCommand.fromIntent(commands.single())
        )
    }

    @Test
    fun failedShowCommand_doesNotClaimThatWindowIsVisible() {
        ShadowSettings.setCanDrawOverlays(true)
        val state = FakeFloatingState()
        val controller = FloatingController(
            context = context,
            state = state,
            serviceStarter = { false }
        )

        val outcome = controller.showLyrics()

        assertEquals(FloatingVisibilityOutcome.COMMAND_FAILED, outcome)
        assertFalse(state.quickFloatingVisible)
        assertTrue(QuickFloatingStore.isDesiredVisible(context))
    }

    @Test
    fun toggleWithRevokedPermission_preservesShowIntentDespiteStaleVisibleState() {
        val state = FakeFloatingState(
            quickFloatingVisible = true,
            overlayPermissionGranted = true
        )
        val commands = mutableListOf<Intent>()
        val controller = controller(state, commands)

        val outcome = controller.toggleLyrics()

        assertEquals(FloatingVisibilityOutcome.PERMISSION_REQUIRED, outcome)
        assertFalse(state.overlayPermissionGranted)
        assertTrue(QuickFloatingStore.isDesiredVisible(context))
        assertTrue(commands.isEmpty())
    }

    @Test
    fun toggleCanClearDesiredVisibilityWhileTemporarilyHidden() {
        ShadowSettings.setCanDrawOverlays(true)
        val state = FakeFloatingState(
            quickFloatingVisible = false,
            quickFloatingDesiredVisible = true,
            overlayPermissionGranted = true
        )
        QuickFloatingStore.setDesiredVisible(context, true)
        val commands = mutableListOf<Intent>()
        val controller = controller(state, commands)

        val outcome = controller.toggleLyrics()

        assertEquals(FloatingVisibilityOutcome.SUCCESS, outcome)
        assertFalse(state.quickFloatingDesiredVisible)
        assertFalse(QuickFloatingStore.isDesiredVisible(context))
        assertEquals(
            FloatingServiceCommand.Hide,
            FloatingServiceCommand.fromIntent(commands.single())
        )
    }

    @Test
    fun togglingVisibleLockLeavesClickThroughUnchangedUntilServiceResponds() {
        ShadowSettings.setCanDrawOverlays(true)
        context.getSharedPreferences("floating_lyrics_style", Context.MODE_PRIVATE)
            .edit().clear().commit()
        val state = FakeFloatingState(quickFloatingVisible = true)
        val commands = mutableListOf<Intent>()
        val controller = controller(state, commands)

        assertTrue(controller.toggleLock())

        assertTrue(state.locked)
        assertFalse(state.clickThrough)
        assertEquals(FloatingServiceCommand.Lock, FloatingServiceCommand.fromIntent(commands.single()))
    }

    @Test
    fun autoHideSettingsPersistIndependentlyAndNotifyVisibleService() {
        ShadowSettings.setCanDrawOverlays(true)
        val state = FakeFloatingState(quickFloatingDesiredVisible = true)
        QuickFloatingStore.setDesiredVisible(context, true)
        val commands = mutableListOf<Intent>()
        val controller = controller(state, commands)

        controller.setAutoHideWhenPaused(true)
        controller.setAutoHideWhenLyricsUnavailable(true)

        assertTrue(FloatingLyricsStyleStore.isAutoHideWhenPaused(context))
        assertTrue(FloatingLyricsStyleStore.isAutoHideWhenLyricsUnavailable(context))
        assertEquals(2, commands.size)
        commands.forEach { intent ->
            assertEquals(
                FloatingServiceCommand.ApplyAutoHideSettings,
                FloatingServiceCommand.fromIntent(intent)
            )
        }
    }

    @Test
    fun permitWithTheDefaultOnPreferenceRequestsAccessAndDoesNotStartAService() {
        context.getSharedPreferences("floating_quick_control", Context.MODE_PRIVATE).edit().clear().commit()
        val state = FakeFloatingState(quickFloatingDesiredVisible = true)
        val commands = mutableListOf<Intent>()
        val controller = controller(state, commands)
        assertEquals(FloatingVisibilityOutcome.PERMISSION_REQUIRED, controller.toggleLyrics())
        controller.syncMediaSourceIfDesiredVisible()
        controller.notifyDisplayScopeChanged()
        controller.reloadLyrics()
        assertTrue(QuickFloatingStore.isDesiredVisible(context))
        assertTrue(commands.isEmpty())
        ShadowSettings.setCanDrawOverlays(true)
        controller.restoreWindowFromDesiredState()
        assertEquals(FloatingServiceCommand.Restore, FloatingServiceCommand.fromIntent(commands.single()))
    }

    @Test
    fun systemOffPreservesIndividualChoicesWithoutStartingAService() {
        ShadowSettings.setCanDrawOverlays(true)
        MediaSourceStore.setDetectionEnabled(context, false)
        val state = FakeFloatingState()
        val commands = mutableListOf<Intent>()
        val controller = controller(state, commands)
        assertEquals(FloatingVisibilityOutcome.SUCCESS, controller.showLyrics())
        assertTrue(QuickFloatingStore.isDesiredVisible(context))
        controller.restoreWindowFromDesiredState()
        controller.syncMediaSourceIfDesiredVisible()
        controller.reloadLyrics()
        controller.setAutoHideWhenPaused(true)
        assertTrue(commands.isEmpty())
        assertEquals(FloatingVisibilityOutcome.SUCCESS, controller.hideLyrics())
        MediaSourceStore.setDetectionEnabled(context, true)
        controller.restoreWindowFromDesiredState()
        assertFalse(QuickFloatingStore.isDesiredVisible(context))
        assertTrue(commands.isEmpty())
    }

    private fun controller(
        state: FakeFloatingState,
        commands: MutableList<Intent>
    ): FloatingController {
        return FloatingController(
            context = context,
            state = state,
            serviceStarter = { intent ->
                commands += intent
                true
            }
        )
    }

    private class FakeFloatingState(
        override var locked: Boolean = false,
        override var clickThrough: Boolean = false,
        override var quickFloatingVisible: Boolean = false,
        override var quickFloatingDesiredVisible: Boolean = false,
        override var overlayPermissionGranted: Boolean = false
    ) : MainFloatingState {
        override fun updateFloatingState(
            visible: Boolean?,
            desiredVisible: Boolean?,
            overlayGranted: Boolean?,
            locked: Boolean?,
            clickThrough: Boolean?
        ) {
            visible?.let { quickFloatingVisible = it }
            desiredVisible?.let { quickFloatingDesiredVisible = it }
            overlayGranted?.let { overlayPermissionGranted = it }
            locked?.let { this.locked = it }
            clickThrough?.let { this.clickThrough = it }
        }
    }
}
