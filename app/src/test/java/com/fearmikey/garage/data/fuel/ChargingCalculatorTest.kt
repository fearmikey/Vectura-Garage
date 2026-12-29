package com.fearmikey.garage.data.fuel

import com.fearmikey.garage.data.local.entity.ChargerVendorType
import com.fearmikey.garage.data.local.entity.ChargingRecord
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class ChargingCalculatorTest {

    @Test
    fun `entriesFor returns empty list for insufficient records`() {
        val emptyResult = ChargingCalculator.entriesFor(emptyList())
        assertEquals(0, emptyResult.size)

        val singleRecord = listOf(
            ChargingRecord(
                id = 1,
                vehicleId = 1,
                date = 1000L,
                mileage = 10000.0,
                kwhAdded = 40.0,
            ),
        )
        val singleResult = ChargingCalculator.entriesFor(singleRecord)
        assertEquals(0, singleResult.size)
    }

    @Test
    fun `entriesFor computes segment efficiency correctly`() {
        val records = listOf(
            ChargingRecord(id = 1, vehicleId = 1, date = 1000L, mileage = 10000.0, kwhAdded = 40.0),
            ChargingRecord(id = 2, vehicleId = 1, date = 2000L, mileage = 10200.0, kwhAdded = 50.0),
            ChargingRecord(id = 3, vehicleId = 1, date = 3000L, mileage = 10450.0, kwhAdded = 60.0),
        )

        val entries = ChargingCalculator.entriesFor(records)
        assertEquals(2, entries.size)

        // Segment 1: 10000 -> 10200 (200 mi), 50 kWh added
        assertEquals(200.0, entries[0].milesDriven, 0.0)
        assertEquals(50.0, entries[0].kwhUsed, 0.001)
        assertEquals(250.0, entries[0].whPerMi, 0.1) // (50 * 1000) / 200 = 250 Wh/mi
        assertEquals(134.8, entries[0].mpge, 0.1) // (200 / 50) * 33.7 = 134.8 MPGe

        // Segment 2: 10200 -> 10450 (250 mi), 60 kWh added
        assertEquals(250.0, entries[1].milesDriven, 0.0)
        assertEquals(60.0, entries[1].kwhUsed, 0.001)
        assertEquals(240.0, entries[1].whPerMi, 0.1) // (60 * 1000) / 250 = 240 Wh/mi
        assertEquals(140.4, entries[1].mpge, 0.1) // (250 / 60) * 33.7 = 140.416 MPGe
    }

    @Test
    fun `averageWhPerMi and averageMpge calculate weighted overall averages`() {
        val records = listOf(
            ChargingRecord(id = 1, vehicleId = 1, date = 1000L, mileage = 10000.0, kwhAdded = 40.0),
            ChargingRecord(id = 2, vehicleId = 1, date = 2000L, mileage = 10200.0, kwhAdded = 50.0),
            ChargingRecord(id = 3, vehicleId = 1, date = 3000L, mileage = 10450.0, kwhAdded = 60.0),
        )

        val entries = ChargingCalculator.entriesFor(records)
        val avgWhPerMi = ChargingCalculator.averageWhPerMi(entries)
        val avgMpge = ChargingCalculator.averageMpge(entries)

        assertNotNull(avgWhPerMi)
        assertNotNull(avgMpge)

        // Total miles = 450, Total kWh = 110
        // Wh/mi = (110 * 1000) / 450 = 244.44
        assertEquals(244.44, avgWhPerMi!!, 0.1)

        // MPGe = (450 / 110) * 33.7 = 137.86
        assertEquals(137.86, avgMpge!!, 0.1)
    }

    private fun session(id: Long, miles: Double, start: Int, end: Int, kwh: Double, cost: Double = 0.0, date: Long = id * 1000) =
        ChargingRecord(
            id = id,
            vehicleId = 1,
            date = date,
            mileage = miles,
            kwhAdded = kwh,
            batteryPercentStart = start,
            batteryPercentEnd = end,
            totalCost = cost,
        )

    @Test
    fun `charging to different levels counts only the energy the drive used`() {
        // The sessions reported in issue #179 (used to give 116 and 4,116 Wh/mi).
        val entries = ChargingCalculator.entriesFor(
            listOf(
                session(1, 14_837.0, 45, 79, 20.49),
                session(2, 14_881.0, 37, 47, 5.11),
                session(3, 14_886.0, 43, 76, 20.58),
            ),
        )

        assertEquals(2, entries.size)
        // 79% -> 37% = 42% used, at 5.11 kWh per 10%.
        assertEquals(21.462, entries[0].kwhUsed, 1e-6)
        assertEquals(487.8, entries[0].whPerMi, 0.1)
        // 47% -> 43% = 4% used, at 20.58 kWh per 33%.
        assertEquals(2.4945, entries[1].kwhUsed, 1e-4)
        assertEquals(498.9, entries[1].whPerMi, 0.1)
        assertEquals(488.9, ChargingCalculator.averageWhPerMi(entries)!!, 0.1)
    }

    @Test
    fun `costUsed is the part of the session cost that covers the drive`() {
        val entry = ChargingCalculator.entriesFor(
            listOf(session(1, 1_000.0, 20, 50, 18.0, cost = 3.0), session(2, 1_050.0, 30, 80, 30.0, cost = 6.0)),
        ).single()

        assertEquals(12.0, entry.kwhUsed, 1e-9)
        assertEquals(2.4, entry.costUsed, 1e-9)
    }

    @Test
    fun `drives the percentages can't explain are left out`() {
        val entries = ChargingCalculator.entriesFor(
            listOf(
                session(1, 1_000.0, 20, 60, 24.0),
                // Starts above the last end %: a charge in between wasn't logged.
                session(2, 1_100.0, 70, 90, 12.0),
                // Too short a drive to move the %.
                session(3, 1_101.0, 90, 95, 3.0),
                // No % gained.
                session(4, 1_150.0, 80, 80, 1.0),
                session(5, 1_200.0, 60, 80, 12.0),
            ),
        )

        assertEquals(listOf(5L), entries.map { it.record.id })
        assertEquals(12.0, entries.single().kwhUsed, 1e-9)
    }

    @Test
    fun `sessions at the same odometer reading are taken in date order`() {
        // Newest first, as the database returns them.
        val entries = ChargingCalculator.entriesFor(
            listOf(
                session(3, 1_100.0, 40, 60, 12.0),
                session(2, 1_000.0, 50, 80, 18.0),
                session(1, 1_000.0, 20, 50, 18.0),
            ),
        )

        // 80% -> 40%, not 50% -> 40%.
        assertEquals(24.0, entries.single().kwhUsed, 1e-9)
    }

    @Test
    fun `computeBatteryHealth calculates degradation trend correctly`() {
        val records = listOf(
            ChargingRecord(
                id = 1,
                vehicleId = 1,
                date = 100000L,
                mileage = 1000.0,
                kwhAdded = 45.0,
                estimatedRangeAt100 = 300,
            ),
            ChargingRecord(
                id = 2,
                vehicleId = 1,
                date = 200000L,
                mileage = 15000.0,
                kwhAdded = 50.0,
                estimatedRangeAt100 = 291,
            ),
            ChargingRecord(
                id = 3,
                vehicleId = 1,
                date = 300000L,
                mileage = 30000.0,
                kwhAdded = 52.0,
                estimatedRangeAt100 = 285,
            ),
        )

        val health = ChargingCalculator.computeBatteryHealth(records)

        assertEquals(300, health.initialRangeAt100)
        assertEquals(285, health.currentRangeAt100)
        assertEquals(95.0, health.capacityRetentionPercent!!, 0.1) // 285 / 300 = 95.0%
        assertEquals(5.0, health.degradationPercent!!, 0.1) // 100 - 95 = 5.0%
        assertEquals(3, health.history.size)
    }

    @Test
    fun `lastHomePricePerKwh uses the newest home charge with cost`() {
        val records = listOf(
            ChargingRecord(id = 1, vehicleId = 1, date = 1000L, mileage = 100.0, kwhAdded = 40.0, totalCost = 4.0),
            ChargingRecord(id = 2, vehicleId = 1, date = 2000L, mileage = 200.0, kwhAdded = 50.0, totalCost = 7.5),
            // Newer, but public: ignored.
            ChargingRecord(id = 3, vehicleId = 1, date = 3000L, mileage = 300.0, kwhAdded = 30.0, totalCost = 15.0, vendorType = ChargerVendorType.PUBLIC),
            // Newer home charge without a cost: ignored.
            ChargingRecord(id = 4, vehicleId = 1, date = 4000L, mileage = 400.0, kwhAdded = 20.0, totalCost = 0.0),
        )

        assertEquals(0.15, ChargingCalculator.lastHomePricePerKwh(records)!!, 1e-9)
    }

    @Test
    fun `lastHomePricePerKwh is null without a usable home charge`() {
        assertNull(ChargingCalculator.lastHomePricePerKwh(emptyList()))
        val publicOnly = listOf(
            ChargingRecord(id = 1, vehicleId = 1, date = 1000L, mileage = 100.0, kwhAdded = 40.0, totalCost = 12.0, vendorType = ChargerVendorType.PUBLIC),
        )
        assertNull(ChargingCalculator.lastHomePricePerKwh(publicOnly))
    }
}
