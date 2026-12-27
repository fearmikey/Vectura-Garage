package com.fearmikey.garage.ui.util

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class FuelEconomyUnitTest {

    @Test
    fun `metric choice picks L per 100km or km per L, other units keep mpg`() {
        val lPer100 = FuelEconomyUnit.SETTING_L_100KM
        val kmPerL = FuelEconomyUnit.SETTING_KM_L
        assertEquals(FuelEconomyUnit.LITERS_PER_100KM, FuelEconomyUnit.of(UnitSystem.METRIC, lPer100))
        assertEquals(FuelEconomyUnit.KM_PER_LITER, FuelEconomyUnit.of(UnitSystem.METRIC, kmPerL))
        assertEquals(FuelEconomyUnit.LITERS_PER_100KM, FuelEconomyUnit.of(UnitSystem.METRIC, null))
        assertEquals(FuelEconomyUnit.LITERS_PER_100KM, FuelEconomyUnit.of(UnitSystem.METRIC, "furlongs"))
        for (setting in listOf(lPer100, kmPerL, null)) {
            assertEquals(FuelEconomyUnit.MPG_US, FuelEconomyUnit.of(UnitSystem.IMPERIAL, setting))
            assertEquals(FuelEconomyUnit.MPG_UK, FuelEconomyUnit.of(UnitSystem.UK_MIXED, setting))
        }
    }

    @Test
    fun `converts mpg to km per L`() {
        // 500 km on 40 L = 12.5 km/L = 8 L/100km.
        val mpg = UnitConverter.kmToMiles(500.0) / UnitConverter.litersToGallons(40.0)
        assertEquals(12.5, FuelEconomyUnit.KM_PER_LITER.fromMpg(mpg)!!, 1e-9)
        assertEquals(8.0, FuelEconomyUnit.LITERS_PER_100KM.fromMpg(mpg)!!, 1e-5)
        assertEquals("%.1f km/L".format(12.5), UnitConverter.formatFuelEconomy(mpg, FuelEconomyUnit.KM_PER_LITER))
    }

    @Test
    fun `no economy shows a dash in every unit`() {
        for (unit in FuelEconomyUnit.entries) {
            assertNull(unit.fromMpg(0.0))
            assertNull(unit.fromMpg(-1.0))
            assertNull(unit.fromMpg(Double.NaN))
            assertEquals("—", UnitConverter.formatFuelEconomy(null, unit))
            assertEquals("—", UnitConverter.formatFuelEconomy(0.0, unit))
        }
    }

    @Test
    fun `only L per 100km is better when lower`() {
        for (unit in FuelEconomyUnit.entries) {
            val rises = unit.fromMpg(30.0)!! > unit.fromMpg(20.0)!!
            assertEquals(unit.name, rises, unit.higherIsBetter)
        }
        assertFalse(FuelEconomyUnit.LITERS_PER_100KM.higherIsBetter)
        assertTrue(FuelEconomyUnit.KM_PER_LITER.higherIsBetter)
    }
}
