package io.github.mohammedelsayedahmed.hopscreen.video

import android.app.Presentation
import android.content.Context
import android.os.Bundle
import android.view.Display

enum class CarScreen { WAITING, STARTING, NOT_RESPONDING, CLOSED }

/** Full-screen car message shown whenever Android Auto isn't on the car screen. */
class CarStatusPresentation(
    context: Context,
    display: Display,
    private val screen: CarScreen,
    private val onOpenAa: () -> Unit,
) : Presentation(context, display) {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(CarStatusView(context, screen, onOpenAa))
    }
}
