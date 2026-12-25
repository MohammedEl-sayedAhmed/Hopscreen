package io.github.mohammedelsayedahmed.hopscreen.diagnostics

import android.content.Context
import androidx.annotation.StringRes
import androidx.core.content.edit
import io.github.mohammedelsayedahmed.hopscreen.R
import io.github.mohammedelsayedahmed.hopscreen.settings.AppSettings

/** One possible result of a [CarTest]. [id] goes into the log and the stored answer, so it never changes. */
class CarTestResult(val id: String, @param:StringRes val text: Int)

/** One test for a parked car. [id] goes into the log and the settings key, so it never changes. */
class CarTest(val id: String, @param:StringRes val title: Int, @param:StringRes val how: Int, val results: List<CarTestResult>)

/**
 * The car test checklist of the developer tools (#219): the tests, and the tester's answers.
 * The answers are settings, so they stay when the app closes. They leave the phone only with "Send logs".
 */
object CarTests {
    /** The tests, in the order of the screen. */
    val ALL = listOf(
        CarTest(
            "phone-settings", R.string.dev_cartest_settings, R.string.dev_cartest_settings_how,
            listOf(
                CarTestResult("done", R.string.dev_cartest_settings_done),
                CarTestResult("not-found", R.string.dev_cartest_settings_not_found),
            ),
        ),
        CarTest(
            "setting-always", R.string.dev_cartest_always, R.string.dev_cartest_always_how,
            listOf(
                CarTestResult("always", R.string.dev_cartest_always_yes),
                CarTestResult("no-always", R.string.dev_cartest_always_no),
                CarTestResult("other", R.string.dev_cartest_always_other),
            ),
        ),
        CarTest(
            "wheel-unlocked", R.string.dev_cartest_unlocked, R.string.dev_cartest_unlocked_how,
            listOf(
                CarTestResult("car-screen", R.string.dev_cartest_unlocked_car),
                CarTestResult("list-with-always", R.string.dev_cartest_unlocked_list_always),
                CarTestResult("list-no-always", R.string.dev_cartest_unlocked_list),
                CarTestResult("google-phone", R.string.dev_cartest_unlocked_google),
                CarTestResult("car-own", R.string.dev_cartest_unlocked_own),
                CarTestResult("nothing", R.string.dev_cartest_nothing),
            ),
        ),
        CarTest(
            "wheel-locked", R.string.dev_cartest_locked, R.string.dev_cartest_locked_how,
            listOf(
                CarTestResult("worked", R.string.dev_cartest_call_started),
                CarTestResult("heard-not", R.string.dev_cartest_locked_heard_not),
                CarTestResult("list-behind", R.string.dev_cartest_locked_list),
                CarTestResult("google-behind", R.string.dev_cartest_locked_google),
                CarTestResult("car-own", R.string.dev_cartest_unlocked_own),
                CarTestResult("nothing", R.string.dev_cartest_locked_nothing),
            ),
        ),
        CarTest(
            "hey-google-locked", R.string.dev_cartest_hey, R.string.dev_cartest_hey_how,
            listOf(
                CarTestResult("worked", R.string.dev_cartest_call_started),
                CarTestResult("phone-only", R.string.dev_cartest_hey_phone),
                CarTestResult("nothing", R.string.dev_cartest_nothing),
            ),
        ),
        CarTest(
            "plug-locked", R.string.dev_cartest_plug, R.string.dev_cartest_plug_how,
            listOf(
                CarTestResult("picture", R.string.dev_cartest_plug_picture),
                CarTestResult("notice", R.string.dev_cartest_plug_notice),
                CarTestResult("after-unlock", R.string.dev_cartest_plug_unlock),
                CarTestResult("nothing", R.string.dev_cartest_nothing),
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
