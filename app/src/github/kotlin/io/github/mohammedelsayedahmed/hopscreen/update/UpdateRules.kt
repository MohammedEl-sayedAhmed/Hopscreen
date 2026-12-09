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

/**
 * The update APK that is stored, ready, and waiting for the user. [notified] is true once it was offered.
 * [notifiedAtMs] is the wall-clock time of the last offer. It is null before the first offer, and when an older build made the offer: that build stored no time.
 */
internal data class ReadyUpdate(val version: String, val preview: Boolean, val notified: Boolean, val notifiedAtMs: Long? = null)

/**
 * The shortest time between two automatic offers of the same stored update: 20 hours (AgDR-0018).
 * The daily job is periodic with a period of one day and the default flex, so two runs can come less than
 * 24 hours apart. With a 24-hour limit such a run is too soon, and the repeat slips to the run after it.
 */
internal const val REPEAT_OFFER_MS = 20L * 60 * 60 * 1000

/** What the check saw of the stored version in the release list. */
internal enum class ListLook {
    /** The check read the list, and the stored version is still the newest release of the channel. */
    STILL_OFFERED,

    /** The check read the list, and the channel offers another version or none. Also the offer after a car session with automatic checks off: it reads no list. */
    NOT_OFFERED,

    /** The check could not read the list: no network, or an HTTP error. */
    CHECK_FAILED,
}

/** What a background check passes to [readyOffer]. */
internal data class ReadyAsk(val manual: Boolean, val look: ListLook)

/**
 * Whether a background check asks [readyOffer] about the stored update, and with what. [failed] is true when the check
 * could not read the release list. [plan] is the plan for the newest release of the channel, or null when the channel
 * offers nothing newer than the installed app. Null: the check asks nothing, because it downloads the newest release or waits for it.
 * Only [OfferPlan.OFFER_READY] says that the stored version is still offered, so only that plan allows a repeat.
 */
internal fun readyAsk(failed: Boolean, plan: OfferPlan?, manual: Boolean): ReadyAsk? = when {
    failed -> ReadyAsk(manual = false, look = ListLook.CHECK_FAILED)
    plan == null -> ReadyAsk(manual = false, look = ListLook.NOT_OFFERED)
    plan == OfferPlan.OFFER_READY -> ReadyAsk(manual, ListLook.STILL_OFFERED)
    else -> null
}

/** What a check does with the stored update (AgDR-0018). */
internal enum class ReadyOffer {
    /** It was not offered yet, or the user asked for it with "Check now". Offer it. */
    OFFER,

    /** It was offered before and is still not installed: the user may have cancelled the installer. Offer it again. */
    OFFER_AGAIN,

    /** It was offered less than [REPEAT_OFFER_MS] ago. Do nothing. */
    TOO_SOON,

    /** It was offered before, and this check did not see its version as the newest release of the channel. Do nothing. */
    NOT_LISTED,

    /** It was offered before, and this check could not read the release list. Do nothing. */
    CHECK_FAILED,
}

/**
 * Decides whether a check offers the stored update. A manual check and a first offer are never held back.
 * An automatic check repeats an offer at most once in [REPEAT_OFFER_MS], and only when [look] is [ListLook.STILL_OFFERED]:
 * the check read the release list, and the stored version is still the one that the channel offers. So a release
 * that was withdrawn, or a channel that the user left, is not offered again each day.
 * A stored time that is missing, or later than [nowMs] (the clock was set back), does not hold the offer back.
 */
internal fun readyOffer(ready: ReadyUpdate, manual: Boolean, look: ListLook, nowMs: Long): ReadyOffer = when {
    manual || !ready.notified -> ReadyOffer.OFFER
    look == ListLook.CHECK_FAILED -> ReadyOffer.CHECK_FAILED
    look == ListLook.NOT_OFFERED -> ReadyOffer.NOT_LISTED
    ready.notifiedAtMs == null || nowMs < ready.notifiedAtMs || nowMs - ready.notifiedAtMs >= REPEAT_OFFER_MS -> ReadyOffer.OFFER_AGAIN
    else -> ReadyOffer.TOO_SOON
}

