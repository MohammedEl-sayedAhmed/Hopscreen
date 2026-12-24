package io.github.mohammedelsayedahmed.hopscreen.update

import android.app.DownloadManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.net.Uri
import android.widget.Toast
import androidx.core.app.NotificationCompat
import androidx.core.content.FileProvider
import androidx.core.content.edit
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import io.github.mohammedelsayedahmed.hopscreen.BuildConfig
import io.github.mohammedelsayedahmed.hopscreen.HopscreenApplication
import io.github.mohammedelsayedahmed.hopscreen.R
import io.github.mohammedelsayedahmed.hopscreen.connection.ConnectionSnapshot
import io.github.mohammedelsayedahmed.hopscreen.connection.ConnectionStateHolder
import io.github.mohammedelsayedahmed.hopscreen.connection.isCarSessionActive
import io.github.mohammedelsayedahmed.hopscreen.diagnostics.DiagnosticLogger
import io.github.mohammedelsayedahmed.hopscreen.settings.AppSettings
import io.github.mohammedelsayedahmed.hopscreen.settings.updateAutoCheck
import io.github.mohammedelsayedahmed.hopscreen.settings.updateChannel
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

/**
 * Checks GitHub's tagged Releases for something newer than this install, on the chosen
 * [UpdateChannel]. The daily job and the check at app start download the APK in the background,
 * check it, and post "Tap to install" ([runBackgroundCheck]). "Check now" asks first ([checkNow]).
 * See AgDR-0012.
 */
object UpdateChecker {

    private const val OWNER = "MohammedEl-sayedAhmed"
    private const val REPO = "Hopscreen"
    private const val CHANNEL_ID = "app_updates"

    // The update state, in its own file so the settings change log does not see it.
    private const val STATE_PREFS = "update_download"
    private const val KEY_ID = "id"
    private const val KEY_VERSION = "version"
    private const val KEY_PREVIEW = "preview"
    private const val KEY_MANUAL = "manual"
    private const val KEY_READY_VERSION = "ready_version"
    private const val KEY_READY_PREVIEW = "ready_preview"
    private const val KEY_READY_NOTIFIED = "ready_notified"
    private const val KEY_READY_NOTIFIED_AT = "ready_notified_at"
    private const val KEY_REJECTED = "rejected_version"
    private const val KEY_ETAG = "releases_etag"

    private const val RELEASES_URL = "https://api.github.com/repos/$OWNER/$REPO/releases?per_page=$RELEASES_PAGE_SIZE"

    /** [apkUrl] is null if the release has no `.apk` asset attached (nothing to auto-download). */
    private data class UpdateInfo(val version: String, val isPreview: Boolean, val htmlUrl: String, val apkUrl: String?, val apkSize: Long?) {
        /** The title. Each string isolates its placeholder, so the version goes in plain (AgDR-0016). */
        fun title(context: Context): String =
            context.getString(if (isPreview) R.string.update_preview_title else R.string.update_title, shownVersion(version))
    }

    /** What one look at GitHub found. [unreadableTag] is set when the newest release has a tag that is not a version. */
    private data class Found(val update: UpdateInfo?, val unreadableTag: String?)

    private fun logger(context: Context) = DiagnosticLogger(context, "update-checker")

    /** One lock for every change of the update state: the check, the completion receiver and the offer. Never held while a network call runs. */
    private val lock = Any()

    /** One check at a time in this process: the daily job, the app-start check and "Check now" (see [CheckGate]). */
    private val gate = CheckGate()

    /**
     * Called from MainActivity.onCreate(). Keeps the daily job in step with the setting, then runs the
     * same flow as the daily job on a background thread: silent unless a newer version exists.
     * A job that was just scheduled usually runs within seconds, and that run is the check of this start, so this start runs none of its own
     * (see [appStartCheck]). If the run waits, the next start or the job run makes the check.
     */
    fun checkIfDue(context: Context) {
        val app = context.applicationContext
        val scheduledNow = UpdateJobs.sync(app)
        when (appStartCheck(AppSettings.updateAutoCheck(app), scheduledNow)) {
            AppStartCheck.NONE -> Unit
            AppStartCheck.LEAVE_TO_JOB -> logger(app).log("update check: the daily job was just scheduled and runs the check of this start")
            AppStartCheck.RUN -> Thread({ runBackgroundCheck(app) }, "UpdateChecker").start() // runBackgroundCheck logs its own errors
        }
    }

