package io.github.mohammedelsayedahmed.hopscreen.update

import android.app.DownloadManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.text.BidiFormatter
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
    private const val NOTIFICATION_ID = 4

    // The update state, in its own file so the settings change log does not see it.
    private const val STATE_PREFS = "update_download"
    private const val KEY_ID = "id"
    private const val KEY_VERSION = "version"
    private const val KEY_PREVIEW = "preview"
    private const val KEY_MANUAL = "manual"
    private const val KEY_READY_VERSION = "ready_version"
    private const val KEY_READY_PREVIEW = "ready_preview"
    private const val KEY_READY_NOTIFIED = "ready_notified"
    private const val KEY_REJECTED = "rejected_version"
    private const val KEY_ETAG = "releases_etag"

    private const val RELEASES_URL = "https://api.github.com/repos/$OWNER/$REPO/releases?per_page=$RELEASES_PAGE_SIZE"

    /** [apkUrl] is null if the release has no `.apk` asset attached (nothing to auto-download). */
    private data class UpdateInfo(val version: String, val isPreview: Boolean, val htmlUrl: String, val apkUrl: String?) {
        /** The version with its `v`, kept in one left-to-right run inside Arabic text. */
        fun shownVersion(): String = BidiFormatter.getInstance().unicodeWrap("v$version")

        fun title(context: Context): String =
            context.getString(if (isPreview) R.string.update_preview_title else R.string.update_title, shownVersion())
    }

    /** What one look at GitHub found. [unreadableTag] is set when the newest release has a tag that is not a version. */
    private data class Found(val update: UpdateInfo?, val unreadableTag: String?)

    private fun logger(context: Context) = DiagnosticLogger(context, "update-checker")

    /**
     * Called from MainActivity.onCreate(). Keeps the daily job in step with the setting, then runs the
     * same flow as the daily job on a background thread: silent unless a newer version exists.
     */
    fun checkIfDue(context: Context) {
        val app = context.applicationContext
        UpdateJobs.sync(app)
        if (!AppSettings.updateAutoCheck(app)) return
        Thread({ runBackgroundCheck(app) }, "UpdateChecker").start()
    }

    /** Called when the user changes "Check for updates automatically": schedules or cancels the daily job. */
    fun onAutoCheckChanged(context: Context) = UpdateJobs.sync(context)

    /**
     * The check of the daily job and of the app start. Blocks, so call it off the main thread. It
     * downloads a newer APK on an unmetered network, checks it, and posts "Tap to install". It shows
     * no dialog. A car session holds the notification back until it ends.
     */
    internal fun runBackgroundCheck(context: Context, manual: Boolean = false) {
        if (!manual && !AppSettings.updateAutoCheck(context)) {
            UpdateJobs.sync(context)
            return
        }
        removeStaleUpdate(context)
        val channel = AppSettings.updateChannel(context)
        val result = runCatching { fetchOffer(context, channel) }
        val found = result.getOrNull()
        logger(context).log(
            "update check: channel=${channel.stored} installed=${BuildConfig.VERSION_NAME} manual=$manual " +
                (result.exceptionOrNull()?.let { "failed: $it" } ?: "offered=${found?.update?.version ?: "none"}"),
        )
        val update = found?.update
        if (update == null) {
            found?.unreadableTag?.let { logger(context).log("update check: the newest release tag '$it' is not a version the app can read") }
            offerWhenFree(context, manual = false)
            return
        }
        synchronized(this) {
            when (planOffer(update.version, state(context), manual)) {
                OfferPlan.OFFER_READY -> offerWhenFree(context, manual)
                OfferPlan.WAIT_FOR_DOWNLOAD -> logger(context).log("update ${update.version}: the download is already running")
                OfferPlan.SKIP_REJECTED -> logger(context).log("update ${update.version}: skipped, it failed the APK checks before")
                OfferPlan.DOWNLOAD ->
                    if (update.apkUrl == null) logger(context).log("update ${update.version}: the release has no APK to download")
                    else startDownload(context, update, manual)
            }
        }
    }

    /** "Check now". [manual] true shows a toast for "up to date" and for errors. A found update opens the dialog. */
    fun checkNow(context: Context, manual: Boolean) {
        val channel = AppSettings.updateChannel(context)
        Thread({
            val result = runCatching { fetchOffer(context, channel) }
            val found = result.getOrNull()
            val shown = result.exceptionOrNull()?.let { "failed: $it" } ?: "offered=${found?.update?.version ?: "none"}"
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
    private fun fetchOffer(context: Context, channel: UpdateChannel): Found {
        val releases = parseReleases(getReleases(context))
        val log = { reason: String -> logger(context).log("update check: $reason") }
        if (releases.size >= RELEASES_PAGE_SIZE) log("the release list is full ($RELEASES_PAGE_SIZE entries): an older release may be missing")
        val offer = chooseOffer(releases, channel, BuildConfig.VERSION_NAME, log)
            ?: return Found(null, unreadableNewestTag(releases, channel))
        check(offer.hasTarget) { "release ${offer.release.tag} has no APK and no page" }
        return Found(UpdateInfo(offer.versionText, offer.isPreview, offer.release.htmlUrl, offer.release.apkUrl), null)
    }

    private fun releasesCache(context: Context) = File(context.cacheDir, "update-releases.json")

    /**
     * The release list. It sends the stored ETag as `If-None-Match`, so an unchanged list answers 304
     * and does not count against GitHub's rate limit. The list and its ETag are stored together.
     */
    private fun getReleases(context: Context): String {
        val cache = releasesCache(context)
        val cached = runCatching { cache.takeIf { it.exists() }?.readText() }.getOrNull()
        val etag = conditionalEtag(stateStore(context).getString(KEY_ETAG, null), cached)
        val conn = (URL(RELEASES_URL).openConnection() as HttpURLConnection).apply {
            connectTimeout = 5000
            readTimeout = 5000
            setRequestProperty("Accept", "application/vnd.github+json")
            if (etag != null) setRequestProperty("If-None-Match", etag)
        }
        return try {
            val code = conn.responseCode
            when (releaseAnswer(code, etag != null)) {
                ReleaseAnswer.FRESH -> {
                    val body = conn.inputStream.use { it.readBytes().toString(Charsets.UTF_8) }
                    val newEtag = conn.getHeaderField("ETag")
                    runCatching {
                        if (newEtag != null) {
                            cache.writeText(body)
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

    /** The failure toast. The reason is platform text, in English, so it stays in one left-to-right run inside Arabic text. */
    private fun failureText(context: Context, error: Throwable?): String {
        val reason = error?.message?.takeIf { it.isNotBlank() } ?: return context.getString(R.string.update_check_failed_plain)
        return context.getString(R.string.update_check_failed, BidiFormatter.getInstance().unicodeWrap(reason))
    }

    private fun toast(context: Context, text: String) =
        Toast.makeText(context, text, Toast.LENGTH_LONG).show()

    /**
     * "Check now" found an update. In a car session nothing is shown: the update downloads at once
     * (any network, the user asked) and is offered when the session ends. Otherwise a dialog asks first.
     */
    private fun promptUpdate(context: Context, info: UpdateInfo) {
        val activity = context as? android.app.Activity
        val inSession = isCarSessionActive(ConnectionStateHolder.snapshot)
        if (inSession || activity == null) {
            if (info.apkUrl == null) return
            toast(context, context.getString(R.string.update_waits_for_car))
            Thread({ runBackgroundCheck(context.applicationContext, manual = true) }, "UpdateChecker").start()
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
        val ready = prefs.getString(KEY_READY_VERSION, null)?.let {
            ReadyUpdate(it, prefs.getBoolean(KEY_READY_PREVIEW, false), prefs.getBoolean(KEY_READY_NOTIFIED, false))
        }
        val pending = prefs.getString(KEY_VERSION, null).takeIf { prefs.getLong(KEY_ID, NO_PENDING_DOWNLOAD) != NO_PENDING_DOWNLOAD }
        return UpdateState(pending, ready, prefs.getString(KEY_REJECTED, null))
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
            clearReady(context)
        }
    }

    private fun clearReady(context: Context) {
        readyFile(context).delete()
        stateStore(context).edit(commit = true) {
            remove(KEY_READY_VERSION)
            remove(KEY_READY_PREVIEW)
            remove(KEY_READY_NOTIFIED)
        }
    }

    // ---- the download ----

    /**
     * Downloads [info]'s APK via DownloadManager (so it survives the process ending) and remembers the
     * download id. A background download waits for an unmetered network. [UpdateInstallReceiver] (a
     * manifest receiver) calls [onDownloadComplete] when the download ends.
     */
    private fun startDownload(context: Context, info: UpdateInfo, manual: Boolean) {
        val apkUrl = info.apkUrl ?: return
        val dest = downloadFile(context)?.apply { parentFile?.mkdirs() }
        if (dest == null) {
            logger(context).log("update ${info.version}: no storage for the download")
            return
        }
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
    }

    private fun downloadStatus(context: Context, id: Long): Pair<Int, Int> =
        context.getSystemService(DownloadManager::class.java).query(DownloadManager.Query().setFilterById(id)).use { c ->
            if (c.moveToFirst()) {
                c.getInt(c.getColumnIndexOrThrow(DownloadManager.COLUMN_STATUS)) to c.getInt(c.getColumnIndexOrThrow(DownloadManager.COLUMN_REASON))
            } else {
                -1 to 0
            }
        }

    /**
     * Runs when DownloadManager reports that any download of this app ended. Call it off the main
     * thread: it copies the file and reads its signature. It ignores every download but the pending
     * update. For the update it checks the status, moves the APK to private storage, runs the APK
     * checks, and then offers it (see [offerWhenFree]). A failure is logged. The user hears about it
     * only if they asked for the update.
     */
    internal fun onDownloadComplete(context: Context, downloadId: Long) {
        val prefs = stateStore(context)
        val pendingId = prefs.getLong(KEY_ID, NO_PENDING_DOWNLOAD)
        val file = downloadFile(context)
        val (status, reason) = if (pendingId == downloadId && pendingId != NO_PENDING_DOWNLOAD) downloadStatus(context, downloadId) else -1 to 0
        val action = decide(downloadId, pendingId, status == DownloadManager.STATUS_SUCCESSFUL, file?.exists() == true)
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
        try {
            ready.parentFile?.mkdirs()
            // Copy first, then check the private copy: nothing can change the file between the check and the install.
            downloaded.copyTo(ready, overwrite = true)
        } catch (e: java.io.IOException) {
            logger(context).log("update $version: the APK could not be moved to private storage: $e")
            ready.delete()
            if (manual) postDownloadFailed(context)
            return
        } finally {
            downloaded.delete()
        }
        val pm = context.packageManager
        val verdict = runCatching { checkApk(readApkFacts(pm, ready.path), installedFacts(pm, context.packageName)) }
            .getOrElse { ApkVerdict.Rejected("the APK could not be read: $it") }
        if (verdict is ApkVerdict.Rejected) {
            ready.delete()
            stateStore(context).edit(commit = true) { putString(KEY_REJECTED, version) }
            logger(context).log("update $version rejected: ${verdict.reason}")
            if (manual) postRejected(context)
            return
        }
        logger(context).log("update $version passed the APK checks (package, version code, signing certificate)")
        stateStore(context).edit(commit = true) {
            putString(KEY_READY_VERSION, version)
            putBoolean(KEY_READY_PREVIEW, preview)
            putBoolean(KEY_READY_NOTIFIED, false)
            remove(KEY_REJECTED)
        }
        offerWhenFree(context, manual)
    }

    // ---- the offer ----

    /**
     * Offers the checked APK that is stored, if there is one that was not offered yet. In a car
     * session it does nothing but wait ([SessionWaiter]). Otherwise it posts "Tap to install", or, for an
     * update that the user asked for with the app on screen, starts the installer.
     */
    internal fun offerWhenFree(context: Context, manual: Boolean) {
        val ready = state(context).ready ?: return
        if (ready.notified && !manual) return
        if (!readyFile(context).exists()) {
            clearReady(context)
            return
        }
        val action = offerAction(manual, HopscreenApplication.inForeground, isCarSessionActive(ConnectionStateHolder.snapshot))
        logger(context).log("update ${ready.version} is ready: $action")
        when (action) {
            OfferAction.WAIT_FOR_SESSION -> SessionWaiter.arm(context.applicationContext)
            OfferAction.OPEN_INSTALLER -> {
                markNotified(context)
                if (!startInstaller(context)) postDownloadFailed(context)
            }
            OfferAction.NOTIFY_INSTALL -> {
                markNotified(context)
                val shown = BidiFormatter.getInstance().unicodeWrap("v${ready.version}")
                post(
                    context,
                    context.getString(if (ready.preview) R.string.update_ready_preview_title else R.string.update_ready_title),
                    context.getString(if (ready.preview) R.string.update_ready_preview_text else R.string.update_ready_text, shown),
                    // An explicit intent to our own activity, which starts the installer when the user taps.
                    PendingIntent.getActivity(context, 0, Intent(context, InstallUpdateActivity::class.java), PendingIntent.FLAG_IMMUTABLE),
                )
            }
        }
    }

    private fun markNotified(context: Context) = stateStore(context).edit(commit = true) { putBoolean(KEY_READY_NOTIFIED, true) }

    /**
     * Waits in this process for the car session to end, then offers the update. If the process ends
     * first, the next check (the app start or the daily job) offers it, because the update is still stored as not offered.
     */
    private object SessionWaiter {
        private var listener: ((ConnectionSnapshot) -> Unit)? = null

        @Synchronized
        fun arm(app: Context) {
            if (listener != null) return
            val l: (ConnectionSnapshot) -> Unit = { snapshot ->
                if (!isCarSessionActive(snapshot)) {
                    disarm()
                    Thread({ offerWhenFree(app, manual = false) }, "UpdateOffer").start()
                }
            }
            listener = l
            ConnectionStateHolder.addListener(l)
            // The session may have ended between the check and the listener.
            if (!isCarSessionActive(ConnectionStateHolder.snapshot)) l(ConnectionStateHolder.snapshot)
        }

        @Synchronized
        private fun disarm() {
            listener?.let { ConnectionStateHolder.removeListener(it) }
            listener = null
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
            .onFailure { logger(context).log("install: the installer did not start: $it") }
            .isSuccess
    }

    /** Called from [InstallUpdateActivity], which is on screen. */
    internal fun openInstaller(context: Context) {
        if (!startInstaller(context)) postDownloadFailed(context)
    }

    private fun installIntent(context: Context, apk: File): Intent {
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", apk)
        return Intent(Intent.ACTION_VIEW)
            .setDataAndType(uri, "application/vnd.android.package-archive")
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }

    private fun postDownloadFailed(context: Context) =
        post(context, context.getString(R.string.update_download_failed_title), context.getString(R.string.update_download_failed_text), null)

    private fun postRejected(context: Context) =
        post(context, context.getString(R.string.update_download_failed_title), context.getString(R.string.update_rejected_text), null)

    /** One update notification at a time: a newer state replaces the older one. */
    private fun post(context: Context, title: String, text: String, tap: PendingIntent?) {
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
            .build()
        manager.notify(NOTIFICATION_ID, notification)
    }
}
