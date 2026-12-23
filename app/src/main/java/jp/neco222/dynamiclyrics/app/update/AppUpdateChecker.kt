package jp.neco222.dynamiclyrics.app.update

import android.content.Context
import androidx.annotation.MainThread
import androidx.core.content.edit
import jp.neco222.dynamiclyrics.BuildConfig
import jp.neco222.dynamiclyrics.ui.model.AppUpdateCheckStatus
import java.io.IOException
import java.time.LocalDate
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

internal class AppUpdateChecker(
    context: Context,
    versionName: String = BuildConfig.VERSION_NAME,
    private val today: () -> LocalDate = { LocalDate.now() },
    private val latestRelease: suspend (AppUpdateVersion) -> AppUpdateRelease? = GitHubAppUpdateSource::latestRelease
) {
    private val installedVersion = AppUpdateVersion.parse(versionName)
    private val app = context.applicationContext
    private val preferences by lazy { app.getSharedPreferences("app_update_check", Context.MODE_PRIVATE) }
    private val mutableAvailableUpdate = MutableStateFlow<AppUpdateRelease?>(null)
    val availableUpdate = mutableAvailableUpdate.asStateFlow()
    private val mutableCheckStatus = MutableStateFlow(AppUpdateCheckStatus.Unchecked)
    val checkStatus = mutableCheckStatus.asStateFlow()

    suspend fun checkNow(): Result<AppUpdateRelease?> = withContext(Dispatchers.IO) {
        checkLock.withLock {
            publishCachedRelease()
            refresh()
        }
    }

    internal suspend fun checkIfDue(): Unit = withContext(Dispatchers.IO) {
        checkLock.withLock {
            publishCachedRelease()
            val day = today().toEpochDay()
            if (preferences.getLong(LAST_AUTOMATIC_DAY, Long.MIN_VALUE) == day) return@withLock
            currentCoroutineContext().ensureActive()
            // Reserve the local day before networking, even if the process exits mid-request.
            preferences.edit(commit = true) {
                putLong(LAST_AUTOMATIC_DAY, day)
                putBoolean(CHECK_FAILED, true)
                remove(PENDING_NOTICE)
            }
            refresh(automatic = true)
        }
    }

    // The check can finish while the activity is stopped or being recreated.
    @MainThread
    fun takeAutomaticNotice(): String? {
        val version = availableUpdate.value?.versionName ?: return null
        if (preferences.getLong(LAST_AUTOMATIC_DAY, Long.MIN_VALUE) != today().toEpochDay() ||
            preferences.getString(PENDING_NOTICE, null) != version
        ) return null
        preferences.edit { remove(PENDING_NOTICE) }
        return version
    }

    private fun publishCachedRelease() {
        val current = installedVersion ?: return
        val version = preferences.getString(VERSION, null)?.let(AppUpdateVersion::parse)
        mutableAvailableUpdate.value = version?.takeIf { it > current }?.let {
            AppUpdateRelease.create(
                it,
                preferences.getLong(SIZE, 0),
                preferences.getString(SHA256, null).orEmpty(),
                preferences.getString(PUBLISHED_ON, null)?.let { publishedOn ->
                    runCatching { LocalDate.parse(publishedOn) }.getOrNull()
                },
                preferences.getString(NOTES, null).orEmpty()
            )
        }
        if (mutableCheckStatus.value == AppUpdateCheckStatus.Unchecked && preferences.contains(CHECK_FAILED)) {
            mutableCheckStatus.value = if (preferences.getBoolean(CHECK_FAILED, false)) AppUpdateCheckStatus.Failed
                else AppUpdateCheckStatus.Complete
        }
    }

    private suspend fun refresh(automatic: Boolean = false): Result<AppUpdateRelease?> {
        val previous = mutableCheckStatus.value
        mutableCheckStatus.value = AppUpdateCheckStatus.Checking
        try {
            return fetchAndCache(automatic)
        } finally {
            if (mutableCheckStatus.value == AppUpdateCheckStatus.Checking) mutableCheckStatus.value = previous
        }
    }

    private suspend fun fetchAndCache(automatic: Boolean): Result<AppUpdateRelease?> {
        val result = try {
            val current = installedVersion ?: throw IOException("Unsupported installed version name")
            Result.success(latestRelease(current)?.takeIf { it.version > current })
        } catch (failure: IOException) {
            Result.failure(failure)
        }
        currentCoroutineContext().ensureActive()

        preferences.edit {
            putBoolean(CHECK_FAILED, result.isFailure)
            if (result.isSuccess) {
                val release = result.getOrThrow()
                if (release == null) {
                    remove(VERSION)
                    remove(SIZE)
                    remove(SHA256)
                    remove(PUBLISHED_ON)
                    remove(NOTES)
                } else {
                    if (automatic) putString(PENDING_NOTICE, release.versionName)
                    putString(VERSION, release.version.toString())
                    putLong(SIZE, release.sizeBytes)
                    putString(SHA256, release.sha256)
                    putString(PUBLISHED_ON, release.publishedOn?.toString())
                    putString(NOTES, release.notes)
                }
            }
        }
        if (result.isSuccess) mutableAvailableUpdate.value = result.getOrThrow()
        mutableCheckStatus.value = if (result.isSuccess) AppUpdateCheckStatus.Complete else AppUpdateCheckStatus.Failed
        return result
    }

    private companion object {
        val checkLock = Mutex()
        const val LAST_AUTOMATIC_DAY = "last_automatic_day"
        const val PENDING_NOTICE = "pending_notice"
        const val VERSION = "version"
        const val SIZE = "size"
        const val SHA256 = "sha256"
        const val PUBLISHED_ON = "published_on"
        const val NOTES = "notes"
        const val CHECK_FAILED = "check_failed"
    }
}
