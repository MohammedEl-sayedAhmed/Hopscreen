package io.github.mohammedelsayedahmed.hopscreen.usage

import org.junit.Assert.assertEquals
import org.junit.Test
import java.util.Locale

class UsagePatternsTest {

    private val none = UsagePatterns.NONE
    private val other = UsagePatterns.OTHER

    @Test
    fun `a text is trimmed, made upper case and its runs of spaces joined`() {
        assertEquals("GEELY EMGRAND", UsagePatterns.text("  geely \t  Emgrand \n"))
        assertEquals("EC7 2024", UsagePatterns.text("EC7 2024"))
        assertEquals("E-CLASS 2.0+", UsagePatterns.text("e-class 2.0+"))
        assertEquals("1234", UsagePatterns.text("1234"))
    }

    @Test
    fun `an empty text becomes none`() {
        assertEquals(none, UsagePatterns.text(""))
        assertEquals(none, UsagePatterns.text("   "))
        assertEquals(none, UsagePatterns.text(null))
    }

    @Test
    fun `a run of 5 digits becomes other, a run of 4 passes`() {
        assertEquals(other, UsagePatterns.text("12345"))
        assertEquals(other, UsagePatterns.text("LSV12345AB"))
        assertEquals(other, UsagePatterns.text("SN 0123456789"))
        assertEquals("AB1234 56", UsagePatterns.text("ab1234 56"))
    }

    @Test
    fun `a phone number with separators becomes other`() {
        assertEquals(other, UsagePatterns.text("0100 123 4567"))
        assertEquals(other, UsagePatterns.text("010-0123-4567"))
        assertEquals(other, UsagePatterns.text("100.123.45"))
        assertEquals(other, UsagePatterns.text("2 0 1 0 0 1 2"))
        assertEquals("1.5T 2024", UsagePatterns.text("1.5t 2024"))
        assertEquals("GS8 2.0T", UsagePatterns.text("GS8 2.0T"))
        assertEquals("123 456", UsagePatterns.text("123 456"))
    }

    @Test
    fun `a word of hex digits with digits and letters becomes other`() {
        assertEquals(other, UsagePatterns.text("HU-7F3A9C21D4E5"))
        assertEquals(other, UsagePatterns.text("a1b2c3d4e5f6"))
        assertEquals(other, UsagePatterns.text("CAR 7F3A9C21"))
        assertEquals(other, UsagePatterns.text("HU7F3A9C21D4E5"))
        assertEquals(other, UsagePatterns.text("X7F3A9C21D4E5Z"))
        assertEquals(other, UsagePatterns.text("CAR7F3A9C21"))
        assertEquals("M2102J20SG", UsagePatterns.text("M2102J20SG"))
        assertEquals("CS75PLUS", UsagePatterns.text("cs75plus"))
        assertEquals("TIGGO 7 PRO", UsagePatterns.text("Tiggo 7 Pro"))
        assertEquals("7F3A9C2", UsagePatterns.text("7f3a9c2"))
    }

    @Test
    fun `a non-Latin script becomes other`() {
        assertEquals(other, UsagePatterns.text("جيلي"))
        assertEquals(other, UsagePatterns.text("吉利"))
        assertEquals(other, UsagePatterns.text("Geely Эмгранд"))
        assertEquals(other, UsagePatterns.text("Citroën"))
    }

    @Test
    fun `24 characters pass and 25 characters become other`() {
        assertEquals("A".repeat(24), UsagePatterns.text("a".repeat(24)))
        assertEquals(other, UsagePatterns.text("a".repeat(25)))
        assertEquals("A" + " B".repeat(11) + "C", UsagePatterns.text("a" + "  b".repeat(11) + "c"))
    }

    @Test
    fun `a text must start with a letter or a digit and hold only the allowed signs`() {
        assertEquals(other, UsagePatterns.text("+GEELY"))
        assertEquals(other, UsagePatterns.text("-EC7"))
        assertEquals(other, UsagePatterns.text("GEELY/EC7"))
        assertEquals(other, UsagePatterns.text("GEELY_EC7"))
        assertEquals(other, UsagePatterns.text("Ahmed's car"))
    }

