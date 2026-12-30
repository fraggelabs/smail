package dev.fraggelabs.smail.sync

import android.content.Context
import androidx.hilt.work.HiltWorker
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject
import dev.fraggelabs.smail.domain.model.SyncOutcome

/**
 * Replays queued offline mutations (read/unread, move, delete, draft append, two-phase send)
 * whenever network connectivity is available.
 */
@HiltWorker
class OutboxFlushWorker @AssistedInject constructor(
    @Assisted appContext: Context,
    @Assisted params: WorkerParameters,
    private val syncCoordinator: SyncCoordinator,
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result = when (syncCoordinator.flushAllPendingActions()) {
        is SyncOutcome.Success -> Result.success()
        is SyncOutcome.VaultRecoveryRequired -> Result.failure()
        is SyncOutcome.TransientFailure -> {
            if (runAttemptCount < MAX_RETRIES) Result.retry() else Result.failure()
        }
    }

    companion object {
        private const val MAX_RETRIES = 4
    }
}
