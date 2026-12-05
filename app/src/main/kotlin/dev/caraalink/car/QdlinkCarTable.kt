package dev.caraalink.car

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

    /** The rows with the car's maker and type code, and what the lookup found. */
    fun lookup(context: Context, codes: CarCodes): Pair<TableResult, CarTableRow?> {
        if (!codes.hasCodes) return TableResult.NOT_TRIED to null
        val apk = try {
            File(context.packageManager.getApplicationInfo(PACKAGE, 0).sourceDir)
        } catch (_: PackageManager.NameNotFoundException) {
            return TableResult.NOT_INSTALLED to null
        }
        return try {
            val db = cachedCopy(context, apk) ?: return TableResult.FAILED to null
            val row = CarNames.pick(query(db, codes), codes)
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
            zip.getInputStream(entry).use { input -> part.outputStream().use { input.copyTo(it) } }
        }
        return if (part.renameTo(copy)) copy else null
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
                        add(CarTableRow(c.getString(0), c.getString(1), c.getString(2), c.getString(3), c.getString(4), c.getString(5)))
                    }
                }
            }
        }
    }
}
