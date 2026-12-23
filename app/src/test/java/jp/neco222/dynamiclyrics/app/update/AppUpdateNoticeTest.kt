package jp.neco222.dynamiclyrics.app.update

import android.widget.Button
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import androidx.viewpager2.widget.ViewPager2
import jp.neco222.dynamiclyrics.BuildConfig
import jp.neco222.dynamiclyrics.R
import jp.neco222.dynamiclyrics.app.MainActivity
import jp.neco222.dynamiclyrics.testutil.awaitUiCondition
import jp.neco222.dynamiclyrics.testutil.descendants
import jp.neco222.dynamiclyrics.ui.model.AppUpdateCheckStatus
import jp.neco222.dynamiclyrics.ui.model.AppUpdateDownloadState
import jp.neco222.dynamiclyrics.ui.pages.settings.APP_UPDATE_DIALOG
import java.time.LocalDate
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.CompletableDeferred
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.shadows.ShadowLooper

@RunWith(RobolectricTestRunner::class)
class AppUpdateNoticeTest {
    @Test
    fun recreationDuringCheckShowsLatestPageOnceAndOnlyDownloadsOnTap() {
        assumeTrue(BuildConfig.APP_UPDATE_INSTALLER_ENABLED)
        val release = requireNotNull(AppUpdateRelease.create(AppUpdateVersion(9, 0, 0), 3L, "0".repeat(64)))
        val response = CompletableDeferred<AppUpdateRelease>()
        val requests = AtomicInteger()
        val dateReads = AtomicInteger()
        var downloads = 0
        Robolectric.buildActivity(MainActivity::class.java).use { controller ->
            val activity = controller.get()
            val app = activity.applicationContext
            val checker = AppUpdateChecker(app, today = {
                dateReads.incrementAndGet()
                LocalDate.of(2026, 12, 23)
            }) {
                requests.incrementAndGet()
                response.await()
            }
            val model = ViewModelProvider(activity, viewModelFactory {
                initializer { AppUpdateModel(app, checker, prepareApk = { _, _ -> downloads++ }) }
            })[AppUpdateModel::class.java]
            controller.setup().visible()
            awaitUiCondition { checker.checkStatus.value == AppUpdateCheckStatus.Checking }
            controller.recreate()
            response.complete(release)
            val host = controller.get().graph.uiHost
            awaitUiCondition { host.auxiliaryDialogs[APP_UPDATE_DIALOG]?.isShowing == true }
            val dialog = host.auxiliaryDialogs.getValue(APP_UPDATE_DIALOG)
            ShadowLooper.idleMainLooper(400, TimeUnit.MILLISECONDS)
            val views = descendants(requireNotNull(dialog.window).decorView)
            assertEquals(0, views.filterIsInstance<ViewPager2>().single().currentItem)
            assertEquals(0, downloads)
            val update = views.filterIsInstance<Button>().single {
                it.isShown && it.text == host.getString(R.string.ui_app_update_install)
            }
            assertTrue(update.performClick())
            awaitUiCondition { model.state.value == AppUpdateDownloadState.Ready }
            assertEquals(1, downloads)

            dialog.dismiss()
            ShadowLooper.idleMainLooper(400, TimeUnit.MILLISECONDS)
            val beforeReopen = dateReads.get()
            controller.recreate()
            awaitUiCondition { dateReads.get() > beforeReopen }
            ShadowLooper.idleMainLooper(400, TimeUnit.MILLISECONDS)
            assertNull(controller.get().graph.uiHost.auxiliaryDialogs[APP_UPDATE_DIALOG])
            assertEquals(1, requests.get())
        }
    }
}
