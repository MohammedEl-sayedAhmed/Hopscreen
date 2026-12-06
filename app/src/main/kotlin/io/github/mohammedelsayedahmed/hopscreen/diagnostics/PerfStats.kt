package io.github.mohammedelsayedahmed.hopscreen.diagnostics

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.util.TypedValue
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.TextView
import io.github.mohammedelsayedahmed.hopscreen.settings.AppSettings

/**
 * Lightweight, purely-local instrumentation of the two video pipelines this
 * app already runs (CarbitLink mirror encode, and the AA receiver's decode).
 * No protocol bytes here -- this only counts and times frames the app itself
 * already produces/consumes, same as any app's own FPS counter.
 */
internal class FrameRateCounter {
    private var windowStart = 0L
    private var count = 0
    private var bytes = 0L
    @Volatile var fps = 0f
    @Volatile var kbps = 0f
    /** Every frame since the app started, so a drive log ends with one decoded-versus-shown ratio. */
    @Volatile var total = 0L

    @Synchronized
    fun record(size: Int, now: Long = System.currentTimeMillis()) {
        if (windowStart == 0L) windowStart = now
        count++
        total++
        bytes += size
        val elapsed = now - windowStart
        if (elapsed >= 1000) {
            fps = count * 1000f / elapsed
            kbps = bytes * 8f / elapsed // bytes/ms * 8 = kbit/s
            windowStart = now
            count = 0
            bytes = 0
        }
    }
}

/**
 * Counts decoder outputs that come less than [gapNs] after the one before. Such a bunch is what a
 * TextureView loses: it draws once per refresh and keeps only the newest frame (#41).
 */
internal class BunchCounter(private val gapNs: Long = 8_000_000L) {
    private var lastNs = 0L
    @Volatile var total = 0L

    @Synchronized
    fun record(nowNs: Long) {
        if (lastNs != 0L && nowNs - lastNs < gapNs) total++
        lastNs = nowNs
    }
}

object PerfStats {
    private val mirror = FrameRateCounter()
    private val aa = FrameRateCounter()
    // #41: the steps between an Android Auto frame arriving and a car frame leaving, so a slow
    // step shows in the log: decoded by the phone, then shown in the car view (which the encoder
    // reads).
    private val aaDecoded = FrameRateCounter()
    private val aaShown = FrameRateCounter()
    private val aaBunched = BunchCounter()
    @Volatile var mirrorFramesDropped = 0L
    @Volatile var aaReconnects = 0
    /** AA frames thrown away because the decoder had no free input buffer. */
    @Volatile var aaDecoderMisses = 0L

    fun recordMirrorFrame(size: Int) = mirror.record(size)
    fun recordAaFrame(size: Int) = aa.record(size)
    fun recordAaDecoded() = aaDecoded.record(0)
    /** A frame the phone's compositor reported as shown on the car view (the encoder reads that view). */
    fun recordAaShown() = aaShown.record(0)
    fun recordAaDecodedAt(nowNs: Long = System.nanoTime()) {
        aaDecoded.record(0)
        aaBunched.record(nowNs)
    }
    fun aaDecodedTotal(): Long = aaDecoded.total
    /** Every AA frame that went into a live decoder since the app started (#83 stall check). */
    fun aaFedTotal(): Long = aa.total

    /**
     * `AA 30fps/1200kbps decoded 30fps shown 29fps | total decoded 5200 shown 5190 bunched 40`.
     * A step with no frames yet is left out. The totals count every frame since the app started.
     */
    internal fun aaPart(
        aaFps: Float, aaKbps: Float, decodedFps: Float, shownFps: Float,
        decodedTotal: Long = 0, shownTotal: Long = 0, bunchedTotal: Long = 0,
    ): String =
        buildString {
            append("AA ${aaFps.toInt()}fps/${aaKbps.toInt()}kbps")
            if (decodedFps > 0) append(" decoded ${decodedFps.toInt()}fps")
            if (shownFps > 0) append(" shown ${shownFps.toInt()}fps")
            if (decodedTotal > 0) {
                append(" | total decoded $decodedTotal")
                if (shownTotal > 0) append(" shown $shownTotal")
                append(" bunched $bunchedTotal")
            }
        }

    fun summary(): String {
        val parts = mutableListOf<String>()
        if (mirror.fps > 0) parts += "Mirror ${mirror.fps.toInt()}fps/${mirror.kbps.toInt()}kbps"
        if (aa.fps > 0) parts += aaPart(aa.fps, aa.kbps, aaDecoded.fps, aaShown.fps, aaDecoded.total, aaShown.total, aaBunched.total)
        if (mirrorFramesDropped > 0) parts += "dropped $mirrorFramesDropped"
        if (aaReconnects > 0) parts += "AA reconnects $aaReconnects"
        if (aaDecoderMisses > 0) parts += "AA decoder misses $aaDecoderMisses"
        return if (parts.isEmpty()) "No active stream" else parts.joinToString("  ")
    }

    /**
     * Adds a small translucent HUD to [root] when Settings > Debug >
     * "On-screen debug overlay" is on -- works the same on the phone
     * (MainActivity, AaPreviewActivity) and the car (AaCarPresentation),
     * ticking every 500ms while attached.
     */
    fun attachHud(context: Context, root: FrameLayout) {
        if (!AppSettings.debugOverlay(context)) return
        val text = TextView(context).apply {
            setTextColor(0xFF9AFF9A.toInt())
            setBackgroundColor(0x99000000.toInt())
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f)
            setPadding(dp(context, 6), dp(context, 2), dp(context, 6), dp(context, 2))
        }
        val handler = Handler(Looper.getMainLooper())
        val tick = object : Runnable {
            override fun run() {
                text.text = summary()
                handler.postDelayed(this, 500)
            }
        }
        text.addOnAttachStateChangeListener(object : View.OnAttachStateChangeListener {
            override fun onViewAttachedToWindow(v: View) { tick.run() }
            override fun onViewDetachedFromWindow(v: View) { handler.removeCallbacks(tick) }
        })
        root.addView(text, FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, android.view.Gravity.TOP or android.view.Gravity.END))
    }

    private fun dp(context: Context, v: Int) =
        TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v.toFloat(), context.resources.displayMetrics).toInt()
}
