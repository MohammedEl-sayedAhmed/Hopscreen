package io.github.mohammedelsayedahmed.hopscreen.diagnostics

import io.github.mohammedelsayedahmed.hopscreen.R
import android.app.Activity
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.util.TypedValue
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import io.github.mohammedelsayedahmed.hopscreen.connection.ConnectionSnapshot
import io.github.mohammedelsayedahmed.hopscreen.connection.ConnectionStateHolder

/**
 * Live view of [ConnectionStateHolder] — phase, accessory identity, byte
 * counters, last error, reconnect attempts. Meant to be glanced at while
 * actually plugged into the car, instead of pulling adb logcat.
 */
class ConnectionDiagnosticsActivity : Activity() {

    private lateinit var statusView: TextView
    private val mainHandler = Handler(Looper.getMainLooper())

    private val listener: (ConnectionSnapshot) -> Unit = { snapshot ->
        mainHandler.post { render(snapshot) }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        statusView = TextView(this).apply {
            setTextColor(getColor(R.color.hopscreen_text_primary))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
            setLineSpacing(dp(6).toFloat(), 1f)
        }
        val pad = dp(24)
        setContentView(LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(pad, pad, pad, pad)
            // Android 16 draws every window edge to edge, so add the system bar sizes to the padding.
            ViewCompat.setOnApplyWindowInsetsListener(this) { v, insets ->
                val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout())
                v.setPadding(pad + bars.left, pad + bars.top, pad + bars.right, pad + bars.bottom)
                WindowInsetsCompat.CONSUMED
            }
            setBackgroundColor(getColor(R.color.hopscreen_background))
            addView(TextView(this@ConnectionDiagnosticsActivity).apply {
                text = "Connection diagnostics"
                setTextColor(getColor(R.color.hopscreen_text_primary))
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 26f)
                setPadding(0, 0, 0, dp(20))
            })
            addView(statusView)
        })
        render(ConnectionStateHolder.snapshot)
    }

    private fun dp(value: Int): Int =
        TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, value.toFloat(), resources.displayMetrics).toInt()

    override fun onResume() {
        super.onResume()
        ConnectionStateHolder.addListener(listener)
        render(ConnectionStateHolder.snapshot)
    }

    override fun onPause() {
        ConnectionStateHolder.removeListener(listener)
        super.onPause()
    }

    private fun render(snapshot: ConnectionSnapshot) {
        statusView.text = buildString {
            appendLine("Phase: ${snapshot.phase}")
            appendLine("Accessory: ${snapshot.accessoryManufacturer ?: "-"} / ${snapshot.accessoryModel ?: "-"}")
            appendLine("Bytes read: ${snapshot.bytesRead}")
            appendLine("Bytes written: ${snapshot.bytesWritten}")
            appendLine("Reconnect attempts: ${snapshot.reconnectAttempts}")
            appendLine("Last error: ${snapshot.lastError ?: "-"}")
        }
    }
}