    @Test
    fun `codes pass their patterns or become none`() {
        assertEquals("003", UsagePatterns.code(" 003 "))
        assertEquals("ABCG1234", UsagePatterns.code("ABCG1234"))
        assertEquals(none, UsagePatterns.code("ABCD1234"))
        assertEquals(none, UsagePatterns.code("7F3A9C21"))
        assertEquals(none, UsagePatterns.code("SN099887"))
        assertEquals("2CC", UsagePatterns.code("2CC"))
        assertEquals(none, UsagePatterns.code("ABCD12345"))
        assertEquals(none, UsagePatterns.code("abc"))
        assertEquals(none, UsagePatterns.code("00-3"))
        assertEquals(none, UsagePatterns.code(""))
        assertEquals(none, UsagePatterns.code(null))
        assertEquals("SS11", UsagePatterns.project("SS11"))
        assertEquals("ABCDEFGH1234", UsagePatterns.project("ABCDEFGH1234"))
        assertEquals(none, UsagePatterns.project("ABCDEFGH12345"))
        assertEquals(none, UsagePatterns.project("A1B2C3D4E5F6"))
        assertEquals(none, UsagePatterns.project("HU7F3A9C21"))
        assertEquals(none, UsagePatterns.project("SN0099887766"))
        assertEquals(none, UsagePatterns.project("SS11-A1"))
        assertEquals(none, UsagePatterns.project(null))
    }

    @Test
    fun `the car software version passes its pattern, an empty one is none and a bad one is other`() {
        assertEquals("2.0", UsagePatterns.version("2.0"))
        assertEquals("V2.0.1-B", UsagePatterns.version(" V2.0.1-B "))
        assertEquals("A".repeat(16), UsagePatterns.version("A".repeat(16)))
        assertEquals(none, UsagePatterns.version(""))
        assertEquals(none, UsagePatterns.version(null))
        assertEquals(other, UsagePatterns.version("v2.0"))
        assertEquals(other, UsagePatterns.version("A".repeat(17)))
        assertEquals(other, UsagePatterns.version(".2"))
        assertEquals(other, UsagePatterns.version("2.0 BETA"))
        assertEquals(other, UsagePatterns.version("20231108153012"))
        assertEquals("2023.11.08", UsagePatterns.version("2023.11.08"))
        assertEquals(other, UsagePatterns.version("HU-7F3A9C21D4E5"))
        assertEquals(other, UsagePatterns.version("V2.0-7F3A9C21"))
        assertEquals(other, UsagePatterns.version("V2.0G7F3A9C21Z"))
        assertEquals("V2.0-7F3A9C2", UsagePatterns.version("V2.0-7F3A9C2"))
    }

    @Test
    fun `a frame takes a method, a constructor and a static initializer`() {
        for (good in listOf("link.CarSession.start", "link.CarSession.<init>", "usage.Usage.<clinit>", "Foo\$bar\$1.invoke")) {
            assertEquals(good, true, UsagePatterns.FRAME.matches(good))
        }
        for (bad in listOf("<init>", "Foo.<linit>", "Foo.<init>x", "Foo.<init>.bar", "x".repeat(121), "Foo.bar(Foo.kt:1)")) {
            assertEquals(bad, false, UsagePatterns.FRAME.matches(bad))
        }
        assertEquals(true, UsagePatterns.FRAME.matches("x".repeat(113) + ".<init>"))
        assertEquals(false, UsagePatterns.FRAME.matches("x".repeat(114) + ".<init>"))
    }

    @Test
    fun `the Android release keeps its leading digits and dots`() {
        assertEquals("14", UsagePatterns.osVersion("14"))
        assertEquals("8.1.0", UsagePatterns.osVersion(" 8.1.0 "))
        assertEquals("16", UsagePatterns.osVersion("16 QPR1"))
        assertEquals("1.2.3.4.5.", UsagePatterns.osVersion("1.2.3.4.5.6.7"))
        assertEquals("0", UsagePatterns.osVersion("Baklava"))
        assertEquals("0", UsagePatterns.osVersion(null))
    }

    @Test
    fun `the locale keeps the language and a two-letter region`() {
        assertEquals("ar-EG", UsagePatterns.locale(Locale.forLanguageTag("ar-EG")))
        assertEquals("en", UsagePatterns.locale(Locale.ENGLISH))
        assertEquals("es", UsagePatterns.locale(Locale.forLanguageTag("es-419")))
        assertEquals("zh-CN", UsagePatterns.locale(Locale.forLanguageTag("zh-Hans-CN")))
        assertEquals("und", UsagePatterns.locale(Locale.ROOT))
    }

    @Test
    fun `the app version takes a release and a preview`() {
        for (good in listOf("1.1.0", "1.0.2", "10.20.30", "1.1.0-preview.4", "1.1.0-preview.98")) {
            assertEquals(good, true, UsagePatterns.APP_VERSION.matches(good))
        }
        for (bad in listOf("1.1", "1.1.0-beta.1", "1.1.0-preview.100", "100.0.0", "1.1.0-dev", "v1.1.0")) {
            assertEquals(bad, false, UsagePatterns.APP_VERSION.matches(bad))
        }
    }
}
