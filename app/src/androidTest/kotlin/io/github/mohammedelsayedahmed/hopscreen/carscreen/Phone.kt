package io.github.mohammedelsayedahmed.hopscreen.carscreen

import android.annotation.SuppressLint
import android.app.Instrumentation
import android.app.LocaleManager
import android.content.Context
import android.os.Build
import android.os.LocaleList
import android.os.ParcelFileDescriptor
import android.os.SystemClock

/** The settings of the phone that the checks change. */
internal class Phone(private val program: Instrumentation, private val app: Context) {
    val hasAppLanguages = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU
    private var languageChanged = false

    fun shell(command: String): String =
        ParcelFileDescriptor.AutoCloseInputStream(program.uiAutomation.executeShellCommand(command)).use { it.readBytes().decodeToString() }

    /** Sets the clock to the start of a minute, so that two pictures of one page show the same time. */
    fun setClock() {
        shell("cmd alarm set-time 1798442644000")
        SystemClock.sleep(1000)
    }

    /** The language of the whole phone. Android has no public way to set it. */
    @SuppressLint("PrivateApi")
    fun setLanguage(tag: String) {
        languageChanged = true
        val automation = program.uiAutomation
        automation.adoptShellPermissionIdentity()
        try {
            Class.forName("com.android.internal.app.LocalePicker").getMethod("updateLocales", LocaleList::class.java)
                .invoke(null, LocaleList.forLanguageTags(tag))
        } finally {
            // On Android 10, the shell's permissions replace the app's own ones.
            automation.dropShellPermissionIdentity()
        }
        waitForLanguage(tag)
    }

    /** The language of this app only, from Android 13 on. */
    @SuppressLint("NewApi")
    fun setAppLanguage(tag: String) {
        languageChanged = true
        app.getSystemService(LocaleManager::class.java).applicationLocales = LocaleList.forLanguageTags(tag)
        waitForLanguage(tag)
    }

    @SuppressLint("NewApi")
    fun restoreLanguage() {
        if (!languageChanged) return
        if (hasAppLanguages) app.getSystemService(LocaleManager::class.java).applicationLocales = LocaleList.getEmptyLocaleList()
        setLanguage("en-US")
        languageChanged = false
    }

    private fun waitForLanguage(tag: String) {
        checkNotNull(waitUntil { app.resources.configuration.locales[0].toLanguageTag() == tag }) {
            "the language is ${app.resources.configuration.locales} and not $tag"
        }
        SystemClock.sleep(700)
    }
}
