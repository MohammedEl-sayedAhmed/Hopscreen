package io.github.mohammedelsayedahmed.hopscreen.diagnostics

import android.content.Context
import io.github.mohammedelsayedahmed.hopscreen.connection.ConnectionSnapshot
import io.github.mohammedelsayedahmed.hopscreen.connection.ConnectionStateHolder

/**
 * Logs every change of the car link state (phase, cable or wireless, wireless step, error, car)
 * with the fields that changed and the line of code that changed them. The byte counters are
 * left out: they change on every read.
 */
object ConnectionLog {
    private var started = false

    fun start(context: Context) {
        if (started) return
        started = true
        val logger = DiagnosticLogger(context, "link", LogCategory.LINK)
        var last = ConnectionStateHolder.snapshot
        logger.log("state at start: ${describe(ConnectionSnapshot(), last) ?: "nothing connected"}")
        // update() calls listeners on the caller's thread while it holds its lock, so `last` needs no other lock.
        ConnectionStateHolder.addListener { now ->
            val change = describe(last, now)
            last = now
            if (change != null) logger.log("state $change (by ${caller()})")
        }
    }

    /** `field: old -> new` for each changed field, or null when only the byte counters changed. */
    internal fun describe(old: ConnectionSnapshot, new: ConnectionSnapshot): String? {
        val parts = mutableListOf<String>()
        fun field(name: String, a: Any?, b: Any?) {
            if (a != b) parts += "$name: $a -> $b"
        }
        field("phase", old.phase, new.phase)
        field("link", old.link, new.link)
        field("wireless", old.wireless, new.wireless)
        field("error", old.lastError, new.lastError)
        field("car", car(old), car(new))
        field("car name confirmed", old.carIdentity?.confirmed, new.carIdentity?.confirmed)
        field("car shows picture", old.carShowsPicture, new.carShowsPicture)
        field("accessory", accessory(old), accessory(new))
        field("reconnects", old.reconnectAttempts, new.reconnectAttempts)
        field("target", old.target?.name, new.target?.name)
        field("suggestion", old.suggestion?.name, new.suggestion?.name)
        return parts.takeIf { it.isNotEmpty() }?.joinToString(", ")
    }

    /** The car's name; a name the driver typed is personal, so only its length goes to the log. */
    private fun car(s: ConnectionSnapshot): String? {
        val name = s.carName ?: return null
        return if (s.carIdentity?.fromUser == true) "(name set by user, ${name.length} chars)" else name
    }

    private fun accessory(s: ConnectionSnapshot) =
        if (s.accessoryManufacturer == null && s.accessoryModel == null) null else "${s.accessoryManufacturer}/${s.accessoryModel}"

    /** The first frame outside the state holder and this logger: the code that asked for the change. */
    private fun caller(): String = Throwable().stackTrace.firstOrNull { f ->
        !isClassOf(f.className, ConnectionStateHolder::class.java) && !isClassOf(f.className, ConnectionLog::class.java) &&
            !f.className.startsWith("java.") && !f.className.startsWith("kotlin.")
    }?.let { "${it.className.substringAfterLast('.')}.${it.methodName}:${it.lineNumber}" } ?: "unknown"

    /** [name] is [type] or one of its lambdas or inner classes (`Type$...`). */
    private fun isClassOf(name: String, type: Class<*>) = name == type.name || name.startsWith(type.name + "$")
}
