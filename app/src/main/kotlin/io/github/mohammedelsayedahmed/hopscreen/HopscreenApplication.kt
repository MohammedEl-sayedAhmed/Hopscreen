package io.github.mohammedelsayedahmed.hopscreen

import android.app.Application
import android.os.Process
import android.util.Log
import io.github.mohammedelsayedahmed.hopscreen.diagnostics.ActivityLog
import io.github.mohammedelsayedahmed.hopscreen.diagnostics.ConnectionLog
import io.github.mohammedelsayedahmed.hopscreen.diagnostics.DiagnosticLogger
import io.github.mohammedelsayedahmed.hopscreen.diagnostics.SettingsLog
import io.github.mohammedelsayedahmed.hopscreen.diagnostics.SystemEventsLog
import java.io.BufferedReader
import java.io.InputStreamReader

/**
 * Starts a persistent, in-app logger the moment the process starts, so
 * diagnostic data stops depending on a live adb/wireless-debugging
 * connection staying up (that connection has repeatedly died mid-test this
 * session -- see claude/roadmap.md). Captures this process's own logcat
 * output, crashes included, to a rotating on-device file via
 * [DiagnosticLogger]. For now this overlaps with the USB sniffer's own
 * logging (both land in the same logs/ directory) rather than being fully
 * separate -- that's deliberate for now, not a final design.
 */
class HopscreenApplication : Application() {

    private val logger by lazy { DiagnosticLogger(this, "app") }

    override fun onCreate() {
        super.onCreate()
        installCrashLogger()
        writeSessionHeader()
        ActivityLog.init(this)
        trackActivities()
        SystemEventsLog.start(this)
        ConnectionLog.start(this)
        startSelfLogcatCapture()
        // The listener starts first, so the one-time moves below are logged as changes too.
        SettingsLog.start(this)
        ActivityLog.withSettingSource("one-time move") { io.github.mohammedelsayedahmed.hopscreen.settings.AppSettings.applyFastVideoDefaults(this) }
        // Carry a previous crash's full trace into THIS launch's own log
        // file (a new file per launch -- see DiagnosticLogger.currentFile())
        // rather than leaving it stuck in whatever old file was open when it
        // happened. Doesn't clear the marker -- MainActivity's
        // consumeLastCrash() still does that for the one-time Toast.
        io.github.mohammedelsayedahmed.hopscreen.diagnostics.CrashMarker.peekLastCrashTrace(this)?.let { trace ->
            logger.error("Previous run crashed -- carried forward from the crash marker:\n$trace")
        }
    }

