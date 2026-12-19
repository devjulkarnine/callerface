package app.callerface.work

import android.content.Context
import androidx.hilt.work.HiltWorker
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import app.callerface.data.prefs.SettingsStore
import app.callerface.data.repo.ContactRepository
import app.callerface.data.repo.LookupRepository
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject
import java.util.concurrent.TimeUnit

/**
 * Periodic maintenance.
 *
 * Prunes the lookup cache and mirrors the system contacts so the screening service
 * can tell contacts from strangers without a slow provider query on every call.
 */
@HiltWorker
class SyncWorker @AssistedInject constructor(
    @Assisted appContext: Context,
    @Assisted params: WorkerParameters,
    private val lookupRepository: LookupRepository,
    private val contactRepository: ContactRepository,
    private val settingsStore: SettingsStore,
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result = try {
        val settings = settingsStore.snapshot()
        lookupRepository.pruneCache()
        contactRepository.syncFromSystem(settings.region)
        Result.success()
    } catch (e: Exception) {
        // A failed maintenance run is not a reason to stop the schedule.
        Result.retry()
    }

    companion object {
        private const val WORK_NAME = "callerface.sync"

        /** Schedules the worker, replacing any existing schedule. */
        fun schedule(context: Context) {
            val request = PeriodicWorkRequestBuilder<SyncWorker>(6, TimeUnit.HOURS)
                .setConstraints(
                    Constraints.Builder()
                        .setRequiredNetworkType(NetworkType.CONNECTED)
                        .build(),
                )
                .build()

            WorkManager.getInstance(context).enqueueUniquePeriodicWork(
                WORK_NAME,
                ExistingPeriodicWorkPolicy.KEEP,
                request,
            )
        }
    }
}
