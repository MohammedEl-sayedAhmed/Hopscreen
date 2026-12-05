package io.github.mohammedelsayedahmed.hopscreen.car

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import io.github.mohammedelsayedahmed.hopscreen.connection.CarLink
import io.github.mohammedelsayedahmed.hopscreen.connection.ConnectionPhase
import io.github.mohammedelsayedahmed.hopscreen.connection.ConnectionStateHolder
import io.github.mohammedelsayedahmed.hopscreen.diagnostics.DiagnosticLogger

/**
 * Debug builds only: plays the codes of a car's `CAR_INFO` from adb, so the car name can be
 * checked with no car. Only senders with the DUMP permission (adb shell) can reach it.
 *
 * ```
 * adb shell am broadcast -n io.github.mohammedelsayedahmed.hopscreen/io.github.mohammedelsayedahmed.hopscreen.car.CarInfoReplayReceiver \
 *     --es maker 003 --es type 2CC --es hu 107 --es name "" --es id TEST-ID
 * ```
 * Add `--ez streaming true` for a car that shows Android Auto, or `--ez end true` to unplug.
 */
class CarInfoReplayReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.getBooleanExtra("end", false)) {
            ConnectionStateHolder.update { it.copy(phase = ConnectionPhase.DISCONNECTED, link = CarLink.NONE) }
            return
        }
        val phase = if (intent.getBooleanExtra("streaming", false)) ConnectionPhase.STREAMING else ConnectionPhase.ATTACHED
        ConnectionStateHolder.update {
            it.copy(phase = phase, link = CarLink.CABLE, carName = CarNameStore.last(context), carIdentity = null)
        }
        val codes = CarCodes.of(
            intent.getStringExtra("maker"), intent.getStringExtra("type"), intent.getStringExtra("hu"),
            intent.getStringExtra("name"), intent.getStringExtra("id"),
        )
        CarIdentityFinder.onCar(context, codes, DiagnosticLogger(context, "car-replay"))
    }
}
