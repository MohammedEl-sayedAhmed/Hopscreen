package io.github.mohammedelsayedahmed.hopscreen.carscreen

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import io.github.mohammedelsayedahmed.hopscreen.aa.AaCarData
import io.github.mohammedelsayedahmed.hopscreen.aa.AaProtobuf
import io.github.mohammedelsayedahmed.hopscreen.aa.AaServiceDiscovery
import io.github.mohammedelsayedahmed.hopscreen.aa.AaStatusLog
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.util.zip.CRC32

/** A song that nobody made. [metadata] and [status] are the two messages that Android Auto sends for it. */
internal data class MadeUpSong(
    val title: String, val artist: String?, val cover: MadeUpCover?,
    /** Null for a length that is not known, as for live radio. */
    val seconds: Int? = 221,
    val playing: Boolean = true, val at: Long = 84,
) {
    fun metadata(): ByteArray = AaProtobuf.Writer().apply {
        string(1, title)
        artist?.let { string(2, it) }
        string(3, ALBUM)
        cover?.let { bytes(4, it.png) }
        seconds?.let { int(6, it) }
    }.build()

    fun status(): ByteArray = AaProtobuf.Writer().int(1, if (playing) 2 else 3).string(2, MUSIC_APP).varint(3, at).build()

    companion object {
        const val ALBUM = "Songs of the Tin Harbour"
        const val MUSIC_APP = "Tunebox"
        val ENGLISH = MadeUpSong("Paper Boats at Noon", "The Window Counters", MadeUpCover.PLUM)
        val ARABIC = MadeUpSong("مراكب ورق وقت الضهر", "عدّادين الشبابيك", MadeUpCover.BLUE)
        val LONG = MadeUpSong(
            "A Very Long Song Title That Does Not Fit Into One Line Of The Card", "And An Artist With A Name That Is Much Too Long As Well",
            MadeUpCover.TEAL, seconds = 3725, at = 3605,
        )

        /** Titles with two directions: "(Live)" and "?" must stand at the end of the title, on each page. */
        val ARABIC_LIVE = MadeUpSong("مراكب ورق (Live)", "عدّادين الشبابيك feat. The Window Counters", MadeUpCover.BLUE)
        val QUESTION = MadeUpSong("What Now?", "The Window Counters", MadeUpCover.PLUM)
    }
}

/** A paper boat on water. [ground] is the colour of its top left corner. */
internal class MadeUpCover(val ground: Int, private val water: Int, private val boat: Int, private val sun: Int) {
    val png: ByteArray by lazy {
        // Small, because the made-up phone sends it in one piece.
        val picture = Bitmap.createBitmap(300, 300, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(picture).apply { scale(0.5f, 0.5f) }
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        canvas.drawColor(ground)
        paint.color = sun
        canvas.drawCircle(430f, 170f, 90f, paint)
        paint.color = water
        canvas.drawRect(0f, 400f, 600f, 600f, paint)
        paint.color = boat
        canvas.drawPath(Path().apply { moveTo(120f, 360f); lineTo(480f, 360f); lineTo(400f, 450f); lineTo(200f, 450f); close() }, paint)
        canvas.drawPath(Path().apply { moveTo(300f, 140f); lineTo(300f, 340f); lineTo(170f, 340f); close() }, paint)
        withMark(ByteArrayOutputStream().also { picture.compress(Bitmap.CompressFormat.PNG, 100, it) }.toByteArray())
    }

    /** Puts [MARK] into the picture as a PNG comment, right after the header. No picture shows it. */
    private fun withMark(png: ByteArray): ByteArray {
        val chunk = "tEXtComment\u0000$MARK".toByteArray(Charsets.ISO_8859_1)
        val crc = CRC32().apply { update(chunk) }.value.toInt()
        val whole = ByteBuffer.allocate(chunk.size + 8).putInt(chunk.size - 4).put(chunk).putInt(crc).array()
        return png.copyOf(HEADER) + whole + png.copyOfRange(HEADER, png.size)
    }

    companion object {
        /** A text in each cover, so that a search finds a cover also when its other bytes are lost on their way through a text. */
        const val MARK = "Tin-Harbour-Cover-Mark"

        /** The PNG signature and the first chunk. */
        private const val HEADER = 33
        val PLUM = MadeUpCover(Color.rgb(96, 40, 110), Color.rgb(52, 20, 66), Color.rgb(250, 232, 190), Color.rgb(240, 150, 60))
        val BLUE = MadeUpCover(Color.rgb(30, 90, 170), Color.rgb(16, 50, 110), Color.WHITE, Color.rgb(250, 210, 80))
        val TEAL = MadeUpCover(Color.rgb(20, 120, 110), Color.rgb(10, 70, 66), Color.rgb(240, 244, 236), Color.rgb(250, 190, 90))
        val LIGHT = MadeUpCover(Color.rgb(250, 248, 240), Color.rgb(236, 240, 244), Color.rgb(222, 226, 232), Color.rgb(255, 250, 225))
        val DARK = MadeUpCover(Color.rgb(8, 8, 12), Color.rgb(4, 6, 16), Color.rgb(24, 28, 44), Color.rgb(30, 18, 18))
    }
}

/** Gives [song] straight to the app's own data. [FakePhone.play] sends it through a whole session. */
internal fun AaCarData.Session.play(song: MadeUpSong) {
    onMessage(AaServiceDiscovery.CHANNEL_MEDIA_PLAYBACK_STATUS, AaStatusLog.MSG_PLAYBACK_METADATA, song.metadata())
    onMessage(AaServiceDiscovery.CHANNEL_MEDIA_PLAYBACK_STATUS, AaStatusLog.MSG_PLAYBACK_STATUS, song.status())
}
