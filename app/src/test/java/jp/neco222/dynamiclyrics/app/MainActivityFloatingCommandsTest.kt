package jp.neco222.dynamiclyrics.app

import android.app.Application
import android.content.Context
import android.content.Intent
import android.provider.Settings
import android.view.View
import androidx.test.core.app.ApplicationProvider
import jp.neco222.dynamiclyrics.app.controller.FloatingVisibilityOutcome
import jp.neco222.dynamiclyrics.floating.FloatingLyricsService
import jp.neco222.dynamiclyrics.floating.FloatingServiceCommand
import jp.neco222.dynamiclyrics.floating.FloatingWindowStateBroadcast
import jp.neco222.dynamiclyrics.media.MediaSourceStore
import jp.neco222.dynamiclyrics.settings.store.QuickFloatingStore
import jp.neco222.dynamiclyrics.testutil.descendants
import jp.neco222.dynamiclyrics.ui.layout.AdaptiveWindowLayout
import jp.neco222.dynamiclyrics.ui.navigation.Page
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.android.controller.ServiceController
import org.robolectric.annotation.LooperMode
import org.robolectric.shadows.ShadowLooper
import org.robolectric.shadows.ShadowSettings

@RunWith(RobolectricTestRunner::class)
@LooperMode(LooperMode.Mode.PAUSED)
class MainActivityFloatingCommandsTest {
    private lateinit var application: Application
    private var serviceController: ServiceController<FloatingLyricsService>? = null
    private var startId = 0

    @Before
    fun setUp() {
        application = ApplicationProvider.getApplicationContext()
        MediaSourceStore.setDetectionEnabled(application, true)
        QuickFloatingStore.setDesiredVisible(application, false)
        MediaSourceStore.saveSelectedPackage(application, null)
        ShadowSettings.setCanDrawOverlays(true)
    }

    @After
    fun tearDown() {
        serviceController?.destroy()
        QuickFloatingStore.setDesiredVisible(application, false)
        MediaSourceStore.setDetectionEnabled(application, true)
        MediaSourceStore.saveSelectedPackage(application, null)
        ShadowSettings.setCanDrawOverlays(false)
    }

    @Test
    fun reorderedShowAndHideUseLatestIntentAndStayClosedAfterRecreation() {
        Robolectric.buildActivity(MainActivity::class.java).setup().use { activityController ->
            val graph = activityController.get().graph
            var service = createService()

            assertEquals(FloatingVisibilityOutcome.SUCCESS, graph.floatingController.showLyrics())
            val oldShow = nextServiceCommand()
            assertEquals(FloatingVisibilityOutcome.SUCCESS, graph.floatingController.hideLyrics())
            deliver(service, nextServiceCommand())
            deliver(service, oldShow)

            assertFalse(QuickFloatingStore.isDesiredVisible(application))
            assertFalse(service.windowController.isVisible)
            assertFalse(graph.state.quickFloatingVisible)

            assertEquals(FloatingVisibilityOutcome.SUCCESS, graph.floatingController.hideLyrics())
            val oldHide = nextServiceCommand()
            assertEquals(FloatingVisibilityOutcome.SUCCESS, graph.floatingController.showLyrics())
            deliver(service, nextServiceCommand())
            deliver(service, oldHide)

            assertTrue(QuickFloatingStore.isDesiredVisible(application))
            assertTrue(service.windowController.isVisible)
            assertTrue(graph.state.quickFloatingVisible)

            assertEquals(FloatingVisibilityOutcome.SUCCESS, graph.floatingController.hideLyrics())
            deliver(service, nextServiceCommand())
            serviceController?.destroy()
            service = createService()
            deliver(service, FloatingServiceCommand.Restore.toIntent(application))

            assertFalse(graph.state.quickFloatingDesiredVisible)
            assertFalse(graph.state.quickFloatingVisible)
            assertFalse(service.windowController.isVisible)
        }
    }

    @Test
    fun delayedWindowBroadcastCannotReplaceNewerServiceSnapshot() {
        Robolectric.buildActivity(MainActivity::class.java).setup().use { activityController ->
            val graph = activityController.get().graph
            val service = createService()
            assertEquals(FloatingVisibilityOutcome.SUCCESS, graph.floatingController.showLyrics())
            deliver(service, nextServiceCommand())
            assertTrue(graph.state.quickFloatingVisible)
            val oldReceipt = shadowOf(application).broadcastIntents.last {
                FloatingWindowStateBroadcast.readState(it)?.visible == true
            }

            assertEquals(FloatingVisibilityOutcome.SUCCESS, graph.floatingController.hideLyrics())
            deliver(service, nextServiceCommand())
            application.sendBroadcast(oldReceipt)
            ShadowLooper.idleMainLooper()

            assertFalse(service.windowController.isVisible)
            assertFalse(graph.state.quickFloatingVisible)
        }
    }

    @Test
    fun reorderedMediaSourceCommandsUseLatestSelectionAndCanClearIt() {
        Robolectric.buildActivity(MainActivity::class.java).setup().use { activityController ->
            val graph = activityController.get().graph
            val service = createService()
            assertEquals(FloatingVisibilityOutcome.SUCCESS, graph.floatingController.showLyrics())
            deliver(service, nextServiceCommand())
            MediaSourceStore.saveSelectedPackage(application, "player.first")
            graph.floatingController.syncMediaSourceIfDesiredVisible()
            val oldSelection = nextServiceCommand()
            MediaSourceStore.saveSelectedPackage(application, "player.latest")
            graph.floatingController.syncMediaSourceIfDesiredVisible()
            deliver(service, nextServiceCommand())
            deliver(service, oldSelection)

            assertEquals("player.latest", MediaSourceStore.getSelectedPackage(application))
            assertEquals("player.latest", service.selectedSourcePackage)

            graph.mediaSourceController.setDetectionEnabled(false)
            assertNull(service.selectedSourcePackage)
            deliver(service, oldSelection)

            assertNull(MediaSourceStore.getSelectedPackage(application))
            assertNull(service.selectedSourcePackage)
            assertFalse(service.windowController.isVisible)
            assertTrue(QuickFloatingStore.isDesiredVisible(application))
        }
    }

