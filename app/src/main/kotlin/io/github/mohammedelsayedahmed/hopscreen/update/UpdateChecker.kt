package io.github.mohammedelsayedahmed.hopscreen.update

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.DownloadManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.widget.Toast
import androidx.core.app.NotificationCompat
import androidx.core.content.FileProvider
import androidx.core.content.edit
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import io.github.mohammedelsayedahmed.hopscreen.BuildConfig
import io.github.mohammedelsayedahmed.hopscreen.HopscreenApplication
import io.github.mohammedelsayedahmed.hopscreen.diagnostics.DiagnosticLogger
import io.github.mohammedelsayedahmed.hopscreen.settings.AppSettings
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

/**
 * Checks GitHub's latest tagged Release for something newer than this install,
 * downloads its APK asset and hands it to the system installer.
 */
object UpdateChecker {

    private const val OWNER = "MohammedEl-sayedAhmed"
    private const val REPO = "Hopscreen"
    private const val CHANNEL_ID = "app_updates"
    private const val NOTIFICATION_ID = 4

    // The pending download, in its own file so the settings change log does not see it.
    private const val PENDING_PREFS = "update_download"
    private const val KEY_ID = "id"
    private const val KEY_VERSION = "version"

    /** [apkUrl] is null if the release has no `.apk` asset attached (nothing to auto-download). */
    private data class UpdateInfo(val version: String, val title: String, val htmlUrl: String, val apkUrl: String?)

    private fun logger(context: Context) = DiagnosticLogger(context, "update-checker")

    /** Called from MainActivity.onCreate() -- silent unless something newer actually exists. */
    fun checkIfDue(context: Context) {
        if (!AppSettings.updateAutoCheck(context)) return
        checkNow(context, manual = false)
    }

    /** [manual] controls whether a "you're up to date" / error Toast shows; a found update always prompts. */
    fun checkNow(context: Context, manual: Boolean) {
        Thread({
            val result = runCatching { checkLatestRelease { logger(context).log("update check: $it") } }
            val outcome = result.getOrNull()
            logger(context).log("update check: ${result.exceptionOrNull() ?: outcome ?: "up to date"}")
            android.os.Handler(android.os.Looper.getMainLooper()).post {
                when {
                    result.isFailure -> if (manual) toast(context, "Update check failed: ${result.exceptionOrNull()?.message}")
                    outcome != null -> promptUpdate(context, outcome)
                    manual -> toast(context, "Already on the latest release")
                }
            }
        }, "UpdateChecker").start()
    }

    /**
     * Returns info for a newer tagged release, else null. `/releases/latest`
     * is a hard 404 (not an empty list) when the repo has never had a single
     * Release published. That's "nothing to compare against", not a
     * failure -- treated as up to date, no error surfaced. An equal or older tag, and a tag that is
     * not a version, are also "no update"; [log] gets the reason.
     */
    private fun checkLatestRelease(log: (String) -> Unit): UpdateInfo? {
        val body = get("https://api.github.com/repos/$OWNER/$REPO/releases/latest") ?: return null
        val json = JSONObject(body)
        val tag = json.getString("tag_name")
        when (val verdict = judgeRelease(tag, BuildConfig.VERSION_NAME)) {
            UpdateVerdict.Newer -> Unit
            is UpdateVerdict.NotNewer -> return null.also { log(verdict.reason) }
            is UpdateVerdict.Unparseable -> return null.also { log("no update offered: ${verdict.reason}") }
        }
        val version = tag.trim().removePrefix("v")
        return UpdateInfo(version, "Update available: v$version", json.getString("html_url"), apkAssetUrl(json))
    }

    /** First `.apk` asset's direct download URL, or null if the release has none attached. */
    private fun apkAssetUrl(release: JSONObject): String? {
        val assets = release.optJSONArray("assets") ?: return null
        for (i in 0 until assets.length()) {
            val asset = assets.getJSONObject(i)
            if (asset.getString("name").endsWith(".apk")) return asset.getString("browser_download_url")
        }
        return null
    }

    /** null on a 404 (nothing there to compare against); throws on any other non-2xx. */
    private fun get(url: String): String? {
        val conn = (URL(url).openConnection() as HttpURLConnection).apply {
            connectTimeout = 5000
            readTimeout = 5000
            setRequestProperty("Accept", "application/vnd.github+json")
        }
        return try {
            when (conn.responseCode) {
                in 200..299 -> conn.inputStream.use { it.readBytes().toString(Charsets.UTF_8) }
                404 -> null
                else -> error("HTTP ${conn.responseCode}")
            }
        } finally {
            conn.disconnect()
        }
    }

    private fun toast(context: Context, text: String) =
        Toast.makeText(context, text, Toast.LENGTH_LONG).show()

    /**
     * Shows a popup with a Download button when called while the app is in
     * the foreground (the only caller, MainActivity, always passes itself as
     * an Activity context); also raises a notification covering the case
     * where the check landed while the user wasn't looking at the dialog
     * (e.g. they dismissed it, or the screen was off during the auto-check).
     */
    private fun promptUpdate(context: Context, info: UpdateInfo) {
        notify(context, info)
        val activity = context as? android.app.Activity ?: return
        if (activity.isFinishing || activity.isDestroyed) return
        io.github.mohammedelsayedahmed.hopscreen.diagnostics.ActivityLog.dialog("update_available", null)
        MaterialAlertDialogBuilder(activity)
            .setTitle(info.title)
            .setMessage(
                if (info.apkUrl != null) "Download and install now?" else "No APK attached to this release -- opening its GitHub page instead.",
            )
            .setPositiveButton("Download") { _, _ ->
                io.github.mohammedelsayedahmed.hopscreen.diagnostics.ActivityLog.dialog("update_available", "download")
                if (info.apkUrl != null) downloadAndInstall(context, info.apkUrl, info) else openPage(context, info.htmlUrl)
            }
            .setNegativeButton("Later") { _, _ -> io.github.mohammedelsayedahmed.hopscreen.diagnostics.ActivityLog.dialog("update_available", "later") }
            .setOnCancelListener { io.github.mohammedelsayedahmed.hopscreen.diagnostics.ActivityLog.dialog("update_available", "cancel") }
            .show()
    }

