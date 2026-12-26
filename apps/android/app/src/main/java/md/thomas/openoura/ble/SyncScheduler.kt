package md.thomas.openoura.ble

import android.content.Context
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.OutOfQuotaPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkInfo
import androidx.work.WorkManager
import androidx.work.workDataOf
import kotlinx.coroutines.flow.Flow
import md.thomas.openoura.store.Prefs
import java.util.concurrent.TimeUnit

/**
 * Enqueues [RingSyncWorker] and exposes its state for the UI. Every sync path funnels
 * through here so there is a single WorkManager work item per kind.
 *
 * "Only if a background sync isn't already running" is enforced twice over: [ExistingWorkPolicy.KEEP]
 * stops a second one-shot stacking while one is enqueued/running, and the process-wide lock
 * in [SyncEngine.run] stops a one-shot overlapping the periodic run (it returns immediately
 * instead of contending for the ring's single BLE link).
 */
object SyncScheduler {
    private const val PERIODIC_NAME = "ring-sync-periodic"
    private const val ONESHOT_NAME = "ring-sync-now"
    private const val TAG = "ring-sync"

    /** Android WorkManager's minimum allowed periodic interval is 15 minutes. */
    const val DEFAULT_PERIOD_MINUTES = 15L
    val INTERVAL_OPTIONS_MINUTES = listOf(15L, 30L, 60L, 360L)

    fun savedIntervalMinutes(context: Context): Long {
        val stored = Prefs.of(context).getLong(Prefs.SYNC_INTERVAL_MINUTES, DEFAULT_PERIOD_MINUTES)
        return stored.coerceAtLeast(DEFAULT_PERIOD_MINUTES)
    }

    /**
     * Register the recurring background sync (default 15 minutes — Android's minimum).
     * When upgrading from a previous install without [Prefs.SYNC_INTERVAL_MINUTES] saved
     * or when [replaceExisting] is true, updates the existing periodic work schedule.
     */
    fun schedulePeriodic(
        context: Context,
        intervalMinutes: Long = savedIntervalMinutes(context),
        replaceExisting: Boolean = false,
    ) {
        val prefs = Prefs.of(context)
        val hasSaved = prefs.contains(Prefs.SYNC_INTERVAL_MINUTES)
        val minutes = intervalMinutes.coerceAtLeast(DEFAULT_PERIOD_MINUTES)
        val shouldUpdate = replaceExisting || !hasSaved
        if (shouldUpdate) {
            prefs.edit().putLong(Prefs.SYNC_INTERVAL_MINUTES, minutes).apply()
        }
        val request = PeriodicWorkRequestBuilder<RingSyncWorker>(minutes, TimeUnit.MINUTES)
            .setInputData(workDataOf(RingSyncWorker.KEY_SOURCE to RingSyncWorker.SOURCE_SCHEDULED))
            .addTag(TAG)
            .build()
        val policy = if (shouldUpdate) {
            ExistingPeriodicWorkPolicy.UPDATE
        } else {
            ExistingPeriodicWorkPolicy.KEEP
        }
        WorkManager.getInstance(context)
            .enqueueUniquePeriodicWork(PERIODIC_NAME, policy, request)
    }

    /**
     * Run a sync now. `source` is [RingSyncWorker.SOURCE_AUTOMATIC] (app start — honours the
     * cooldown/resume decision) or [RingSyncWorker.SOURCE_MANUAL] (the Sync button).
     * Expedited so it starts promptly, falling back to a normal job if the app is out of
     * expedited quota.
     */
    fun syncNow(context: Context, source: String) {
        val request = OneTimeWorkRequestBuilder<RingSyncWorker>()
            .setInputData(workDataOf(RingSyncWorker.KEY_SOURCE to source))
            .setExpedited(OutOfQuotaPolicy.RUN_AS_NON_EXPEDITED_WORK_REQUEST)
            .addTag(TAG)
            .build()
        WorkManager.getInstance(context)
            .enqueueUniqueWork(ONESHOT_NAME, ExistingWorkPolicy.KEEP, request)
    }

    /** All sync work items (periodic + one-shot), for the UI to derive busy/status from. */
    fun observe(context: Context): Flow<List<WorkInfo>> =
        WorkManager.getInstance(context).getWorkInfosByTagFlow(TAG)
}