    /** Called when the user changes "Check for updates automatically": schedules or cancels the daily job. */
    fun onAutoCheckChanged(context: Context) = UpdateJobs.sync(context)

    /**
     * The check of the daily job and of the app start. Blocks, so call it off the main thread. It
     * downloads a newer APK on an unmetered network, checks it, and posts "Tap to install". It shows
     * no dialog. A car session holds the notification back until it ends.
     *
     * Only one check runs at a time. A check that finds another one running logs that and returns, unless
     * [manual] or [wait] is set: those wait for their turn, because the user or the end of a car session asked for them.
     *
     * The daily job gives a [stop], which closes the connection to GitHub when the job ends early (see [JobRun]).
     */
    internal fun runBackgroundCheck(context: Context, manual: Boolean = false, wait: Boolean = manual, stop: CheckStop = CheckStop()) {
        val body = { guarded({ logger(context).log(it) }, "update check") { runBackgroundCheckUnsafe(context, manual, stop) } }
        if (wait) {
            gate.runWhenFree { body() }
        } else if (!gate.runIfFree { body() }) {
            logger(context).log("update check: skipped, another check is running")
        }
    }

    private fun runBackgroundCheckUnsafe(context: Context, manual: Boolean, stop: CheckStop) {
        if (!manual && !AppSettings.updateAutoCheck(context)) {
            UpdateJobs.sync(context)
            return
        }
        synchronized(lock) {
            removeStaleUpdate(context)
            reconcilePending(context)
        }
        val channel = AppSettings.updateChannel(context)
        val result = runCatching { fetchOffer(context, channel, stop) }
        val found = result.getOrNull()
        logger(context).log(
            "update check: channel=${channel.stored} installed=${BuildConfig.VERSION_NAME} manual=$manual " +
                (result.exceptionOrNull()?.let { "failed: ${logReason(it)}" } ?: "offered=${found?.update?.version ?: "none"}"),
        )
        val update = found?.update
        if (update == null) {
            found?.unreadableTag?.let { logger(context).log("update check: the newest release tag '$it' is not a version the app can read") }
            synchronized(lock) { readyAsk(result.isFailure, plan = null, manual)?.let { offerWhenFree(context, it) } }
            return
        }
        synchronized(lock) {
            val stored = state(context)
            // Only a download that waits (queued or paused) may be replaced. A query that fails counts as a download that runs.
            val withStatus = if (stored.pendingVersion == null) stored
            else stored.copy(pendingState = downloadState(downloadStatus(context, storedId(context))?.first).let { if (it == DownloadState.WAITING) it else DownloadState.RUNNING })
            val plan = planOffer(update.version, withStatus, manual)
            when (plan) {
                OfferPlan.OFFER_READY -> readyAsk(failed = false, plan, manual)?.let { offerWhenFree(context, it) }
                OfferPlan.WAIT_FOR_DOWNLOAD -> {
                    logger(context).log("update ${update.version}: the download is already running")
                    if (manual) toastLater(context, R.string.update_already_downloading)
                }
                OfferPlan.REPLACE_DOWNLOAD -> {
                    logger(context).log("update ${update.version}: the Wi-Fi-only download is replaced by one on any network")
                    // The toast comes after the new download started: a session or an address problem can still stop it.
                    if (download(context, update, manual)) toastLater(context, R.string.update_restarted_any_network)
                }
                OfferPlan.SKIP_REJECTED -> logger(context).log("update ${update.version}: skipped, it failed the APK checks before")
                OfferPlan.DOWNLOAD -> download(context, update, manual)
            }
        }
    }

    /**
     * Starts the download if the release allows it and no car session runs. A session holds the download back, so no progress notification shows during it.
     * A download that started before the session keeps running, with Android's own progress notification: the app does not hide it (AgDR-0018).
     */
    private fun download(context: Context, update: UpdateInfo, manual: Boolean): Boolean {
        val url = update.apkUrl
        if (url == null) {
            logger(context).log("update ${update.version}: the release has no APK to download")
            return false
        }
        val problem = apkTargetProblem(url, update.apkSize, OWNER, REPO)
        if (problem != null) {
            logger(context).log("update ${update.version}: not downloaded, $problem")
            return false
        }
        if (isCarSessionActive(ConnectionStateHolder.snapshot)) {
            logger(context).log("update ${update.version}: the download waits for the car session to end")
            SessionWaiter.arm(context.applicationContext, manual)
            return false
        }
        return guarded({ logger(context).log(it) }, "update ${update.version} download") { startDownload(context, update, manual) } == true
    }

