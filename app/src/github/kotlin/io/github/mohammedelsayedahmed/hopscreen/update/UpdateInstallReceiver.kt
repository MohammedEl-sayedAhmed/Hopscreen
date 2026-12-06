package io.github.mohammedelsayedahmed.hopscreen.update

import android.app.DownloadManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

/**
 * Receives the end of the update download. It is declared in the manifest, so it still runs after
 * the activity that started the download is gone, and after Android ended the process. The work
 * (copying the file, reading its signature) runs on a thread, and the broadcast stays open until it ends.
 */
class UpdateInstallReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != DownloadManager.ACTION_DOWNLOAD_COMPLETE) return
        val id = intent.getLongExtra(DownloadManager.EXTRA_DOWNLOAD_ID, -1)
        val app = context.applicationContext
        val result = goAsync()
        Thread({
            try {
                UpdateChecker.onDownloadComplete(app, id)
            } finally {
                result.finish()
            }
        }, "UpdateDownloadDone").start()
    }
}
