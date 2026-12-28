package io.github.mohammedelsayedahmed.hopscreen.carscreen

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Rect
import java.io.File

/** Keeps pictures for a person to look at, in one folder for each screen size, with one contact sheet for each folder. */
internal class Pictures(app: Context) {
    private val root = File(app.filesDir, "car-screen")

    fun clear() {
        root.deleteRecursively()
    }

    fun save(name: String, picture: Bitmap) = write(File(root, "${picture.width}x${picture.height}/$name.png"), picture)

    /** One picture for each screen size, with all the pages of that size next to each other. */
    fun makeSheets() {
        for (folder in root.listFiles { f -> f.isDirectory }.orEmpty().sorted()) {
            val files = folder.listFiles().orEmpty().sorted()
            if (files.isNotEmpty()) write(File(root, "all-${folder.name}.png"), sheet(files))
        }
    }

    private fun sheet(files: List<File>): Bitmap {
        val (width, height) = files.first().parentFile!!.name.split("x").map { it.toInt() }
        val columns = if (width > height) 3 else 5
        val cellWidth = if (width > height) 640 else 320
        val cellHeight = cellWidth * height / width
        val rows = (files.size + columns - 1) / columns
        val sheet = Bitmap.createBitmap(GAP + columns * (cellWidth + GAP), GAP + rows * (cellHeight + LABEL + GAP), Bitmap.Config.ARGB_8888)
        val canvas = Canvas(sheet).apply { drawColor(Color.DKGRAY) }
        val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply { color = Color.WHITE; textSize = 22f }
        files.forEachIndexed { i, file ->
            val x = GAP + i % columns * (cellWidth + GAP)
            val y = GAP + i / columns * (cellHeight + LABEL + GAP)
            canvas.drawText(file.nameWithoutExtension, x.toFloat(), y + 24f, paint)
            val picture = BitmapFactory.decodeFile(file.path)
            canvas.drawBitmap(picture, null, Rect(x, y + LABEL, x + cellWidth, y + LABEL + cellHeight), paint)
            picture.recycle()
        }
        return sheet
    }

    private fun write(file: File, picture: Bitmap) {
        file.parentFile!!.mkdirs()
        file.outputStream().use { picture.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    private companion object {
        const val GAP = 16
        const val LABEL = 34
    }
}

/** How many pixels are not the same. Two sizes differ in every pixel. */
internal fun differentPixels(a: Bitmap, b: Bitmap): Int {
    if (a.width != b.width || a.height != b.height) return maxOf(a.width * a.height, b.width * b.height)
    val inA = IntArray(a.width * a.height)
    val inB = IntArray(inA.size)
    a.getPixels(inA, 0, a.width, 0, 0, a.width, a.height)
    b.getPixels(inB, 0, b.width, 0, 0, b.width, b.height)
    return inA.indices.count { inA[it] != inB[it] }
}
