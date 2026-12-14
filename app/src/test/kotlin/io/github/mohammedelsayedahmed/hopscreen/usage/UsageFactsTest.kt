package io.github.mohammedelsayedahmed.hopscreen.usage

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class UsageFactsTest {

    private fun allowed(prop: String): List<String> =
        (UsageTables.EVENTS.getValue(UsageTables.ACTIVE_MONTH).getValue(prop) as Rule.OneOf).values

    @Test
    fun `phone makers map to the list, sub-brands to their maker`() {
        mapOf(
            "samsung" to "samsung", "Xiaomi" to "xiaomi", "Redmi" to "xiaomi", "POCO" to "xiaomi", "OPPO" to "oppo",
            "vivo" to "vivo", "realme" to "realme", "HONOR" to "honor", "HUAWEI" to "huawei", "Google" to "google",
            "OnePlus" to "oneplus", "motorola" to "motorola", "HMD Global" to "nokia", "Nokia" to "nokia",
            "TECNO" to "tecno", "TECNO MOBILE LIMITED" to "tecno", "INFINIX MOBILITY LIMITED" to "infinix",
            " Samsung " to "samsung", "Fairphone" to "other", "" to "other", null to "other",
        ).forEach { (raw, want) -> assertEquals("$raw", want, UsageFacts.phone(raw)) }
    }

    @Test
    fun `every phone maker value is in the table`() {
        val values = listOf("samsung", "Xiaomi", "OPPO", "vivo", "realme", "HONOR", "HUAWEI", "Google", "OnePlus",
            "motorola", "Nokia", "TECNO", "Infinix", "Sony").map(UsageFacts::phone).toSet()
        assertEquals(allowed("phone").toSet(), values)
    }

    @Test
    fun `the phone model goes through the text pattern`() {
        assertEquals("POCO F5", UsageFacts.phoneModel("POCO F5"))
        assertEquals("PIXEL 8 PRO", UsageFacts.phoneModel("  Pixel   8 Pro "))
        assertEquals("SM-S918B", UsageFacts.phoneModel("SM-S918B"))
        // A model code with a long number, another script, or an ID-like text does not leave.
        assertEquals("other", UsageFacts.phoneModel("2107113SG"))
        assertEquals("other", UsageFacts.phoneModel("هاتف"))
        assertEquals("other", UsageFacts.phoneModel("AB12CD34EF"))
        assertEquals("other", UsageFacts.phoneModel("A".repeat(25)))
        assertEquals("none", UsageFacts.phoneModel(""))
        assertEquals("none", UsageFacts.phoneModel(null))
    }

    @Test
    fun `chip makers map to the list, unknown below Android 12`() {
        mapOf(
            "QTI" to "qualcomm", "Qualcomm" to "qualcomm", "Mediatek" to "mediatek", "MediaTek" to "mediatek",
            "Samsung" to "samsung", "Google" to "google", "HiSilicon" to "hisilicon", "Unisoc" to "unisoc",
            "Spreadtrum" to "unisoc", "unknown" to "unknown", "" to "unknown", null to "unknown", "Rockchip" to "other",
        ).forEach { (raw, want) -> assertEquals("$raw", want, UsageFacts.chip(31, raw)) }
        assertEquals("unknown", UsageFacts.chip(30, "QTI"))
        assertEquals("unknown", UsageFacts.chip(29, "Mediatek"))
    }

    @Test
    fun `every chip value is in the table`() {
        val values = listOf("QTI", "Mediatek", "Samsung", "Google", "HiSilicon", "Unisoc", "Rockchip", "")
            .map { UsageFacts.chip(34, it) }.toSet()
        assertEquals(allowed("chip").toSet(), values)
    }

    @Test
    fun `the encoder class comes from the codec name`() {
        mapOf(
            "c2.qti.avc.encoder" to "qcom", "OMX.qcom.video.encoder.avc" to "qcom",
            "c2.exynos.h264.encoder" to "exynos", "OMX.Exynos.AVC.Encoder" to "exynos",
            "c2.mtk.avc.encoder" to "mtk", "OMX.MTK.VIDEO.ENCODER.AVC" to "mtk",
            "c2.android.avc.encoder" to "google-sw", "OMX.google.h264.encoder" to "google-sw",
            "OMX.hisi.video.encoder.avc" to "hisi", "c2.unisoc.avc.encoder" to "unisoc", "OMX.sprd.h264.encoder" to "unisoc",
            "OMX.IMG.TOPAZ.VIDEO.Encoder" to "other", "" to "other", null to "other",
        ).forEach { (raw, want) -> assertEquals("$raw", want, UsageFacts.encoder(raw)) }
    }

    @Test
    fun `every encoder value is in the table`() {
        val values = listOf("c2.qti.avc.encoder", "c2.exynos.h264.encoder", "c2.mtk.avc.encoder", "c2.android.avc.encoder",
            "OMX.hisi.video.encoder.avc", "c2.unisoc.avc.encoder", "x").map(UsageFacts::encoder).toSet()
        assertEquals(allowed("encoder").toSet(), values)
    }

    @Test
    fun `the Android Auto picture size goes by its short side`() {
        assertEquals("480p", UsageFacts.aaResolution(800, 480))
        assertEquals("720p", UsageFacts.aaResolution(1280, 720))
        assertEquals("720p", UsageFacts.aaResolution(720, 1280))
        assertEquals("1080p", UsageFacts.aaResolution(1920, 1080))
        assertEquals("1080p", UsageFacts.aaResolution(1080, 1920))
        assertEquals("other", UsageFacts.aaResolution(2560, 1440))
        assertEquals("other", UsageFacts.aaResolution(3840, 2160))
        assertEquals(allowed("aa_resolution"), UsageFacts.AA_RESOLUTIONS)
    }

    @Test
    fun `the Android Auto version gives its major and minor part`() {
        assertEquals(15 to 3, UsageFacts.aaVersion("15.3.651234-release"))
        assertEquals(9 to 12, UsageFacts.aaVersion("9.12"))
        assertEquals(0 to 0, UsageFacts.aaVersion(null))
        assertEquals(0 to 0, UsageFacts.aaVersion("release"))
        assertEquals(0 to 0, UsageFacts.aaVersion("123.4.5"))
    }

    @Test
    fun `the frame rate, the car profiles and the build have their ranges`() {
        assertEquals(listOf("30", "60", "other", "other"), listOf(30, 60, 24, 0).map(UsageFacts::fps))
        assertEquals(listOf("0", "1", "2", "3+", "3+"), listOf(0, 1, 2, 3, 9).map(UsageFacts::carsSaved))
        assertEquals("release", UsageFacts.build("1.1.0"))
        assertEquals("preview", UsageFacts.build("1.1.0-preview.4"))
    }

    @Test
    fun `crashes, ANRs and native crashes are the counted exits`() {
        // The values of ApplicationExitInfo.REASON_CRASH, REASON_CRASH_NATIVE and REASON_ANR.
        assertEquals(WeekCount.CRASHES, UsageFacts.exitCount(4))
        assertEquals(WeekCount.NATIVE_CRASHES, UsageFacts.exitCount(5))
        assertEquals(WeekCount.ANRS, UsageFacts.exitCount(6))
        listOf(0, 1, 2, 3, 7, 10, 11, 16).forEach { assertNull("$it", UsageFacts.exitCount(it)) }
    }

    private val inputs = MonthInputs(
        flavor = "github", versionName = "1.1.0", updateCheck = "on", updateChannel = "stable",
        manufacturer = "Xiaomi", model = "POCO F5", sdk = 34, soc = "QTI", androidAuto = "15.3.651234-release",
        audioRoute = "phone_direct", custom = null, aaResolution = "1080p", frameRate = 30,
        encoder = "c2.qti.avc.encoder", sendLocation = false, carProfiles = 1,
    )

    @Test
    fun `the month facts are the props that the tables expect`() {
        assertEquals(UsageSamples.monthFacts, UsageFacts.monthFacts(inputs))
    }

    @Test
    fun `a custom size is sent inside 0 to 4096, and 0 when the size is automatic`() {
        val custom = UsageFacts.monthFacts(inputs.copy(custom = 1920 to 720))
        assertEquals("custom", custom["resolution"])
        assertEquals(1920 to 720, custom["custom_width"] to custom["custom_height"])
        val big = UsageFacts.monthFacts(inputs.copy(custom = 9000 to -3))
        assertEquals(4096 to 0, big["custom_width"] to big["custom_height"])
        val auto = UsageFacts.monthFacts(inputs)
        assertEquals("auto", auto["resolution"])
        assertEquals(0 to 0, auto["custom_width"] to auto["custom_height"])
    }

    @Test
    fun `month facts of every kind of phone pass the check`() {
        val phones = listOf(
            inputs,
            inputs.copy(flavor = "play", versionName = "1.1.0-preview.2", updateCheck = "none", updateChannel = "none",
                manufacturer = null, model = null, sdk = 29, soc = null, androidAuto = null, custom = 800 to 480,
                aaResolution = "other", frameRate = 24, encoder = null, sendLocation = true, carProfiles = 7),
            inputs.copy(manufacturer = "HMD Global", model = "2107113SG", soc = "Rockchip", updateCheck = "off",
                updateChannel = "preview", audioRoute = "bt_preferred"),
        )
        phones.forEach { i ->
            val props = UsageFacts.monthFacts(i) + mapOf("month" to "2026-12", "install_age" to "0")
            val event = checked(UsageEvent(UsageTables.ACTIVE_MONTH, props, UsageSamples.system))
            assertNotNull("$i", event)
        }
        assertTrue(UsageFacts.monthFacts(inputs).keys.none { it == "month" || it == "install_age" })
    }
}
