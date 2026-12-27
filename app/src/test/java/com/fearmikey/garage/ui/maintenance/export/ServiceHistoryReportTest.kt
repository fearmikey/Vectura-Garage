package com.fearmikey.garage.ui.maintenance.export

import com.fearmikey.garage.data.local.entity.MaintenanceAttachment
import com.fearmikey.garage.data.local.entity.MaintenanceCategory
import com.fearmikey.garage.data.local.entity.MaintenanceRecord
import com.fearmikey.garage.data.local.entity.RecallState
import com.fearmikey.garage.data.repository.VehicleRecall
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class ServiceHistoryReportTest {

    private fun recall(n: String) = VehicleRecall(n, "AIR BAGS", "summary", "", "", null, parkIt = false, parkOutside = false)

    private val recalls = listOf(recall("A"), recall("B"), recall("C"), recall("D"))

    @Test
    fun `campaigns without a saved state are unchecked, never open`() {
        val items = ServiceHistoryReport.recallItems(recalls, emptyMap())
        assertTrue(items.all { it.status == RecallReportStatus.UNCHECKED })
        val summary = ServiceHistoryReport.summary(items)
        assertTrue(summary.nothingChecked)
        assertEquals(0, summary.open)
        assertEquals(4, summary.needsAttention)
    }

    @Test
    fun `saved states map to report statuses and open campaigns sort first`() {
        val items = ServiceHistoryReport.recallItems(
            recalls,
            mapOf("A" to RecallState.SERVICED, "B" to RecallState.DOES_NOT_AFFECT, "D" to RecallState.OPEN),
        )
        assertEquals(listOf("D", "C", "A", "B"), items.map { it.recall.campaignNumber })
        assertEquals(
            listOf(RecallReportStatus.OPEN, RecallReportStatus.UNCHECKED, RecallReportStatus.REPAIRED, RecallReportStatus.NOT_AFFECTED),
            items.map { it.status },
        )
        val summary = ServiceHistoryReport.summary(items)
        assertFalse(summary.nothingChecked)
        assertEquals(1, summary.open)
        assertEquals(1, summary.unchecked)
        assertEquals(1, summary.repaired)
        assertEquals(1, summary.notAffected)
    }

    @Test
    fun `no campaigns is not the same as nothing checked`() {
        val summary = ServiceHistoryReport.summary(emptyList())
        assertFalse(summary.nothingChecked)
        assertEquals(0, summary.total)
    }

    @Test
    fun `zero mileage is not recorded`() {
        assertNull(ServiceHistoryReport.knownDistance(0.0))
        assertNull(ServiceHistoryReport.knownDistance(null))
        assertNull(ServiceHistoryReport.knownDistance(-5.0))
        assertEquals(12.5, ServiceHistoryReport.knownDistance(12.5)!!, 0.0)
    }

    @Test
    fun `file name is safe and readable`() {
        assertEquals("2006_Subaru_WRX_Service_History.pdf", ServiceHistoryReport.fileName(2006, "Subaru", "WRX"))
        assertEquals("Land_Rover_Range_Rover_Sport_Service_History.pdf", ServiceHistoryReport.fileName(null, "Land Rover", "Range Rover/Sport"))
        assertEquals("Vehicle_Service_History.pdf", ServiceHistoryReport.fileName(null, " ", ""))
    }

    private fun record(id: Long, date: Long, vararg files: String) = MaintenanceRecord(
        id = id,
        vehicleId = 1L,
        date = date,
        mileage = 0.0,
        description = "Service $id",
        cost = 0.0,
        category = MaintenanceCategory.OTHER,
        attachments = files.map { MaintenanceAttachment(it) },
    )

    @Test
    fun `receipts are numbered in the order of the service table`() {
        val records = listOf(record(1, date = 100, "old.jpg"), record(2, date = 200), record(3, date = 300, "a.pdf", "b.docx"))
        assertEquals(listOf(3L, 2L, 1L), ServiceHistoryReport.tableOrder(records).map { it.id })

        val receipts = ServiceHistoryReport.receipts(records) { File("/nowhere", it) }
        assertEquals(listOf(1 to "a.pdf", 2 to "b.docx", 3 to "old.jpg"), receipts.map { it.number to it.attachment.filename })
        assertEquals(listOf(3L, 3L, 1L), receipts.map { it.record.id })
        assertEquals(listOf(true, false, true), receipts.map { it.isSupported })
        assertTrue(receipts.none { it.exists })
    }

    @Test
    fun `receipt images keep their shape and photos are never enlarged`() {
        assertEquals(1500 to 1125, ReceiptLayout.pixelSize(4000, 3000, enlarge = false))
        assertEquals(1350 to 1800, ReceiptLayout.pixelSize(3000, 4000, enlarge = false))
        assertEquals(300 to 400, ReceiptLayout.pixelSize(300, 400, enlarge = false))
        // A US Letter PDF page (612 x 792 points) is rendered sharper than its size in points.
        assertEquals(1391 to 1800, ReceiptLayout.pixelSize(612, 792, enlarge = true))
        assertEquals(1 to 1800, ReceiptLayout.pixelSize(1, 100_000, enlarge = false))
    }

    @Test
    fun `receipt images fit the page and tiny ones are not blown up`() {
        val (width, height) = ReceiptLayout.printSize(1350, 1800)
        assertEquals(486f, width, 0.01f)
        assertEquals(648f, height, 0.01f)
        assertEquals(540f, ReceiptLayout.printSize(1500, 1125).first, 0.01f)
        assertEquals(100f to 50f, ReceiptLayout.printSize(100, 50))
    }
}
