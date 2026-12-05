package io.github.mohammedelsayedahmed.hopscreen.car

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The car's shown name. The table rows here are made up in the same columns as the QDLink car
 * table; the QDLink file itself is never in the repo.
 */
class CarNamesTest {

    // The 2026-12-04 test car: a Geely Emgrand. The car ID is made up.
    private val emgrand = CarCodes.of("003", "2CC", "107", "", "888888Z87654321")
    private val emgrandRow = CarTableRow("003", "2CC", "107", "Geely", "SS11-A1", "待定")

    @Test
    fun `the test car gets its make and model from Hopscreen's list without the QDLink app`() {
        val name = CarNames.resolve(emgrand, saved = null, row = null)!!
        assertEquals("Geely Emgrand", name.name)
        assertEquals(NameSource.HOPSCREEN_LIST, name.source)
        assertEquals("SS11", name.project)
    }

    @Test
    fun `with the QDLink table the project code comes from the table and the model from Hopscreen's list`() {
        val name = CarNames.resolve(emgrand, saved = null, row = emgrandRow)!!
        assertEquals("Geely Emgrand", name.name)
        assertEquals(NameSource.QDLINK_TABLE, name.source)
        assertEquals("SS11-A1", name.project)
    }

    @Test
    fun `the user's saved name wins, and a blank one does not count`() {
        assertEquals("Family car", CarNames.resolve(emgrand, "  Family car ", emgrandRow)!!.name)
        assertEquals(NameSource.USER, CarNames.resolve(emgrand, "Family car", emgrandRow)!!.source)
        assertEquals("Geely Emgrand", CarNames.resolve(emgrand, "   ", emgrandRow)!!.name)
    }

    @Test
    fun `the car's own name comes before the codes`() {
        val named = CarCodes.of("003", "2CC", "107", " Emgrand Pro ", null)
        val name = CarNames.resolve(named, null, emgrandRow)!!
        assertEquals("Emgrand Pro", name.name)
        assertEquals(NameSource.CAR, name.source)
    }

    @Test
    fun `a CarbitLink car with only its brand and model as words keeps them`() {
        val carbit = CarCodes.of(null, null, null, "Kia Sportage", "hu-1")
        assertFalse(carbit.hasCodes)
        assertEquals("Kia Sportage", CarNames.resolve(carbit, null, null)!!.name)
    }

    @Test
    fun `a new type of a known maker shows the make only`() {
        val other = CarCodes.of("003", "2FF", "107", "", null)
        val name = CarNames.resolve(other, null, null)!!
        assertEquals("Geely", name.name)
        assertNull(name.project)
    }

    @Test
    fun `a table row with an unknown project code shows its make`() {
        val chery = CarCodes.of("001", "2F0", "107", "", null)
        val row = CarTableRow("001", "2F0", "107", "CAQC", "T99T_DR", "待定")
        assertEquals("Chery", CarNames.resolve(chery, null, row)!!.name)
        val newMaker = CarCodes.of("0FF", "301", "107", "", null)
        assertEquals("NEWCARS", CarNames.resolve(newMaker, null, CarTableRow("0FF", "301", "107", "NEWCARS", "X1", null))!!.name)
    }

    @Test
    fun `nothing known gives no name, so the screen says your car`() {
        assertNull(CarNames.resolve(CarCodes.of("0FF", "301", "107", "", null), null, null))
        assertNull(CarNames.resolve(CarCodes.of(null, null, null, null, null), null, null))
    }

    @Test
    fun `the name from the car ignores the user's name`() {
        assertEquals("Geely Emgrand", CarNames.fromCar(emgrand, emgrandRow)!!.name)
    }

    @Test
    fun `pick prefers the same head unit, then the same maker and type`() {
        val other = emgrandRow.copy(headUnit = "105", project = "SS11-B")
        assertEquals(emgrandRow, CarNames.pick(listOf(other, emgrandRow), emgrand))
        val noHeadUnit = CarCodes.of("003", "2cc", "999", "", null)
        assertEquals(other, CarNames.pick(listOf(other, emgrandRow), noHeadUnit))
        assertNull(CarNames.pick(listOf(other), CarCodes.of("003", "2CD", "107", "", null)))
    }

    @Test
    fun `table rows with long or odd text are not used`() {
        assertTrue(CarNames.isSane(emgrandRow))
        assertFalse(CarNames.isSane(emgrandRow.copy(make = "G".repeat(41))))
        assertFalse(CarNames.isSane(emgrandRow.copy(project = "SS11\nfake log line")))
        assertFalse(CarNames.isSane(emgrandRow.copy(type = "2CC".repeat(5))))
    }

    @Test
    fun `a table row with empty make and project falls back to Hopscreen's list`() {
        // The table read turns an empty (NULL) column into "".
        val blank = emgrandRow.copy(make = "", project = "")
        assertTrue(CarNames.isSane(blank))
        val name = CarNames.resolve(emgrand, null, blank)!!
        assertEquals("Geely Emgrand", name.name)
        assertEquals("SS11", name.project)
    }

    @Test
    fun `a car name that is too long or has control characters is ignored`() {
        assertNull(CarCodes.of("003", "2CC", "107", "x".repeat(41), null).ownName)
        assertNull(CarCodes.of("003", "2CC", "107", "Emgrand\u0000", null).ownName)
        assertEquals("Emgrand", CarCodes.of("003", "2CC", "107", "Emgrand", null).ownName)
    }

    @Test
    fun `the project code loses its variant`() {
        assertEquals("SS11", CarNames.baseProject("SS11-A1"))
        assertEquals("C10", CarNames.baseProject("C10_i_L"))
        assertEquals("NL3", CarNames.baseProject("nl3"))
    }

    @Test
    fun `the codes are trimmed and the car ID is kept only as a short hash`() {
        val codes = CarCodes.of(" 003", "2cc ", "107", "  ", "888888Z87654321")
        assertEquals("003", codes.maker)
        assertEquals("2CC", codes.type)
        assertNull(codes.ownName)
        assertTrue(codes.idHash!!.matches(Regex("[0-9a-f]{12}")))
        assertFalse(codes.key.contains("888888Z87654321"))
        assertTrue(codes.key.startsWith("003/2CC/107#"))
        assertEquals("003/2CC/107", CarCodes.of("003", "2CC", "107", null, "").key)
    }

    @Test
    fun `the log line has the codes and the source but never the car ID or a typed name`() {
        val line = CarNames.logLine(emgrand, CarNames.resolve(emgrand, null, null), TableResult.NOT_INSTALLED)
        assertEquals(
            "car: 'Geely Emgrand' (source Hopscreen list, maker 003, type 2CC, head unit 107, project SS11, QDLink app not installed)",
            line,
        )
        val typed = CarNames.logLine(emgrand, CarNames.resolve(emgrand, "Ahmed's car", null), TableResult.FOUND)
        assertTrue(typed, typed.startsWith("car: name set by user (11 chars) (source user,"))
        assertFalse(typed.contains("Ahmed"))
        assertFalse(typed.contains("888888Z87654321"))
        assertEquals(
            "car: unknown (shown as \"your car\") (source none, QDLink table not used)",
            CarNames.logLine(CarCodes.of(null, null, null, null, null), null, TableResult.NOT_TRIED),
        )
    }
}
