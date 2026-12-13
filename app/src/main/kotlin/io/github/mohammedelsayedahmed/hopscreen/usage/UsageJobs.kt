package io.github.mohammedelsayedahmed.hopscreen.usage

import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.app.job.JobService
import android.content.ComponentName
import android.content.Context
import java.util.concurrent.TimeUnit

/** Schedules and cancels the job that sends the queue. [Usage] calls it on its `usage` thread. */
internal interface UsageJobControl {
    /** Schedules the job, unless it is already scheduled: a job that waits for its retry keeps its backoff. */
    fun schedule()

    fun cancel()
}

/**
 * Job 3602 sends the queue (AgDR-0019). It is one-shot and needs a network that is not roaming. A run that must wait
 * (a car session, no answer, 408, 429, 5xx) asks for a retry, with a backoff of 1 hour that doubles each time.
 *
 * The job is not persisted: a persisted job needs `RECEIVE_BOOT_COMPLETED`, which the `play` manifest must not hold.
 * After a restart, the next tick schedules it again. Both flavors have it.
 */
internal class UsageJobs(context: Context) : UsageJobControl {

    private val app = context.applicationContext
    private val scheduler = app.getSystemService(JobScheduler::class.java)

    override fun schedule() {
        if (scheduler.getPendingJob(JOB_ID) != null) return
        scheduler.schedule(
            JobInfo.Builder(JOB_ID, ComponentName(app, UsageJobService::class.java))
                .setRequiredNetworkType(JobInfo.NETWORK_TYPE_NOT_ROAMING)
                .setBackoffCriteria(BACKOFF_MS, JobInfo.BACKOFF_POLICY_EXPONENTIAL)
                .setPersisted(false)
                .build(),
        )
    }

    override fun cancel() = scheduler.cancel(JOB_ID)

    companion object {
        const val JOB_ID = 3602
        val BACKOFF_MS = TimeUnit.HOURS.toMillis(1)
    }
}

/** Runs job 3602. The work runs on the `usage` thread, so the job never touches the screen or a link thread. */
class UsageJobService : JobService() {

    /** Set when the system stops the job. The `usage` thread reads it before each request. */
    @Volatile
    private var stopped = false

    override fun onStartJob(params: JobParameters): Boolean {
        stopped = false
        Usage.init(applicationContext)
        Usage.runJob(stopped = { stopped }) { again -> jobFinished(params, again) }
        return true
    }

    /**
     * The system stopped the job, for example because the phone is now roaming or the network went. A request in
     * flight still ends; no further request starts, and the retry sends the rest.
     */
    override fun onStopJob(params: JobParameters): Boolean {
        stopped = true
        return true
    }
}
