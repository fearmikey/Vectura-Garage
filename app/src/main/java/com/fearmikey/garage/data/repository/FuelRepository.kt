package com.fearmikey.garage.data.repository

import android.net.Uri
import androidx.room.withTransaction
import com.fearmikey.garage.data.local.GarageDatabase
import com.fearmikey.garage.data.local.dao.FuelDao
import com.fearmikey.garage.data.local.dao.LubeLoggerPendingDeleteDao
import com.fearmikey.garage.data.local.entity.FuelRecord
import com.fearmikey.garage.data.local.entity.LubeLoggerPendingDelete
import com.fearmikey.garage.data.local.entity.LubeLoggerRecordType
import com.fearmikey.garage.data.local.entity.MaintenanceAttachment
import kotlinx.coroutines.flow.Flow
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class FuelRepository @Inject constructor(
    private val fuelDao: FuelDao,
    private val pendingDeleteDao: LubeLoggerPendingDeleteDao? = null,
    private val database: GarageDatabase? = null,
    private val imageStorageManager: ImageStorageManager? = null,
) {
    fun getRecordsForVehicle(vehicleId: Long): Flow<List<FuelRecord>> =
        fuelDao.getRecordsForVehicle(vehicleId)

    fun imageFileFor(filename: String): File? = imageStorageManager?.imageFile(filename)

    /**
     * Saves [record], copying [newPickedFiles] into its attachments and deleting the files of
     * [removedAttachments], as [MaintenanceRepository.saveRecord] does.
     */
    suspend fun saveRecord(
        record: FuelRecord,
        newPickedFiles: List<Uri> = emptyList(),
        removedAttachments: List<MaintenanceAttachment> = emptyList(),
    ): Long {
        val added = imageStorageManager?.copyAsAttachments(newPickedFiles).orEmpty()
        val finalRecord = if (added.isEmpty()) record else record.copy(attachments = record.attachments + added)
        val id = fuelDao.upsert(finalRecord)
        val kept = finalRecord.attachments.map { it.filename }.toSet()
        removedAttachments.filter { it.filename !in kept }.forEach { imageStorageManager?.deleteImage(it.filename) }
        return id
    }

    suspend fun deleteRecord(record: FuelRecord) {
        if (database == null || pendingDeleteDao == null) {
            deleteRecordFromSync(record)
            return
        }
        database.withTransaction {
            if (record.lubeLoggerId != null) {
                pendingDeleteDao.insert(
                    LubeLoggerPendingDelete(
                        type = LubeLoggerRecordType.FUEL,
                        lubeLoggerId = record.lubeLoggerId,
                        lubeLoggerVehicleId = record.vehicleId
                    )
                )
            }
            fuelDao.delete(record)
        }
        deleteAttachmentFiles(record)
    }

    /** Deletes a record that was already deleted in LubeLogger, without queuing a server delete. */
    suspend fun deleteRecordFromSync(record: FuelRecord) {
        fuelDao.delete(record)
        deleteAttachmentFiles(record)
    }

    private fun deleteAttachmentFiles(record: FuelRecord) {
        record.attachments.forEach { imageStorageManager?.deleteImage(it.filename) }
    }
}
