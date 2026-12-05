package io.github.mohammedelsayedahmed.hopscreen.diagnostics

/** One log file on disk, as far as the size limit cares. */
internal data class LogFileInfo(val name: String, val size: Long, val modified: Long)

/** Keeps the log folder under a size limit by deleting the oldest files first. */
internal object LogRetention {
    /** The names to delete so the rest fit in [maxTotal] bytes. [keep] is never deleted. */
    fun toDelete(files: List<LogFileInfo>, keep: String?, maxTotal: Long): List<String> {
        var total = files.sumOf { it.size }
        val out = mutableListOf<String>()
        for (f in files.sortedWith(compareBy({ it.modified }, { it.name }))) {
            if (total <= maxTotal) break
            if (f.name == keep) continue
            out += f.name
            total -= f.size
        }
        return out
    }
}