    private fun openPage(context: Context, url: String) =
        context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))

    /**
     * Downloads [apkUrl] via DownloadManager (so it survives the dialog
     * closing and shows its own progress notification) and remembers the
     * download id. [UpdateInstallReceiver] (a manifest receiver, so it does
     * not depend on any activity or on the process staying alive) calls
     * [onDownloadComplete] when the download ends.
     */
    private fun downloadAndInstall(context: Context, apkUrl: String, info: UpdateInfo) {
        val dest = apkFile(context).apply { parentFile?.mkdirs() }
        dest.delete()
        val request = DownloadManager.Request(Uri.parse(apkUrl))
            .setTitle(info.title)
            .setDescription("Downloading Hopscreen update")
            .setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED)
            .setDestinationUri(Uri.fromFile(dest))
        val id = context.getSystemService(DownloadManager::class.java).enqueue(request)
        // commit(), not apply(): the id must be on disk if the process ends before the download does.
        pending(context).edit(commit = true) {
            putLong(KEY_ID, id)
            putString(KEY_VERSION, info.version)
        }
        logger(context).log("downloading update APK from $apkUrl id=$id")
    }

    private fun apkFile(context: Context) = File(File(context.getExternalFilesDir(null), "updates"), "update.apk")

    private fun pending(context: Context) = context.getSharedPreferences(PENDING_PREFS, Context.MODE_PRIVATE)

    /**
     * Runs when DownloadManager reports that any download of this app ended. Ignores every download
     * but the pending update. With the app on screen it starts the system installer. In the
     * background Android 10+ blocks that, so it posts a notification whose tap opens the installer.
     * The system still asks once for the "install unknown apps" grant, as before.
     */
    internal fun onDownloadComplete(context: Context, downloadId: Long) {
        val prefs = pending(context)
        val dest = apkFile(context)
        val action = decide(downloadId, prefs.getLong(KEY_ID, NO_PENDING_DOWNLOAD), dest.exists(), HopscreenApplication.inForeground)
        val version = prefs.getString(KEY_VERSION, null).orEmpty()
        if (action != InstallAction.IGNORE) prefs.edit(commit = true) { clear() }
        logger(context).log("update download $downloadId ended: $action")
        when (action) {
            InstallAction.IGNORE -> Unit
            InstallAction.OPEN_INSTALLER -> context.startActivity(installIntent(context, dest))
            InstallAction.NOTIFY_INSTALL -> post(
                context, "Update downloaded", "Hopscreen v$version is downloaded. Tap to install.",
                // An explicit intent to our own activity, which starts the installer when the user taps.
                PendingIntent.getActivity(context, 0, Intent(context, InstallUpdateActivity::class.java), PendingIntent.FLAG_IMMUTABLE),
            )
            InstallAction.NOTIFY_FAILED -> post(context, "Update download failed", "Open Hopscreen to try again.", null)
        }
    }

    /** Starts the system installer for the downloaded APK. Called from [InstallUpdateActivity], which is on screen. */
    internal fun openInstaller(context: Context) {
        val apk = apkFile(context)
        if (!apk.exists()) {
            logger(context).log("install tap: the downloaded APK is gone")
            post(context, "Update download failed", "Open Hopscreen to try again.", null)
            return
        }
        runCatching { context.startActivity(installIntent(context, apk)) }
            .onFailure { logger(context).log("install tap: the installer did not start: $it") }
    }

    private fun installIntent(context: Context, apk: File): Intent {
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", apk)
        return Intent(Intent.ACTION_VIEW)
            .setDataAndType(uri, "application/vnd.android.package-archive")
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }

    private fun notify(context: Context, info: UpdateInfo) {
        // Tapping the notification re-opens the app rather than a browser --
        // MainActivity.onCreate() runs checkIfDue() again, which re-shows the
        // download dialog since the same newer version is still out there.
        val intent = Intent(context, context.javaClass).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        post(context, info.title, "Tap to download and install", PendingIntent.getActivity(context, 0, intent, PendingIntent.FLAG_IMMUTABLE))
    }

    /** One update notification at a time: a newer state replaces the older one. */
    private fun post(context: Context, title: String, text: String, tap: PendingIntent?) {
        val manager = context.getSystemService(NotificationManager::class.java)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            manager.createNotificationChannel(
                NotificationChannel(CHANNEL_ID, "App updates", NotificationManager.IMPORTANCE_DEFAULT),
            )
        }
        val notification = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(io.github.mohammedelsayedahmed.hopscreen.R.drawable.ic_stat_hopscreen)
            .setContentTitle(title)
            .setSubText(context.getString(io.github.mohammedelsayedahmed.hopscreen.R.string.made_by))
            .setContentText(text)
            .setContentIntent(tap)
            .setAutoCancel(true)
            .build()
        manager.notify(NOTIFICATION_ID, notification)
    }
}
