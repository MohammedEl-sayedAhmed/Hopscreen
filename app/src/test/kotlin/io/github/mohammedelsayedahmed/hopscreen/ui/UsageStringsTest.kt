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
 * that names the phone and car models, one "OK", and a Details paragraph that names the groups of values of
 * AgDR-0019 and sends the reader to the privacy notice for each value. The test reads the source, so a changed or
 * missing text fails with no emulator.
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
        assertEquals("Details", en["usage_notice_details_show"])
        assertEquals("Less", en["usage_notice_details_hide"])
        assertEquals("Privacy notice", en["usage_notice_privacy"])
        assertEquals("OK", en["usage_notice_ok"])
        assertEquals("Send anonymous usage counts", en["settings_usage_counts"])
        assertEquals("A few anonymous counts a month, such as your phone and car models. No location and no ID.", en["settings_usage_counts_body"])
        assertEquals("ساعد في تحسين Hopscreen", plain(ar["usage_notice_title"]!!))
        assertEquals(
            "يرسل Hopscreen بضعة أعداد مجهولة الهوية كل شهر، مثل طراز هاتفك وطراز سيارتك. لا موقع ولا معرّف. " +
                "يمكنك إيقاف ذلك في أي وقت من الإعدادات، الخصوصية.",
            plain(ar["usage_notice_text"]!!),
        )
        assertEquals("التفاصيل", ar["usage_notice_details_show"])
        assertEquals("أقل", ar["usage_notice_details_hide"])
        assertEquals("إشعار الخصوصية", ar["usage_notice_privacy"])
        assertEquals("حسنًا", ar["usage_notice_ok"])
        assertEquals("إرسال أعداد استخدام مجهولة الهوية", ar["settings_usage_counts"])
        assertEquals("بضعة أعداد مجهولة الهوية كل شهر، مثل طراز هاتفك وطراز سيارتك. لا موقع ولا معرّف.", ar["settings_usage_counts_body"])
    }

    @Test
    fun `the notice no longer says no names, because the car's screen-unit name is sent`() {
        for (key in keys) {
            assertFalse("English $key", "no names" in en[key]!!.lowercase())
            assertFalse("Arabic $key", "أسماء" in ar[key]!!)
        }
    }

    @Test
    fun `Details names the groups of values in both languages and sends the reader to the privacy notice`() {
        // One pair a group: the English and the Arabic lists cannot drift apart.
        val groups = listOf(
            "the maker, the model and the chip maker" to "الشركة المصنّعة والطراز ومصنّع المعالج",
            "Android, Android Auto and Hopscreen versions" to "إصدارات Android وAndroid Auto وHopscreen",
            "the language" to "اللغة",
            "the make and model" to "الشركة والطراز",
            "the screen-unit name and codes" to "اسم وحدة الشاشة ورموزها",
            "the car software version" to "إصدار برنامج السيارة",
            "the screen size" to "حجم الشاشة",
            "the links that worked" to "طرق الاتصال التي نجحت",
            "picture, frame rate, sound and updates" to "الصورة ومعدّل الإطارات والصوت والتحديثات",
            "whether the car may get your location" to "هل يمكن للسيارة الحصول على موقعك",
            "how many car profiles" to "عدد ملفات السيارات",
            "days and minutes of use" to "أيام الاستخدام ودقائقه",
            "the sessions that worked or failed" to "الجلسات التي نجحت أو فشلت",
            "the time to the first picture" to "الوقت حتى أول صورة",
            "reconnects" to "إعادة الاتصال",
            "crashes" to "التعطّلات",
            "log shares and update installs" to "مشاركة السجلات، وتثبيت التحديثات",
            "the kind of error, the place in Hopscreen's code" to "نوع الخطأ ومكانه في كود Hopscreen",
            "whether a car session was on" to "هل كانت جلسة سيارة قائمة",
            "Aptabase, in the EU" to "Aptabase، في الاتحاد الأوروبي",
            "for up to 5 years" to "لمدة تصل إلى 5 سنوات",
        )
        val details = plain(en["usage_notice_details"]!!)
        val detailsAr = plain(ar["usage_notice_details"]!!)
        for ((english, arabic) in groups) {
            assertTrue(english, english in details)
            assertTrue(arabic, arabic in detailsAr)
        }
        assertTrue(details.endsWith(" The privacy notice lists each value."))
        assertTrue(detailsAr.endsWith(" يذكر إشعار الخصوصية كل قيمة."))
    }
}
