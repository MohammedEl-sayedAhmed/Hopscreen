package io.github.mohammedelsayedahmed.hopscreen.carui

import android.annotation.SuppressLint
import android.app.Activity
import android.appwidget.AppWidgetHost
import android.appwidget.AppWidgetHostView
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProviderInfo
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.util.SizeF
import android.view.MotionEvent
import android.view.View
import android.widget.RemoteViews
import androidx.core.content.edit
import io.github.mohammedelsayedahmed.hopscreen.settings.AppSettings

/**
 * The phone's widget that the driver chose for Home (#262, AgDR-0037). Hopscreen hosts it as a home screen does: the
 * widget's own app draws it and keeps it up to date. Hopscreen reads nothing of what it shows, and writes none of it
 * into a log.
 *
 * Android keeps the widgets of a host over a restart of the phone and over an update of the app, so only the number of
 * the widget is stored. All calls come from the main thread, but for [hosted], [state] and [offers], which only read.
 */
internal object HomeWidget {
    /** The name of the chosen widget, as `package/class`. It stands in the settings part of the log. */
    const val KEY = "car_home_widget"

    /** The number that Android gave the chosen widget. */
    const val KEY_ID = "car_home_widget_id"

    /** True after the car saw nothing of the chosen widget. */
    const val KEY_SILENT = "car_home_widget_silent"

    /** The number of a new widget while its own setup page is open. Until that ends well, the old choice stays. */
    const val KEY_SETUP_ID = "car_home_widget_setup_id"

    /** Ours among the widget hosts of this app. Android stores it with the widget, so it never changes. */
    const val HOST_ID = 262

    /** The request number of a widget's own setup page. */
    const val SETUP_REQUEST = 262

    /** A widget that drew nothing after this time gets the sentence on the phone. One that draws later still shows. */
    const val SILENT_AFTER_MS = 10_000L

    /** The widget of Home, while Android still has it for Hopscreen. [shape] is what it says about its size. */
    class Hosted(val id: Int, val info: AppWidgetProviderInfo, val shape: WidgetShape)

    /** A widget that the driver can choose. */
    class Choice(val offer: WidgetOffer, val info: AppWidgetProviderInfo)

    private var host: Host? = null
    private var listeners = 0

    /** The host needs a context that outlives every window. A view of a widget needs the context of its own window. */
    private fun host(context: Context) = host ?: Host(context.applicationContext).also { host = it }

    private fun manager(context: Context) = AppWidgetManager.getInstance(context.applicationContext)

    private fun storedId(context: Context, key: String = KEY_ID) = AppSettings.sharedPreferences(context).getInt(key, NO_ID)

    /** Null when the widget's app is gone, or when Android took the widget away. */
    private fun info(context: Context, id: Int): AppWidgetProviderInfo? = runCatching { manager(context).getAppWidgetInfo(id) }.getOrNull()

    fun hosted(context: Context): Hosted? {
        val id = storedId(context).takeIf { it != NO_ID } ?: return null
        val info = info(context, id) ?: return null
        // Android gives the sizes in px of the context that asked.
        val density = context.applicationContext.resources.displayMetrics.density
        // A largest size counts only in a direction in which the widget can change its size.
        fun changes(direction: Int) = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && info.resizeMode and direction != 0
        return Hosted(
            id, info,
            WidgetShape.ofPixels(
                density, info.minWidth, info.minHeight,
                if (changes(AppWidgetProviderInfo.RESIZE_HORIZONTAL)) info.maxResizeWidth else 0,
                if (changes(AppWidgetProviderInfo.RESIZE_VERTICAL)) info.maxResizeHeight else 0,
            ),
        )
    }

    fun state(context: Context): WidgetState {
        val stored = AppSettings.sharedPreferences(context)
        return WidgetState.of(chosen = stored.contains(KEY_ID), bound = hosted(context) != null, silent = stored.getBoolean(KEY_SILENT, false))
    }

    /** Every widget for a home screen that an app on this phone offers. It reads the names from each app, so it is slow. */
    fun offers(context: Context): List<Choice> {
        val all = runCatching { manager(context).installedProviders }.getOrNull().orEmpty()
        return all.filter { it.widgetCategory and AppWidgetProviderInfo.WIDGET_CATEGORY_HOME_SCREEN != 0 }.map { Choice(offer(context, it), it) }
    }

    /** The names of a widget and of its app, in the phone's language. */
    fun offer(context: Context, info: AppWidgetProviderInfo): WidgetOffer {
        val packages = context.packageManager
        val name = info.provider.packageName
        val app = runCatching { packages.getApplicationLabel(packages.getApplicationInfo(name, 0)).toString() }.getOrDefault(name)
        return WidgetOffer(name, info.provider.className, app, info.loadLabel(packages).orEmpty())
    }

