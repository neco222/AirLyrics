package jp.neco222.dynamiclyrics.app.update

import android.Manifest
import android.content.Context
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.content.pm.Signature
import androidx.activity.ComponentActivity
import androidx.test.core.app.ApplicationProvider
import jp.neco222.dynamiclyrics.BuildConfig
import jp.neco222.dynamiclyrics.testutil.awaitUiCondition
import jp.neco222.dynamiclyrics.ui.model.AppUpdateCheckStatus
import jp.neco222.dynamiclyrics.ui.model.AppUpdateDownloadState
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.time.LocalDate
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowLooper

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [27])
class AppUpdateBackendTest {
    private val installedVersion = AppUpdateVersion(1, 2, 9)
    private val release = requireNotNull(AppUpdateRelease.create(
        AppUpdateVersion(1, 2, 10), 3, SHA256, LocalDate.of(2026, 11, 11), "### Fixed"
    ))

    @Test
    fun latestReleaseComparesNumericVersionsAndSelectsStandardApk() {
        assertEquals(release, GitHubAppUpdateSource.parseLatestRelease(metadata(), installedVersion))
        assertNull(GitHubAppUpdateSource.parseLatestRelease(metadata(), release.version))
        assertNull(GitHubAppUpdateSource.parseLatestRelease(metadata(), AppUpdateVersion(1, 3, 0)))
    }

    @Test
    fun prereleaseAndMissingDigestCannotProduceAnUpdate() {
        assertThrows(IOException::class.java) {
            GitHubAppUpdateSource.parseLatestRelease(metadata(prerelease = true), installedVersion)
        }
        assertThrows(IOException::class.java) {
            GitHubAppUpdateSource.parseLatestRelease(metadata(digest = ""), installedVersion)
        }
    }

    @Test
    fun legacyTagsAndOtherApkNamesCannotProduceAnUpdate() {
        assertThrows(IOException::class.java) {
            GitHubAppUpdateSource.parseLatestRelease(metadata().replace("v1.2.10", "v1.2.12-ja-bt.1"), installedVersion)
        }
        assertThrows(IOException::class.java) {
            GitHubAppUpdateSource.parseLatestRelease(metadata().replace("DynamicLyrics-", "AirLyrics-"), installedVersion)
        }
    }

    @Test
    fun automaticCheckSharesCachedAvailabilityAndWaitsForNextLocalDayAfterFailure() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        var day = LocalDate.of(2026, 12, 31)
        var calls = 0
        var offline = false
        var latest: AppUpdateRelease? = release
        fun checker(version: String = installedVersion.toString()) = AppUpdateChecker(context, version, { day }) {
            calls++
            if (offline) throw IOException("Offline")
            latest
        }

        val first = checker()
        first.checkIfDue()
        assertEquals(release, first.availableUpdate.value)

        val reopened = checker()
        reopened.checkIfDue()
        assertEquals(release, reopened.availableUpdate.value)
        assertEquals(AppUpdateCheckStatus.Complete, reopened.checkStatus.value)
        assertEquals(1, calls)
        assertEquals(release.versionName, reopened.takeAutomaticNotice())
        assertNull(first.takeAutomaticNotice())

        val updated = checker(release.version.toString())
        updated.checkIfDue()
        assertNull(updated.availableUpdate.value)

        day = day.plusDays(1)
        offline = true
        reopened.checkIfDue()
        assertEquals(AppUpdateCheckStatus.Failed, reopened.checkStatus.value)
        assertEquals(release, reopened.availableUpdate.value)
        val afterFailure = checker()
        afterFailure.checkIfDue()
        assertEquals(AppUpdateCheckStatus.Failed, afterFailure.checkStatus.value)
        assertEquals(release, afterFailure.availableUpdate.value)
        assertNull(afterFailure.takeAutomaticNotice())
        assertEquals(2, calls)

