package io.github.mohammedelsayedahmed.hopscreen.aa

import androidx.compose.ui.graphics.ImageBitmap
import java.util.concurrent.atomic.AtomicInteger
import org.mockito.Mockito.mock

/** #242: made-up song and call messages in the shapes of real sessions. No value in them is real. */
internal object AaCarDataMessages {
    const val MEDIA = AaServiceDiscovery.CHANNEL_MEDIA_PLAYBACK_STATUS
    const val PHONE = AaServiceDiscovery.CHANNEL_PHONE_STATUS

    const val TITLE = "Imaginary Song Title"
    const val ARTIST = "Nobody In Particular"
    const val ALBUM = "Some Made Up Album"
    const val ARABIC_TITLE = "أغنية من الخيال"

    /** A title with signs that a format call, a pattern or a markup reader would take as its own. */
    const val ODD_TITLE = "Zq%s {0} %d \\n \$9 <b>'; -- %n عنوان"
    const val ARABIC_NAME = "اسم غير حقيقي"
    const val NAME = "Made Up Name1"
    const val NUMBER = "+10000000000000"
    const val NAME_2 = "Second Invented Person"
    const val NUMBER_2 = "+20000000000000"

    /** Every text above: none of them may reach a log line or a `toString()`. */
    val PERSONAL = listOf(TITLE, ARTIST, ALBUM, ARABIC_TITLE, ODD_TITLE, ARABIC_NAME, NAME, NUMBER, NAME_2, NUMBER_2)

    /** A made-up picture. It is text, so that a leak of its bytes is easy to find. */
    val COVER = "COVER-BYTES-".repeat(2_700).toByteArray()

    fun metadata(
        title: String? = TITLE, artist: String? = ARTIST, album: String? = ALBUM, cover: ByteArray? = COVER, seconds: Int? = 215,
    ): ByteArray = AaProtobuf.Writer().apply {
        title?.let { string(1, it) }
        artist?.let { string(2, it) }
        album?.let { string(3, it) }
        cover?.let { bytes(4, it) }
        seconds?.let { int(6, it) }
        int(7, 0)
    }.build()

    fun playback(state: Int, seconds: Long): ByteArray = AaProtobuf.Writer()
        .int(1, state).string(2, "Tunebox").varint(3, seconds).bool(4, false).bool(5, false).bool(6, false).build()

    fun call(state: Int, seconds: Int = 0, number: String? = NUMBER, name: String? = NAME, picture: ByteArray? = null): ByteArray =
        AaProtobuf.Writer().int(1, state).int(2, seconds).apply {
            number?.let { string(3, it) }
            name?.let { string(4, it) }
            string(5, "Mobile")
            picture?.let { bytes(6, it) }
        }.build()

    fun phoneStatus(vararg calls: ByteArray): ByteArray =
        AaProtobuf.Writer().apply { calls.forEach { message(1, it) } }.int(2, 0).build()

    /** Stands in for Android's picture decoder and counts its work. */
    class Decoder(private val onDecode: () -> Unit = {}) : (ByteArray, Int, Int) -> ImageBitmap? {
        val count = AtomicInteger()
        override fun invoke(data: ByteArray, offset: Int, length: Int): ImageBitmap? {
            count.incrementAndGet()
            onDecode()
            return mock(ImageBitmap::class.java)
        }
    }
}
