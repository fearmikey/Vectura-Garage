package com.fearmikey.garage.data.local.dao

import androidx.room.Dao
import androidx.room.Delete
import androidx.room.Query
import androidx.room.Update
import androidx.room.Upsert
import com.fearmikey.garage.data.local.entity.MaintenanceRecord
import kotlinx.coroutines.flow.Flow

@Dao
interface MaintenanceDao {
    @Query("SELECT * FROM maintenance_records WHERE vehicleId = :vehicleId ORDER BY date DESC")
    fun getRecordsForVehicleByDate(vehicleId: Long): Flow<List<MaintenanceRecord>>

    @Query("SELECT * FROM maintenance_records WHERE vehicleId = :vehicleId ORDER BY mileage DESC")
    fun getRecordsForVehicleByMileage(vehicleId: Long): Flow<List<MaintenanceRecord>>

    /** The highest recorded mileage for a vehicle across maintenance, fuel, and charging records, i.e. its last known odometer reading. */
    @Query(
        """
        SELECT MAX(mileage) FROM (
            SELECT mileage FROM maintenance_records WHERE vehicleId = :vehicleId
            UNION ALL
            SELECT mileage FROM fuel_records WHERE vehicleId = :vehicleId
            UNION ALL
            SELECT mileage FROM charging_records WHERE vehicleId = :vehicleId
        )
        """
    )
    fun getLatestMileageForVehicle(vehicleId: Long): Flow<Double?>

    /**
     * Shop names used on any vehicle's records (discussion #131), most recently used first, one
     * spelling per name (the latest record's), for the service sheet's suggestions.
     */
    @Query(
        """
        SELECT shop FROM maintenance_records AS m
        WHERE trim(shop) != ''
          AND m.id = (
            SELECT id FROM maintenance_records AS n
            WHERE lower(trim(n.shop)) = lower(trim(m.shop))
            ORDER BY n.date DESC, n.id DESC LIMIT 1
          )
        ORDER BY date DESC, id DESC
        """
    )
    fun getShopNames(): Flow<List<String>>

    @Upsert
    suspend fun upsert(record: MaintenanceRecord): Long

    @Update
    suspend fun update(record: MaintenanceRecord)

    @Delete
    suspend fun delete(record: MaintenanceRecord)
}