        day = day.plusDays(1)
        offline = false
        latest = null
        reopened.checkIfDue()
        assertNull(reopened.availableUpdate.value)
        assertEquals(3, calls)
    }

    @Test
    fun manualChecksNeitherConsumeNorResetDailyAutomaticCheck() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        var calls = 0
        val checker = AppUpdateChecker(context, installedVersion.toString()) {
            if (++calls == 2) throw IOException("Offline")
            release
        }

        assertEquals(release, checker.checkNow().getOrThrow())
        checker.checkIfDue()
        assertEquals(AppUpdateCheckStatus.Failed, checker.checkStatus.value)
        assertEquals(release, checker.checkNow().getOrThrow())
        assertEquals(AppUpdateCheckStatus.Complete, checker.checkStatus.value)
        checker.checkIfDue()
        assertNull(checker.takeAutomaticNotice())
        assertEquals(3, calls)
    }

    @Test
    fun interruptedRequestAlreadyCountsForTheDay() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val started = CompletableDeferred<Unit>()
        val checker = AppUpdateChecker(context, installedVersion.toString()) {
            started.complete(Unit)
            awaitCancellation()
        }
        val first = launch { checker.checkIfDue() }
        started.await()
        first.cancelAndJoin()
        val reopened = AppUpdateChecker(context, installedVersion.toString()) {
            error("An interrupted request must not start again today")
        }
        reopened.checkIfDue()
        assertEquals(AppUpdateCheckStatus.Failed, reopened.checkStatus.value)
    }

    @Test
    fun checkingIsTriggeredByOpeningTheAppAndReturningToItOnly() {
        val day = AtomicReference(LocalDate.of(2026, 12, 31))
        val calls = AtomicInteger()
        Robolectric.buildActivity(ComponentActivity::class.java).use { controller ->
            val activity = controller.get()
            val checker = AppUpdateChecker(activity, installedVersion.toString(), day::get) {
                calls.incrementAndGet()
                null
            }
            val model = AppUpdateModel(activity.applicationContext, checker)
            model.bind(activity) { error("No newer release is available") }
            controller.setup()
            awaitUiCondition { model.checkStatus.value == AppUpdateCheckStatus.Complete }
            assertEquals(1, calls.get())

            day.set(day.get().plusDays(1))
            ShadowLooper.idleMainLooper(25, TimeUnit.HOURS)
            assertEquals(1, calls.get())
            controller.pause().stop().restart().start().resume()
            awaitUiCondition { calls.get() == 2 && model.checkStatus.value == AppUpdateCheckStatus.Complete }
        }
    }

    @Test
    fun noticeWaitsForForegroundAndDownloadWaitsForButton() {
        val response = CompletableDeferred<AppUpdateRelease?>()
        val notices = mutableListOf<String>()
        var downloads = 0
        Robolectric.buildActivity(ComponentActivity::class.java).use { controller ->
            val activity = controller.get()
            val checker = AppUpdateChecker(activity, installedVersion.toString()) { response.await() }
            val model = AppUpdateModel(activity.applicationContext, checker, prepareApk = { _, _ -> downloads++ })
            val updates = model.bind(activity) { notices.add(it) }
            controller.setup()
            awaitUiCondition { checker.checkStatus.value == AppUpdateCheckStatus.Checking }
            controller.pause().stop()
            response.complete(release)
            awaitUiCondition { checker.checkStatus.value == AppUpdateCheckStatus.Complete }
            assertTrue(notices.isEmpty())

            controller.restart().start().resume()
            awaitUiCondition { notices.isNotEmpty() }
            assertEquals(listOf(release.versionName), notices)
            assertEquals(0, downloads)
            assertEquals(AppUpdateDownloadState.Idle, updates.state.value)
            updates.download(release)
            awaitUiCondition { updates.state.value == AppUpdateDownloadState.Ready }
            assertEquals(1, downloads)
            assertNull(checker.takeAutomaticNotice())
        }
    }

    @Test
    fun apkDownloadRequiresExactSizeAndChecksum() = runBlocking {
        val bytes = "abc".toByteArray()
        val output = ByteArrayOutputStream()

        assertTrue(verifyApkContents(bytes.inputStream(), release, output))
        assertArrayEquals(bytes, output.toByteArray())
        assertFalse(verifyApkContents("abd".byteInputStream(), release))
        assertFalse(verifyApkContents("ab".byteInputStream(), release))
        assertFalse(verifyApkContents("abcd".byteInputStream(), release))
    }

    @Test
    fun archiveMustBeANewerVersionOfTheSameSignedPackage() {
        val installed = packageInfo("jp.neco222.dynamiclyrics", 20, "1.2.9", "01")
        verifyUpdatePackage(installed, packageInfo("jp.neco222.dynamiclyrics", 21, "1.2.10", "01"), release)

        assertThrows(IOException::class.java) {
            verifyUpdatePackage(installed, packageInfo("other.app", 21, "1.2.10", "01"), release)
        }
        assertThrows(IOException::class.java) {
            verifyUpdatePackage(installed, packageInfo("jp.neco222.dynamiclyrics", 20, "1.2.10", "01"), release)
        }
        assertThrows(IOException::class.java) {
            verifyUpdatePackage(installed, packageInfo("jp.neco222.dynamiclyrics", 21, "1.2.10", "02"), release)
        }
    }

    @Test
    @Suppress("DEPRECATION")
    fun installationPermissionAndPrivateReceiverAreOptIn() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val installed = context.packageManager.getPackageInfo(
            context.packageName,
            PackageManager.GET_PERMISSIONS or PackageManager.GET_RECEIVERS
        )
        val hasPermission = Manifest.permission.REQUEST_INSTALL_PACKAGES in installed.requestedPermissions.orEmpty()
        val receiver = installed.receivers?.singleOrNull { it.name == AppUpdateInstallReceiver::class.java.name }

        assertEquals(BuildConfig.APP_UPDATE_INSTALLER_ENABLED, hasPermission)
        assertEquals(BuildConfig.APP_UPDATE_INSTALLER_ENABLED, receiver != null)
        assertFalse(receiver?.exported == true)
    }

    @Suppress("DEPRECATION")
    private fun packageInfo(packageId: String, code: Int, version: String, signingKey: String) =
        PackageInfo().apply {
            packageName = packageId
            versionCode = code
            versionName = version
            signatures = arrayOf(Signature(signingKey))
        }

    private fun metadata(prerelease: Boolean = false, digest: String = "sha256:$SHA256"): String =
        """
        {
          "tag_name": "v1.2.10",
          "published_at": "2026-11-11T04:54:00Z",
          "body": "### Fixed",
          "draft": false,
          "prerelease": $prerelease,
          "assets": [
            {"name": "DynamicLyrics-v1.2.10-debug.apk", "state": "uploaded", "size": 1, "digest": "sha256:$SHA256"},
            {"name": "DynamicLyrics-v1.2.10-arm64-v8a.apk", "state": "uploaded", "size": 3, "digest": "$digest"}
          ]
        }
        """.trimIndent()

    private companion object {
        const val SHA256 = "ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad"
    }
}
