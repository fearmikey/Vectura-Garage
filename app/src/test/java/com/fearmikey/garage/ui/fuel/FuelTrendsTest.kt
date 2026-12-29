package com.fearmikey.garage.ui.fuel

import com.fearmikey.garage.data.fuel.ChargingCalculator
import com.fearmikey.garage.data.fuel.FuelEconomyCalculator
import com.fearmikey.garage.data.local.entity.ChargingRecord
import com.fearmikey.garage.data.local.entity.FuelRecord
import com.fearmikey.garage.ui.util.FuelEconomyUnit
import com.fearmikey.garage.ui.util.UnitConverter
import com.fearmikey.garage.ui.util.UnitSystem
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class FuelTrendsTest {

    private val day = 86_400_000L
    private val now = 1_000L * day

    private fun fuel(id: Long, daysAgo: Long, mileage: Int, gallons: Double, cost: Double, full: Boolean = true) =
        FuelRecord(
            id = id,
            vehicleId = 1,
            date = now - daysAgo * day,
            mileage = mileage.toDouble(),
            gallons = gallons,
            totalCost = cost,
            pricePerGallon = cost / gallons,
            isFullTank = full,
        )

    // 400 days of fill-ups, 300 mi / 10 gal (30 mpg) each, $35 each.
    private val records = (0..12).map { i ->
        fuel(id = i.toLong() + 1, daysAgo = 400L - i * 30, mileage = 10_000 + i * 300, gallons = 10.0, cost = 35.0)
    }
    private val entries = FuelEconomyCalculator.entriesFor(records)

    @Test
    fun `entries carry segment cost including partial fill-ups`() {
        val recs = listOf(
            fuel(1, 30, 10_000, 12.0, 40.0),
            fuel(2, 20, 10_150, 5.0, 20.0, full = false),
            fuel(3, 10, 10_300, 5.0, 18.0),
        )
        val e = FuelEconomyCalculator.entriesFor(recs).single()
        assertEquals(38.0, e.costUsed, 1e-9)
        assertEquals(10.0, e.gallonsUsed, 1e-9)
    }

    @Test
    fun `last 10 range keeps the most recent ten points`() {
        val s = buildFuelTrend(FuelTrendMetric.ECONOMY, TrendRange.LAST_10, entries, records, UnitSystem.IMPERIAL, FuelEconomyUnit.MPG_US, "$", now)
        assertEquals(10, s.points.size)
        assertEquals(entries.last().record.id, s.points.last().id)
        assertEquals(10, s.rollingAverage.size)
    }

    @Test
    fun `six month and one year ranges filter by date`() {
        val six = buildFuelTrend(FuelTrendMetric.ECONOMY, TrendRange.SIX_MONTHS, entries, records, UnitSystem.IMPERIAL, FuelEconomyUnit.MPG_US, "$", now)
        val year = buildFuelTrend(FuelTrendMetric.ECONOMY, TrendRange.ONE_YEAR, entries, records, UnitSystem.IMPERIAL, FuelEconomyUnit.MPG_US, "$", now)
        val all = buildFuelTrend(FuelTrendMetric.ECONOMY, TrendRange.ALL, entries, records, UnitSystem.IMPERIAL, FuelEconomyUnit.MPG_US, "$", now)
        assertTrue(six.points.all { it.date >= now - 182 * day })
        assertTrue(year.points.all { it.date >= now - 365 * day })
        assertTrue(six.points.size < year.points.size)
        assertTrue(year.points.size < all.points.size)
        assertEquals(entries.size, all.points.size)
    }

    @Test
    fun `economy series in imperial is mpg and higher is better`() {
        val s = buildFuelTrend(FuelTrendMetric.ECONOMY, TrendRange.ALL, entries, records, UnitSystem.IMPERIAL, FuelEconomyUnit.MPG_US, "$", now)
        assertTrue(s.higherIsBetter)
        assertEquals(30.0, s.points.first().value, 1e-9)
        assertEquals(30.0, s.average!!, 1e-9)
    }

    @Test
    fun `economy series in metric is L per 100km and lower is better`() {
        val s = buildFuelTrend(FuelTrendMetric.ECONOMY, TrendRange.ALL, entries, records, UnitSystem.METRIC, FuelEconomyUnit.LITERS_PER_100KM, "€", now)
        assertFalse(s.higherIsBetter)
        assertEquals(UnitConverter.mpgToLitersPer100Km(30.0)!!, s.points.first().value, 1e-9)
    }

    @Test
    fun `economy series in km per L rises with better economy`() {
        // 30 mpg on every tank, then 36 mpg.
        val better = records + fuel(14, 5, records.last().mileage.toInt() + 360, 10.0, 35.0)
        val betterEntries = FuelEconomyCalculator.entriesFor(better)
        fun series(unit: FuelEconomyUnit) =
            buildFuelTrend(FuelTrendMetric.ECONOMY, TrendRange.ALL, betterEntries, better, UnitSystem.METRIC, unit, "₹", now)

        val kml = series(FuelEconomyUnit.KM_PER_LITER)
        assertTrue(kml.higherIsBetter)
        assertEquals(12.7543, kml.points.first().value, 1e-4)
        assertTrue(kml.deltaFromPrevious!! > 0)
        assertEquals("%.1f km/L".format(12.8), kml.formatValue(kml.points.first().value))
        // The average is the distance-weighted mpg, converted once.
        assertEquals(UnitConverter.mpgToKmPerLiter(FuelEconomyCalculator.averageMpg(betterEntries)!!), kml.average!!, 1e-9)

        // The same improvement in L/100km is a drop, and still better.
        val l100 = series(FuelEconomyUnit.LITERS_PER_100KM)
        assertFalse(l100.higherIsBetter)
        assertTrue(l100.deltaFromPrevious!! < 0)
    }

    @Test
    fun `cost per distance detail shows economy in the chosen unit`() {
        val s = buildFuelTrend(FuelTrendMetric.COST_PER_DISTANCE, TrendRange.ALL, entries, records, UnitSystem.METRIC, FuelEconomyUnit.KM_PER_LITER, "₹", now)
        assertTrue(s.points.first().detail!!.endsWith("%.1f km/L".format(12.8)))
    }

    @Test
    fun `cost per distance uses segment cost over distance`() {
        val s = buildFuelTrend(FuelTrendMetric.COST_PER_DISTANCE, TrendRange.ALL, entries, records, UnitSystem.IMPERIAL, FuelEconomyUnit.MPG_US, "$", now)
        assertEquals(35.0 / 300.0, s.points.first().value, 1e-9)
        assertEquals(35.0 / 300.0, s.average!!, 1e-9)
        assertFalse(s.higherIsBetter)
    }

    @Test
    fun `price per volume uses every fill-up including the first`() {
        val s = buildFuelTrend(FuelTrendMetric.PRICE_PER_VOLUME, TrendRange.ALL, entries, records, UnitSystem.METRIC, FuelEconomyUnit.LITERS_PER_100KM, "$", now)
        assertEquals(records.size, s.points.size)
        assertEquals(35.0 / UnitConverter.gallonsToLiters(10.0), s.points.first().value, 1e-9)
    }

    @Test
    fun `outliers are flagged and survive range filtering`() {
        // Make the most recent segment a mistyped mileage: 900 mi on 10 gal.
        val bad = records.dropLast(1) + records.last().copy(mileage = records[records.size - 2].mileage + 900)
        val badEntries = FuelEconomyCalculator.entriesFor(bad)
        val s = buildFuelTrend(FuelTrendMetric.ECONOMY, TrendRange.LAST_10, badEntries, bad, UnitSystem.IMPERIAL, FuelEconomyUnit.MPG_US, "$", now)
        assertTrue(s.points.last().isOutlier)
        assertEquals(1, s.outlierCount)
    }

    @Test
    fun `empty input yields empty series`() {
        val s = buildFuelTrend(FuelTrendMetric.ECONOMY, TrendRange.ALL, emptyList(), emptyList(), UnitSystem.IMPERIAL, FuelEconomyUnit.MPG_US, "$", now)
        assertTrue(s.points.isEmpty())
    }

    @Test
    fun `charging efficiency series is Wh per distance`() {
        val charging = (0..4).map { i ->
            ChargingRecord(
                id = i.toLong() + 1,
                vehicleId = 1,
                date = now - (50L - i * 10) * day,
                mileage = 1_000.0 + i * 200,
                kwhAdded = 50.0,
                totalCost = 10.0,
            )
        }
        val chargingEntries = ChargingCalculator.entriesFor(charging)
        val s = buildChargingTrend(ChargingTrendMetric.EFFICIENCY, TrendRange.ALL, chargingEntries, charging, UnitSystem.IMPERIAL, "$", now)
        assertEquals(4, s.points.size)
        assertEquals(250.0, s.points.first().value, 1e-9)
        assertNotNull(s.average)
        assertFalse(s.higherIsBetter)

        val price = buildChargingTrend(ChargingTrendMetric.PRICE_PER_KWH, TrendRange.ALL, chargingEntries, charging, UnitSystem.IMPERIAL, "$", now)
        assertEquals(5, price.points.size)
        assertEquals(0.2, price.points.first().value, 1e-9)
    }

    @Test
    fun `charging cost per distance counts only the energy the drive used`() {
        fun session(id: Long, miles: Double, start: Int, end: Int, kwh: Double, cost: Double) = ChargingRecord(
            id = id,
            vehicleId = 1,
            date = now - (10 - id) * day,
            mileage = miles,
            kwhAdded = kwh,
            batteryPercentStart = start,
            batteryPercentEnd = end,
            totalCost = cost,
        )
        val charging = listOf(session(1, 1_000.0, 20, 50, 18.0, 3.0), session(2, 1_050.0, 30, 80, 30.0, 6.0))
        val entries = ChargingCalculator.entriesFor(charging)
        val s = buildChargingTrend(ChargingTrendMetric.COST_PER_DISTANCE, TrendRange.ALL, entries, charging, UnitSystem.IMPERIAL, "$", now)

        // 20 of the 50% gained covers the drive: $2.40 of $6.00 over 50 mi.
        assertEquals(0.048, s.points.single().value, 1e-9)
        assertEquals(0.048, s.average!!, 1e-9)
    }
}
