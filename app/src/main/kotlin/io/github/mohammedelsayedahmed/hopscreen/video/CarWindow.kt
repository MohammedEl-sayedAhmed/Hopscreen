package io.github.mohammedelsayedahmed.hopscreen.video

import android.app.Presentation
import android.content.Context
import android.graphics.Color
import android.os.Build
import android.os.Bundle
import android.util.DisplayMetrics
import android.view.Display
import android.widget.FrameLayout
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.setViewTreeLifecycleOwner
import androidx.savedstate.SavedStateRegistryController
import androidx.savedstate.SavedStateRegistryOwner
import androidx.savedstate.setViewTreeSavedStateRegistryOwner
import io.github.mohammedelsayedahmed.hopscreen.link.TouchPoint

/** The size and the density that a window is laid out for. */
internal data class CarWindowShape(val width: Int, val height: Int, val dpi: Int) {
    /**
     * True when the window that was made for this shape can stay on a display that now has the shape [display].
     * Only a new size or density needs a new window, because our views keep sizes in px of the old density.
     * A new encoder surface, page or language does not.
     */
    fun canStay(showing: Boolean, display: CarWindowShape) = showing && this == display

    val widthDp get() = width * DisplayMetrics.DENSITY_DEFAULT / dpi
    val heightDp get() = height * DisplayMetrics.DENSITY_DEFAULT / dpi

    /** The nearest point on the screen. Some touches come from just past the last pixel, where no view is. */
    fun inside(point: TouchPoint) = point.copy(x = point.x.coerceIn(0f, width - 1f), y = point.y.coerceIn(0f, height - 1f))

    companion object {
        @Suppress("DEPRECATION") // The replacement needs Android 11, and a virtual display has no system bars.
        fun of(display: Display) = of(DisplayMetrics().also(display::getRealMetrics))

        fun of(metrics: DisplayMetrics) = CarWindowShape(metrics.widthPixels, metrics.heightPixels, metrics.densityDpi)
    }
}

/**
 * The one window of the new car screen (#241): Android Auto's video at the bottom, our [layer] above it.
 * [onStale] runs when the display changes.
 *
 * On Android 10 and 11, [getContext] can still have the size and the density of the display from before. Views need
 * a context for [shape].
 */
internal class CarWindow(
    context: Context,
    display: Display,
    val shape: CarWindowShape,
    private val onStale: () -> Unit,
) : Presentation(context, display) {
    lateinit var layer: CarLayer
        private set
    private lateinit var root: FrameLayout
    private val owner = ComposeOwner()

    /** Android Auto's video, or null while no session shows. A new view gets a new surface. */
    var videoView: AaVideoView? = null
        set(value) {
            if (field === value) return
            // The old one first: its decoder must end before the next one starts.
            field?.let(root::removeView)
            field = value
            value?.let { root.addView(it, 0) }
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        root = FrameLayout(context).apply { setBackgroundColor(Color.BLACK) }
        layer = CarLayer(context)
        root.addView(layer)
        window?.decorView?.let {
            it.setViewTreeLifecycleOwner(owner)
            it.setViewTreeSavedStateRegistryOwner(owner)
        }
        setContentView(root)
    }

    /**
     * Android 10 and 11 cancel a `Presentation` whose resources do not match the display. After a new size, Android
     * hands out the old resources again, so every new window would cancel itself too. [onDisplayChanged] already
     * brings the right window, and the end of the car link uses [dismiss].
     */
    override fun cancel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) super.cancel()
    }

    override fun onStart() {
        super.onStart()
        owner.moveTo(Lifecycle.State.RESUMED)
    }

    override fun onStop() {
        owner.moveTo(Lifecycle.State.DESTROYED)
        super.onStop()
    }

    /** A window that Android refused keeps its display listener, so only a window that shows may ask for a new one. */
    override fun onDisplayChanged() {
        if (isShowing) onStale()
    }

    /** Compose looks for a lifecycle and a saved state in the window's views. An activity brings both, a `Presentation` has none. */
    private class ComposeOwner : SavedStateRegistryOwner {
        private val registry = LifecycleRegistry(this)
        private val saved = SavedStateRegistryController.create(this).apply { performRestore(null) }
        override val lifecycle: Lifecycle get() = registry
        override val savedStateRegistry get() = saved.savedStateRegistry

        fun moveTo(state: Lifecycle.State) {
            registry.currentState = state
        }
    }
}
