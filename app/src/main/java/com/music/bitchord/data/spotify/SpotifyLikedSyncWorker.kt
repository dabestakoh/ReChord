package com.music.bitchord.data.spotify

import android.content.Context
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.music.bitchord.data.settings.AppSettings
import java.util.concurrent.TimeUnit

/**
 * Periodic background worker that mirrors Spotify Liked Songs into the user's
 * linked ReChord playlist using the same WorkManager pattern as `PlaylistSync`.
 */
class SpotifyLikedSyncWorker(
    appContext: Context,
    params: WorkerParameters,
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        if (!AppSettings.spotifyLikedSyncAutoEnabled.value) return Result.success()
        if (AppSettings.spotifySpdcToken.value.isBlank()) return Result.success()

        return when (val outcome = SpotifyLikedSyncCoordinator.syncNow(applicationContext)) {
            is SpotifyLikedSyncCoordinator.SyncOutcome.Success -> Result.success()
            // Avoid battery-draining retry loops when Spotify session expired.
            is SpotifyLikedSyncCoordinator.SyncOutcome.AuthExpired -> Result.success()
            is SpotifyLikedSyncCoordinator.SyncOutcome.SkippedSignedOut -> Result.success()
            is SpotifyLikedSyncCoordinator.SyncOutcome.Cancelled -> Result.success()
            is SpotifyLikedSyncCoordinator.SyncOutcome.Failed ->
                if (outcome.transient && runAttemptCount < MAX_RETRIES) Result.retry() else Result.success()
        }
    }

    companion object {
        private const val UNIQUE_WORK = "rechord_spotify_liked_mirror_sync"
        private const val PERIOD_HOURS = 6L
        private const val FLEX_HOURS = 1L
        private const val MAX_RETRIES = 3

        fun schedule(context: Context, enabled: Boolean, wifiOnly: Boolean) {
            val workManager = WorkManager.getInstance(context.applicationContext)
            if (!enabled) {
                workManager.cancelUniqueWork(UNIQUE_WORK)
                return
            }
            val request = PeriodicWorkRequestBuilder<SpotifyLikedSyncWorker>(
                PERIOD_HOURS,
                TimeUnit.HOURS,
                FLEX_HOURS,
                TimeUnit.HOURS,
            ).setConstraints(workConstraints(wifiOnly)).build()
            workManager.enqueueUniquePeriodicWork(
                UNIQUE_WORK,
                ExistingPeriodicWorkPolicy.UPDATE,
                request,
            )
        }

        fun cancel(context: Context) {
            WorkManager.getInstance(context.applicationContext).cancelUniqueWork(UNIQUE_WORK)
        }

        internal fun workConstraints(wifiOnly: Boolean): Constraints = Constraints.Builder()
            .setRequiredNetworkType(if (wifiOnly) NetworkType.UNMETERED else NetworkType.CONNECTED)
            .setRequiresBatteryNotLow(true)
            .build()
    }
}
