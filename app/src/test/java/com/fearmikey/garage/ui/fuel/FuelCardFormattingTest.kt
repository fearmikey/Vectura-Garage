package com.fearmikey.garage.ui.fuel

import com.fearmikey.garage.data.fuel.FuelEconomyCalculator
import com.fearmikey.garage.data.local.entity.FuelRecord
import com.fearmikey.garage.data.local.entity.FuelTank
import com.fearmikey.garage.ui.util.FuelEconomyUnit
import com.fearmikey.garage.ui.util.UnitConverter
import com.fearmikey.garage.ui.util.UnitSystem
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import java.util.Locale

/** Distance since the previous fill-up and cost per distance on the fill-up cards (issue #193). */
class FuelCardFormattingTest {

    private val defaultLocale = Locale.getDefault()

    @Before
    fun setUp() = Locale.setDefault(Locale.US)

    @After
    fun tearDown() = Locale.setDefault(defaultLocale)

    private fun fill(
        id: Long,
        mileage: Double,
        gallons: Double = 10.0,
        cost: Double = 35.0,
        full: Boolean = true,
        missed: Boolean = false,
        tank: Int = FuelTank.MAIN,
    ) = FuelRecord(
        id = id, vehicleId = 1, date = id * 1000, mileage = mileage, gallons = gallons, totalCost = cost,
        pricePerGallon = cost / gallons, isFullTank = full, missedFuelUp = missed, tank = tank,
    )

    private fun km(value: Int) = UnitConverter.canonicalMilesFromInput(value, UnitSystem.METRIC)

    @Test
    fun `the reporter's example shows 400 km and 12 per km`() {
        val liters40 = UnitConverter.litersToGallons(40.0)
        val records = listOf(fill(1, km(4000), liters40, 4800.0), fill(2, km(4400), liters40, 4800.0))

        val previous = FuelEconomyCalculator.previousFillUpMileage(records)
        assertEquals(setOf(2L), previous.keys)
        assertEquals("+400\u00A0km", formatDistanceSincePrevious(previous.getValue(2), km(4400), UnitSystem.METRIC))

        val entry = FuelEconomyCalculator.entriesFor(records).single()
        assertEquals(
            "10.0 km/L · ₹12.000/km",
            formatSegmentFigures(entry.mpg, entry.costPerMile, UnitSystem.METRIC, FuelEconomyUnit.KM_PER_LITER, "₹"),
        )
    }

    @Test
    fun `distance equals the difference of the readings shown`() {
        // 100.4 and 200.6 mi are shown as 100 and 201.
        assertEquals("+101\u00A0mi", formatDistanceSincePrevious(100.4, 200.6, UnitSystem.IMPERIAL))
        assertEquals("+1,250\u00A0mi", formatDistanceSincePrevious(1_000.0, 2_250.0, UnitSystem.UK_MIXED))
    }

    @Test
    fun `cost counts partial fill-ups of the segment, distance is from the last stop`() {
        val records = listOf(fill(1, 1_000.0), fill(2, 1_200.0, 5.0, 20.0, full = false), fill(3, 1_300.0, 5.0, 25.0))
        assertEquals(mapOf(2L to 1_000.0, 3L to 1_200.0), FuelEconomyCalculator.previousFillUpMileage(records))
        assertEquals(45.0 / 300.0, FuelEconomyCalculator.entriesFor(records).single().costPerMile!!, 1e-9)
    }

    @Test
    fun `no distance after a missed fill-up or across an odometer gap`() {
        val records = listOf(
            fill(1, 1_000.0), fill(2, 1_300.0), fill(3, 2_100.0, missed = true), fill(4, 2_400.0), fill(5, 42_000.0),
        )
        assertEquals(mapOf(2L to 1_000.0, 4L to 2_100.0), FuelEconomyCalculator.previousFillUpMileage(records))
    }

    @Test
    fun `filling both tanks at one stop is one stop`() {
        val records = listOf(fill(1, 1_000.0), fill(2, 1_300.0), fill(3, 1_300.0, tank = FuelTank.SECOND))
        assertEquals(mapOf(2L to 1_000.0, 3L to 1_000.0), FuelEconomyCalculator.previousFillUpMileage(records))
    }

    @Test
    fun `without a cost only the economy is shown`() {
        val entry = FuelEconomyCalculator.entriesFor(listOf(fill(1, 1_000.0, cost = 0.0), fill(2, 1_300.0, cost = 0.0))).single()
        assertNull(entry.costPerMile)
        assertEquals(
            "30.0 mpg",
            formatSegmentFigures(entry.mpg, entry.costPerMile, UnitSystem.IMPERIAL, FuelEconomyUnit.MPG_US, "$"),
        )
    }
}