    /** A toast from a background thread. Not a notification, so a car session does not hold it back. */
    private fun toastLater(context: Context, text: Int) {
        val app = context.applicationContext
        android.os.Handler(android.os.Looper.getMainLooper()).post { toast(app, app.getString(text)) }
    }

    /** "Check now". [manual] true shows a toast for "up to date" and for errors. A found update opens the dialog. */
    fun checkNow(context: Context, manual: Boolean) {
        val channel = AppSettings.updateChannel(context)
        Thread({
            val result = gate.runWhenFree { runCatching { fetchOffer(context, channel) } }
            val found = result.getOrNull()
            val shown = result.exceptionOrNull()?.let { "failed: ${logReason(it)}" } ?: "offered=${found?.update?.version ?: "none"}"
            logger(context).log("update check: channel=${channel.stored} installed=${BuildConfig.VERSION_NAME} manual=$manual $shown")
            android.os.Handler(android.os.Looper.getMainLooper()).post {
                val update = found?.update
                when {
                    result.isFailure -> if (manual) toast(context, failureText(context, result.exceptionOrNull()))
                    update != null -> promptUpdate(context, update)
                    manual && found?.unreadableTag != null -> toast(context, context.getString(R.string.update_unreadable_tag))
                    manual -> toast(context, context.getString(R.string.update_up_to_date))
                }
            }
        }, "UpdateChecker").start()
    }

    /**
     * Returns what a look at GitHub found for [channel] (see [chooseOffer]). A repository with no
     * releases answers 200 with an empty list, so a 404 means that the repository is missing or
     * private: it throws, like any other failed request. An offer with neither an APK nor a page throws too.
     */
    private fun fetchOffer(context: Context, channel: UpdateChannel, stop: CheckStop = CheckStop()): Found {
        val releases = parseReleases(getReleases(context, stop))
        val log = { reason: String -> logger(context).log("update check: $reason") }
        if (releases.size >= RELEASES_PAGE_SIZE) log("the release list is full ($RELEASES_PAGE_SIZE entries): an older release may be missing")
        val offer = chooseOffer(releases, channel, BuildConfig.VERSION_NAME, log)
            ?: return Found(null, unreadableNewestTag(releases, channel))
        check(offer.hasTarget) { "release ${offer.release.tag} has no APK and no page" }
        return Found(UpdateInfo(offer.versionText, offer.isPreview, offer.release.htmlUrl, offer.release.apkUrl, offer.release.apkSize), null)
    }

    private fun releasesCache(context: Context) = File(context.cacheDir, "update-releases.json")

    /**
     * The release list. It sends the stored ETag as `If-None-Match`, so an unchanged list answers 304 with no body.
     * That saves bandwidth. It does not save rate limit: without a token, GitHub counts a 304 like any other call.
     * The list and its ETag are stored together.
     */
    private fun getReleases(context: Context, stop: CheckStop): String {
        val cache = releasesCache(context)
        val cached = runCatching { cache.takeIf { it.exists() }?.readText() }.getOrNull()
        val etag = conditionalEtag(stateStore(context).getString(KEY_ETAG, null), cached)
        val conn = (URL(RELEASES_URL).openConnection() as HttpURLConnection).apply {
            connectTimeout = 5000
            readTimeout = 5000
            setRequestProperty("Accept", "application/vnd.github+json")
            if (etag != null) setRequestProperty("If-None-Match", etag)
        }
        return stop.closing(conn::disconnect) { readReleases(context, conn, etag, cached) }
    }

    private fun readReleases(context: Context, conn: HttpURLConnection, etag: String?, cached: String?): String {
        return try {
            val code = conn.responseCode
            when (releaseAnswer(code, etag != null)) {
                ReleaseAnswer.FRESH -> {
                    val body = conn.inputStream.use { it.readBytes().toString(Charsets.UTF_8) }
                    val newEtag = conn.getHeaderField("ETag")
                    runCatching {
                        if (newEtag != null) {
                            releasesCache(context).writeText(body)
                            stateStore(context).edit(commit = true) { putString(KEY_ETAG, newEtag) }
                        }
                    }
                    body
                }
                ReleaseAnswer.UNCHANGED -> cached!!.also { logger(context).log("update check: release list unchanged (HTTP 304)") }
                ReleaseAnswer.FAILED -> error("HTTP $code")
            }
        } finally {
            conn.disconnect()
        }
    }

