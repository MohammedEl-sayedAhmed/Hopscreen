package io.github.mohammedelsayedahmed.hopscreen

import android.app.Application
import android.os.Process
import android.util.Log
import io.github.mohammedelsayedahmed.hopscreen.aa.LockedAssistantWatch
import io.github.mohammedelsayedahmed.hopscreen.diagnostics.ActivityLog
import io.github.mohammedelsayedahmed.hopscreen.diagnostics.ConnectionLog
import io.github.mohammedelsayedahmed.hopscreen.diagnostics.DiagnosticLogger
import io.github.mohammedelsayedahmed.hopscreen.diagnostics.PhoneAudioLog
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
        PhoneAudioLog.start(this)
        LockedAssistantWatch.start(this)
        startSelfLogcatCapture()
        // The listener starts first, so the one-time moves below are logged as changes too.
        SettingsLog.start(this)
        io.github.mohammedelsayedahmed.hopscreen.voice.VoiceButton.processStarted(this)
        ActivityLog.withSettingSource("one-time move") {
            io.github.mohammedelsayedahmed.hopscreen.settings.AppSettings.applyVideoDefaults(this)
            io.github.mohammedelsayedahmed.hopscreen.settings.AppSettings.dropRemovedSettings(this)
        }
        // The anonymous usage counts (AgDR-0019): off in a build without a key, and until the user has seen the
        // notice. It reads no file here; its first tick runs 20 seconds later on its own thread.
        io.github.mohammedelsayedahmed.hopscreen.usage.Usage.init(this)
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
        logger.log("Hopscreen session start s=${DiagnosticLogger.sessionId} " +
            "${io.github.mohammedelsayedahmed.hopscreen.diagnostics.BuildIdentity.current.line()} package=$packageName")
        val androidAuto = io.github.mohammedelsayedahmed.hopscreen.diagnostics.DeviceFacts.androidAuto(this)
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
                if (started++ == 0) {
                    inForeground = true
                    ActivityLog.appVisible(true)
                    // Counts one start for each process that showed a screen; the work runs on the usage thread.
                    // A press of the car's voice button shows none.
                    if (a !is io.github.mohammedelsayedahmed.hopscreen.voice.VoiceCommandActivity) {
                        io.github.mohammedelsayedahmed.hopscreen.usage.Usage.screenShown()
                    }
                }
            }
            override fun onActivityResumed(a: android.app.Activity) {
                inFront = true
                ActivityLog.activityResumed(a.javaClass.simpleName)
                screenShows()
            }
            override fun onActivityPaused(a: android.app.Activity) {
                inFront = false
                ActivityLog.activityPaused(a.javaClass.simpleName)
            }
            override fun onActivityStopped(a: android.app.Activity) {
                if (--started == 0) {
                    inForeground = false
                    ActivityLog.appVisible(false)
                }
            }
            override fun onActivitySaveInstanceState(a: android.app.Activity, out: android.os.Bundle) {}
            override fun onActivityDestroyed(a: android.app.Activity) {}
        })
    }

    /**
     * Logs the crash and marks the session as crashed (see [DiagnosticLogger.crash]), and leaves a
     * one-shot marker so the *next* launch can tell the user it crashed last time (see
     * [io.github.mohammedelsayedahmed.hopscreen.diagnostics.CrashMarker]). The log stays in the
     * app's own storage; "Send logs" is the one way it leaves the phone. Purely local -- no
     * network upload. The usage counts of AgDR-0019 send no log line or stack trace: while they
     * are on, the handler only leaves the props of their `crash` event in a small file (see
     * [io.github.mohammedelsayedahmed.hopscreen.usage.Usage.crashed]), and the next start queues it.
     */
    private fun installCrashLogger() {
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, throwable ->
            // Waits until the lines are on disk: the default handler below ends the process.
            runCatching { logger.crash(thread.name, throwable) }
            runCatching { io.github.mohammedelsayedahmed.hopscreen.diagnostics.CrashMarker.recordCrash(this, thread.name, throwable) }
            // One small file, no request; it does nothing while the counts are off.
            runCatching { io.github.mohammedelsayedahmed.hopscreen.usage.Usage.crashed(thread, throwable) }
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

        /** True while any activity of this app is on screen. False in a process that started in the background. */
        @Volatile
        var inForeground = false
            private set

        /** True while an activity of this app is resumed. Behind the lock screen the activity is paused. */
        @Volatile
        var inFront = false
            private set

        private val frontListeners = java.util.concurrent.CopyOnWriteArrayList<() -> Unit>()

        /** Called on the main thread each time an activity of this app is resumed. */
        fun addFrontListener(listener: () -> Unit) {
            frontListeners.add(listener)
        }

        fun removeFrontListener(listener: () -> Unit) {
            frontListeners.remove(listener)
        }

        const val SCREEN_IN_FRONT = "app screen in front"

        /** Why the front listeners run now, for their log lines. */
        var frontTrigger = SCREEN_IN_FRONT
            private set

        /**
         * Calls the front listeners now. A screen that asks to show over the lock screen resumes before it
         * shows, so it calls this once its window shows, and on a timer while it waits.
         */
        fun screenShows(trigger: String = SCREEN_IN_FRONT) {
            frontTrigger = trigger
            frontListeners.forEach { it() }
        }
    }
}