    /**
     * The first lines of every session: the exact build (so a log never leaves open whether an
     * install took), the phone, Android and Android Auto, and why Android ended the last runs.
     */
    private fun writeSessionHeader() {
        logger.log("Hopscreen session start s=${DiagnosticLogger.sessionId} build=${io.github.mohammedelsayedahmed.hopscreen.BuildConfig.GIT_SHA} " +
            "version=${io.github.mohammedelsayedahmed.hopscreen.BuildConfig.VERSION_NAME} (${io.github.mohammedelsayedahmed.hopscreen.BuildConfig.VERSION_CODE}) " +
            "debug=${io.github.mohammedelsayedahmed.hopscreen.BuildConfig.DEBUG} package=$packageName")
        val androidAuto = runCatching {
            packageManager.getPackageInfo("com.google.android.projection.gearhead", 0).let { "${it.versionName} (${it.longVersionCode})" }
        }.getOrDefault("not installed")
        val system = DiagnosticLogger(this, "system")
        system.log("phone=${android.os.Build.MANUFACTURER} ${android.os.Build.MODEL} android=${android.os.Build.VERSION.RELEASE} " +
            "sdk=${android.os.Build.VERSION.SDK_INT} androidAuto=$androidAuto locale=${java.util.Locale.getDefault().toLanguageTag()} " +
            "timezone=${java.util.TimeZone.getDefault().id}")
        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.R) {
            runCatching {
                val am = getSystemService(android.app.ActivityManager::class.java)
                am.getHistoricalProcessExitReasons(packageName, 0, 3).forEach { e ->
                    system.log("earlier run ended: reason=${exitReason(e.reason)} status=${e.status} importance=${e.importance} " +
                        "at=${java.text.SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss", java.util.Locale.US).format(java.util.Date(e.timestamp))} " +
                        "description=${e.description}")
                }
            }
        }
    }

    /** The name of an [android.app.ApplicationExitInfo] reason, so the log needs no lookup table. */
    private fun exitReason(code: Int): String = listOf(
        "unknown", "exit_self", "signaled", "low_memory", "crash", "crash_native", "anr", "initialization_failure",
        "permission_change", "excessive_resource_usage", "user_requested", "user_stopped", "dependency_died", "other",
        "freezer", "package_state_change", "package_updated",
    ).getOrElse(code) { "code$code" }

    /** Logs every activity that opens and closes, and when the whole app goes to the background. */
    private fun trackActivities() {
        registerActivityLifecycleCallbacks(object : ActivityLifecycleCallbacks {
            private var started = 0
            override fun onActivityCreated(a: android.app.Activity, saved: android.os.Bundle?) {
                ActivityLog.activityCreated(a.javaClass.simpleName, restored = saved != null)
            }
            override fun onActivityStarted(a: android.app.Activity) {
                if (started++ == 0) ActivityLog.appVisible(true)
            }
            override fun onActivityResumed(a: android.app.Activity) =
                ActivityLog.activityResumed(a.javaClass.simpleName, editsSettings = a is io.github.mohammedelsayedahmed.hopscreen.settings.SettingsActivity)
            override fun onActivityPaused(a: android.app.Activity) =
                ActivityLog.activityPaused(a.javaClass.simpleName, editsSettings = a is io.github.mohammedelsayedahmed.hopscreen.settings.SettingsActivity)
            override fun onActivityStopped(a: android.app.Activity) {
                if (--started == 0) ActivityLog.appVisible(false)
            }
            override fun onActivitySaveInstanceState(a: android.app.Activity, out: android.os.Bundle) {}
            override fun onActivityDestroyed(a: android.app.Activity) {}
        })
    }

    /**
     * Beyond logging the crash (which was already happening), this now also
     * leaves a one-shot marker so the *next* launch can tell the user it
     * crashed last time instead of that only being visible by digging
     * through an exported log (see [io.github.mohammedelsayedahmed.hopscreen.diagnostics.CrashMarker]).
     * Purely local -- no network upload, there's no backend to send it to.
     */
    private fun installCrashLogger() {
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, throwable ->
            runCatching {
                logger.error("FATAL on ${thread.name}: ${Log.getStackTraceString(throwable)}")
            }
            runCatching { io.github.mohammedelsayedahmed.hopscreen.diagnostics.CrashMarker.recordCrash(this, thread.name, throwable) }
            // Owner asked for this directly: a crash log saved automatically,
            // not something to go dig out of Developer tools after the fact.
            // Runs synchronously here, before the default handler terminates
            // the process -- a single small file copy comfortably finishes
            // in that window.
            runCatching {
                if (io.github.mohammedelsayedahmed.hopscreen.settings.AppSettings.autoSaveCrashLog(this)) {
                    logger.saveToDownloads(logger.latestLogFile())
                }
            }
            previous?.uncaughtException(thread, throwable)
        }
    }

    /**
     * Apps can read their own process's logcat output without any special
     * permission -- logd scopes what a non-system UID sees to itself. The
     * explicit --pid makes that intent clear rather than relying on it.
     */
    private fun startSelfLogcatCapture() {
        Thread({
            try {
                val pid = Process.myPid().toString()
                val process = ProcessBuilder("logcat", "-v", "threadtime", "--pid", pid)
                    .redirectErrorStream(true)
                    .start()
                BufferedReader(InputStreamReader(process.inputStream)).use { reader ->
                    while (true) {
                        val line = reader.readLine() ?: break
                        logger.log(line)
                    }
                }
            } catch (e: Exception) {
                Log.w(TAG, "Self-logcat capture failed to start", e)
            }
        }, "SelfLogcatCapture").apply { isDaemon = true }.start()
    }

    companion object {
        private const val TAG = "HopscreenApplication"
    }
}
