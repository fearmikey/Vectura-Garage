package com.fearmikey.garage.data.remote.lubelogger

import com.fearmikey.garage.data.local.entity.FuelRecord
import com.fearmikey.garage.data.local.entity.MaintenanceAttachment
import com.google.gson.JsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Receipts on fill-ups are mirrored with LubeLogger gas records by the rules of service records (discussion #191). */
class LubeLoggerFuelAttachmentsTest {

    private fun file(name: String, location: String) = JsonObject().apply {
        addProperty("name", name)
        addProperty("location", location)
    }

    private fun record(attachments: List<MaintenanceAttachment> = emptyList(), known: List<String> = emptyList()) = FuelRecord(
        id = 1,
        vehicleId = 1,
        date = 0,
        mileage = 1000.0,
        gallons = 10.0,
        totalCost = 35.0,
        pricePerGallon = 3.5,
        lubeLoggerId = 7,
        lubeLoggerSyncHash = "h",
        attachments = attachments,
        lubeLoggerFileLocations = known,
    )

    private val remote = LubeLoggerGasRecordDto(
        id = 7, date = "2026-12-01", mileage = 1000, gallons = 10.0, cost = "36",
        files = listOf(file("pump.jpg", "/documents/s.jpg"), file("Station", "https://station.example")),
    )

    @Test
    fun `new files go both ways and a removed one stays removed`() {
        val mine = MaintenanceAttachment("a.jpg", "receipt.jpg")
        val plan = planAttachmentSync(record(listOf(mine)), remote.files)
        assertEquals(listOf(LubeLoggerServerFile("pump.jpg", "/documents/s.jpg")), plan.toDownload)
        assertEquals(listOf(mine), plan.toUpload)

        val synced = record(listOf(mine))
            .withDownloadedAttachment(plan.toDownload.single(), "d.jpg")
            .withUploadedAttachments(mapOf("a.jpg" to LubeLoggerServerFile("receipt.jpg", "/documents/u.jpg")))
        val files = filesWithUploads(remote.files, listOf(LubeLoggerServerFile("receipt.jpg", "/documents/u.jpg")))
        assertTrue(planAttachmentSync(synced, files).isEmpty)
        assertTrue(planAttachmentSync(synced.copy(attachments = emptyList()), files).isEmpty)
    }

    @Test
    fun `a server edit keeps the receipts and a push keeps the server's files`() {
        val existing = record(listOf(MaintenanceAttachment("a.jpg", null, "/documents/u.jpg")), listOf("/documents/u.jpg", "/documents/gone.jpg"))
        val pulled = remote.toFuelRecord(localVehicleId = 1, existing = existing)!!
        assertEquals(existing.attachments, pulled.attachments)
        assertEquals(existing.lubeLoggerFileLocations, pulled.lubeLoggerFileLocations)
        assertEquals(36.0, pulled.totalCost, 0.0)
        assertEquals(remote.files, existing.toLubeLoggerDto(99, "imperial", remote).files)
    }

    @Test
    fun `a receipt alone doesn't mark the fill-up as changed`() {
        assertEquals(record().syncFingerprint(), record(listOf(MaintenanceAttachment("a.jpg"))).syncFingerprint())
    }

    @Test
    fun `merge keeps edits made during the transfer`() {
        val before = record(listOf(MaintenanceAttachment("a.jpg"), MaintenanceAttachment("b.jpg")))
        val after = before
            .withUploadedAttachments(mapOf("a.jpg" to LubeLoggerServerFile("a.jpg", "/documents/1.jpg")))
            .withDownloadedAttachment(LubeLoggerServerFile("srv.pdf", "/documents/2.pdf"), "d.pdf")
        val merged = mergeAttachmentSyncResult(before.copy(notes = "Edited", attachments = listOf(MaintenanceAttachment("a.jpg"))), before, after)
        assertEquals("Edited", merged.notes)
        assertEquals(
            listOf(MaintenanceAttachment("a.jpg", null, "/documents/1.jpg"), MaintenanceAttachment("d.pdf", "srv.pdf", "/documents/2.pdf")),
            merged.attachments,
        )
    }
}