/**
 * An update notification. Each kind has its own ID, so a repeat offer does not replace a failure notice that still shows.
 * The IDs are not the ones of `src/main`: 1 (the link service), 3 (the Android Auto server) and 4 (open the app to reconnect).
 */
internal enum class UpdateNotice(val id: Int) {
    /** "Tap to install". */
    READY(10),

    /** The download failed, the APK failed its checks, or the installer did not start. */
    FAILED(11),
}

/** How one update notification is posted. With [onlyAlertOnce], it makes no new sound while a notification with the same ID still shows. */
internal data class NoticeSpec(val notice: UpdateNotice, val onlyAlertOnce: Boolean)

/** The "Tap to install" notification for [offer]. A repeat is quiet while the earlier one still shows. A first offer alerts. */
internal fun readyNotice(offer: ReadyOffer): NoticeSpec = NoticeSpec(UpdateNotice.READY, onlyAlertOnce = offer == ReadyOffer.OFFER_AGAIN)

/** A failure notice. It alerts each time. */
internal val FAILED_NOTICE = NoticeSpec(UpdateNotice.FAILED, onlyAlertOnce = false)

/** What the stored state says about an update. Versions are the tag without the leading `v`. */
internal data class UpdateState(
    val pendingVersion: String?,
    val ready: ReadyUpdate?,
    val rejectedVersion: String?,
    /** True if the running download was started by the user ("Check now"), so it may use any network. */
    val pendingManual: Boolean = false,
    /** What DownloadManager says about the running download. Only a [DownloadState.WAITING] one is replaced. */
    val pendingState: DownloadState = DownloadState.RUNNING,
)

internal enum class OfferPlan {
    /** The APK of this version is stored and was checked. Offer it if [readyOffer] allows it. */
    OFFER_READY,

    /** A download of this version is running. */
    WAIT_FOR_DOWNLOAD,

    /** A Wi-Fi-only download of this version is queued or paused (it waits for Wi-Fi), and the user asked for it now: remove it and download on any network. A download that transfers data is never restarted. */
    REPLACE_DOWNLOAD,

    /** This version failed the APK checks before. A background check does not download it again. */
    SKIP_REJECTED,

    /** Start the download. */
    DOWNLOAD,
}

