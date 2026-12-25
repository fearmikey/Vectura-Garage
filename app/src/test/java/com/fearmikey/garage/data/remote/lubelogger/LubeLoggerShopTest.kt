package com.fearmikey.garage.data.remote.lubelogger

import com.fearmikey.garage.data.local.entity.MaintenanceCategory
import com.fearmikey.garage.data.local.entity.MaintenanceRecord
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Calendar

/**
 * The service record's shop (discussion #131). LubeLogger service and repair records have no shop or
 * vendor field, so it syncs both ways in a "Garage Shop" extra field.
 */
class LubeLoggerShopTest {

    private val day: Long = Calendar.getInstance().apply { set(2025, Calendar.MARCH, 1, 0, 0, 0); set(Calendar.MILLISECOND, 0) }.timeInMillis
    private val userField = LubeLoggerExtraFieldDto(name = "Shop", value = "typed by the user in LubeLogger")

    private fun record(shop: String = "", lubeLoggerId: Int? = 7) = MaintenanceRecord(
        vehicleId = 1, date = day, mileage = 50000.0, description = "Oil change", cost = 60.0,
        category = MaintenanceCategory.FLUIDS, taskName = "Engine oil & filter", shop = shop, lubeLoggerId = lubeLoggerId,
    )

    private fun serviceDto(vararg extra: LubeLoggerExtraFieldDto) = LubeLoggerServiceRecordDto(
        id = 7, date = "2025-03-01", odometer = "50000", description = "Oil change", cost = "60.00",
        extraFields = listOf(LubeLoggerExtraFieldDto("Garage Category", "FLUIDS"), LubeLoggerExtraFieldDto("Garage Task", "Engine oil & filter")) + extra,
    )

    @Test
    fun `push sends the shop in a Garage Shop field on service and repair records`() {
        val service = record("Joe's Garage").toLubeLoggerDto(42, remote = serviceDto(userField)).extraFields!!
        assertEquals("Joe's Garage", service.fieldValue("Garage Shop"))
        // The user's own fields stay, including one they named "Shop".
        assertEquals("typed by the user in LubeLogger", service.fieldValue("Shop"))
        assertEquals(1, service.count { it.name == "Garage Shop" })

        val repair = record("Joe's Garage").toLubeLoggerRepairDto(42, remote = null).extraFields!!
        assertEquals("Joe's Garage", repair.fieldValue("Garage Shop"))
    }

    @Test
    fun `a cleared shop removes the field on the server`() {
        val fields = record("").toLubeLoggerDto(42, remote = serviceDto(LubeLoggerExtraFieldDto("Garage Shop", "Old Shop"))).extraFields!!
        assertFalse(fields.hasField("Garage Shop"))
    }

    @Test
    fun `pull reads the shop, and a record never synced keeps its own when the server has none`() {
        val pulled = serviceDto(LubeLoggerExtraFieldDto("Garage Shop", " Joe's Garage ")).toMaintenanceRecord(5L, existing = record("Other"))!!
        assertEquals("Joe's Garage", pulled.shop)

        // Linked record, shop cleared in LubeLogger: cleared here too.
        assertEquals("", serviceDto().toMaintenanceRecord(5L, existing = record("Joe's Garage", lubeLoggerId = 7))!!.shop)
        // Never-synced record linked to a server record without a shop: keeps its own.
        assertEquals("Joe's Garage", serviceDto().toMaintenanceRecord(5L, existing = record("Joe's Garage", lubeLoggerId = null))!!.shop)

        val repair = LubeLoggerRepairRecordDto(
            id = 9, date = "2025-03-01", odometer = "1000", description = "Alternator",
            extraFields = listOf(LubeLoggerExtraFieldDto("Garage Shop", "Auto Electric")),
        )
        assertEquals("Auto Electric", repair.toMaintenanceRecord(5L)!!.shop)
    }

    @Test
    fun `fingerprint changes only when a shop is set, so stored hashes stay valid`() {
        val plain = record("")
        val before = plain.syncFingerprint()
        assertEquals(before, plain.copy(shop = "   ").syncFingerprint())
        assertTrue(plain.copy(shop = "Joe's Garage").syncFingerprint().endsWith("|shop:Joe's Garage"))
        // The server copy round-trips to the same fingerprint as the local record.
        val dto = record("Joe's Garage").toLubeLoggerDto(42, remote = null)
        val pulledBack = LubeLoggerServiceRecordDto(
            id = 7, date = dto.date, odometer = dto.odometer, description = dto.description, cost = dto.cost, notes = dto.notes,
            extraFields = dto.extraFields,
        ).toMaintenanceRecord(1L)!!
        assertEquals(record("Joe's Garage").syncFingerprint(), pulledBack.syncFingerprint())
    }

    @Test
    fun `a conflict push keeps a shop written in LubeLogger when Garage has none`() {
        val server = listOf(LubeLoggerExtraFieldDto("Garage Shop", "Joe's Garage"))
        assertEquals("Joe's Garage", record("").withServerShopIfBlank(server).shop)
        assertEquals("Mine", record("Mine").withServerShopIfBlank(server).shop)
        assertEquals("", record("").withServerShopIfBlank(null).shop)
        assertNull(emptyList<LubeLoggerExtraFieldDto>().fieldValue("Garage Shop"))
    }
}
