package io.github.mohammedelsayedahmed.hopscreen.update

import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.app.job.JobService
import android.content.ComponentName
import android.content.Context
import android.os.PersistableBundle
import io.github.mohammedelsayedahmed.hopscreen.diagnostics.DiagnosticLogger
import io.github.mohammedelsayedahmed.hopscreen.settings.AppSettings
import io.github.mohammedelsayedahmed.hopscreen.settings.updateAutoCheck
import java.util.concurrent.TimeUnit

/**
 * The daily update check, as one periodic job of the platform JobScheduler (AgDR-0012). It needs a
 * network, runs about once a day, and is kept after a restart. It exists only in the GitHub flavor.
 */
internal object UpdateJobs {
    const val JOB_ID = 3601
    private val PERIOD_MS = TimeUnit.DAYS.toMillis(1)

    /** Written into the job as an extra. Raise it when the job's own settings (period, network, flags) change, so the next start schedules the new job once. */
    private const val SPEC_VERSION = 1
    private const val EXTRA_SPEC = "spec"

    private fun scheduler(context: Context) = context.getSystemService(JobScheduler::class.java)

    private fun service(context: Context) = ComponentName(context, UpdateJobService::class.java)

    private fun info(context: Context): JobInfo =
        JobInfo.Builder(JOB_ID, service(context))
            .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY)
            .setPeriodic(PERIOD_MS)
            .setPersisted(true)
            .setExtras(PersistableBundle().apply { putInt(EXTRA_SPEC, SPEC_VERSION) })
            .build()

    /**
     * Makes the job match the setting: scheduled when "Check for updates automatically" is on, cancelled when off. Safe to call again.
     * A job that exists with this spec version stays as it is, so it keeps its place in the day.
     * Returns true if it scheduled a new job. The platform usually runs a new periodic job within seconds (0.2 to 1.5 s seen), and that run is the check of this start.
     * It does not promise this. If the run waits, the next start or the job run makes the check.
     */
    fun sync(context: Context): Boolean {
        val app = context.applicationContext
        val jobs = scheduler(app)
        val pending = jobs.getPendingJob(JOB_ID)
        val wantedService = service(app).flattenToShortString()
        val mismatch = jobMismatch(
            hasPending = pending != null,
            service = pending?.service?.flattenToShortString(),
            wantedService = wantedService,
            specVersion = pending?.extras?.takeIf { it.containsKey(EXTRA_SPEC) }?.getInt(EXTRA_SPEC),
            wantedSpecVersion = SPEC_VERSION,
        )
        val autoCheck = AppSettings.updateAutoCheck(app)
        val log = DiagnosticLogger(app, "update-job")
        return when (jobAction(autoCheck, pending != null, mismatch == null)) {
            JobAction.SCHEDULE -> {
                val result = jobs.schedule(info(app))
                // What the system reports about the job it replaces, so a log shows why it was not kept.
                val before = pending?.let { " (replaced: interval=${it.intervalMillis} persisted=${it.isPersisted} network=${it.networkType})" } ?: ""
                log.log("daily update job scheduled (result=$result): $mismatch$before")
                result == JobScheduler.RESULT_SUCCESS
            }
            JobAction.CANCEL -> {
                jobs.cancel(JOB_ID)
                log.log("daily update job cancelled")
                false
            }
            JobAction.KEEP -> {
                log.log("daily update job kept (spec $SPEC_VERSION)")
                false
            }
            JobAction.NOTHING -> false
        }
    }
}

/** Runs the daily check. The platform starts it with the app in the background, so it never touches the screen. */
class UpdateJobService : JobService() {
    @Volatile
    private var worker: Thread? = null

    override fun onStartJob(params: JobParameters): Boolean {
        val app = applicationContext
        DiagnosticLogger(app, "update-job").log("daily update job started")
        worker = Thread({
            try {
                UpdateChecker.runBackgroundCheck(app)
            } catch (e: Throwable) {
                DiagnosticLogger(app, "update-job").log("daily update job failed: ${logReason(e)}")
            } finally {
                jobFinished(params, false)
            }
        }, "UpdateJob").also { it.start() }
        return true
    }

    /** The platform stopped the job (no network, or the system needs the resources). The next daily run tries again. */
    override fun onStopJob(params: JobParameters): Boolean {
        DiagnosticLogger(applicationContext, "update-job").log("daily update job stopped by the system (job ${params.jobId})")
        return false
    }
}
