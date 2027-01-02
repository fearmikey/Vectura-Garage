package com.fearmikey.garage.data.repository

import android.content.ContextWrapper
import com.fearmikey.garage.data.local.dao.FuelDao
import com.fearmikey.garage.data.local.entity.FuelRecord
import com.fearmikey.garage.data.local.entity.MaintenanceAttachment
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/** Receipt files of fill-ups go when the receipt or the fill-up does (discussion #191). */
class FuelReceiptFilesTest {
    @get:Rule
    val folder = TemporaryFolder()

    private object NoOpDao : FuelDao {
        override fun getRecordsForVehicle(vehicleId: Long): Flow<List<FuelRecord>> = flowOf(emptyList())
        override suspend fun upsert(record: FuelRecord): Long = 1L
        override suspend fun fillInTank(id: Long, tank: Int) = Unit
        override suspend fun update(record: FuelRecord) = Unit
        override suspend fun delete(record: FuelRecord) = Unit
    }

    private val storage by lazy {
        ImageStorageManager(object : ContextWrapper(null) {
            override fun getFilesDir(): File = folder.root
        })
    }
    private val repository by lazy { FuelRepository(NoOpDao, imageStorageManager = storage) }

    private fun record(vararg files: String) = FuelRecord(
        id = 1, vehicleId = 1, date = 0, mileage = 1.0, gallons = 1.0, totalCost = 1.0, pricePerGallon = 1.0,
        attachments = files.map {
            File(storage.imagesDir, it).writeText("x")
            MaintenanceAttachment(it)
        },
    )

    private fun stored() = storage.imagesDir.list().orEmpty().sorted()

    @Test
    fun `a removed receipt is deleted unless the record still lists it`() = runTest {
        val before = record("a.jpg", "b.pdf")
        repository.saveRecord(before.copy(attachments = before.attachments.take(1)), removedAttachments = before.attachments)
        assertEquals(listOf("a.jpg"), stored())
    }

    @Test
    fun `deleting a fill-up deletes its receipts`() = runTest {
        record("other.jpg")
        repository.deleteRecord(record("a.jpg", "b.pdf"))
        assertEquals(listOf("other.jpg"), stored())
    }
}
