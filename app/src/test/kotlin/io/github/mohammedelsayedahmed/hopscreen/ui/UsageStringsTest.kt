package io.github.mohammedelsayedahmed.hopscreen.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.w3c.dom.Element
import java.io.File
import javax.xml.parsers.DocumentBuilderFactory

/**
 * The texts of the usage counts notice and switch (#166), as the owner approved them on 2026-12-13: the short line
 * that names the phone and car models, one "OK", and a Details paragraph that names each kind of value of
 * AgDR-0019. The test reads the source, so a changed or missing text fails with no emulator.
 */
class UsageStringsTest {
    private fun strings(folder: String): Map<String, String> {
        val doc = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(File("src/main/res/$folder/strings.xml"))
        val nodes = doc.getElementsByTagName("string")
        return (0 until nodes.length).map { nodes.item(it) as Element }.associate { it.getAttribute("name") to it.textContent }
    }

    private val en = strings("values")
    private val ar = strings("values-ar")
    private val keys = listOf(
        "usage_notice_title", "usage_notice_text", "usage_notice_details_show", "usage_notice_details_hide",
        "usage_notice_details", "usage_notice_privacy", "usage_notice_ok", "settings_usage_counts", "settings_usage_counts_body",
    )

    /** The isolates and the no-break space of AgDR-0016 and the escaped apostrophe of the resource file removed, so a test can read the words. */
    private fun plain(text: String) = text.replace(BidiText.FSI.toString(), "").replace(BidiText.PDI.toString(), "")
        .replace(BidiText.NBSP, ' ').replace("\\'", "'")

    @Test
    fun `every text exists in both languages and is not empty`() {
        for (key in keys) {
            assertTrue("English $key", !en[key].isNullOrBlank())
            assertTrue("Arabic $key", !ar[key].isNullOrBlank())
        }
    }

    @Test
    fun `the notice and the switch read as the owner approved`() {
        assertEquals("Help improve Hopscreen", en["usage_notice_title"])
        assertEquals(
            "Hopscreen sends a few anonymous counts a month, such as your phone and car models. No location and no ID. " +
                "You can turn this off at any time in Settings, Privacy.",
            en["usage_notice_text"],
        )
        assertEquals("OK", en["usage_notice_ok"])
        assertEquals("Send anonymous usage counts", en["settings_usage_counts"])
        assertEquals("A few anonymous counts a month, such as your phone and car models. No location and no ID.", en["settings_usage_counts_body"])
        assertEquals("ساعد في تحسين Hopscreen", plain(ar["usage_notice_title"]!!))
        assertEquals(
            "يرسل Hopscreen بضعة أعداد مجهولة الهوية كل شهر، مثل طراز هاتفك وطراز سيارتك. لا موقع ولا معرّف. " +
                "يمكنك إيقاف ذلك في أي وقت من الإعدادات، الخصوصية.",
            plain(ar["usage_notice_text"]!!),
        )
        assertEquals("حسنًا", ar["usage_notice_ok"])
        assertEquals("إرسال أعداد استخدام مجهولة الهوية", ar["settings_usage_counts"])
    }

    @Test
    fun `the notice no longer says no names, because the car's screen-unit name is sent`() {
        for (key in keys) {
            assertFalse("English $key", "no names" in en[key]!!.lowercase())
            assertFalse("Arabic $key", "أسماء" in ar[key]!!)
        }
    }

    @Test
    fun `Details names each kind of value of AgDR-0019`() {
        val details = plain(en["usage_notice_details"]!!)
        for (kind in listOf(
            "the maker, the model and the chip maker", "Android, Android Auto and Hopscreen versions", "the language",
            "the make and model", "the screen-unit name and codes", "the car software version", "the screen size",
            "the links that worked", "picture, frame rate, sound and updates", "whether the car may get your location",
            "how many car profiles", "days and minutes of use", "the sessions that worked or failed",
            "the time to the first picture", "reconnects", "crashes", "log shares and update installs",
            "the kind of error, the place in Hopscreen's code", "whether a car session was on",
            "Aptabase, in the EU", "for up to 5 years",
        )) {
            assertTrue(kind, kind in details)
        }
        val detailsAr = plain(ar["usage_notice_details"]!!)
        for (kind in listOf(
            "الشركة المصنّعة والطراز ومصنّع المعالج", "إصدارات Android وAndroid Auto وHopscreen", "اللغة",
            "الشركة والطراز", "اسم وحدة الشاشة ورموزها", "إصدار برنامج السيارة", "حجم الشاشة", "طرق الاتصال التي نجحت",
            "هل يمكن للسيارة الحصول على موقعك", "عدد ملفات السيارات", "أيام الاستخدام ودقائقه", "الوقت حتى أول صورة",
            "نوع الخطأ ومكانه في كود Hopscreen", "Aptabase، في الاتحاد الأوروبي", "لمدة تصل إلى 5 سنوات",
        )) {
            assertTrue(kind, kind in detailsAr)
        }
    }
}
