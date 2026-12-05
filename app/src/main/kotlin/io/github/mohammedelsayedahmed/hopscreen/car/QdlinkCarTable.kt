package io.github.mohammedelsayedahmed.hopscreen.car

import android.content.Context
import android.content.pm.PackageManager
import android.database.sqlite.SQLiteDatabase
import java.io.File
import java.util.zip.ZipFile

/**
 * Reads the car table of the QDLink phone app at run time, when that app is installed. The table
 * belongs to the QDLink app: Hopscreen never ships a copy. It opens the app's APK read-only,
 * copies the table to its own cache once per QDLink version, and opens the copy read-only.
 */
object QdlinkCarTable {
    const val PACKAGE = "com.neusoft.qdrivelink"
    private const val ENTRY = "res/raw/linkmanager.db3"
    private const val CACHE_PREFIX = "qdlink-cars-"

    /** The table is about 55 KB; anything much larger is not the QDLink table. */
    private const val MAX_TABLE_BYTES = 2L * 1024 * 1024

    /**
     * SHA-256 of the certificate that signs the QDLink app on Google Play (read from QDLink 1.9.8,
     * which carries the Play source stamp). Any app can take the package name, so the table is
     * read only from the app with this certificate.
     */
    private val SIGNING_CERT_SHA256 = "dfc766cad2d7f5a67ebef4d8834a77a098ae8cb31ae13bcd3e52203e61212fe2"
        .chunked(2).map { it.toInt(16).toByte() }.toByteArray()

    /** The rows with the car's maker and type code, and what the lookup found. */
    fun lookup(context: Context, codes: CarCodes): Pair<TableResult, CarTableRow?> {
        if (!codes.hasCodes) return TableResult.NOT_TRIED to null
        val pm = context.packageManager
        val apk = try {
            File(pm.getApplicationInfo(PACKAGE, 0).sourceDir)
        } catch (_: PackageManager.NameNotFoundException) {
            return TableResult.NOT_INSTALLED to null
        }
        if (!pm.hasSigningCertificate(PACKAGE, SIGNING_CERT_SHA256, PackageManager.CERT_INPUT_SHA256)) {
            return TableResult.UNTRUSTED to null
        }
        return try {
            val db = cachedCopy(context, apk) ?: return TableResult.FAILED to null
            val row = CarNames.pick(query(db, codes).filter(CarNames::isSane), codes)
            (if (row != null) TableResult.FOUND else TableResult.NO_ROW) to row
        } catch (e: Exception) {
            TableResult.FAILED to null
        }
    }

    /** The table copied out of [apk]; a new QDLink version gets a new copy and the old one goes. */
    private fun cachedCopy(context: Context, apk: File): File? {
        val name = "$CACHE_PREFIX${apk.length()}-${apk.lastModified()}.db"
        val copy = File(context.cacheDir, name)
        if (copy.isFile) return copy
        context.cacheDir.listFiles { f -> f.name.startsWith(CACHE_PREFIX) }?.forEach { it.delete() }
        val part = File(context.cacheDir, "$name.part")
        ZipFile(apk).use { zip ->
            val entry = zip.getEntry(ENTRY) ?: return null
            if (entry.size > MAX_TABLE_BYTES) return null
            val copied = zip.getInputStream(entry).use { input -> part.outputStream().use { copyAtMost(input, it, MAX_TABLE_BYTES) } }
            if (!copied) {
                part.delete()
                return null
            }
        }
        return if (part.renameTo(copy)) copy else null
    }

    /** Copies [input] to [output]; false when it is longer than [max] bytes. */
    private fun copyAtMost(input: java.io.InputStream, output: java.io.OutputStream, max: Long): Boolean {
        val buffer = ByteArray(8192)
        var total = 0L
        while (true) {
            val n = input.read(buffer)
            if (n < 0) return true
            total += n
            if (total > max) return false
            output.write(buffer, 0, n)
        }
    }

    private fun query(file: File, codes: CarCodes): List<CarTableRow> {
        val flags = SQLiteDatabase.OPEN_READONLY or SQLiteDatabase.NO_LOCALIZED_COLLATORS
        return SQLiteDatabase.openDatabase(file.path, null, flags).use { db ->
            db.rawQuery(
                "SELECT factoryid, typeid, huid, factory, type, name FROM linkmanager " +
                    "WHERE upper(factoryid) = ? AND upper(typeid) = ?",
                arrayOf(codes.maker, codes.type),
            ).use { c ->
                buildList {
                    while (c.moveToNext()) {
                        // An empty (NULL) column is read as "", so one odd row does not stop the whole read.
                        fun text(i: Int) = c.getString(i).orEmpty()
                        add(CarTableRow(text(0), text(1), text(2), text(3), text(4), c.getString(5)))
                    }
                }
            }
        }
    }
}
