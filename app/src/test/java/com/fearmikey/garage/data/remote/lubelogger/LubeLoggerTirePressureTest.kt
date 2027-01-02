package com.fearmikey.garage.data.remote.lubelogger

import com.fearmikey.garage.data.local.entity.MaintenanceCategory
import com.fearmikey.garage.data.local.entity.MaintenanceRecord
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Measured tire pressures sync to LubeLogger in two extra fields (discussion #188), like the shop. */
class LubeLoggerTirePressureTest {
    private val front = "Garage Tire Pressure Front"
    private val rear = "Garage Tire Pressure Rear"

    private fun record(f: String = "", r: String = "", lubeLoggerId: Int? = 7) = MaintenanceRecord(
        vehicleId = 1, date = 1_740_787_200_000, mileage = 50000.0, description = "Tire Pressure Check", cost = 0.0,
        category = MaintenanceCategory.TIRES, taskName = "Tire Pressure Check", tirePressureFront = f, tirePressureRear = r, lubeLoggerId = lubeLoggerId,
    )

    private fun server(vararg extra: LubeLoggerExtraFieldDto) = LubeLoggerServiceRecordDto(
        id = 7, date = "2025-03-01", odometer = "50000", description = "Tire Pressure Check", cost = "0.00", extraFields = extra.toList(),
    )

    @Test
    fun `push sends measured pressures only and clears removed ones`() {
        val fields = record("35 PSI").toLubeLoggerDto(42, remote = server(LubeLoggerExtraFieldDto(rear, "38 PSI"))).extraFields!!
        assertEquals("35 PSI", fields.fieldValue(front))
        assertFalse(fields.hasField(rear))
    }

    @Test
    fun `pull reads them back and a record never synced keeps its own`() {
        val dto = record("35 PSI", "2.6 bar").toLubeLoggerDto(42, remote = null)
        val pulled = server(*dto.extraFields!!.toTypedArray()).toMaintenanceRecord(1L)!!
        assertEquals("35 PSI" to "2.6 bar", pulled.tirePressureFront to pulled.tirePressureRear)
        assertEquals("35 PSI", server().toMaintenanceRecord(1L, existing = record("35 PSI", lubeLoggerId = null))!!.tirePressureFront)
        assertEquals("", server().toMaintenanceRecord(1L, existing = record("35 PSI"))!!.tirePressureFront)
    }

    @Test
    fun `fingerprint changes only when a pressure is set`() {
        val plain = record().syncFingerprint()
        assertFalse(plain.contains("tires:"))
        assertEquals(plain, record(" ", "").syncFingerprint())
        assertTrue(record("35 PSI", "38 PSI").syncFingerprint().endsWith("|tires:35 PSI/38 PSI"))
    }

    @Test
    fun `a conflict push keeps pressures only the server has`() {
        val merged = record("35 PSI").withServerTirePressureIfBlank(listOf(LubeLoggerExtraFieldDto(front, "30 PSI"), LubeLoggerExtraFieldDto(rear, "38 PSI")))
        assertEquals("35 PSI" to "38 PSI", merged.tirePressureFront to merged.tirePressureRear)
    }
}
