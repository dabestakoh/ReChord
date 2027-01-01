package com.music.bitchord.data.sources.qobuz

import android.content.Context
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.music.bitchord.auth.QobuzAuth
import java.util.concurrent.TimeUnit

/**
 * Conservative opt-in background worker for mirroring Qobuz Favorite Tracks.
 *
 * - OFF by default ([QobuzLibraryPrefs.autoSyncEnabled]).
 * - Runs at most once every 12 hours with battery-not-low + optional Wi-Fi-only constraints.
 * - Backs off cleanly on [QobuzFavoritesSyncCoordinator.SyncOutcome.RateLimited].
 */
class QobuzFavoritesSyncWorker(
    appContext: Context,
    params: WorkerParameters,
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        QobuzLibraryPrefs.ensureHydrated(applicationContext)
        if (!QobuzLibraryPrefs.autoSyncEnabled.value) return Result.success()
        if (!QobuzAuth.isSignedIn || QobuzAuth.userAuthToken.isNullOrBlank()) return Result.success()
        if (QobuzClient.shared.isInCooldown()) return Result.retry()

        return when (val outcome = QobuzFavoritesSyncCoordinator.syncNow(applicationContext)) {
            is QobuzFavoritesSyncCoordinator.SyncOutcome.Success,
            is QobuzFavoritesSyncCoordinator.SyncOutcome.AuthExpired,
            QobuzFavoritesSyncCoordinator.SyncOutcome.SkippedSignedOut,
            -> Result.success()
            is QobuzFavoritesSyncCoordinator.SyncOutcome.RateLimited -> Result.retry()
            is QobuzFavoritesSyncCoordinator.SyncOutcome.Failed ->
                if (outcome.transient) Result.retry() else Result.failure()
        }
    }

    companion object {
        private const val UNIQUE_WORK_NAME = "qobuz_favorites_periodic_sync"
        private const val REPEAT_INTERVAL_HOURS = 12L

        fun syncSchedule(context: Context) {
            QobuzLibraryPrefs.ensureHydrated(context)
            val appContext = context.applicationContext
            val wm = runCatching { WorkManager.getInstance(appContext) }.getOrNull() ?: return
            if (!QobuzLibraryPrefs.autoSyncEnabled.value || !QobuzAuth.isSignedIn) {
                wm.cancelUniqueWork(UNIQUE_WORK_NAME)
                return
            }
            val networkType = if (QobuzLibraryPrefs.wifiOnly.value) {
                NetworkType.UNMETERED
            } else {
                NetworkType.CONNECTED
            }
            val constraints = Constraints.Builder()
                .setRequiredNetworkType(networkType)
                .setRequiresBatteryNotLow(true)
                .build()
            val request = PeriodicWorkRequestBuilder<QobuzFavoritesSyncWorker>(
                REPEAT_INTERVAL_HOURS,
                TimeUnit.HOURS,
            )
                .setConstraints(constraints)
                .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30, TimeUnit.MINUTES)
                .build()
            wm.enqueueUniquePeriodicWork(
                UNIQUE_WORK_NAME,
                ExistingPeriodicWorkPolicy.UPDATE,
                request,
            )
        }

        fun cancel(context: Context) {
            runCatching { WorkManager.getInstance(context.applicationContext).cancelUniqueWork(UNIQUE_WORK_NAME) }
        }
    }
}
