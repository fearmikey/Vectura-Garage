package com.fearmikey.garage.data.local.dao

import androidx.room.Dao
import androidx.room.Delete
import androidx.room.Query
import androidx.room.Update
import androidx.room.Upsert
import com.fearmikey.garage.data.local.entity.Vehicle
import com.fearmikey.garage.data.local.entity.VoltagePoint
import kotlinx.coroutines.flow.Flow

@Dao
interface VehicleDao {
    @Query("SELECT * FROM vehicles ORDER BY id DESC")
    fun getAllVehicles(): Flow<List<Vehicle>>

    @Query("SELECT * FROM vehicles WHERE id = :vehicleId")
    fun getVehicleById(vehicleId: Long): Flow<Vehicle?>

    @Query("SELECT * FROM vehicles WHERE id = :vehicleId")
    suspend fun getVehicleByIdOnce(vehicleId: Long): Vehicle?

    @Upsert
    suspend fun upsert(vehicle: Vehicle): Long

    @Update
    suspend fun update(vehicle: Vehicle)

    /** Writes only the voltage table, so it can't undo a change made to the vehicle meanwhile. */
    @Query("UPDATE vehicles SET batteryVoltageTable = :table WHERE id = :vehicleId")
    suspend fun updateBatteryVoltageTable(vehicleId: Long, table: List<VoltagePoint>)

    @Delete
    suspend fun delete(vehicle: Vehicle)
}
