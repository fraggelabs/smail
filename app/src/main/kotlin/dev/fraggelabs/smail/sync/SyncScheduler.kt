package dev.fraggelabs.smail.sync

import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.Data
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import dev.fraggelabs.smail.domain.model.SyncInterval
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton

interface SyncScheduleController {
    fun applyPeriodicSchedule(interval: SyncInterval, wifiOnly: Boolean)
    fun cancelPeriodicSchedule()
    fun enqueueImmediateSync(accountId: String? = null)
    fun enqueueOutboxFlush()
}

/**
 * Strictly schedule-based background sync coordinator built exclusively on WorkManager.
 *
 * Guarantees zero push services, zero IMAP IDLE, and zero persistent foreground services.
 */
@Singleton
class SyncScheduler @Inject constructor(
    private val workManager: WorkManager,
) : SyncScheduleController {

    override fun applyPeriodicSchedule(interval: SyncInterval, wifiOnly: Boolean) {
        val minutes = interval.minutes
        if (minutes == null) {
            cancelPeriodicSchedule()
            return
        }

        val constraints = Constraints.Builder()
            .setRequiredNetworkType(if (wifiOnly) NetworkType.UNMETERED else NetworkType.CONNECTED)
            .build()

        val request = PeriodicWorkRequestBuilder<ScheduledSyncWorker>(minutes, TimeUnit.MINUTES)
            .setConstraints(constraints)
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, BACKOFF_MINUTES, TimeUnit.MINUTES)
            .setInputData(
                Data.Builder()
                    .putBoolean(ScheduledSyncWorker.KEY_IS_SCHEDULED, true)
                    .build(),
            )
            .build()

        workManager.enqueueUniquePeriodicWork(
            UNIQUE_PERIODIC_SYNC_WORK,
            ExistingPeriodicWorkPolicy.UPDATE,
            request,
        )
    }

    override fun cancelPeriodicSchedule() {
        workManager.cancelUniqueWork(UNIQUE_PERIODIC_SYNC_WORK)
    }

    override fun enqueueImmediateSync(accountId: String?) {
        val constraints = Constraints.Builder()
            .setRequiredNetworkType(NetworkType.CONNECTED)
            .build()

        val input = Data.Builder()
            .putBoolean(ScheduledSyncWorker.KEY_IS_SCHEDULED, false)
            .apply { if (accountId != null) putString(ScheduledSyncWorker.KEY_ACCOUNT_ID, accountId) }
            .build()

        val request = OneTimeWorkRequestBuilder<ScheduledSyncWorker>()
            .setConstraints(constraints)
            .setInputData(input)
            .build()

        workManager.enqueueUniqueWork(
            UNIQUE_IMMEDIATE_SYNC_WORK,
            ExistingWorkPolicy.KEEP,
            request,
        )
    }

    override fun enqueueOutboxFlush() {
        val constraints = Constraints.Builder()
            .setRequiredNetworkType(NetworkType.CONNECTED)
            .build()

        val request = OneTimeWorkRequestBuilder<OutboxFlushWorker>()
            .setConstraints(constraints)
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, OUTBOX_BACKOFF_SECONDS, TimeUnit.SECONDS)
            .build()

        workManager.enqueueUniqueWork(
            UNIQUE_OUTBOX_FLUSH_WORK,
            ExistingWorkPolicy.APPEND_OR_REPLACE,
            request,
        )
    }

    companion object {
        const val UNIQUE_PERIODIC_SYNC_WORK = "smail_periodic_sync"
        const val UNIQUE_IMMEDIATE_SYNC_WORK = "smail_immediate_sync"
        const val UNIQUE_OUTBOX_FLUSH_WORK = "smail_outbox_flush"
        private const val BACKOFF_MINUTES = 5L
        private const val OUTBOX_BACKOFF_SECONDS = 30L
    }
}
