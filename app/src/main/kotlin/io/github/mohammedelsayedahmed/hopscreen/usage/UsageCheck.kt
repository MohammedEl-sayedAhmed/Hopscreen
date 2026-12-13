package io.github.mohammedelsayedahmed.hopscreen.usage

import java.util.Locale

/**
 * One usage event as the queue keeps it. It has no time and no session id: the sender adds both when it sends the
 * event. [props] are the event's own values, [system] the fields of every event (`systemProps`).
 */
internal data class UsageEvent(val name: String, val props: Map<String, Any>, val system: Map<String, Any>)

/**
 * The only path to the network. The event comes back only when its name, each prop and each field of `systemProps`
 * match [UsageTables] exactly: no prop is missing, no prop is added, and each value passes its rule. Any other event
 * gives null, and the caller drops it. The returned copy holds only the values of the tables, in their order.
 */
internal fun checked(event: UsageEvent): UsageEvent? {
    val rules = UsageTables.EVENTS[event.name] ?: return null
    val props = only(event.props, rules) ?: return null
    val system = only(event.system, UsageTables.SYSTEM) ?: return null
    return UsageEvent(event.name, props, system)
}

/** [values] in the order of [rules], or null when a key differs or a value breaks its rule. */
private fun only(values: Map<String, Any>, rules: Map<String, Rule>): Map<String, Any>? {
    if (values.keys != rules.keys) return null
    val out = LinkedHashMap<String, Any>(rules.size)
    for ((key, rule) in rules) {
        val value = values[key]
        if (value == null || !rule.accepts(value)) return null
        out[key] = value
    }
    return out
}

/**
 * The fields of every event: Android and its version, the language of the phone, the app version, the SDK level,
 * this module's version, and [debug] (true only in a debug build that a developer started with a test key).
 */
internal fun systemProps(osRelease: String?, locale: Locale, appVersion: String, sdkLevel: Int, debug: Boolean): Map<String, Any> =
    linkedMapOf(
        "osName" to "Android",
        "osVersion" to UsagePatterns.osVersion(osRelease),
        "locale" to UsagePatterns.locale(locale),
        "appVersion" to appVersion,
        "engineName" to "android-sdk",
        "engineVersion" to sdkLevel.toString(),
        "sdkVersion" to UsageTables.SDK_VERSION,
        "isDebug" to debug,
    )
