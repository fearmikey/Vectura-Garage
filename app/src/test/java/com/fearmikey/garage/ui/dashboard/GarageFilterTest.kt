package com.fearmikey.garage.ui.dashboard

import com.fearmikey.garage.data.local.entity.SyncGarage
import com.fearmikey.garage.data.local.entity.Vehicle
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class GarageFilterTest {
    private val items = listOf(1L to 0L, 2L to 4L, 3L to 6L).map { (id, garage) -> VehicleListItem(Vehicle(id = id, garageId = garage), latestMileage = null) }
    private val on = SyncGarage(4, "Smith", "editor", enabled = true)
    private val off = SyncGarage(6, "Club", "viewer")

    private fun shown(filter: Long, households: List<SyncGarage>) = GarageFilter.apply(items, filter, households).map { it.vehicle.id }

    @Test
    fun `each choice shows only its garage`() {
        assertEquals(listOf(1L, 2L, 3L), shown(GarageFilter.ALL, listOf(on, off)))
        assertEquals(listOf(1L), shown(GarageFilter.OWN, listOf(on, off)))
        assertEquals(listOf(2L), shown(4, listOf(on, off)))
    }

    @Test
    fun `there is no filter without a household on the phone, and a stale one hides nothing`() {
        assertTrue(GarageFilter.choices(listOf(off)).isEmpty())
        assertEquals(listOf(1L, 2L, 3L), shown(GarageFilter.OWN, listOf(off)))
        assertEquals(listOf(1L, 2L, 3L), shown(4, listOf(off)))
        assertEquals(listOf(1L, 2L, 3L), shown(9, listOf(on)))
    }
}
