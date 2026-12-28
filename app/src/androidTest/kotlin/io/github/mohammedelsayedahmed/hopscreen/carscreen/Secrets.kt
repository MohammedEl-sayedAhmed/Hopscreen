package io.github.mohammedelsayedahmed.hopscreen.carscreen

import android.util.Log
import io.github.mohammedelsayedahmed.hopscreen.diagnostics.ProtocolSniffer
import java.io.File
import java.io.InputStream
import java.nio.charset.StandardCharsets

/** Something that no log may have, as it is and as the two kinds of hex that the app writes. */
internal class Secret(val name: String, bytes: ByteArray) {
    constructor(name: String, text: String) : this(name, text.toByteArray())

    private val forms = listOf(
        String(bytes, StandardCharsets.ISO_8859_1),
        bytes.joinToString(" ") { "%02x".format(it) },
        bytes.joinToString("") { "%02x".format(it) },
    )

    fun isIn(line: String) = forms.any { line.contains(it, ignoreCase = true) }
}

/** The names of the secrets that are in this text. Each byte is one letter, so it also finds Arabic. */
private fun found(input: InputStream, secrets: List<Secret>): Set<String> {
    val names = mutableSetOf<String>()
    input.bufferedReader(StandardCharsets.ISO_8859_1).useLines { lines ->
        for (line in lines) secrets.filter { it.isIn(line) }.mapTo(names) { it.name }
    }
    return names
}

/** Checks that the search finds each of [secrets] in [bytes], in each form in which the app could write these bytes. */
internal fun Bench.searchKnows(what: String, secrets: List<Secret>, bytes: ByteArray) {
    val forms = mapOf(
        "a file" to bytes, "text" to bytes.decodeToString().toByteArray(),
        "the app's hex of 256 bytes" to ProtocolSniffer.hexPreview(bytes, 256).toByteArray(),
    )
    val missed = forms.flatMap { (form, written) -> (secrets.map { it.name } - found(written.inputStream(), secrets)).map { "$it as $form" } }
    check("the search knows $what as a file, as text and as hex", missed.isEmpty(), missed)
}

/**
 * Checks that neither the system log nor a file of the app has one of [secrets], which are parts of [what]. The same
 * search must find [written], which the app does write into its own log, so a search in the wrong place fails.
 *
 * No line of the checks may have a secret: the report goes into the system log too.
 */
internal fun Bench.staysPrivate(what: String, secrets: List<Secret>, written: String) {
    val known = Secret("what the app writes", written)
    Log.i("CarScreenChecks", "a line for the search: $written")
    val files = listOf(app.dataDir, app.getExternalFilesDir(null)!!.parentFile!!)
        .flatMap { root -> root.walkTopDown().filter { it.isFile && it.canRead() } }
        // Our own pictures.
        .filter { "car-screen" !in it.path.split(File.separator) }
    waitUntil(5000) { files.any { found(it.inputStream(), listOf(known)).isNotEmpty() } }
    val inFiles = files.flatMap { file -> found(file.inputStream(), secrets).map { "$it in ${file.name}" } }
    check("the search reads the app's own log", files.any { found(it.inputStream(), listOf(known)).isNotEmpty() }, "${files.size} files")
    check("no file of the app has $what", inFiles.isEmpty(), inFiles)
    val inLog = phone.read("logcat -d") { found(it, secrets + known) }
    check("the search reads the system log", known.name in inLog)
    check("the system log does not have $what", (inLog - known.name).isEmpty(), inLog - known.name)
}
