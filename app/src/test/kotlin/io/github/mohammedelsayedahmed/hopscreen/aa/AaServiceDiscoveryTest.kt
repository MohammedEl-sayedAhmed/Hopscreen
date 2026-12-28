package io.github.mohammedelsayedahmed.hopscreen.aa

import io.github.mohammedelsayedahmed.hopscreen.aa.AaServiceDiscovery.AaResolution
import org.junit.Assert.assertEquals
import org.junit.Test

/** The margins and the service discovery message. What a car shows for them needs a live car. */
class AaServiceDiscoveryTest {

    @Test
    fun `this car (1920x720, 2point67-to-1) crops height off a 1920x1080 resolution`() {
        val (widthMargin, heightMargin) = AaServiceDiscovery.autoMargin(AaResolution.R1920X1080, carWidth = 1920, carHeight = 720)

        assertEquals(0, widthMargin)
        assertEquals(360, heightMargin)
    }

    @Test
    fun `a square car crops only the width`() {
        val (widthMargin, heightMargin) = AaServiceDiscovery.autoMargin(AaResolution.R1280X720, carWidth = 720, carHeight = 720)

        assertEquals(0, heightMargin)
        assertEquals(560, widthMargin)
    }

    @Test
    fun `a car screen that fits inside the video gets exactly its own size`() {
        assertEquals(160 to 360, AaServiceDiscovery.autoMargin(AaResolution.R1920X1080, 1760, 720))
        assertEquals(256 to 120, AaServiceDiscovery.autoMargin(AaResolution.R1280X720, 1024, 600))
        assertEquals(640 to 360, AaServiceDiscovery.autoMargin(AaResolution.R1920X1080, 1280, 720))
    }

    @Test
    fun `a car screen larger than the video is matched by shape only`() {
        assertEquals(0 to 540, AaServiceDiscovery.autoMargin(AaResolution.R1920X1080, 2560, 720))
        assertEquals(0 to 196, AaServiceDiscovery.autoMargin(AaResolution.R1280X720, 1760, 720))
        // A tall screen with a landscape video, when "Car screen shape" says Wide.
        assertEquals(1312 to 0, AaServiceDiscovery.autoMargin(AaResolution.R1920X1080, 1080, 1920))
    }

    @Test
    fun `every margin is even, because half of it is on each side`() {
        for (w in 600..2600 step 7) for (h in 400..1200 step 7) {
            val (wm, hm) = AaServiceDiscovery.autoMargin(AaResolution.R1920X1080, w, h)
            assertEquals("${w}x$h", 0 to 0, wm % 2 to hm % 2)
        }
    }

    @Test
    fun `an exact aspect match needs no crop`() {
        val (widthMargin, heightMargin) = AaServiceDiscovery.autoMargin(AaResolution.R1280X720, carWidth = 1280, carHeight = 720)

        assertEquals(0, widthMargin)
        assertEquals(0, heightMargin)
    }

    @Test
    fun `phone-plays-audio mode declares only a 16 kHz mono system sink, so AA keeps music on the phone`() {
        val response = AaProtobuf.parse(AaServiceDiscovery.build(AaServiceDiscovery.Config(phoneMediaAudio = true)))
        val audioService = response.filter { it.number == 1 }.map { AaProtobuf.parse(it.bytes!!) }
            .first { svc -> svc.first { it.number == 1 }.varint == AaServiceDiscovery.CHANNEL_MEDIA_SINK_MEDIA_AUDIO.toLong() }
        val sink = AaProtobuf.parse(audioService.first { it.number == 3 }.bytes!!)
        val audioConfig = AaProtobuf.parse(sink.first { it.number == 3 }.bytes!!)

        assertEquals(AaServiceDiscovery.AUDIO_STREAM_SYSTEM.toLong(), sink.first { it.number == 2 }.varint)
        assertEquals(16_000L to 1L, audioConfig.first { it.number == 1 }.varint to audioConfig.first { it.number == 3 }.varint)
    }

    @Test
    fun `the sensor list has driving status and night mode but no location, so Android Auto uses the phone's GPS`() {
        val response = AaProtobuf.parse(AaServiceDiscovery.build())
        val services = response.filter { it.number == 1 }.map { AaProtobuf.parse(it.bytes!!) }
        val sensorService = services.first { s -> s.any { it.number == 1 && it.varint == AaServiceDiscovery.CHANNEL_SENSOR.toLong() } }
        val sensors = AaProtobuf.parse(sensorService.first { it.number == 2 }.bytes!!)
            .filter { it.number == 1 }
            .map { AaProtobuf.parse(it.bytes!!).first { f -> f.number == 1 }.varint }
        assertEquals(
            listOf(AaServiceDiscovery.SENSOR_DRIVING_STATUS_DATA.toLong(), AaServiceDiscovery.SENSOR_NIGHT_MODE.toLong()),
            sensors,
        )
    }

    @Test
    fun `unknown car dimensions (no car connected yet) means no crop`() {
        val (widthMargin, heightMargin) = AaServiceDiscovery.autoMargin(AaResolution.R1920X1080, carWidth = 0, carHeight = 0)

        assertEquals(0, widthMargin)
        assertEquals(0, heightMargin)
    }

    /** The reply for a 1760x720 car as it was before the test buttons (#239). Every byte counts: Android Auto reads this at each start. */
    private val replyBefore239 =
        "0a1908031a1508032801220f0803100218a00120e80228b10150030a1108041a0d080110021a0708807d101018010a0f0808" +
            "220b0a0154120608e00d10d0050a0c080112080a02080d0a02080a0a0f08092a0b0801120708807d101018010a04080d4a00" +
            "0a04080e52000a04080f5a000a0408116a000a04081272000a0f0810620b0a09486f7073637265656e30007209486f707363" +
            "7265656e780082010d0a0b08b81710e80718c80120058a01470a09486f7073637265656e1209556e6976657273616c1a0432" +
            "3032362209686f7073637265656e2a09486f7073637265656e3209486f7073637265656e3a01314205302e312e30"

    private val car = AaServiceDiscovery.Config(
        density = 177, touchWidth = 1760, touchHeight = 720, widthMargin = 160, heightMargin = 360, phoneMediaAudio = true,
    )

    private fun hex(bytes: ByteArray) = bytes.joinToString("") { "%02x".format(it) }

    @Test
    fun `the reply is byte for byte the one from before the test buttons`() {
        assertEquals(replyBefore239, hex(AaServiceDiscovery.build(car)))
    }
}
