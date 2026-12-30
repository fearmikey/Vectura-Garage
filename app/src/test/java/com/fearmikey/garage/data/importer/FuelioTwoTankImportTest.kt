package com.fearmikey.garage.data.importer

import com.fearmikey.garage.data.local.entity.FuelRecord
import com.fearmikey.garage.data.local.entity.FuelTank
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.ZoneOffset

/**
 * Fuelio backups with two tanks (discussion #185). The sample uses the columns of real Fuelio backups
 * published on GitHub; the fuel codes are the ones in Programistyk/FuelioImport's FuelTypes.
 */
class FuelioTwoTankImportTest {
    private val options = ImportOptions(ImportDistanceUnit.KILOMETERS, ImportVolumeUnit.LITERS)

    private fun load(name: String, edit: (String) -> String = { it }): ParsedImport {
        val text = edit(CsvReader.decode(javaClass.classLoader!!.getResourceAsStream("import/$name")!!.readBytes()))
        return FuelioImporter.parse(CsvReader.parse(text, CsvReader.detectDelimiter(text)))
    }

    private fun plan(parsed: ParsedImport, existing: List<FuelRecord> = emptyList(), on: Boolean = false) =
        ImportPlanner.plan(parsed, 1, options, existing, emptyList(), ZoneOffset.UTC, targetHasSecondTank = on)

    /** What the import of an app version without tanks left behind. */
    private fun importedBefore(parsed: ParsedImport) =
        plan(parsed.copy(fuel = parsed.fuel.map { it.copy(tank = FuelTank.UNSET) }, vehicle = null))
            .fuelRecords.mapIndexed { i, r -> r.copy(id = i + 1L) }

    @Test
    fun `reads the tank of every fill-up and both fuels`() {
        val parsed = load("fuelio_two_tanks.csv")
        assertEquals(listOf(2, 1, 2, 2, 2, 1), parsed.fuel.map { it.tank })
        assertEquals(true, parsed.vehicle!!.hasSecondTank)
        assertEquals("GASOLINE" to "LPG", parsed.vehicle.tank1Fuel to parsed.vehicle.tank2Fuel)
        assertEquals(parsed.vehicle, plan(parsed).secondTank)
        // Both tanks filled with 40 l at the same stop are two fill-ups.
        assertEquals(6, plan(parsed).fuelRecords.size)
    }

    @Test
    fun `a file with one tank sets nothing`() {
        val parsed = load("fuelio_backup.csv")
        assertTrue(parsed.fuel.all { it.tank == FuelTank.UNSET })
        assertFalse(parsed.vehicle!!.hasSecondTank)
        assertNull(plan(parsed).secondTank)
    }

    @Test
    fun `a row in tank 2 counts even when the vehicle says one tank`() {
        val parsed = load("fuelio_two_tanks.csv") { it.replace("\"2021\",\"2\"", "\"2021\",\"1\"") }
        assertTrue(parsed.vehicle!!.hasSecondTank)
        assertEquals(2, parsed.fuel.first().tank)
    }

    @Test
    fun `importing again fills in tanks and adds only what the old version dropped`() {
        val parsed = load("fuelio_two_tanks.csv")
        val old = importedBefore(parsed)
        assertEquals("the old import took the second 40 l at one stop for a duplicate", 5, old.size)

        val again = plan(parsed, old)
        assertEquals(5, again.duplicateCount)
        assertEquals(5, again.tankUpdates.size)
        assertEquals(1, again.fuelRecords.size)
        assertFalse(again.isEmpty)

        val now = old.map { it.copy(tank = again.tankUpdates.getValue(it.id)) } + again.fuelRecords.map { it.copy(id = 99) }
        assertEquals(listOf(1, 1, 2, 2, 2, 2), now.map { it.tank }.sorted())
        val third = plan(parsed, now, on = true)
        assertTrue(third.isEmpty)
        assertEquals(6, third.duplicateCount)
    }

    @Test
    fun `a tank that is already recorded never changes and is no new fill-up`() {
        val parsed = load("fuelio_two_tanks.csv")
        // The user moved every fill-up to the main tank by hand.
        val mine = plan(parsed).fuelRecords.mapIndexed { i, r -> r.copy(id = i + 1L, tank = FuelTank.MAIN) }
        val again = plan(parsed, mine, on = true)
        assertTrue(again.tankUpdates.isEmpty())
        assertTrue(again.fuelRecords.isEmpty())
        assertTrue(again.isEmpty)
    }

    @Test
    fun `a file without tanks leaves recorded tanks alone`() {
        val parsed = load("fuelio_two_tanks.csv")
        val mine = plan(parsed).fuelRecords.mapIndexed { i, r -> r.copy(id = i + 1L) }
        val untagged = parsed.copy(fuel = parsed.fuel.map { it.copy(tank = FuelTank.UNSET) }, vehicle = null)
        assertTrue(plan(untagged, mine).isEmpty)
    }

    @Test
    fun `turning the second tank on is a change of its own`() {
        val parsed = load("fuelio_two_tanks.csv")
        val mine = plan(parsed).fuelRecords.mapIndexed { i, r -> r.copy(id = i + 1L) }
        assertFalse(plan(parsed, mine, on = false).isEmpty)
        assertTrue(plan(parsed, mine, on = true).isEmpty)
    }

    @Test
    fun `fuelio fuel codes`() {
        assertEquals(
            listOf("GASOLINE", "GASOLINE", "DIESEL", "E85", "LPG", "CNG", "", "", ""),
            listOf(100, 110, 200, 300, 400, 500, 600, 0, null).map { ImportValues.fuelioTankFuel(it) },
        )
    }
}
