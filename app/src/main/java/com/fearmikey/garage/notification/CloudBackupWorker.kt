package com.fearmikey.garage.notification

import android.content.Context
import androidx.hilt.work.HiltWorker
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import com.fearmikey.garage.data.repository.BackupResult
import com.fearmikey.garage.data.repository.WebDavBackupRepository
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject

/**
 * Runs the daily WebDAV backup upload (see [CloudBackupScheduler]). Transient
 * failures (network/server issues) are retried; ones a retry can't fix (sync not
 * configured, credentials rejected) fail this run and wait for the next period,
 * instead of re-exporting the whole backup on every backoff. A local server blocked by Android
 * 17's local network permission fails the run too and posts a [LocalNetworkNotifier] notice. Runs are skipped while Garage
 * Server sync is on for the same server (WebDavSyncOverlap).
 */
@HiltWorker
class CloudBackupWorker @AssistedInject constructor(
    @Assisted appContext: Context,
    @Assisted workerParams: WorkerParameters,
    private val webDavBackupRepository: WebDavBackupRepository,
    private val localNetworkNotifier: LocalNetworkNotifier,
) : CoroutineWorker(appContext, workerParams) {

    override suspend fun doWork(): Result {
        // Garage Server sync already has the data on that server: skip quietly, keep the schedule,
        // so backups resume by themselves when sync is turned off.
        if (webDavBackupRepository.pausedForGarageSync()) return Result.success()
        return when (val result = webDavBackupRepository.syncNow()) {
            BackupResult.Success -> {
                localNetworkNotifier.clear(LocalNetworkNotifier.Feature.WEBDAV)
                Result.success()
            }
            is BackupResult.Failure -> {
                // Android 17 blocked the local server (no local network permission): a background
                // run can't ask, so notify once.
                result.localNetworkHost?.let { localNetworkNotifier.notifyBlocked(LocalNetworkNotifier.Feature.WEBDAV, it) }
                if (result.retryable) Result.retry() else Result.failure()
            }
        }
    }

    companion object {
        const val UNIQUE_WORK_NAME = "cloud-backup-sync"
    }
}
