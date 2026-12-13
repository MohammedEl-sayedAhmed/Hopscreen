package io.github.mohammedelsayedahmed.hopscreen.connection

import io.github.mohammedelsayedahmed.hopscreen.ui.isCarConnected

/**
 * True while a car session runs, on a cable or wireless. The link is set when a cable session
 * starts or a wireless search starts, and reset when the service ends. A connected phase covers
 * the rest. Both are read from [ConnectionSnapshot], the same state that Home shows.
 *
 * The update flow (github flavor) and the usage counts (both flavors) start nothing while it is true.
 */
internal fun isCarSessionActive(snapshot: ConnectionSnapshot): Boolean =
    snapshot.link != CarLink.NONE || snapshot.phase.isCarConnected()
