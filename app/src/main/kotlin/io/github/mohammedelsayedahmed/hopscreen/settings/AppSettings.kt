package io.github.mohammedelsayedahmed.hopscreen.settings

import io.github.mohammedelsayedahmed.hopscreen.diagnostics.BuildIdentity
import io.github.mohammedelsayedahmed.hopscreen.drive.TripCost
import io.github.mohammedelsayedahmed.hopscreen.prayer.AsrRule
import io.github.mohammedelsayedahmed.hopscreen.prayer.PrayerMethod
import io.github.mohammedelsayedahmed.hopscreen.wireless.RememberedCar
import android.content.Context
import androidx.core.content.edit
import androidx.preference.PreferenceManager

/**
 * Typed reads and writes of the app's settings. The Advanced screens (ui/AdvancedScreens.kt and
 * ui/DeveloperToolsScreen.kt) edit these keys; the keys are stored values, so a key changes only
 * with a one-time move.
 */
object AppSettings {

    enum class ResolutionMode { AUTO, CUSTOM }
    enum class AaAudioRoute(val stored: String) { BT_PREFERRED("bt_preferred"), DEVICE_ONLY("device_only"), PHONE_DIRECT("phone_direct") }
    enum class CarOrientation(val stored: String) { AUTO("auto"), LANDSCAPE("landscape"), PORTRAIT("portrait") }
    enum class AaFillMode { FIT, FILL }

    // The value in effect for a setting that has no stored value. The readers below and
    // PROFILE_DEFAULTS use these, so a default is written once.
    private const val DEFAULT_RESOLUTION_MODE = "auto"
    private const val DEFAULT_CAR_ORIENTATION = "auto"
    private const val DEFAULT_FRAME_RATE = 30
    private const val DEFAULT_BITRATE_KBPS = 6000
    private const val DEFAULT_DPI_AUTO = true
    private const val DEFAULT_DPI_MANUAL = 160
    private const val DEFAULT_UI_SIZE = "small"
    private const val DEFAULT_AUTO_CROP = true
    private const val DEFAULT_PICTURE_SIZE = "auto"
    private const val DEFAULT_FILL_MODE = "fit"
    private const val DEFAULT_AUDIO_ROUTE = "phone_direct"
    private const val USAGE_COUNTS = "usage_counts"

    /**
     * The value in effect for every key that a car profile keeps, when nothing is stored.
     * A custom width or height has no default: an empty value reads as not set.
     */
    internal val PROFILE_DEFAULTS: Map<String, Any> = mapOf(
        "car_orientation" to DEFAULT_CAR_ORIENTATION,
        "video_resolution_mode" to DEFAULT_RESOLUTION_MODE,
        "video_resolution_custom_width" to "",
        "video_resolution_custom_height" to "",
        "video_frame_rate" to DEFAULT_FRAME_RATE.toString(),
        "video_bitrate_kbps" to DEFAULT_BITRATE_KBPS.toString(),
        "video_dpi_auto" to DEFAULT_DPI_AUTO,
        "video_dpi_manual" to DEFAULT_DPI_MANUAL.toString(),
        KEY_UI_SIZE to DEFAULT_UI_SIZE,
        "aa_fill_mode" to DEFAULT_FILL_MODE,
        "aa_auto_crop" to DEFAULT_AUTO_CROP,
        "aa_picture_size" to DEFAULT_PICTURE_SIZE,
        "aa_audio_route" to DEFAULT_AUDIO_ROUTE,
    )

    /** Internal so that the update settings of the GitHub flavor (settings/UpdateSettings.kt) can read it. */
    internal fun prefs(context: Context) =
        PreferenceManager.getDefaultSharedPreferences(context)

    fun setupComplete(context: Context): Boolean = prefs(context).getBoolean("setup_complete", false)
    fun setSetupComplete(context: Context, value: Boolean) = prefs(context).edit().putBoolean("setup_complete", value).apply()
    fun devModeConfirmed(context: Context): Boolean = prefs(context).getBoolean("dev_mode_confirmed", false)
    fun setDevModeConfirmed(context: Context, value: Boolean) = prefs(context).edit().putBoolean("dev_mode_confirmed", value).apply()
    fun carConnectedOnce(context: Context): Boolean = prefs(context).getBoolean("car_connected_once", false)
    fun setCarConnectedOnce(context: Context) = prefs(context).edit().putBoolean("car_connected_once", true).apply()

