package io.github.mohammedelsayedahmed.hopscreen.aa

import android.graphics.BitmapFactory
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap

/** Decodes the cover of a song for the car screen. It is slow: never call it on the receive thread. */
internal object AaCoverDecoder {
    /** A picture with a longer side is refused: a small file can claim a size that fills the memory. */
    private const val MAX_SIDE = 4_096

    /** The longer side of the result at most. The car screen shows the cover on a part of its height. */
    private const val TARGET_SIDE = 640

    /** The picture in [data], made smaller if it is large, or null if it is refused or not a picture. */
    fun decode(data: ByteArray, offset: Int, length: Int): ImageBitmap? {
        val options = BitmapFactory.Options()
        options.inJustDecodeBounds = true
        BitmapFactory.decodeByteArray(data, offset, length, options)
        options.inSampleSize = sampleSize(options.outWidth, options.outHeight) ?: return null
        options.inJustDecodeBounds = false
        return BitmapFactory.decodeByteArray(data, offset, length, options)?.asImageBitmap()
    }

    /** By how much each side is divided, a power of 2 as Android wants it; null for a size that is refused. */
    internal fun sampleSize(width: Int, height: Int): Int? {
        if (width !in 1..MAX_SIDE || height !in 1..MAX_SIDE) return null
        var sample = 1
        while (maxOf(width, height) / sample > TARGET_SIDE) sample *= 2
        return sample
    }
}