    /** The failure toast. The reason is platform text, in English. The string isolates it, so it goes in plain (AgDR-0016). */
    private fun failureText(context: Context, error: Throwable?): String {
        val reason = failureReason(error) ?: return context.getString(R.string.update_check_failed_plain)
        return context.getString(R.string.update_check_failed, reason)
    }

    private fun toast(context: Context, text: String) =
        Toast.makeText(context, text, Toast.LENGTH_LONG).show()

    /**
     * "Check now" found an update. In a car session nothing is shown and nothing downloads: a toast says so, and the
     * check runs again when the session ends (any network, the user asked). Otherwise a dialog asks first.
     */
    private fun promptUpdate(context: Context, info: UpdateInfo) {
        val activity = context as? android.app.Activity
        val inSession = isCarSessionActive(ConnectionStateHolder.snapshot)
        if (inSession) {
            // No dialog, no notification and no download during a session. The check runs again when it ends.
            toast(context, context.getString(if (info.apkUrl == null) R.string.update_found_in_session else R.string.update_waits_for_car))
            if (info.apkUrl != null) SessionWaiter.arm(context.applicationContext, manual = true)
            return
        }
        if (activity == null) {
            if (info.apkUrl != null) Thread({ runBackgroundCheck(context.applicationContext, manual = true) }, "UpdateChecker").start()
            return
        }
        if (activity.isFinishing || activity.isDestroyed) return
        io.github.mohammedelsayedahmed.hopscreen.diagnostics.ActivityLog.dialog("update_available", null)
        MaterialAlertDialogBuilder(activity)
            .setTitle(info.title(activity))
            .setMessage(
                activity.getString(
                    when {
                        info.apkUrl == null -> R.string.update_no_apk
                        info.isPreview -> R.string.update_preview_message
                        else -> R.string.update_message
                    },
                ),
            )
            .setPositiveButton(R.string.update_download) { _, _ ->
                io.github.mohammedelsayedahmed.hopscreen.diagnostics.ActivityLog.dialog("update_available", "download")
                if (info.apkUrl != null) Thread({ runBackgroundCheck(context.applicationContext, manual = true) }, "UpdateChecker").start()
                else openPage(context, info.htmlUrl)
            }
            .setNegativeButton(R.string.update_later) { _, _ -> io.github.mohammedelsayedahmed.hopscreen.diagnostics.ActivityLog.dialog("update_available", "later") }
            .setOnCancelListener { io.github.mohammedelsayedahmed.hopscreen.diagnostics.ActivityLog.dialog("update_available", "cancel") }
            .show()
    }

