package io.github.mohammedelsayedahmed.hopscreen.update

import io.github.mohammedelsayedahmed.hopscreen.connection.CarLink
import io.github.mohammedelsayedahmed.hopscreen.connection.ConnectionSnapshot
import io.github.mohammedelsayedahmed.hopscreen.ui.isCarConnected

// The decisions of the update flow, as plain functions with no Android calls, so each has a unit test.

/** Which network a download may use. */
internal enum class DownloadNetwork { UNMETERED, ANY }

/** The background download waits for an unmetered network (Wi-Fi). A download the user asked for may use any network. */
internal fun downloadNetwork(manual: Boolean): DownloadNetwork = if (manual) DownloadNetwork.ANY else DownloadNetwork.UNMETERED

/**
 * True while a car session runs, on a cable or wireless. The link is set when a cable session
 * starts or a wireless search starts, and reset when the service ends. A connected phase covers
 * the rest. Both are read from [ConnectionSnapshot], the same state that Home shows.
 */
internal fun isCarSessionActive(snapshot: ConnectionSnapshot): Boolean =
    snapshot.link != CarLink.NONE || snapshot.phase.isCarConnected()

/** What to do with a verified APK. */
internal enum class OfferAction {
    /** The user asked for this update and the app is on screen: start the installer. */
    OPEN_INSTALLER,

    /** Post the "Tap to install" notification. */
    NOTIFY_INSTALL,

    /** A car session runs. Show and start nothing until it ends. */
    WAIT_FOR_SESSION,
}

internal fun offerAction(manual: Boolean, appVisible: Boolean, sessionActive: Boolean): OfferAction = when {
    sessionActive -> OfferAction.WAIT_FOR_SESSION
    manual && appVisible -> OfferAction.OPEN_INSTALLER
    else -> OfferAction.NOTIFY_INSTALL
}

/** The update APK that is stored, ready, and waiting for the user. [notified] is true once its notification was posted. */
internal data class ReadyUpdate(val version: String, val preview: Boolean, val notified: Boolean)

/** What the stored state says about an update. Versions are the tag without the leading `v`. */
internal data class UpdateState(val pendingVersion: String?, val ready: ReadyUpdate?, val rejectedVersion: String?)

internal enum class OfferPlan {
    /** The APK of this version is stored and was checked. Offer it again if it is not offered yet. */
    OFFER_READY,

    /** A download of this version is running. */
    WAIT_FOR_DOWNLOAD,

    /** This version failed the APK checks before. A background check does not download it again. */
    SKIP_REJECTED,

    /** Start the download. */
    DOWNLOAD,
}

internal fun planOffer(offerVersion: String, state: UpdateState, manual: Boolean): OfferPlan = when {
    state.ready?.version == offerVersion -> OfferPlan.OFFER_READY
    state.pendingVersion == offerVersion -> OfferPlan.WAIT_FOR_DOWNLOAD
    state.rejectedVersion == offerVersion && !manual -> OfferPlan.SKIP_REJECTED
    else -> OfferPlan.DOWNLOAD
}

/** True when the stored update is not newer than the installed app (it was installed, or the app got newer), so the file can go. */
internal fun isStale(readyVersion: String, installedName: String): Boolean {
    val ready = ReleaseVersion.parse(readyVersion) ?: return true
    val installed = ReleaseVersion.parse(installedName) ?: return false
    return ready <= installed
}

/** What to do with the daily job. */
internal enum class JobAction { SCHEDULE, CANCEL, KEEP, NOTHING }

/** [pending] is true if the job is scheduled. [current] is true if the scheduled job has the interval and flags that this app version wants. */
internal fun jobAction(autoCheck: Boolean, pending: Boolean, current: Boolean): JobAction = when {
    autoCheck && pending && current -> JobAction.KEEP
    autoCheck -> JobAction.SCHEDULE
    pending -> JobAction.CANCEL
    else -> JobAction.NOTHING
}

/** The `If-None-Match` value to send: the stored ETag, but only while the answer it belongs to is still stored. */
internal fun conditionalEtag(storedEtag: String?, cachedBody: String?): String? =
    storedEtag?.takeIf { it.isNotBlank() && cachedBody != null }

internal enum class ReleaseAnswer {
    /** A new list: use the body and store it with its ETag. */
    FRESH,

    /** 304: the list did not change. Use the stored one. */
    UNCHANGED,

    /** Anything else. */
    FAILED,
}

/** 304 is only usable with a stored list. A 304 to a request that had no `If-None-Match` is a failure. */
internal fun releaseAnswer(code: Int, sentEtag: Boolean): ReleaseAnswer = when {
    code in 200..299 -> ReleaseAnswer.FRESH
    code == 304 && sentEtag -> ReleaseAnswer.UNCHANGED
    else -> ReleaseAnswer.FAILED
}
