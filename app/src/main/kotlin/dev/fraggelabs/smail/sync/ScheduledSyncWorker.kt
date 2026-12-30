package dev.fraggelabs.smail.sync

import android.content.Context
import androidx.hilt.work.HiltWorker
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject
import dev.fraggelabs.smail.domain.model.SyncOutcome

/**
 * WorkManager worker executing scheduled periodic sync or manual pull-to-refresh.
 * Never promotes to a foreground service.
 */
@HiltWorker
class ScheduledSyncWorker @AssistedInject constructor(
    @Assisted appContext: Context,
    @Assisted params: WorkerParameters,
    private val syncCoordinator: SyncCoordinator,
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        val isScheduled = inputData.getBoolean(KEY_IS_SCHEDULED, true)
        val accountId = inputData.getString(KEY_ACCOUNT_ID)

        return when (syncCoordinator.syncAccounts(targetAccountId = accountId, isScheduledSync = isScheduled)) {
            is SyncOutcome.Success -> Result.success()
            is SyncOutcome.VaultRecoveryRequired -> Result.failure()
            is SyncOutcome.TransientFailure -> {
                if (runAttemptCount < MAX_RETRIES) Result.retry() else Result.failure()
            }
        }
    }

    companion object {
        const val KEY_IS_SCHEDULED = "is_scheduled"
        const val KEY_ACCOUNT_ID = "account_id"
        private const val MAX_RETRIES = 3
    }
}
