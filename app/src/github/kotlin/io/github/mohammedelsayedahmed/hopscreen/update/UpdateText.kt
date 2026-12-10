package io.github.mohammedelsayedahmed.hopscreen.update

// The text that the update code puts into its strings. Plain functions with no Android calls, so a unit test can check them.
// Each Arabic string that takes this text isolates its own placeholder (FSI %1$s PDI, AgDR-0016), so the text carries no bidi marks.

/** A version as the update texts show it: `v1.0.1`. */
internal fun shownVersion(version: String): String = "v$version"

/** The reason that the "check failed" toast shows, or null when [error] has no message: the toast then uses its plain text. */
internal fun failureReason(error: Throwable?): String? = error?.message?.takeIf { it.isNotBlank() }