    @Test
    fun firstPermissionGrantRestoresTheRequestedOverlayWithoutAnotherTap() {
        application.getSharedPreferences("floating_quick_control", Context.MODE_PRIVATE).edit().clear().commit()
        ShadowSettings.setCanDrawOverlays(false)
        Robolectric.buildActivity(MainActivity::class.java).setup().use { controller ->
            val activity = controller.get()
            val graph = activity.graph
            assertTrue(graph.state.quickFloatingDesiredVisible)
            graph.toggleFloatingFromNav()
            ShadowLooper.idleMainLooper()
            assertEquals(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, shadowOf(activity).nextStartedActivity?.action)
            assertNull(shadowOf(application).nextStartedService)
            controller.pause()
            ShadowSettings.setCanDrawOverlays(true)
            controller.resume()
            ShadowLooper.idleMainLooper()
            val restore = nextServiceCommand()
            assertEquals(FloatingServiceCommand.Restore, FloatingServiceCommand.fromIntent(restore))
            val service = createService()
            deliver(service, restore)
            assertTrue(service.windowController.isVisible)
            assertTrue(graph.state.quickFloatingVisible)
        }
    }

    @Test
    fun reEnablingTheSystemRestoresOnlyAnOptedInOverlayAndIgnoresOrdinarySourceChanges() {
        QuickFloatingStore.setDesiredVisible(application, true)
        MediaSourceStore.setDetectionEnabled(application, false)
        Robolectric.buildActivity(MainActivity::class.java).setup().use {
            assertNull(shadowOf(application).nextStartedService)
            MediaSourceStore.setDetectionEnabled(application, true)
            val restore = nextServiceCommand()
            assertEquals(FloatingServiceCommand.Restore, FloatingServiceCommand.fromIntent(restore))
            val service = createService()
            deliver(service, restore)
            assertTrue(service.windowController.isVisible)
            MediaSourceStore.saveSelectedPackage(application, "player.other")
            assertNull(shadowOf(application).nextStartedService)
            MediaSourceStore.setDetectionEnabled(application, false)
            assertFalse(service.windowController.isVisible)
            assertTrue(QuickFloatingStore.isDesiredVisible(application))
            QuickFloatingStore.setDesiredVisible(application, false)
            MediaSourceStore.setDetectionEnabled(application, true)
            assertFalse(service.windowController.isVisible)
            assertNull(shadowOf(application).nextStartedService)
        }
    }

    @Test
    fun floatingTabReselectionTogglesTheWindowFromRailAndBottomBar() {
        Robolectric.buildActivity(MainActivity::class.java).setup().visible().use { controller ->
            val activity = controller.get()
            val host = activity.graph.uiHost
            val root = descendants(activity.window.decorView).filterIsInstance<AdaptiveWindowLayout>().single()
            fun resize(width: Int, height: Int) {
                root.measure(
                    View.MeasureSpec.makeMeasureSpec(host.dp(width), View.MeasureSpec.EXACTLY),
                    View.MeasureSpec.makeMeasureSpec(host.dp(height), View.MeasureSpec.EXACTLY),
                )
                root.layout(0, 0, root.measuredWidth, root.measuredHeight)
            }

            resize(1240, 775)
            val tab = host.tabViews.getValue(Page.FLOATING).parent as View
            assertTrue(tab.performClick())
            ShadowLooper.idleMainLooper()
            assertEquals(Page.FLOATING, activity.graph.state.currentPage)
            assertFalse(QuickFloatingStore.isDesiredVisible(application))
            assertTrue(tab.performClick())
            assertTrue(QuickFloatingStore.isDesiredVisible(application))

            resize(550, 720)
            assertSame(tab, host.tabViews.getValue(Page.FLOATING).parent as View)
            assertTrue(tab.performClick())
            assertFalse(QuickFloatingStore.isDesiredVisible(application))
            assertEquals(Page.FLOATING, activity.graph.state.currentPage)
        }
    }

    @Test
    fun notificationShowRemainsRequestedWhileWaitingForPermission() {
        val service = createService()
        ShadowSettings.setCanDrawOverlays(false)
        deliver(service, FloatingServiceCommand.ToggleVisibleFromNotification.toIntent(application))

        assertTrue(QuickFloatingStore.isDesiredVisible(application))
        assertFalse(service.windowController.isVisible)

        ShadowSettings.setCanDrawOverlays(true)
        deliver(service, FloatingServiceCommand.Restore.toIntent(application))

        assertTrue(service.windowController.isVisible)
    }

    private fun createService(): FloatingLyricsService {
        return Robolectric.buildService(FloatingLyricsService::class.java).create()
            .also { serviceController = it }
            .get()
    }

    private fun nextServiceCommand(): Intent = requireNotNull(shadowOf(application).nextStartedService)

    private fun deliver(service: FloatingLyricsService, intent: Intent) {
        service.onStartCommand(intent, 0, ++startId)
        ShadowLooper.idleMainLooper()
    }
}