    /**
     * The usage counts switch (docs/agdr/AgDR-0019-usage-counts-aptabase.md). Null until the user closes the
     * first-start notice: then the app counts nothing. After the notice, true for on and false for off.
     */
    fun usageCounts(context: Context): Boolean? =
        prefs(context).takeIf { it.contains(USAGE_COUNTS) }?.getBoolean(USAGE_COUNTS, false)

    /** "OK" on the first-start notice sets true; the Settings switch sets either value (#166). */
    fun setUsageCounts(context: Context, on: Boolean) = prefs(context).edit().putBoolean(USAGE_COUNTS, on).apply()

    /**
     * Calls [onChange] on the main thread after each change of the usage counts switch, so the notice and the
     * Settings row show the same value. Returns the call that stops the watch.
     */
    fun watchUsageCounts(context: Context, onChange: (Boolean?) -> Unit): () -> Unit {
        val p = prefs(context)
        // The preferences keep only a weak reference: the returned call holds this one while the watch runs.
        val listener = android.content.SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
            if (key == USAGE_COUNTS) onChange(usageCounts(context))
        }
        p.registerOnSharedPreferenceChangeListener(listener)
        return { p.unregisterOnSharedPreferenceChangeListener(listener) }
    }

    /** The car's voice button opens the assistant in Android Auto (docs/agdr/AgDR-0023-wheel-voice-button.md). */
    fun wheelVoiceButton(context: Context): Boolean = prefs(context).getBoolean("wheel_voice_button", false)
    fun setWheelVoiceButton(context: Context, on: Boolean) = prefs(context).edit().putBoolean("wheel_voice_button", on).apply()

    fun wirelessCar(context: Context): RememberedCar? {
        val p = prefs(context)
        val address = p.getString("wireless_car_address", null) ?: return null
        return RememberedCar(p.getString("wireless_car_name", null) ?: address, address)
    }

    fun setWirelessCar(context: Context, car: RememberedCar?) = prefs(context).edit()
        .putString("wireless_car_name", car?.name).putString("wireless_car_address", car?.address).apply()

    fun resolutionMode(context: Context): ResolutionMode =
        when (prefs(context).getString("video_resolution_mode", DEFAULT_RESOLUTION_MODE)) {
            "custom" -> ResolutionMode.CUSTOM
            else -> ResolutionMode.AUTO
        }

    /** Only meaningful when [resolutionMode] is CUSTOM; null falls back to AUTO behavior. */
    fun customResolution(context: Context): Pair<Int, Int>? {
        val w = prefs(context).getString("video_resolution_custom_width", null)?.toIntOrNull()
        val h = prefs(context).getString("video_resolution_custom_height", null)?.toIntOrNull()
        return if (w != null && h != null) w to h else null
    }

    /**
     * Shape of the actual head unit panel -- picks which AA resolution set
     * is valid. Defaults to AUTO, which goes by what the car itself reported
     * in its `CONFIG_CAPTURE` ([io.github.mohammedelsayedahmed.hopscreen.link.CarScreenInfo]); the
     * manual landscape/portrait options stay for when that hasn't happened
     * yet (e.g. the on-phone preview before ever connecting to a car) or the
     * car is wrong/unavailable.
     */
    fun carOrientation(context: Context): CarOrientation =
        when (prefs(context).getString("car_orientation", DEFAULT_CAR_ORIENTATION)) {
            "landscape" -> CarOrientation.LANDSCAPE
            "portrait" -> CarOrientation.PORTRAIT
            else -> CarOrientation.AUTO
        }

    fun frameRate(context: Context): Int =
        prefs(context).getString("video_frame_rate", DEFAULT_FRAME_RATE.toString())?.toIntOrNull() ?: DEFAULT_FRAME_RATE

    fun videoBitrateKbps(context: Context): Int =
        prefs(context).getString("video_bitrate_kbps", DEFAULT_BITRATE_KBPS.toString())?.toIntOrNull() ?: DEFAULT_BITRATE_KBPS

    /** Stored key of [UiSize]. A stored value: it never changes. */
    const val KEY_UI_SIZE = "aa_ui_size"

    /**
     * How large Android Auto draws (AgDR-0027). [dpiAt720] is the density when the area that
     * Android Auto draws in has a short side of 720 px. dp = px * 160 / density, so that side gets about 650, 541 or 450 dp. Large must not go
     * below 450 dp: under that, Android Auto can change the density by itself. SMALL is the default.
     * MEDIUM is the look from before the sizes on 1280x720 and 1920x1080 screens.
     */
    enum class UiSize(val stored: String, val dpiAt720: Int) { SMALL("small", 177), MEDIUM("medium", 213), LARGE("large", 256) }

    /** The chosen size. It applies only while [videoDpiAuto] is true. */
    fun uiSize(context: Context): UiSize {
        val stored = prefs(context).getString(KEY_UI_SIZE, DEFAULT_UI_SIZE)
        return UiSize.values().firstOrNull { it.stored == stored } ?: UiSize.SMALL
    }

    /** What the driver chose: a [size], or the typed number [dpi] when there is none. */
    data class SizeChoice(val size: UiSize?, val dpi: Int) {
        /** For the log. */
        val name get() = size?.stored ?: "number"

        /** See [videoDpi]. */
        fun density(width: Int, height: Int) = if (size != null) autoVideoDpi(width, height, size) else dpi
    }

    fun sizeChoice(context: Context) = SizeChoice(uiSize(context).takeIf { videoDpiAuto(context) }, manualVideoDpi(context))

    /** The size in effect, for the log: small, medium, large, or number for a typed number. */
    fun sizeName(context: Context): String = sizeChoice(context).name

    /** Chooses a size, and so leaves the typed number. The typed number stays stored. */
    fun setUiSize(context: Context, size: UiSize) = prefs(context).edit {
        putString(KEY_UI_SIZE, size.stored)
        putBoolean("video_dpi_auto", true)
    }

    /**
     * Chooses the typed number. A driver who never typed one starts from [densityNow], the density in use,
     * so the picture does not change until they type. A stored [DEFAULT_DPI_MANUAL] counts as never typed:
     * a car profile stores that default for a driver who typed nothing.
     */
    fun useDpiNumber(context: Context, densityNow: Int) {
        val p = prefs(context)
        p.edit {
            val typed = p.getString("video_dpi_manual", null)?.toIntOrNull()
            if (videoDpiAuto(context) && (typed == null || typed == DEFAULT_DPI_MANUAL)) putString("video_dpi_manual", densityNow.toString())
            putBoolean("video_dpi_auto", false)
        }
    }

    /**
     * The density to ask Android Auto for. [width] x [height] is the area that Android Auto draws in: the
     * video without its margins. A typed number wins over the size. A higher density draws everything larger.
     */
    fun videoDpi(context: Context, width: Int, height: Int): Int = sizeChoice(context).density(width, height)

    /** The density that a typed number or a size may give. */
    val DPI_RANGE = 80..640

    /** The density of [size] when Android Auto draws in [width] x [height]. It rounds down, so the area never gets fewer dp than the size says. */
    fun autoVideoDpi(width: Int, height: Int, size: UiSize): Int =
        (minOf(width, height) * size.dpiAt720 / 720).coerceIn(DPI_RANGE)

    /** True if the auto-DPI formula is in use; false means a manual value was set. */
    fun videoDpiAuto(context: Context): Boolean = prefs(context).getBoolean("video_dpi_auto", DEFAULT_DPI_AUTO)

    fun manualVideoDpi(context: Context): Int =
        prefs(context).getString("video_dpi_manual", DEFAULT_DPI_MANUAL.toString())?.toIntOrNull() ?: DEFAULT_DPI_MANUAL

    fun verboseLogging(context: Context): Boolean =
        prefs(context).getBoolean("debug_verbose_logging", false)

    /**
     * "Repair music after a late Bluetooth connection" in Developer tools (#233, AgDR-0026). On by default in a preview
     * build only, until a drive shows that it repairs the music.
     */
    fun lateBluetoothRepair(context: Context, default: Boolean = BuildIdentity.current.isPreview): Boolean =
        prefs(context).getBoolean(KEY_LATE_BLUETOOTH_REPAIR, default)

    const val KEY_LATE_BLUETOOTH_REPAIR = "late_bluetooth_repair"

    /** One car display that stays alive, with a layer for our own screens (#241). Off until a drive proves it; a car link reads it once. */
    fun newCarScreen(context: Context): Boolean = prefs(context).getBoolean(KEY_NEW_CAR_SCREEN, false)

    const val KEY_NEW_CAR_SCREEN = "new_car_screen"

    /** The colours of the car's screen (#263). [night] is the answer that the driver chose, or null for the sun's one. */
    enum class CarLook(val stored: String, val night: Boolean?) { AUTO("auto", null), DAY("day", false), NIGHT("night", true) }

    /**
     * The chosen look. It counts only with [newCarScreen], because only then both sides show the choice. Change it with
     * [io.github.mohammedelsayedahmed.hopscreen.aa.NightMode.choose], so that the car follows at once.
     */
    fun carLook(context: Context): CarLook {
        val stored = prefs(context).getString(KEY_CAR_LOOK, null)
        return CarLook.entries.firstOrNull { it.stored == stored } ?: CarLook.AUTO
    }

    const val KEY_CAR_LOOK = "car_look"

    /** "Prayer times" on the page of the car's Home (#258, AgDR-0032). Off until the driver turns it on. */
    fun carHomePrayer(context: Context): Boolean = prefs(context).getBoolean(KEY_CAR_HOME_PRAYER, false)
    fun setCarHomePrayer(context: Context, on: Boolean) = putBoolean(context, KEY_CAR_HOME_PRAYER, on)

    fun prayerMethod(context: Context): PrayerMethod = PrayerMethod.of(prefs(context).getString(KEY_PRAYER_METHOD, null))
    fun setPrayerMethod(context: Context, method: PrayerMethod) = putString(context, KEY_PRAYER_METHOD, method.stored)

    fun prayerAsrRule(context: Context): AsrRule = AsrRule.of(prefs(context).getString(KEY_PRAYER_ASR, null))
    fun setPrayerAsrRule(context: Context, rule: AsrRule) = putString(context, KEY_PRAYER_ASR, rule.stored)

    const val KEY_CAR_HOME_PRAYER = "car_home_prayer"
    const val KEY_PRAYER_METHOD = "car_home_prayer_method"
    const val KEY_PRAYER_ASR = "car_home_prayer_asr"

    /**
     * The two numbers for the cost of a trip on the car's Home (#261): litres for 100 km, and the price of one litre.
     * Null until the driver types one, and then the card has no cost. [text] is what the driver typed; a text that
     * is no number above 0 takes the number away.
     */
    fun fuelUse(context: Context): Double? = TripCost.parse(string(context, KEY_FUEL_USE), TripCost.MAX_FUEL_USE)
    fun setFuelUse(context: Context, text: String) = putNumber(context, KEY_FUEL_USE, TripCost.parse(text, TripCost.MAX_FUEL_USE))

    fun fuelPrice(context: Context): Double? = TripCost.parse(string(context, KEY_FUEL_PRICE), TripCost.MAX_PRICE)
    fun setFuelPrice(context: Context, text: String) = putNumber(context, KEY_FUEL_PRICE, TripCost.parse(text, TripCost.MAX_PRICE))

    /** The short currency name that the driver typed. Empty: the currency of the phone's region. */
    fun tripCurrency(context: Context): String = string(context, KEY_TRIP_CURRENCY)
    fun setTripCurrency(context: Context, name: String) =
        prefs(context).edit { name.trim().take(TripCost.MAX_CURRENCY_NAME).trim().let { if (it.isEmpty()) remove(KEY_TRIP_CURRENCY) else putString(KEY_TRIP_CURRENCY, it) } }

    private fun putNumber(context: Context, key: String, value: Double?) =
        prefs(context).edit { if (value == null) remove(key) else putString(key, TripCost.stored(value)) }

    const val KEY_FUEL_USE = "car_home_fuel_use"
    const val KEY_FUEL_PRICE = "car_home_fuel_price"
    const val KEY_TRIP_CURRENCY = "car_home_currency"

    /**
     * Settings that say something about the driver, so the settings log leaves them out: the choices of the prayer
     * times, and what a trip costs.
     */
    val UNLOGGED_KEYS = setOf(KEY_PRAYER_METHOD, KEY_PRAYER_ASR, KEY_FUEL_USE, KEY_FUEL_PRICE, KEY_TRIP_CURRENCY)

    /**
     * "Show Android Auto's own bar" in Developer tools (#253). It counts only with [newCarScreen]: our bar and the smaller
     * area of Android Auto are gone then. Off by default.
     */
    fun aaOwnBar(context: Context): Boolean = prefs(context).getBoolean(KEY_AA_OWN_BAR, false)

    const val KEY_AA_OWN_BAR = "aa_own_bar"

    /** "Test buttons over Android Auto" in Developer tools (#239). Off by default. */
    fun aaTestButtons(context: Context): Boolean = prefs(context).getBoolean(KEY_AA_TEST_BUTTONS, false)

    const val KEY_AA_TEST_BUTTONS = "aa_test_buttons"

    fun debugOverlay(context: Context): Boolean =
        prefs(context).getBoolean("debug_overlay", false)

    /**
     * When on (default), `AaServiceDiscovery.configFromSettings()` computes
     * `width_margin`/`height_margin` automatically from the car's real
     * reported screen size (CarScreenInfo) vs. the chosen AA resolution's
     * aspect ratio, instead of leaving it at 0 (plain letterbox/pillarbox)
     * or requiring a manually-typed debug value.
     */
    fun aaAutoCrop(context: Context): Boolean =
        prefs(context).getBoolean("aa_auto_crop", DEFAULT_AUTO_CROP)

    /** The "Picture quality" choice: the video size to ask Android Auto for, when no Custom resolution is set. */
    enum class AaSize(val stored: String) { AUTO("auto"), P720("720"), P1080("1080") }

    /**
     * Settings the app no longer has. Nothing read the first four (#44), the last was the crash-log
     * copy to a public folder. Their stored values are removed once, so the settings log does not list them.
     */
    internal val REMOVED_KEYS = listOf(
        "audio_sample_rate", "audio_stereo", "usb_role_override", "auto_reconnect_usb", "auto_save_crash_log",
    )

    /** The keys in [stored] that belong to a removed setting. */
    internal fun removedKeysIn(stored: Set<String>): List<String> = REMOVED_KEYS.filter { it in stored }

    /** Removes the saved value of every setting the app no longer has. */
    fun dropRemovedSettings(context: Context) {
        val p = prefs(context)
        val stale = removedKeysIn(p.all.keys)
        if (stale.isNotEmpty()) p.edit { stale.forEach { remove(it) } }
    }

    /**
     * AUTO (default) draws at 1080p on a car screen wider than 1280 px, and at 720p on
     * smaller screens. 720p on a wide screen is stretched and looks soft (#41).
     */
    fun aaSize(context: Context): AaSize =
        when (prefs(context).getString("aa_picture_size", DEFAULT_PICTURE_SIZE)) {
            "720" -> AaSize.P720
            "1080" -> AaSize.P1080
            else -> AaSize.AUTO
        }

    /**
     * One-time moves of stored video settings:
     * - every install goes to 30 fps once;
     * - the old "Downscale resolution" switch goes away. It was forced on for everyone,
     *   so only an "off" value was a real choice: that becomes 1080p, the rest becomes Auto.
     */
    fun applyVideoDefaults(context: Context) {
        val p = prefs(context)
        val edit = p.edit()
        if (!p.getBoolean("fast_video_defaults", false)) {
            edit.putString("video_frame_rate", "30").putBoolean("fast_video_defaults", true)
        }
        if (p.contains(OLD_DOWNSCALE_KEY)) {
            migratedPictureSize(p.getBoolean(OLD_DOWNSCALE_KEY, true))?.let { edit.putString("aa_picture_size", it) }
            edit.remove(OLD_DOWNSCALE_KEY)
        }
        edit.apply()
    }

    private const val OLD_DOWNSCALE_KEY = "video_downscale_720p"

    /** The new "Picture quality" value for an old "Downscale resolution" value, or null to keep Auto. */
    internal fun migratedPictureSize(oldDownscale: Boolean): String? = if (oldDownscale) null else "1080"

    /**
     * AA only offers 9 fixed resolutions (see AaServiceDiscovery), none of
     * which matches CarbitLink's own 2.67:1 panel (confirmed: 1920x720) --
     * so AA's video can never exactly fill that screen no matter which of
     * the 9 is picked. FIT (default) letterboxes/pillarboxes so nothing is
     * ever cropped; FILL scales up to cover the whole panel at the cost of
     * clipping some of AA's UI off the top/bottom or sides.
     */
    fun aaFillMode(context: Context): AaFillMode =
        when (prefs(context).getString("aa_fill_mode", DEFAULT_FILL_MODE)) {
            "fill" -> AaFillMode.FILL
            else -> AaFillMode.FIT
        }

    fun aaAudioRoute(context: Context): AaAudioRoute =
        when (prefs(context).getString("aa_audio_route", DEFAULT_AUDIO_ROUTE)) {
            "device_only" -> AaAudioRoute.DEVICE_ONLY
            "bt_preferred" -> AaAudioRoute.BT_PREFERRED
            else -> AaAudioRoute.PHONE_DIRECT
        }

    /**
     * Keys that change what Android Auto is asked for. A running session has no way to change them
     * mid-session (see AaReconnectBus), so a change to one of them reconnects it.
     */
    val VIDEO_SETTING_KEYS = setOf(
        "car_orientation", "video_resolution_mode", "video_resolution_custom_width",
        "video_resolution_custom_height", "video_frame_rate", "video_dpi_auto", "video_dpi_manual",
        KEY_UI_SIZE, "aa_auto_crop", "aa_fill_mode", "aa_picture_size", KEY_AA_TEST_BUTTONS, KEY_AA_OWN_BAR,
    )

    /**
     * The one "Fit to screen" choice. It stands for two stored values, so no stored value moved:
     * - [BEST]: Android Auto crops to the car screen's shape (fit, auto-crop on);
     * - [WHOLE]: all of the picture, with black bars (fit, auto-crop off);
     * - [FILL]: edge to edge, the edges are cut off (fill; auto-crop has no effect).
     */
    enum class FitChoice(val fillMode: String, val autoCrop: Boolean?) {
        BEST("fit", true), WHOLE("fit", false), FILL("fill", null);

        companion object {
            fun of(fill: AaFillMode, autoCrop: Boolean): FitChoice = when {
                fill == AaFillMode.FILL -> FILL
                autoCrop -> BEST
                else -> WHOLE
            }
        }
    }

    fun fitChoice(context: Context): FitChoice = FitChoice.of(aaFillMode(context), aaAutoCrop(context))

    fun setFitChoice(context: Context, choice: FitChoice) = prefs(context).edit {
        putString("aa_fill_mode", choice.fillMode)
        choice.autoCrop?.let { putBoolean("aa_auto_crop", it) }
    }

    /** A typed number inside [range], or null when [text] is not a whole number. A number outside the range is moved to its edge. */
    fun parseNumber(text: String, range: IntRange): Int? = text.trim().toIntOrNull()?.coerceIn(range)

    /** The 60 fps bar is on for 60 or more; every other stored value (24, 30) is 30 fps, as AaServiceDiscovery reads it. */
    fun frameRateIs60(context: Context): Boolean = frameRate(context) >= 60

    /** Stored key of "Send location to the car". A stored value: it never changes. */
    const val KEY_SEND_LOCATION_TO_CAR = "send_location_to_car"
    private const val DEFAULT_SEND_LOCATION_TO_CAR = false

    /**
     * "Send location to the car" (#3). Off by default: the car gets the phone's location only after
     * the owner turns this on. See AgDR-0017. A running car session sees a change at once.
     */
    fun sendLocationToCar(context: Context): Boolean =
        prefs(context).getBoolean(KEY_SEND_LOCATION_TO_CAR, DEFAULT_SEND_LOCATION_TO_CAR)

    fun setSendLocationToCar(context: Context, value: Boolean) = putBoolean(context, KEY_SEND_LOCATION_TO_CAR, value)

    /** Developer tools stay hidden until About's version is tapped 7 times (#44). */
    fun developerToolsUnlocked(context: Context): Boolean = prefs(context).getBoolean("developer_tools_unlocked", false)
    fun setDeveloperToolsUnlocked(context: Context) = prefs(context).edit { putBoolean("developer_tools_unlocked", true) }

    // Plain reads and writes for the Advanced screens, which edit one stored value per control.
    fun sharedPreferences(context: Context) = prefs(context)
    fun string(context: Context, key: String, default: String = ""): String = prefs(context).getString(key, default) ?: default
    fun putString(context: Context, key: String, value: String) = prefs(context).edit { putString(key, value) }
    fun putBoolean(context: Context, key: String, value: Boolean) = prefs(context).edit { putBoolean(key, value) }
}