    /** A number for a widget that the driver just chose, or null on a phone without widgets. [bind] or [drop] must follow. */
    fun newId(context: Context): Int? = runCatching { host(context).allocateAppWidgetId() }.getOrNull()?.takeIf { it != NO_ID }

    /** True when Android gave [provider] to Hopscreen without a question. Else [question] asks the driver. */
    fun bind(context: Context, id: Int, provider: ComponentName): Boolean =
        runCatching { manager(context).bindAppWidgetIdIfAllowed(id, provider) }.getOrDefault(false)

    /** Android's own question, if Hopscreen may show the widget. The answer is the result of this page. */
    fun question(id: Int, provider: ComponentName): Intent = Intent(AppWidgetManager.ACTION_APPWIDGET_BIND)
        .putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, id)
        .putExtra(AppWidgetManager.EXTRA_APPWIDGET_PROVIDER, provider)

    /** Android refused [id], or the driver did. */
    fun drop(context: Context, id: Int) {
        runCatching { host(context).deleteAppWidgetId(id) }
    }

    /**
     * Deletes the numbers that no choice uses. One can stay behind when the page on the phone ends during Android's
     * question. Call it only while no question is open.
     */
    fun dropLeftOvers(context: Context) {
        val used = setOf(storedId(context), storedId(context, KEY_SETUP_ID))
        val all = runCatching { host(context).appWidgetIds }.getOrNull() ?: return
        for (id in all) if (id !in used) drop(context, id)
    }

    /**
     * The driver chose [provider], and Android gave it to Hopscreen as [id]. It becomes the widget of Home now, or after
     * its own setup page.
     */
    fun take(activity: Activity, id: Int, provider: ComponentName) {
        val info = info(activity, id)
        if (info != null && needsSetup(info)) openSetup(activity, id) else choose(activity, id, provider)
    }

    /** [id] is bound to [provider], and it is the widget of Home from now on. The one from before goes away. */
    fun choose(context: Context, id: Int, provider: ComponentName) {
        val old = storedId(context)
        AppSettings.sharedPreferences(context).edit {
            putString(KEY, provider.flattenToString())
            putInt(KEY_ID, id)
            remove(KEY_SILENT)
        }
        if (old != NO_ID && old != id) drop(context, old)
    }

    /** "None": Home shows no widget. */
    fun forget(context: Context) {
        val old = storedId(context)
        AppSettings.sharedPreferences(context).edit {
            remove(KEY)
            remove(KEY_ID)
            remove(KEY_SILENT)
        }
        if (old != NO_ID) drop(context, old)
    }

    /** True when the widget must first ask the driver something, such as the town, on a page of its own. */
    private fun needsSetup(info: AppWidgetProviderInfo): Boolean {
        if (info.configure == null) return false
        return Build.VERSION.SDK_INT < Build.VERSION_CODES.S || info.widgetFeatures and AppWidgetProviderInfo.WIDGET_FEATURE_CONFIGURATION_OPTIONAL == 0
    }

    /**
     * Opens the widget's own setup page. The host starts it, because another app may not. The answer comes to [activity]
     * with [SETUP_REQUEST], and [setupEnded] takes it. A page that does not open counts as one that was not finished.
     */
    private fun openSetup(activity: Activity, id: Int) {
        val before = storedId(activity, KEY_SETUP_ID)
        // Stored, because Android can end the app while the other app's page is in front.
        AppSettings.sharedPreferences(activity).edit { putInt(KEY_SETUP_ID, id) }
        if (before != NO_ID && before != id) drop(activity, before)
        runCatching { host(activity).startAppWidgetConfigureActivityForResult(activity, id, 0, SETUP_REQUEST, null) }
            .onFailure { setupEnded(activity, finished = false) }
    }

    /** The driver left the setup page. A widget whose setup was not [finished] is no choice, so the one from before stays. */
    fun setupEnded(context: Context, finished: Boolean) {
        val id = storedId(context, KEY_SETUP_ID).takeIf { it != NO_ID } ?: return
        AppSettings.sharedPreferences(context).edit { remove(KEY_SETUP_ID) }
        val provider = if (finished) info(context, id)?.provider else null
        if (provider != null) choose(context, id, provider) else drop(context, id)
    }

    /** The car saw [something] of the widget [id], or nothing of it for [SILENT_AFTER_MS]. */
    fun showed(context: Context, id: Int, something: Boolean) {
        val stored = AppSettings.sharedPreferences(context)
        if (storedId(context) != id || stored.getBoolean(KEY_SILENT, false) == !something) return
        stored.edit { if (something) remove(KEY_SILENT) else putBoolean(KEY_SILENT, true) }
    }

    /** The view of the widget, for the window of [context]. Null when Android has no widgets, or no longer this one. */
    fun view(context: Context, widget: Hosted): WidgetView? =
        runCatching { host(context).createView(context, widget.id, widget.info) as? WidgetView }.getOrNull()

    /**
     * Tells the widget's app the size of its place in dp, so that it draws the form for this size. Only a new size is
     * told: the app draws again after each call.
     */
    fun tellSize(context: Context, id: Int, widthDp: Int, heightDp: Int) {
        runCatching {
            val manager = manager(context)
            val old = manager.getAppWidgetOptions(id)
            val same = SIZE_KEYS.withIndex().all { (i, key) -> old.getInt(key) == if (i < 2) widthDp else heightDp }
            if (same) return
            manager.updateAppWidgetOptions(id, Bundle().apply {
                SIZE_KEYS.forEachIndexed { i, key -> putInt(key, if (i < 2) widthDp else heightDp) }
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                    putParcelableArrayList(AppWidgetManager.OPTION_APPWIDGET_SIZES, arrayListOf(SizeF(widthDp.toFloat(), heightDp.toFloat())))
                }
            })
        }
    }

    /** A widget's app sends new pictures only to a host that listens. Each call needs one [stopListening]. */
    fun listen(context: Context) {
        if (listeners++ == 0) runCatching { host(context).startListening() }
    }

    /** No view may be in use when the last listener ends: the host forgets all of them, and they get no more drawings. */
    fun stopListening() {
        if (listeners == 0 || --listeners > 0) return
        host?.let {
            runCatching { it.stopListening() }
            // The host keeps the last view of each widget, and with it the window of a car link that ended.
            it.forgetViews()
        }
    }

    private const val NO_ID = AppWidgetManager.INVALID_APPWIDGET_ID
    private val SIZE_KEYS = listOf(
        AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH, AppWidgetManager.OPTION_APPWIDGET_MAX_WIDTH,
        AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT, AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT,
    )

    private class Host(context: Context) : AppWidgetHost(context, HOST_ID) {
        override fun onCreateView(context: Context, appWidgetId: Int, appWidget: AppWidgetProviderInfo?): AppWidgetHostView = WidgetView(context)

        fun forgetViews() = clearViews()
    }
}

