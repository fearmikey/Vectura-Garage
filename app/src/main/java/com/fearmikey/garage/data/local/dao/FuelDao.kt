package com.fearmikey.garage.data.local.dao

import androidx.room.Dao
import androidx.room.Delete
import androidx.room.Query
import androidx.room.Update
import androidx.room.Upsert
import com.fearmikey.garage.data.local.entity.FuelRecord
import kotlinx.coroutines.flow.Flow

@Dao
interface FuelDao {
    @Query("SELECT * FROM fuel_records WHERE vehicleId = :vehicleId ORDER BY date DESC")
    fun getRecordsForVehicle(vehicleId: Long): Flow<List<FuelRecord>>

    /** Fills in the tank of a fill-up that has none recorded; a recorded one stays. */
    @Query("UPDATE fuel_records SET tank = :tank WHERE id = :id AND tank = 0")
    suspend fun fillInTank(id: Long, tank: Int)

    @Upsert
    suspend fun upsert(record: FuelRecord): Long

    @Update
    suspend fun update(record: FuelRecord)

    @Delete
    suspend fun delete(record: FuelRecord)
}
