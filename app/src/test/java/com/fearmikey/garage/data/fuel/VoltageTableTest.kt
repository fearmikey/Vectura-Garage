package com.fearmikey.garage.data.fuel

import com.fearmikey.garage.data.local.Converters
import com.fearmikey.garage.data.local.entity.VoltagePoint
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Locale

/** Battery % from voltage (issue #168, DECISIONS D22). */
class VoltageTableTest {
    /** The reporter's scooter: the voltage where each of its unevenly spaced bars starts. */
    private val scooter = listOf(
        VoltagePoint(46.0, 0), VoltagePoint(48.0, 20), VoltagePoint(50.0, 40), VoltagePoint(53.0, 60), VoltagePoint(56.0, 80),
    )

    private fun rows(vararg cells: Pair<String, String>) = cells.map { VoltageRowInput(it.first, it.second) }

    @Test
    fun `the reporter's two readings average to 64 percent`() {
        val estimate = VoltageTable.estimate(scooter, 53.4, 53.7)!!
        assertEquals(64, estimate.percent)
        assertEquals(53.55, estimate.volts, 1e-9)
        assertEquals(VoltagePosition.INSIDE, estimate.position)
        assertEquals("the order of the readings doesn't matter", estimate.percent, VoltageTable.estimate(scooter, 53.7, 53.4)!!.percent)
    }

    @Test
    fun `one reading is interpolated and a row's own voltage gives its percent`() {
        assertEquals(50, VoltageTable.estimate(scooter, 51.5)!!.percent)
        scooter.forEach { assertEquals(it.percent, VoltageTable.estimate(scooter, it.volts)!!.percent) }
        assertEquals("row order doesn't matter", 50, VoltageTable.estimate(scooter.reversed(), 51.5)!!.percent)
    }

    @Test
    fun `readings outside the table use its first or last percent`() {
        assertEquals(VoltageEstimate(40.0, 0, VoltagePosition.BELOW), VoltageTable.estimate(scooter, 40.0))
        assertEquals(VoltageEstimate(58.8, 80, VoltagePosition.ABOVE), VoltageTable.estimate(scooter, 58.8))
        assertEquals(VoltagePosition.INSIDE, VoltageTable.estimate(scooter, 56.0)!!.position)
    }

    @Test
    fun `no estimate without a usable table`() {
        assertNull(VoltageTable.estimate(emptyList(), 50.0))
        assertNull(VoltageTable.estimate(scooter.take(1), 50.0))
        assertNull("same voltage twice", VoltageTable.usable(listOf(VoltagePoint(46.0, 0), VoltagePoint(46.0, 20))))
        assertNull("falling percent", VoltageTable.usable(listOf(VoltagePoint(46.0, 20), VoltagePoint(48.0, 0))))
        assertNull("over 100", VoltageTable.usable(listOf(VoltagePoint(46.0, 0), VoltagePoint(48.0, 120))))
    }

    @Test
    fun `voltages take a comma or a dot and print back exactly`() {
        assertEquals(53.4, VoltageTable.parseVolts("53,4")!!, 0.0)
        assertEquals(53.4, VoltageTable.parseVolts(" 53.4 ")!!, 0.0)
        listOf("", ",", "0", "5,3,4", "abc").forEach { assertNull(it, VoltageTable.parseVolts(it)) }
        assertEquals("53,4", VoltageTable.formatVolts(53.4, Locale.forLanguageTag("pt")))
        assertEquals("46", VoltageTable.formatVolts(46.0, Locale.US))
        assertEquals("50", VoltageTable.formatVolts(50.0, Locale.US))
        assertEquals("3.6525", VoltageTable.formatVolts(3.6525, Locale.US))
    }

    @Test
    fun `rows in any order are saved lowest voltage first and blank rows are skipped`() {
        val check = VoltageTable.check(rows("50" to "40", "" to "", "46,5" to "0", "48.0" to "20"))
        assertTrue(check.isValid)
        assertEquals(listOf(VoltagePoint(46.5, 0), VoltagePoint(48.0, 20), VoltagePoint(50.0, 40)), check.points)
    }

    @Test
    fun `invalid rows are named`() {
        val bad = VoltageTable.check(rows("" to "10", "46" to "", "47" to "101", "48" to "20"))
        assertEquals(
            mapOf(0 to VoltageRowError.VOLTS_INVALID, 1 to VoltageRowError.PERCENT_INVALID, 2 to VoltageRowError.PERCENT_INVALID),
            bad.errors,
        )
        assertEquals(mapOf(1 to VoltageRowError.VOLTS_DUPLICATE), VoltageTable.check(rows("46" to "0", "46,0" to "20")).errors)
        // The row with the higher voltage is the one marked, wherever it stands.
        assertEquals(mapOf(0 to VoltageRowError.PERCENT_NOT_RISING), VoltageTable.check(rows("48" to "20", "46" to "20")).errors)
        assertFalse(bad.isValid)
    }

    @Test
    fun `one row is too few and no rows clear the table`() {
        val single = VoltageTable.check(rows("46" to "0", "" to ""))
        assertTrue(single.tooFewRows)
        assertFalse(single.isValid)
        val none = VoltageTable.check(rows("" to ""))
        assertTrue(none.isValid)
        assertEquals(emptyList<VoltagePoint>(), none.points)
    }

    @Test
    fun `the stored JSON is the sync contract and reads back`() {
        val json = Converters().fromVoltagePoints(scooter.take(2))
        assertEquals("""[{"volts":46.0,"percent":0},{"volts":48.0,"percent":20}]""", json)
        assertEquals(scooter.take(2), Converters().toVoltagePoints(json))
        listOf(null, "", "[]", "broken").forEach { assertEquals(emptyList<VoltagePoint>(), Converters().toVoltagePoints(it)) }
    }
}
