package io.github.mohammedelsayedahmed.hopscreen.diagnostics

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.core.content.FileProvider
import java.io.BufferedWriter
import java.io.File
import java.io.FileWriter
import java.io.Writer
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/**
 * Writes the app's timeline: one shared log file per app session (rolled over at
 * [MAX_BYTES_PER_FILE]), where every subsystem's logger writes lines with the wall time, the time
 * since the session started, the session id, a [LogCategory] and its own [tag]
 * (format: [LogFormat.line]). Old files are deleted once the folder passes [MAX_BYTES_TOTAL].
 * Nothing the app does depends on these files.
 */
class DiagnosticLogger(
    private val context: Context,
    private val tag: String,
    private val category: LogCategory = LogFormat.categoryFor(tag),
) {

    fun log(line: String) = write(context, category, tag, line)

    /** A line in the [LogCategory.ERROR] category, whatever this logger's own category is. */
    fun error(line: String) = write(context, LogCategory.ERROR, tag, line)

    /** Logs [bytes] as a classic hex+ASCII dump, [direction] e.g. "RX"/"TX". */
    fun logBytes(direction: String, bytes: ByteArray, length: Int) {
        val hex = StringBuilder()
        val ascii = StringBuilder()
        for (i in 0 until length) {
            val b = bytes[i]
            hex.append(String.format("%02X ", b))
            ascii.append(if (b in 0x20..0x7e) b.toInt().toChar() else '.')
        }
        log("$direction ($length bytes): $hex | $ascii")
    }

    fun latestLogFile(): File = flushedCurrentFile(context)

    /**
     * Records that this session ended in an uncaught exception: the trace, then a crash mark line
     * (see [LogFormat.crashedSession]) that the export reads. The call waits until both lines are
     * on disk, because the process is about to end. The file stays in the app's own storage with
     * the other logs and goes out with "Send logs".
     */
    fun crash(threadName: String, throwable: Throwable) {
        error("FATAL on $threadName: ${throwable.stackTraceToString()}")
        write(context, LogCategory.ERROR, LogFormat.CRASH_TAG, "${LogFormat.CRASH_MARK}: ${throwable.javaClass.name} on $threadName")
        flushedCurrentFile(context)
    }

    /** Builds a share-sheet [Intent] for the current log file. */
    fun shareLatestIntent(): Intent = shareFileIntent(latestLogFile())

    fun shareFileIntent(file: File): Intent {
        val uri: Uri = FileProvider.getUriForFile(
            context,
            "${context.packageName}.fileprovider",
            file,
        )
        return Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_STREAM, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
    }

    /**
     * Zips every kept log file and builds a share-sheet [Intent], so a tester can send them from any
     * chat app. Personal data and unique IDs are masked in the copy (see [LogMasker]); the files on
     * the phone stay as they are. Every kept session goes in, not only the ones since the last
     * export, so a cancelled share loses nothing. The zip also holds `metadata.json` (see
     * [LogMetadata]), which the app writes.
     */
    fun shareAllLogsIntent(): Intent {
        val kept = logDir(context).listFiles().orEmpty()
        log("export: ${kept.size} files, ${kept.sumOf { it.length() }} bytes")
        val dir = File(context.cacheDir, "reports").apply { mkdirs() }
        dir.listFiles()?.forEach { it.delete() }
        val zip = File(dir, "Hopscreen-logs-${BuildIdentity.current.fileTag()}-${SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US).format(Date())}.zip")
        // On the writer thread: no line is added while the two masking passes read the files,
        // so pass 2 never meets a value that pass 1 did not see. Other threads only queue meanwhile.
        val masked = writer.submit<Int> {
            out?.flush()
            val files = logDir(context).listFiles()?.sortedBy { it.name }.orEmpty()
            val metadata = LogMetadata.json(BuildIdentity.current.line(), DeviceFacts.read(context), LogMetadata.scan(files), java.util.TimeZone.getDefault().id)
            writeMaskedZip(files, zip, metadata)
        }.get(EXPORT_TIMEOUT_SECONDS, TimeUnit.SECONDS)
        log("export: zip ${zip.length()} bytes, $masked values masked")
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", zip)
        return Intent(Intent.ACTION_SEND).apply {
            type = "application/zip"
            putExtra(Intent.EXTRA_STREAM, uri)
            putExtra(Intent.EXTRA_SUBJECT, zip.name)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
    }

    companion object {
        internal const val MAX_BYTES_PER_FILE = 4L * 1024 * 1024 // 4 MiB, then roll over
        internal const val MAX_BYTES_TOTAL = 64L * 1024 * 1024 // then the oldest files go
        private const val EXPORT_TIMEOUT_SECONDS = 60L
        private val TIMESTAMP_FORMAT = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss.SSS", Locale.US)

        /** A short random id for this app session; every line carries it. */
        val sessionId: String = String.format(Locale.US, "%06x", java.util.Random().nextInt(0x1000000))
        private val sessionStartNanos = System.nanoTime()

        /**
         * Writes [files] into [zip], masked with one [LogMasker] across all of them, and [metadata]
         * as `metadata.json` when it is given (it holds no ID, so it is not masked); returns how
         * many values it masked.
         */
        internal fun writeMaskedZip(files: List<File>, zip: File, metadata: String? = null): Int {
            val masker = LogMasker()
            files.forEach { f -> f.useLines { lines -> lines.forEach(masker::collect) } }
            ZipOutputStream(zip.outputStream()).use { out ->
                files.forEach { f ->
                    out.putNextEntry(ZipEntry(f.name))
                    val w = out.bufferedWriter()
                    f.useLines { lines -> lines.forEach { w.write(masker.mask(it)); w.write("\n") } }
                    w.flush()
                    out.closeEntry()
                }
                if (metadata != null) {
                    out.putNextEntry(ZipEntry(LogMetadata.FILE_NAME))
                    out.write(metadata.toByteArray())
                    out.closeEntry()
                }
                out.putNextEntry(ZipEntry("README.txt"))
                out.write(("Hopscreen logs. ${masker.size} personal values or unique IDs are masked as <id-N>; " +
                    "the same value has the same N in every file. Values in car request bodies were masked " +
                    "when the log was written, as <pxc-SESSION-N>; N is counted inside one session. " +
                    "metadata.json says which build, phone, Android Auto and car the logs come from, " +
                    "which time they cover and which sessions crashed.\n").toByteArray())
                out.closeEntry()
            }
            return masker.size
        }

        // One thread owns the file and callers only enqueue, so the AA receive loop
        // never waits on disk. The fields below are touched on that thread only.
        private val writer = ThreadPoolExecutor(1, 1, 0L, TimeUnit.MILLISECONDS, LinkedBlockingQueue()) { r ->
            Thread(r, "DiagnosticLogger").apply { isDaemon = true }
        }

        @Volatile
        private var currentFileRef: File? = null
        private var out: Writer? = null
        private var bytesWritten = 0L

        private fun logDir(context: Context): File =
            File(context.getExternalFilesDir(null), "logs").apply { mkdirs() }

        private fun currentFile(context: Context, timeMs: Long = System.currentTimeMillis(), sinceStartMs: Long = sinceStartMs()): File {
            val existing = currentFileRef
            if (existing != null && out != null && bytesWritten <= MAX_BYTES_PER_FILE) return existing
            out?.close()
            val stamp = SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US).format(Date())
            val dir = logDir(context)
            var file = File(dir, "hopscreen-$stamp-$sessionId.log")
            var n = 2
            while (file.exists()) file = File(dir, "hopscreen-$stamp-$sessionId-${n++}.log")
            out = BufferedWriter(FileWriter(file, true))
            bytesWritten = file.length()
            writeBuildLine(timeMs, sinceStartMs)
            trim(dir, keep = file.name)
            return file.also { currentFileRef = it }
        }

        /**
         * The first line of every new log file names the build, so a file that is cut out of a
         * long log still says which build wrote it. Runs on the writer thread, like every write.
         */
        private fun writeBuildLine(timeMs: Long, sinceStartMs: Long) {
            val text = LogFormat.line(
                TIMESTAMP_FORMAT.format(Date(timeMs)), sinceStartMs, sessionId, LogFormat.categoryFor("build"), "build",
                "new log file ${BuildIdentity.current.line()}",
            ) + "\n"
            out?.write(text)
            bytesWritten += text.length
        }

        /**
         * Deletes the oldest files so that the older files fit in [MAX_BYTES_TOTAL] minus one full
         * file. The new file ([keep]) is empty now and grows up to [MAX_BYTES_PER_FILE] (plus one
         * line), so the folder never passes [MAX_BYTES_TOTAL] by more than one line.
         */
        private fun trim(dir: File, keep: String) {
            val files = dir.listFiles()?.filter { it.isFile && it.name != keep }.orEmpty()
            val infos = files.map { LogFileInfo(it.name, it.length(), it.lastModified()) }
            LogRetention.toDelete(infos, null, MAX_BYTES_TOTAL - MAX_BYTES_PER_FILE).forEach { File(dir, it).delete() }
        }

        private fun sinceStartMs() = (System.nanoTime() - sessionStartNanos) / 1_000_000

        private fun write(context: Context, category: LogCategory, tag: String, message: String) {
            val timeMs = System.currentTimeMillis()
            val sinceStartMs = sinceStartMs()
            writer.execute { writeNow(context, timeMs, sinceStartMs, category, tag, message) }
        }

        private fun writeNow(context: Context, timeMs: Long, sinceStartMs: Long, category: LogCategory, tag: String, message: String) {
            runCatching {
                currentFile(context, timeMs, sinceStartMs)
                val text = LogFormat.line(TIMESTAMP_FORMAT.format(Date(timeMs)), sinceStartMs, sessionId, category, tag, message) + "\n"
                out?.write(text)
                bytesWritten += text.length
                if (writer.queue.isEmpty()) out?.flush()
            }
        }

        private fun flushedCurrentFile(context: Context): File =
            runCatching { writer.submit<File> { currentFile(context).also { out?.flush() } }.get(2, TimeUnit.SECONDS) }
                .getOrElse { currentFileRef ?: File(logDir(context), "hopscreen.log") }

        /** Deletes every rolled-over log file and starts fresh on the next write. */
        fun clearAll(context: Context) {
            runCatching {
                writer.submit {
                    runCatching { out?.close() }
                    out = null
                    currentFileRef = null
                    logDir(context).listFiles()?.forEach { it.delete() }
                }.get(2, TimeUnit.SECONDS)
            }
        }
    }
}
