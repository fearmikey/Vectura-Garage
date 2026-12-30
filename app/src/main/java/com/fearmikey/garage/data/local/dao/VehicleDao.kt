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

    /** Turns the second tank on and names the tanks that have no fuel yet; a chosen fuel stays. */
    @Query(
        "UPDATE vehicles SET hasSecondTank = 1, " +
            "tank1Fuel = CASE WHEN tank1Fuel = '' THEN :tank1Fuel ELSE tank1Fuel END, " +
            "tank2Fuel = CASE WHEN tank2Fuel = '' THEN :tank2Fuel ELSE tank2Fuel END WHERE id = :vehicleId",
    )
    suspend fun turnOnSecondTank(vehicleId: Long, tank1Fuel: String, tank2Fuel: String)

    @Delete
    suspend fun delete(vehicle: Vehicle)
}