    private fun openPage(context: Context, url: String) =
        context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))

    // ---- stored state ----

    private fun stateStore(context: Context) = context.getSharedPreferences(STATE_PREFS, Context.MODE_PRIVATE)

    private fun state(context: Context): UpdateState {
        val prefs = stateStore(context)
        val ready = storedReady(prefs)
        val pending = prefs.getString(KEY_VERSION, null).takeIf { prefs.getLong(KEY_ID, NO_PENDING_DOWNLOAD) != NO_PENDING_DOWNLOAD }
        return UpdateState(pending, ready, prefs.getString(KEY_REJECTED, null), prefs.getBoolean(KEY_MANUAL, false))
    }

    /** The stored ready update, or null. The time of the last offer is missing in a state that an older build wrote. */
    internal fun storedReady(prefs: SharedPreferences): ReadyUpdate? =
        prefs.getString(KEY_READY_VERSION, null)?.let {
            ReadyUpdate(
                it,
                prefs.getBoolean(KEY_READY_PREVIEW, false),
                prefs.getBoolean(KEY_READY_NOTIFIED, false),
                if (prefs.contains(KEY_READY_NOTIFIED_AT)) prefs.getLong(KEY_READY_NOTIFIED_AT, 0L) else null,
            )
        }

    /** Stores that the ready update was offered at [nowMs], so an automatic check does not offer it again too soon ([readyOffer]). */
    internal fun markNotified(prefs: SharedPreferences, nowMs: Long) =
        prefs.edit(commit = true) {
            putBoolean(KEY_READY_NOTIFIED, true)
            putLong(KEY_READY_NOTIFIED_AT, nowMs)
        }

    // ---- the files ----

    /** Where DownloadManager writes. It can write to external storage only, so the file stays here only until it is moved and checked. */
    private fun downloadFile(context: Context): File? =
        context.getExternalFilesDir(null)?.let { File(File(it, "updates"), "download.apk") }

    /** The checked APK, in the app's private storage. */
    private fun readyFile(context: Context) = File(File(context.filesDir, "updates"), "update.apk")

    private fun removeStaleUpdate(context: Context) {
        val ready = state(context).ready ?: return
        if (isStale(ready.version, BuildConfig.VERSION_NAME) || !readyFile(context).exists()) {
            logger(context).log("update ${ready.version}: the stored APK is removed (installed or gone)")
            if (wasInstalled(ready.version, BuildConfig.VERSION_NAME)) io.github.mohammedelsayedahmed.hopscreen.usage.Usage.updateInstalled()
            clearReady(context)
        }
    }

    private fun clearReady(context: Context) {
        readyFile(context).delete()
        stateStore(context).edit(commit = true) {
            remove(KEY_READY_VERSION)
            remove(KEY_READY_PREVIEW)
            remove(KEY_READY_NOTIFIED)
            remove(KEY_READY_NOTIFIED_AT)
        }
    }

    // ---- the download ----

    /**
     * Downloads [info]'s APK via DownloadManager (so it survives the process ending) and remembers the
     * download id. A background download waits for an unmetered network. [UpdateInstallReceiver] (a
     * manifest receiver) calls [onDownloadComplete] when the download ends.
     */
    private fun startDownload(context: Context, info: UpdateInfo, manual: Boolean): Boolean {
        val apkUrl = info.apkUrl ?: return false
        val dest = downloadFile(context)?.apply { parentFile?.mkdirs() }
        if (dest == null) {
            logger(context).log("update ${info.version}: no storage for the download")
            return false
        }
        // A download that this one replaces (another version, or the Wi-Fi-only one that "Check now" supersedes) is removed first.
        cancelPending(context)
        dest.delete()
        clearReady(context)
        val unmetered = downloadNetwork(manual) == DownloadNetwork.UNMETERED
        val request = DownloadManager.Request(Uri.parse(apkUrl))
            .setTitle(info.title(context))
            .setDescription(context.getString(R.string.update_downloading))
            // Progress only. No second "complete" notification next to "Tap to install".
            .setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE)
            .setAllowedOverMetered(!unmetered)
            .setAllowedOverRoaming(!unmetered)
            .setDestinationUri(Uri.fromFile(dest))
        val id = context.getSystemService(DownloadManager::class.java).enqueue(request)
        // commit(), not apply(): the id must be on disk if the process ends before the download does.
        stateStore(context).edit(commit = true) {
            putLong(KEY_ID, id)
            putString(KEY_VERSION, info.version)
            putBoolean(KEY_PREVIEW, info.isPreview)
            putBoolean(KEY_MANUAL, manual)
        }
        logger(context).log("downloading update ${info.version} id=$id network=${if (unmetered) "unmetered" else "any"}")
        return true
    }

    private fun storedId(context: Context) = stateStore(context).getLong(KEY_ID, NO_PENDING_DOWNLOAD)

    /**
     * (status, reason) of download [id]. (-1, 0) when DownloadManager answers and has no such download. Null when the
     * question failed (an error, or no answer), which is not the same: then nothing is known and nothing may be changed.
     */
    private fun downloadStatus(context: Context, id: Long): Pair<Int, Int>? =
        runCatching {
            context.getSystemService(DownloadManager::class.java).query(DownloadManager.Query().setFilterById(id))?.use { c ->
                if (c.moveToFirst()) {
                    c.getInt(c.getColumnIndexOrThrow(DownloadManager.COLUMN_STATUS)) to c.getInt(c.getColumnIndexOrThrow(DownloadManager.COLUMN_REASON))
                } else {
                    -1 to 0
                }
            }
        }.getOrNull()

    /** Removes the stored download from DownloadManager and forgets it. */
    private fun cancelPending(context: Context) {
        val prefs = stateStore(context)
        val id = prefs.getLong(KEY_ID, NO_PENDING_DOWNLOAD)
        if (id == NO_PENDING_DOWNLOAD) return
        guarded({ logger(context).log(it) }, "removing download $id") { context.getSystemService(DownloadManager::class.java).remove(id) }
        prefs.edit(commit = true) {
            remove(KEY_ID)
            remove(KEY_VERSION)
            remove(KEY_PREVIEW)
            remove(KEY_MANUAL)
        }
        downloadFile(context)?.delete()
    }

    /**
     * A completion broadcast can be lost (the app was force-stopped while the download waited). If the stored
     * download no longer runs, handle its end now, so its version is not blocked for ever.
     */
    private fun reconcilePending(context: Context) {
        val id = stateStore(context).getLong(KEY_ID, NO_PENDING_DOWNLOAD)
        if (id == NO_PENDING_DOWNLOAD) return
        val state = downloadState(downloadStatus(context, id)?.first)
        if (state == DownloadState.RUNNING || state == DownloadState.WAITING) return
        if (state == DownloadState.QUERY_FAILED) {
            logger(context).log("update download $id: DownloadManager could not be asked, the state and the partial file stay")
            return
        }
        logger(context).log("update download $id is not running and its end was not seen: handling it now")
        onDownloadComplete(context, id)
    }

    /**
     * Runs when DownloadManager reports that any download of this app ended. Call it off the main
     * thread: it copies the file and reads its signature. It ignores every download but the pending
     * update. For the update it checks the status, moves the APK to private storage, runs the APK
     * checks, and then offers it (see [offerWhenFree]). A failure is logged. The user hears about it
     * only if they asked for the update.
     */
    internal fun onDownloadComplete(context: Context, downloadId: Long) {
        guarded({ logger(context).log(it) }, "update download $downloadId completion") {
            synchronized(lock) { onDownloadCompleteLocked(context, downloadId) }
        }
    }

    private fun onDownloadCompleteLocked(context: Context, downloadId: Long) {
        val prefs = stateStore(context)
        val pendingId = prefs.getLong(KEY_ID, NO_PENDING_DOWNLOAD)
        val file = downloadFile(context)
        val answer = if (pendingId == downloadId && pendingId != NO_PENDING_DOWNLOAD) downloadStatus(context, downloadId) else -1 to 0
        val (status, reason) = answer ?: (null to 0)
        val action = decide(downloadId, pendingId, downloadState(status), file?.exists() == true)
        if (action == InstallAction.IGNORE) return
        val version = prefs.getString(KEY_VERSION, null).orEmpty()
        val preview = prefs.getBoolean(KEY_PREVIEW, false)
        val manual = prefs.getBoolean(KEY_MANUAL, false)
        prefs.edit(commit = true) {
            remove(KEY_ID)
            remove(KEY_VERSION)
            remove(KEY_PREVIEW)
            remove(KEY_MANUAL)
        }
        logger(context).log("update download $downloadId ended: $action status=$status reason=$reason")
        if (action == InstallAction.NOTIFY_FAILED || file == null) {
            file?.delete()
            if (manual) postDownloadFailed(context)
            return
        }
        verifyAndOffer(context, file, version, preview, manual)
    }

    private fun verifyAndOffer(context: Context, downloaded: File, version: String, preview: Boolean, manual: Boolean) {
        val ready = readyFile(context)
        apkSizeProblem(downloaded.length())?.let {
            downloaded.delete()
            rejectVersion(context, version, it, manual)
            return
        }
        try {
            ready.parentFile?.mkdirs()
            // Copy first, then check the private copy: nothing can change the file between the check and the install.
            downloaded.copyTo(ready, overwrite = true)
        } catch (e: java.io.IOException) {
            logger(context).log("update $version: the APK could not be moved to private storage: ${logReason(e)}")
            ready.delete()
            if (manual) postDownloadFailed(context)
            return
        } finally {
            downloaded.delete()
        }
        // The cap also holds on the private copy, the bytes that are read and installed.
        apkSizeProblem(ready.length())?.let {
            ready.delete()
            rejectVersion(context, version, it, manual)
            return
        }
        val pm = context.packageManager
        val verdict = runCatching { checkApk(readApkFacts(pm, ready.path), installedFacts(pm, context.packageName)) }
            .getOrElse { ApkVerdict.Rejected("the APK could not be read: ${logReason(it)}") }
        if (verdict is ApkVerdict.Rejected) {
            ready.delete()
            rejectVersion(context, version, verdict.reason, manual)
            return
        }
        logger(context).log("update $version passed the APK checks (package, version code, signing certificate)")
        stateStore(context).edit(commit = true) {
            putString(KEY_READY_VERSION, version)
            putBoolean(KEY_READY_PREVIEW, preview)
            putBoolean(KEY_READY_NOTIFIED, false)
            remove(KEY_READY_NOTIFIED_AT)
            remove(KEY_REJECTED)
        }
        // A first offer: the look at the list does not hold it back.
        offerWhenFree(context, ReadyAsk(manual, ListLook.STILL_OFFERED))
    }

    /** Stores [version] as rejected, so the daily job does not download it again each day, and tells the user if they asked for it. */
    private fun rejectVersion(context: Context, version: String, reason: String, manual: Boolean) {
        stateStore(context).edit(commit = true) { putString(KEY_REJECTED, version) }
        logger(context).log("update $version rejected: $reason")
        if (manual) postRejected(context)
    }

    // ---- the offer ----

    /**
     * Offers the checked APK that is stored, if there is one and [readyOffer] allows it: a first offer, an offer
     * that the user asked for, or a repeat of an offer that led to no install (AgDR-0018). [ask] says whether the user
     * asked, and what the check saw in the release list ([readyAsk]). In a car session it does nothing
     * but wait ([SessionWaiter]). Otherwise it posts "Tap to install", or, for an update that the user asked for
     * with the app on screen, starts the installer.
     */
    internal fun offerWhenFree(context: Context, ask: ReadyAsk) {
        val ready = state(context).ready ?: return
        val manual = ask.manual
        val now = System.currentTimeMillis()
        val offer = readyOffer(ready, manual, ask.look, now)
        if (offer != ReadyOffer.OFFER && offer != ReadyOffer.OFFER_AGAIN) {
            logger(context).log("update ${ready.version}: offered before and not installed, no new offer now: $offer")
            return
        }
        if (!readyFile(context).exists()) {
            clearReady(context)
            return
        }
        val action = offerAction(manual, HopscreenApplication.inForeground, isCarSessionActive(ConnectionStateHolder.snapshot))
        logger(context).log("update ${ready.version} is ready: $action" + if (offer == ReadyOffer.OFFER_AGAIN) " (offered again)" else "")
        when (action) {
            OfferAction.WAIT_FOR_SESSION -> SessionWaiter.arm(context.applicationContext, manual = false)
            OfferAction.OPEN_INSTALLER -> {
                markNotified(stateStore(context), now)
                if (!startInstaller(context)) postDownloadFailed(context)
            }
            OfferAction.NOTIFY_INSTALL -> {
                markNotified(stateStore(context), now)
                val shown = shownVersion(ready.version)
                post(
                    context,
                    // A repeat does not alert again while the earlier notification is still in the shade.
                    readyNotice(offer),
                    context.getString(if (ready.preview) R.string.update_ready_preview_title else R.string.update_ready_title),
                    context.getString(if (ready.preview) R.string.update_ready_preview_text else R.string.update_ready_text, shown),
                    // An explicit intent to our own activity, which starts the installer when the user taps.
                    PendingIntent.getActivity(context, 0, Intent(context, InstallUpdateActivity::class.java), PendingIntent.FLAG_IMMUTABLE),
                )
            }
        }
    }

    /**
     * Waits in this process for the car session to end, then runs the check again ([afterSession]): it offers
     * a stored update and starts a held-back download. If the process ends first, the next app start or daily
     * job does the same, because the state still says "not offered", or holds an offer that is old enough to repeat.
     *
     * No monitor is used. The listener runs inside the monitor of [ConnectionStateHolder], so it must never wait for a
     * lock of ours, and it does not: it only starts a thread. [arm] may hold [lock] and then takes the holder's monitor, never the reverse.
     */
    private object SessionWaiter {
        private val listener = java.util.concurrent.atomic.AtomicReference<((ConnectionSnapshot) -> Unit)?>(null)

        /** True once a manual request is waiting, so the check that runs after the session may download on any network. */
        @Volatile
        private var manualWaiting = false

        fun arm(app: Context, manual: Boolean) {
            if (manual) manualWaiting = true
            val l = object : (ConnectionSnapshot) -> Unit {
                override fun invoke(snapshot: ConnectionSnapshot) {
                    if (isCarSessionActive(snapshot)) return
                    if (!listener.compareAndSet(this, null)) return
                    ConnectionStateHolder.removeListener(this)
                    val asManual = manualWaiting
                    manualWaiting = false
                    Thread({ afterSession(app, asManual) }, "UpdateOffer").start()
                }
            }
            if (!listener.compareAndSet(null, l)) return
            ConnectionStateHolder.addListener(l)
            // The session may have ended between the check and the listener.
            if (!isCarSessionActive(ConnectionStateHolder.snapshot)) l(ConnectionStateHolder.snapshot)
        }
    }

    private fun afterSession(app: Context, manual: Boolean) {
        if (manual || AppSettings.updateAutoCheck(app)) {
            runBackgroundCheck(app, manual, wait = true)
        } else {
            guarded({ logger(app).log(it) }, "update offer") { synchronized(lock) { offerWhenFree(app, ReadyAsk(manual = false, look = ListLook.NOT_OFFERED)) } }
        }
    }

    /** Starts the system installer for the checked APK. Returns false if there is none or the installer did not start. */
    private fun startInstaller(context: Context): Boolean {
        val apk = readyFile(context)
        if (!apk.exists()) {
            logger(context).log("install: the stored APK is gone")
            return false
        }
        return runCatching { context.startActivity(installIntent(context, apk)) }
            .onFailure { logger(context).log("install: the installer did not start: ${logReason(it)}") }
            .isSuccess
    }

    /**
     * Called from [InstallUpdateActivity], which is on screen. A tap on an old notification during a car session
     * starts no installer (it would end the app, and the session with it): the update is offered again when the session ends.
     */
    internal fun openInstaller(context: Context) {
        if (tapAction(isCarSessionActive(ConnectionStateHolder.snapshot)) == TapAction.WAIT_FOR_SESSION) {
            logger(context).log("install tap during a car session: waiting for it to end")
            // No update lock here: this runs on the main thread, and the lock can be held for a long copy. A single preference write is atomic.
            stateStore(context).edit { putBoolean(KEY_READY_NOTIFIED, false) }
            SessionWaiter.arm(context.applicationContext, manual = false)
            return
        }
        if (!startInstaller(context)) postDownloadFailed(context)
    }

    private fun installIntent(context: Context, apk: File): Intent {
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", apk)
        return Intent(Intent.ACTION_VIEW)
            .setDataAndType(uri, "application/vnd.android.package-archive")
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }

    private fun postDownloadFailed(context: Context) = postNotice(context, R.string.update_download_failed_text)

    private fun postRejected(context: Context) = postNotice(context, R.string.update_rejected_text)

    /** A failure notice. During a car session it is only logged: no update notification appears then. */
    private fun postNotice(context: Context, text: Int) {
        if (isCarSessionActive(ConnectionStateHolder.snapshot)) {
            logger(context).log("update notice held back during a car session (text ${context.resources.getResourceEntryName(text)})")
            return
        }
        post(context, FAILED_NOTICE, context.getString(R.string.update_download_failed_title), context.getString(text), null)
    }

    /**
     * Posts an update notification in the slot of its kind ([UpdateNotice]): a newer post of the same kind replaces the older one.
     * With [NoticeSpec.onlyAlertOnce], the post does not alert again while the notification of that kind is still in the shade.
     * If none is there, it alerts as usual.
     */
    private fun post(context: Context, spec: NoticeSpec, title: String, text: String, tap: PendingIntent?) {
        val manager = context.getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(
            NotificationChannel(CHANNEL_ID, context.getString(R.string.update_notification_channel), NotificationManager.IMPORTANCE_DEFAULT),
        )
        val notification = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_hopscreen)
            .setContentTitle(title)
            .setSubText(context.getString(R.string.made_by))
            .setContentText(text)
            .setContentIntent(tap)
            .setAutoCancel(true)
            .setOnlyAlertOnce(spec.onlyAlertOnce)
            .build()
        manager.notify(spec.notice.id, notification)
    }
}
