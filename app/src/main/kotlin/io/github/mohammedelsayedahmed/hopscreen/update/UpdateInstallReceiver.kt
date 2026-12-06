package io.github.mohammedelsayedahmed.hopscreen.update

import android.app.DownloadManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

/**
 * Receives the end of the update download. It is declared in the manifest, so it still runs after
 * the activity that started the download is gone, and after Android ended the process.
 */
class UpdateInstallReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != DownloadManager.ACTION_DOWNLOAD_COMPLETE) return
        UpdateChecker.onDownloadComplete(context, intent.getLongExtra(DownloadManager.EXTRA_DOWNLOAD_ID, -1))
    }
}