internal fun planOffer(offerVersion: String, state: UpdateState, manual: Boolean): OfferPlan = when {
    state.ready?.version == offerVersion -> OfferPlan.OFFER_READY
    state.pendingVersion == offerVersion && manual && !state.pendingManual && state.pendingState == DownloadState.WAITING -> OfferPlan.REPLACE_DOWNLOAD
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

/** [pending] is true if the job is scheduled. [current] is true if the scheduled job is the one that this app version wants (see [jobMismatch]). */
internal fun jobAction(autoCheck: Boolean, pending: Boolean, current: Boolean): JobAction = when {
    autoCheck && pending && current -> JobAction.KEEP
    autoCheck -> JobAction.SCHEDULE
    pending -> JobAction.CANCEL
    else -> JobAction.NOTHING
}

/** What the app start does about the update check. */
internal enum class AppStartCheck { NONE, LEAVE_TO_JOB, RUN }

/** [scheduledNow] is true if this start scheduled a new daily job. That job usually runs within seconds, and its run is the check of this start. */
internal fun appStartCheck(autoCheck: Boolean, scheduledNow: Boolean): AppStartCheck = when {
    !autoCheck -> AppStartCheck.NONE
    scheduledNow -> AppStartCheck.LEAVE_TO_JOB
    else -> AppStartCheck.RUN
}

/**
 * Why a scheduled job is not the one this app version wants, or null if it is the same job. The job is the same when the
 * service and the spec version (an extra that the job carries, see UpdateJobs) match. The interval, flex, flags and network
 * type are not compared: a phone may report them changed, and a compare on them made the app schedule the job again at
 * every start. Change the spec version when the job's own settings change.
 */
internal fun jobMismatch(hasPending: Boolean, service: String?, wantedService: String, specVersion: Int?, wantedSpecVersion: Int): String? = when {
    !hasPending -> "no pending job"
    service != wantedService -> "service differs (found $service, wanted $wantedService)"
    specVersion == null -> "the job has no spec version (wanted $wantedSpecVersion)"
    specVersion != wantedSpecVersion -> "spec version differs (found $specVersion, wanted $wantedSpecVersion)"
    else -> null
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

/** What a tap on "Tap to install" does. */
internal enum class TapAction { INSTALL, WAIT_FOR_SESSION }

/** An old notification can still be in the shade when a car session starts. The tap then waits, so the installer never ends the session. */
internal fun tapAction(sessionActive: Boolean): TapAction = if (sessionActive) TapAction.WAIT_FOR_SESSION else TapAction.INSTALL

/** The most that an update APK may weigh: 100 MB. The release APK is about 23 MB, so this leaves room to grow and stops a runaway file. */
internal const val MAX_APK_BYTES = 100L * 1024 * 1024

/**
 * Why the download of [url] must not start, or null if it may. Only an `https` URL under this
 * repository's release downloads on github.com is allowed. GitHub redirects such a URL to its asset host,
 * and DownloadManager follows the redirect, so only the first host can be checked. A reported [size] above [MAX_APK_BYTES] is refused.
 */
internal fun apkTargetProblem(url: String, size: Long?, owner: String, repo: String): String? {
    val uri = runCatching { java.net.URI(url) }.getOrNull() ?: return "the APK address is not a valid address"
    if (uri.scheme != "https") return "the APK address is not https"
    if (uri.host != "github.com") return "the APK address is not on github.com"
    if (uri.rawUserInfo != null || (uri.port != -1 && uri.port != 443)) return "the APK address has a user name or a port"
    val rawPath = uri.rawPath ?: return "the APK address has no path"
    // A dot segment, written plainly or percent-encoded (%2e, %2E, mixed), could climb out of the repository path.
    // An encoded slash or a backslash could hide one.
    if (rawPath.contains('\\') || rawPath.contains("%2f", ignoreCase = true) || rawPath.contains("%5c", ignoreCase = true)) {
        return "the APK address has an encoded separator"
    }
    if (rawPath.split('/').any { it.replace("%2e", ".", ignoreCase = true).let { segment -> segment == "." || segment == ".." } }) {
        return "the APK address has a dot segment"
    }
    if (uri.normalize().rawPath?.startsWith("/$owner/$repo/releases/download/") != true) return "the APK address is not a release download of this repository"
    if (size != null && size > MAX_APK_BYTES) return "the APK is $size bytes, above the cap of $MAX_APK_BYTES"
    return null
}

/** Why a downloaded file of [length] bytes is refused, or null. */
internal fun apkSizeProblem(length: Long): String? =
    if (length > MAX_APK_BYTES) "the downloaded file is $length bytes, above the cap of $MAX_APK_BYTES" else null

/**
 * A short reason for the diagnostic log: the exception class, plus the message only for an [IllegalStateException]
 * (those come from this code, such as "HTTP 404"). The message of other exceptions can hold a file path or a URL with a query, so it stays out of the log.
 */
internal fun logReason(error: Throwable): String =
    if (error is IllegalStateException) "${error.javaClass.simpleName}: ${error.message}" else error.javaClass.simpleName

/** Runs [block]. An error (for example, DownloadManager failing because the Download Manager app is disabled) is logged and gives null, so a background thread never ends the process. */
internal inline fun <T> guarded(log: (String) -> Unit, what: String, block: () -> T): T? =
    try {
        block()
    } catch (e: Exception) {
        log("$what failed: ${logReason(e)}")
        null
    }
