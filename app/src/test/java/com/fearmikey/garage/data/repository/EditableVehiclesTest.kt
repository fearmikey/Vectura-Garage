package com.fearmikey.garage.data.repository

import com.fearmikey.garage.data.local.entity.SyncGarage
import com.fearmikey.garage.data.local.entity.Vehicle
import org.junit.Assert.assertEquals
import org.junit.Test

class EditableVehiclesTest {
    private val vehicles = listOf(5L to 6L, 4L to 4L, 3L to 0L, 2L to 4L, 1L to 0L).map { (id, garage) -> Vehicle(id = id, garageId = garage) }

    private fun ids(vararg households: SyncGarage) = VehicleRepository.editable(vehicles, households.toList()).map { it.id }

    @Test
    fun `view-only vehicles are left out and the phone's own come first`() {
        assertEquals(listOf(3L, 1L, 4L, 2L), ids(SyncGarage(4, "Smith", "editor"), SyncGarage(6, "Club", "viewer")))
        assertEquals(listOf(3L, 1L), ids(SyncGarage(4, "Smith", "viewer"), SyncGarage(6, "Club", "something new")))
    }
}