/**
 * The view that a widget's app fills. It takes no touch: a button of the widget would open its app on the phone.
 * [shows] is true while the widget shows something of its own. Android's own pictures do not count: its error text,
 * its grey picture for an app that is stopped or paused, and the widget's waiting picture from before its first drawing.
 */
internal class WidgetView(context: Context) : AppWidgetHostView(context) {
    /** Hears each change of [shows]. */
    var onShows: ((Boolean) -> Unit)? = null
    var shows = false
        private set
    private var content: RemoteViews? = null
    private var error: View? = null

    override fun setAppWidget(appWidgetId: Int, info: AppWidgetProviderInfo?) {
        super.setAppWidget(appWidgetId, info)
        // Android puts an edge of its own around a widget. Here the box is the edge.
        setPadding(0, 0, 0, 0)
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        inWindows += this
    }

    override fun onDetachedFromWindow() {
        inWindows -= this
        super.onDetachedFromWindow()
    }

    /**
     * Android's host tells only the newest view of a widget. Home can stand in two windows at once, in the car and in a
     * preview on the phone. So the view that hears of a new picture passes it on to the others.
     */
    override fun updateAppWidget(remoteViews: RemoteViews?) {
        take(remoteViews)
        for (other in inWindows.toList()) if (other !== this && other.appWidgetId == appWidgetId) other.take(remoteViews)
    }

    private fun take(remoteViews: RemoteViews?) {
        content = remoteViews
        super.updateAppWidget(remoteViews)
        look()
    }

    /** In place of Android's error text, which the driver must never see. */
    override fun getErrorView(): View = View(context).also {
        error = it
        // Android can ask for it later too, in a layout.
        post(::look)
    }

    private fun look() {
        val own = content.let { it != null && it.`package` != ANDROID } && (error == null || getChildAt(0) !== error)
        if (own == shows) return
        shows = own
        onShows?.invoke(own)
    }

    override fun onInterceptTouchEvent(event: MotionEvent) = true

    @SuppressLint("ClickableViewAccessibility") // Nothing here can be clicked.
    override fun onTouchEvent(event: MotionEvent) = false

    private companion object {
        /** The package of the pictures that Android itself puts in the place of a widget. */
        const val ANDROID = "android"

        /** The views that stand in a window now. Only the main thread changes it. */
        val inWindows = mutableSetOf<WidgetView>()
    }
}
