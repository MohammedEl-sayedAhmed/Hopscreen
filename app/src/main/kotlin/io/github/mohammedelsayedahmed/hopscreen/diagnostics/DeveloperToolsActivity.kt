package io.github.mohammedelsayedahmed.hopscreen.diagnostics

import io.github.mohammedelsayedahmed.hopscreen.R
import android.app.Activity
import android.content.Intent
import android.content.res.ColorStateList
import android.os.Bundle
import android.util.Log
import android.util.TypedValue
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import io.github.mohammedelsayedahmed.hopscreen.video.CarScreen
import io.github.mohammedelsayedahmed.hopscreen.video.CarStatusPreviewActivity
import com.google.android.material.button.MaterialButton

/**
 * What's actually still useful day to day: export logs, and the interactive
 * on-phone AA preview. The early RE-phase probes (USB sniffer, ADB
 * handshake probe, raw AA TLS receiver, AA version-only probe) are
 * superseded by the real session path (AaSessionProbe) and were removed
 * from here -- their code is untouched (AaTlsReceiver.kt, AaVersionProbe.kt,
 * UsbLinkForegroundService's sniffer/ADB-probe actions) in case protocol
 * work ever needs to isolate a single rung again.
 */
class DeveloperToolsActivity : Activity() {

    companion object {
        private const val TAG = "DeveloperToolsActivity"
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val pad = dp(24)
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(pad, pad, pad, pad)
            setBackgroundColor(getColor(R.color.hopscreen_background))
        }

        root.addView(TextView(this).apply {
            text = "Developer tools"
            setTextColor(getColor(R.color.hopscreen_text_primary))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 26f)
            setPadding(0, 0, 0, dp(20))
        })

        root.addView(button("Export latest log", "devtools.export_latest_log") { exportLatestLog() })
        root.addView(button("Save log to Downloads", "devtools.save_to_downloads") { saveLogToDownloads() })
        root.addView(button("Clear logs", "devtools.clear_logs") { clearLogs() })

        root.addView(section("Car Preview: starts (or attaches to) a real Android Auto session on this " +
            "phone, with decoded video and touch, for testing without the car."))

        root.addView(button("Car Preview", "devtools.car_preview") {
            startActivity(Intent(this@DeveloperToolsActivity, io.github.mohammedelsayedahmed.hopscreen.aa.AaPreviewActivity::class.java))
        })
        root.addView(section("Car pages: each page the car shows when Android Auto is not on its screen."))
        for ((label, screen) in listOf(
            "Car page: Waiting" to CarScreen.WAITING,
            "Car page: Starting" to CarScreen.STARTING,
            "Car page: Not responding" to CarScreen.NOT_RESPONDING,
            "Car page: Closed" to CarScreen.CLOSED,
        )) {
            root.addView(button(label, "devtools.car_page_${screen.name.lowercase()}") {
                startActivity(
                    Intent(this@DeveloperToolsActivity, CarStatusPreviewActivity::class.java)
                        .putExtra(CarStatusPreviewActivity.EXTRA_PAGE, screen.name),
                )
            })
        }
        root.addView(button("Connection diagnostics", "devtools.connection_diagnostics") {
            startActivity(Intent(this@DeveloperToolsActivity, ConnectionDiagnosticsActivity::class.java))
        })

        setContentView(
            ScrollView(this).apply {
                addView(root, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
            },
        )
    }

    private fun section(text: String) = TextView(this).apply {
        this.text = text
        setTextColor(getColor(R.color.hopscreen_text_secondary))
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
        setPadding(0, dp(16), 0, dp(8))
    }

    private fun button(label: String, log: String, onClick: () -> Unit) = MaterialButton(
        this,
        null,
        com.google.android.material.R.attr.materialButtonOutlinedStyle,
    ).apply {
        text = label
        isAllCaps = false
        textSize = 15f
        setOnClickListener { ActivityLog.tap(log); onClick() }
        layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(52)).apply {
            topMargin = dp(6)
        }
        cornerRadius = dp(26)
        setTextColor(getColor(R.color.hopscreen_text_primary))
        strokeColor = ColorStateList.valueOf(getColor(R.color.hopscreen_line))
        strokeWidth = dp(1)
        rippleColor = ColorStateList.valueOf(getColor(R.color.hopscreen_ripple))
    }

    private fun dp(value: Int): Int =
        TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, value.toFloat(), resources.displayMetrics).toInt()

    private fun exportLatestLog() {
        // Every subsystem's DiagnosticLogger now writes into the one shared,
        // already-interleaved current log file -- nothing to merge anymore.
        val logger = DiagnosticLogger(this, "app")
        val file = logger.latestLogFile()
        if (!file.exists() || file.length() == 0L) {
            Toast.makeText(this, "No logs yet", Toast.LENGTH_LONG).show()
            return
        }
        Log.i(TAG, "exportLatestLog: sharing ${file.name} (${file.length()} bytes)")
        Toast.makeText(this, "Sharing ${file.name}", Toast.LENGTH_SHORT).show()
        startActivity(
            Intent.createChooser(
                logger.shareFileIntent(file),
                "Share Hopscreen logs",
            )
        )
    }

    private fun clearLogs() {
        DiagnosticLogger.clearAll(this)
        Toast.makeText(this, "Logs cleared", Toast.LENGTH_SHORT).show()
    }

    private fun saveLogToDownloads() {
        val logger = DiagnosticLogger(this, "app")
        val file = logger.latestLogFile()
        if (!file.exists() || file.length() == 0L) {
            Toast.makeText(this, "No logs yet", Toast.LENGTH_LONG).show()
            return
        }
        val name = logger.saveToDownloads(file)
        Toast.makeText(
            this,
            if (name != null) "Saved $name to Downloads" else "Save failed",
            Toast.LENGTH_LONG,
        ).show()
    }
}
