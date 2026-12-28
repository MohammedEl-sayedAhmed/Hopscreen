package io.github.mohammedelsayedahmed.hopscreen.diagnostics

import android.content.Context
import androidx.annotation.StringRes
import androidx.core.content.edit
import io.github.mohammedelsayedahmed.hopscreen.R
import io.github.mohammedelsayedahmed.hopscreen.settings.AppSettings

/** One possible result of a [CarTest]. [id] goes into the log and the stored answer, so it never changes. */
class CarTestResult(val id: String, @param:StringRes val text: Int)

/** One test, most of them for a parked car. [id] goes into the log and the settings key, so it never changes. */
class CarTest(val id: String, @param:StringRes val title: Int, @param:StringRes val how: Int, val results: List<CarTestResult>)

/**
 * The car test checklist of the developer tools (#219): the tests, and the tester's answers.
 * The answers are settings, so they stay when the app closes. They leave the phone only with "Send logs".
 */
object CarTests {
    /**
     * The tests that are still open, in the order of the screen. The most important ones come first.
     * A test whose steps change gets a new id (#231). So an old answer never shows on it.
     */
    val ALL = listOf(
        CarTest(
            "aa-page-buttons", R.string.dev_cartest_pages, R.string.dev_cartest_pages_how,
            listOf(
                CarTestResult("all-opened", R.string.dev_cartest_pages_all),
                CarTestResult("only-some", R.string.dev_cartest_only_some),
                CarTestResult("wrong-page", R.string.dev_cartest_pages_wrong),
                CarTestResult("nothing", R.string.dev_cartest_nothing_happened),
            ),
        ),
        CarTest(
            "aa-home-key", R.string.dev_cartest_homekey, R.string.dev_cartest_homekey_how,
            listOf(
                CarTestResult("app-list", R.string.dev_cartest_homekey_apps),
                CarTestResult("map-and-cards", R.string.dev_cartest_homekey_cards),
                CarTestResult("nothing", R.string.dev_cartest_nothing),
            ),
        ),
        CarTest(
            "aa-call-buttons", R.string.dev_cartest_calls, R.string.dev_cartest_calls_how,
            listOf(
                CarTestResult("both", R.string.dev_cartest_calls_both),
                CarTestResult("only-some", R.string.dev_cartest_only_some),
                CarTestResult("nothing", R.string.dev_cartest_nothing_happened),
            ),
        ),
        CarTest(
            "aa-call-card", R.string.dev_cartest_callcard, R.string.dev_cartest_callcard_how,
            listOf(
                CarTestResult("yes", R.string.dev_cartest_yes),
                CarTestResult("no", R.string.dev_cartest_no),
            ),
        ),
        CarTest(
            "wheel-hold-no-cable", R.string.dev_cartest_nocable, R.string.dev_cartest_nocable_how,
            listOf(
                CarTestResult("phone", R.string.dev_cartest_wheel_phone),
                CarTestResult("car-own", R.string.dev_cartest_wheel_own),
                CarTestResult("nothing", R.string.dev_cartest_nothing),
            ),
        ),
        CarTest(
            "wheel-hold-cable", R.string.dev_cartest_cable, R.string.dev_cartest_cable_how,
            listOf(
                CarTestResult("car-screen", R.string.dev_cartest_wheel_car),
                CarTestResult("phone", R.string.dev_cartest_wheel_phone),
                CarTestResult("car-own", R.string.dev_cartest_wheel_own),
                CarTestResult("nothing", R.string.dev_cartest_nothing),
            ),
        ),
        CarTest(
            "wheel-hold-locked", R.string.dev_cartest_locked, R.string.dev_cartest_locked_how,
            listOf(
                CarTestResult("worked", R.string.dev_cartest_locked_called),
                CarTestResult("heard-not", R.string.dev_cartest_locked_heard_not),
                CarTestResult("nothing", R.string.dev_cartest_nothing),
            ),
        ),
        CarTest(
            "wheel-hold-home", R.string.dev_cartest_home, R.string.dev_cartest_home_how,
            listOf(
                CarTestResult("car-screen", R.string.dev_cartest_wheel_car),
                CarTestResult("heard-only", R.string.dev_cartest_home_heard),
                CarTestResult("phone", R.string.dev_cartest_wheel_phone),
                CarTestResult("car-own", R.string.dev_cartest_wheel_own),
                CarTestResult("nothing", R.string.dev_cartest_nothing),
            ),
        ),
        CarTest(
            "hey-google-number", R.string.dev_cartest_number, R.string.dev_cartest_number_how,
            listOf(
                CarTestResult("worked", R.string.dev_cartest_number_called),
                CarTestResult("asked", R.string.dev_cartest_number_asked),
                CarTestResult("phone-only", R.string.dev_cartest_number_phone),
                CarTestResult("nothing", R.string.dev_cartest_nothing),
            ),
        ),
        CarTest(
            "maps-search", R.string.dev_cartest_maps, R.string.dev_cartest_maps_how,
            listOf(
                CarTestResult("keyboard", R.string.dev_cartest_maps_keyboard),
                CarTestResult("voice-only", R.string.dev_cartest_maps_voice),
                CarTestResult("other", R.string.dev_cartest_maps_other),
            ),
        ),
        CarTest(
            "music-bluetooth", R.string.dev_cartest_music, R.string.dev_cartest_music_how,
            listOf(
                CarTestResult("fine", R.string.dev_cartest_music_fine),
                CarTestResult("breaks-replug-fixes", R.string.dev_cartest_music_replug),
                CarTestResult("breaks-stays", R.string.dev_cartest_music_stays),
            ),
        ),
    )

    private const val KEY_PREFIX = "car_test_"

    private fun key(test: CarTest) = KEY_PREFIX + test.id

    /** True for a settings key that holds an answer. The tap already logs the test and the result. */
    internal fun isAnswerKey(key: String): Boolean = key.startsWith(KEY_PREFIX)

    /** The id of the picked result, or null when the tester has picked none. */
    fun answer(context: Context, test: CarTest): String? =
        AppSettings.sharedPreferences(context).getString(key(test), null)

    fun setAnswer(context: Context, test: CarTest, result: CarTestResult) = AppSettings.putString(context, key(test), result.id)

    /** Removes every answer, also one of a test that the app no longer has. */
    fun clear(context: Context) {
        val prefs = AppSettings.sharedPreferences(context)
        val stored = prefs.all.keys.filter(::isAnswerKey)
        prefs.edit { stored.forEach { remove(it) } }
    }
}
