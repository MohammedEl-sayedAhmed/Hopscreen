package io.github.mohammedelsayedahmed.hopscreen.update

import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.app.job.JobService
import android.content.ComponentName
import android.content.Context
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

    private fun scheduler(context: Context) = context.getSystemService(JobScheduler::class.java)

    private fun info(context: Context): JobInfo =
        JobInfo.Builder(JOB_ID, ComponentName(context, UpdateJobService::class.java))
            .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY)
            .setPeriodic(PERIOD_MS)
            .setPersisted(true)
            .build()

    /** Makes the job match the setting: scheduled when "Check for updates automatically" is on, cancelled when off. Safe to call again. */
    fun sync(context: Context) {
        val app = context.applicationContext
        val jobs = scheduler(app)
        val pending = jobs.getPendingJob(JOB_ID)
        val wanted = info(app)
        val current = pending != null && pending.intervalMillis == wanted.intervalMillis && pending.isPersisted == wanted.isPersisted &&
            pending.networkType == wanted.networkType
        val action = jobAction(AppSettings.updateAutoCheck(app), pending != null, current)
        when (action) {
            JobAction.SCHEDULE -> jobs.schedule(wanted).also { DiagnosticLogger(app, "update-job").log("daily update job scheduled (result=$it)") }
            JobAction.CANCEL -> jobs.cancel(JOB_ID).also { DiagnosticLogger(app, "update-job").log("daily update job cancelled") }
            JobAction.KEEP, JobAction.NOTHING -> Unit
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
