package io.github.mohammedelsayedahmed.hopscreen.video

import android.app.Presentation
import android.content.Context
import android.os.Bundle
import android.os.LocaleList
import android.view.Display

enum class CarScreen { WAITING, STARTING, NOT_RESPONDING, CLOSED }

/** Full-screen car message shown whenever Android Auto isn't on the car screen. */
class CarStatusPresentation(
    context: Context,
    display: Display,
    private var screen: CarScreen,
    private val onOpenAa: () -> Unit,
) : Presentation(context, display) {

    private var view: CarStatusView? = null

    /** The phone's languages when this page was made. Its texts stay in that language. */
    val languages: LocaleList = context.resources.configuration.locales

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(CarStatusView(context, screen, onOpenAa).also { view = it })
    }

    /** Changes the state on the page that already shows, so the clock does not blink. */
    fun change(to: CarScreen) {
        if (to == screen) return
        screen = to
        view?.show(to)
    }
}
