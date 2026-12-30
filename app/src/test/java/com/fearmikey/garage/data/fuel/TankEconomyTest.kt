package com.fearmikey.garage.data.fuel

import com.fearmikey.garage.data.local.entity.FuelRecord
import com.fearmikey.garage.data.local.entity.FuelTank
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.ZoneOffset

/** Economy per tank for a vehicle with a second tank (discussion #185). */
class TankEconomyTest {
    private val gas = FuelTank.MAIN
    private val lpg = FuelTank.SECOND
    private var nextId = 1L

    private fun fill(
        mileage: Double, gallons: Double, tank: Int = FuelTank.UNSET, full: Boolean = true, missed: Boolean = false, cost: Double = gallons * 4,
    ) = FuelRecord(
        id = nextId++, vehicleId = 1, date = mileage.toLong() * 1000, mileage = mileage, gallons = gallons,
        totalCost = cost, pricePerGallon = 4.0, isFullTank = full, missedFuelUp = missed, tank = tank,
    )

    private fun entries(records: List<FuelRecord>) = FuelEconomyCalculator.entriesFor(records, hasSecondTank = true)

    private fun mpg(records: List<FuelRecord>, tank: Int) =
        TankEconomy.stats(entries(records)).first { it.tank == tank }.entries.map { it.mpg }

    @Test
    fun `each tank is measured between its own full tanks`() {
        val records = listOf(
            fill(1000.0, 12.0, gas), fill(1010.0, 10.0, lpg), fill(1210.0, 10.0, lpg), fill(1300.0, 10.0, gas), fill(1410.0, 8.0, lpg),
        )
        assertEquals(listOf(30.0), mpg(records, gas))
        assertEquals(listOf(20.0, 25.0), mpg(records, lpg))
        // Oldest first across both tanks.
        assertEquals(listOf(1210.0, 1300.0, 1410.0), entries(records).map { it.record.mileage })
    }

    @Test
    fun `partial and missed fill-ups only affect their own tank`() {
        val records = listOf(
            fill(1000.0, 12.0, gas), fill(1000.0, 10.0, lpg),
            fill(1100.0, 4.0, lpg, full = false),
            fill(1200.0, 5.0, gas, full = false),
            fill(1200.0, 6.0, lpg),
            fill(1300.0, 5.0, gas),
            fill(1400.0, 9.0, lpg, missed = true),
            fill(1600.0, 10.0, lpg),
        )
        assertEquals(listOf(30.0), mpg(records, gas))
        assertEquals(listOf(20.0, 20.0), mpg(records, lpg))
    }

    @Test
    fun `one tank gives exactly today's result, whatever tanks are stored`() {
        val plain = listOf(
            fill(45_000.0, 10.0), fill(45_300.0, 10.0), fill(45_400.0, 3.0, full = false), fill(45_600.0, 9.0),
            fill(45_900.0, 9.0, missed = true), fill(46_200.0, 11.0), fill(85_000.0, 10.0), fill(85_300.0, 10.0),
        )
        val expected = FuelEconomyCalculator.entriesFor(plain)
        assertEquals(expected, FuelEconomyCalculator.entriesFor(plain, hasSecondTank = false))
        assertTrue(expected.isNotEmpty())
        // Turned off again: stored tanks are ignored, not changed.
        val tagged = plain.mapIndexed { i, r -> r.copy(tank = i % 3) }
        assertEquals(expected.map { it.mpg }, FuelEconomyCalculator.entriesFor(tagged, hasSecondTank = false).map { it.mpg })
    }

    @Test
    fun `fill-ups without a tank count as the main tank`() {
        val records = listOf(fill(1000.0, 10.0), fill(1300.0, 10.0, gas), fill(1600.0, 10.0))
        assertEquals(listOf(30.0, 30.0), mpg(records, gas))
        assertTrue(mpg(records, lpg).isEmpty())
    }

    @Test
    fun `thousands of miles between gasoline fills are no gap while LPG covers them`() {
        val lpgFills = (0..20).map { fill(10_000.0 + it * 200, 10.0, lpg) }
        val records = listOf(fill(10_000.0, 10.0, gas), fill(14_000.0, 10.0, gas)) + lpgFills
        assertEquals(listOf(400.0), mpg(records, gas))
        assertEquals(20, mpg(records, lpg).size)
    }

    @Test
    fun `an unlogged stretch is left out for both tanks`() {
        val early = listOf(fill(1000.0, 10.0, gas), fill(1000.0, 10.0, lpg), fill(1200.0, 10.0, lpg), fill(1300.0, 10.0, gas))
        val late = listOf(fill(41_000.0, 10.0, gas), fill(41_100.0, 10.0, lpg), fill(41_300.0, 10.0, lpg), fill(41_300.0, 10.0, gas))
        assertEquals(listOf(30.0, 30.0), mpg(early + late, gas))
        assertEquals(listOf(20.0, 20.0), mpg(early + late, lpg))
    }

    @Test
    fun `cost per mile adds up both fuels after the first stop`() {
        val records = listOf(
            fill(1000.0, 10.0, gas, cost = 40.0), fill(1000.0, 10.0, lpg, cost = 20.0),
            fill(1200.0, 10.0, lpg, cost = 20.0), fill(1400.0, 10.0, lpg, cost = 20.0), fill(1400.0, 10.0, gas, cost = 40.0),
        )
        assertEquals(80.0 / 400.0, TankEconomy.costPerMile(records)!!, 1e-9)
        assertNull(TankEconomy.costPerMile(records.take(2)))
        assertNull(TankEconomy.costPerMile(emptyList()))
    }

    @Test
    fun `cost per mile skips missed fill-ups and gaps`() {
        val records = listOf(
            fill(1000.0, 10.0, gas, cost = 40.0), fill(1200.0, 10.0, lpg, cost = 20.0),
            fill(1700.0, 10.0, lpg, missed = true, cost = 99.0),
            fill(1900.0, 10.0, lpg, cost = 20.0), fill(50_000.0, 10.0, gas, cost = 99.0), fill(50_200.0, 10.0, lpg, cost = 20.0),
        )
        assertEquals(60.0 / 600.0, TankEconomy.costPerMile(records)!!, 1e-9)
    }

    @Test
    fun `last used tank is the latest fill-up's`() {
        assertEquals(gas, TankEconomy.lastUsedTank(emptyList()))
        assertEquals(lpg, TankEconomy.lastUsedTank(listOf(fill(1200.0, 10.0, lpg), fill(1000.0, 10.0, gas))))
        assertEquals(gas, TankEconomy.lastUsedTank(listOf(fill(1200.0, 10.0), fill(1000.0, 10.0, lpg))))
    }

    @Test
    fun `gps economy uses the tank's own segments`() {
        val day = 86_400_000L
        val records = listOf(
            fill(1000.0, 10.0, gas).copy(date = day), fill(1000.0, 10.0, lpg).copy(date = day + 1),
            fill(1200.0, 10.0, lpg).copy(date = 3 * day), fill(1300.0, 10.0, gas).copy(date = 5 * day),
        )
        val trips = listOf(TripSpan(day + 10, day + 11, 0.5), TripSpan(2 * day, 2 * day + 10, 190.0), TripSpan(4 * day, 4 * day + 10, 100.0))
        val gps = GpsDistanceCalculator.summarize(records, trips, ZoneOffset.UTC, hasSecondTank = true)
        assertEquals(setOf(records[2].id), gps.economy.keys)
    }
}
