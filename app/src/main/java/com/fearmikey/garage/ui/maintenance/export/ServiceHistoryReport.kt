package com.fearmikey.garage.ui.maintenance.export

import com.fearmikey.garage.data.local.entity.MaintenanceAttachment
import com.fearmikey.garage.data.local.entity.MaintenanceRecord
import com.fearmikey.garage.data.local.entity.RecallState
import com.fearmikey.garage.data.repository.VehicleRecall
import java.io.File
import kotlin.math.roundToInt

/**
 * What the owner has confirmed about one NHTSA campaign. NHTSA lists campaigns by year/make/model,
 * so a campaign without a saved state is only "listed for this model", never "open on this car".
 */
enum class RecallReportStatus {
    /** No saved state: listed for the model/year, not checked against this VIN. */
    UNCHECKED,

    /** Saved as Open on the Recalls screen (or here): confirmed to apply, repair not done. */
    OPEN,

    /** Saved as Serviced: the repair was done. */
    REPAIRED,

    /** Saved as Does not affect: a VIN check or dealer said it doesn't apply. */
    NOT_AFFECTED,
}

data class RecallReportItem(val recall: VehicleRecall, val status: RecallReportStatus)

/** Counts for the report's recall line. */
data class RecallReportSummary(
    val total: Int,
    val unchecked: Int,
    val open: Int,
    val repaired: Int,
    val notAffected: Int,
) {
    /** Nothing was confirmed for this vehicle yet: the report must not read as if any campaign applies. */
    val nothingChecked: Boolean get() = (total > 0) && (unchecked == total)

    /** Campaigns that still need attention (confirmed open or not checked yet). */
    val needsAttention: Int get() = unchecked + open
}

/**
 * A file attached to one of the report's service records. [number] is printed in the service table and
 * on the receipt's pages (or in the list of files that couldn't be printed).
 */
data class ReportReceipt(
    val number: Int,
    val record: MaintenanceRecord,
    val attachment: MaintenanceAttachment,
    val file: File,
    val exists: Boolean,
) {
    /** Photos and PDFs can be printed; LubeLogger can sync any other file type. */
    val isSupported: Boolean get() = attachment.isImage || attachment.isPdf
}

/** Where a receipt goes on a US Letter report page (points), and how many pixels it is rendered with. */
internal object ReceiptLayout {
    const val MAX_WIDTH = 540f
    const val MAX_HEIGHT = 648f

    /** Sharp enough for the small print of a receipt. */
    private const val PIXELS_PER_POINT = 200f / 72f

    /** The pixel size to render a [width] x [height] page or photo with; photos are never enlarged. */
    fun pixelSize(width: Int, height: Int, enlarge: Boolean): Pair<Int, Int> {
        val fit = minOf(MAX_WIDTH * PIXELS_PER_POINT / width, MAX_HEIGHT * PIXELS_PER_POINT / height)
        val scale = if (enlarge) fit else minOf(fit, 1f)
        return maxOf(1, (width * scale).roundToInt()) to maxOf(1, (height * scale).roundToInt())
    }

    /** The size on the page: as large as fits, but a tiny photo isn't blown up past 72 dpi. */
    fun printSize(width: Int, height: Int): Pair<Float, Float> {
        val scale = minOf(MAX_WIDTH / width, MAX_HEIGHT / height, 1f)
        return (width * scale) to (height * scale)
    }
}

object ServiceHistoryReport {

    /** The order of the service table: newest first. */
    fun tableOrder(records: List<MaintenanceRecord>): List<MaintenanceRecord> = records.sortedByDescending { it.date }

    /** Every attachment of [records], numbered in the order of the service table. */
    fun receipts(records: List<MaintenanceRecord>, fileOf: (String) -> File): List<ReportReceipt> =
        tableOrder(records)
            .flatMap { record -> record.attachments.map { record to it } }
            .mapIndexed { index, (record, attachment) ->
                val file = fileOf(attachment.filename)
                ReportReceipt(index + 1, record, attachment, file, file.exists())
            }

    /**
     * Maps the saved per-campaign states (Recalls screen and this screen share them) to report
     * statuses. A missing row is UNCHECKED; an explicit OPEN row means the owner confirmed it applies.
     * Open and unchecked campaigns sort first, in NHTSA's order.
     */
    fun recallItems(recalls: List<VehicleRecall>, savedStates: Map<String, RecallState>): List<RecallReportItem> =
        recalls.map { recall ->
            val status = when (savedStates[recall.campaignNumber]) {
                null -> RecallReportStatus.UNCHECKED
                RecallState.OPEN -> RecallReportStatus.OPEN
                RecallState.SERVICED -> RecallReportStatus.REPAIRED
                RecallState.DOES_NOT_AFFECT -> RecallReportStatus.NOT_AFFECTED
            }
            RecallReportItem(recall, status)
        }.sortedBy { item ->
            when (item.status) {
                RecallReportStatus.OPEN -> 0
                RecallReportStatus.UNCHECKED -> 1
                RecallReportStatus.REPAIRED -> 2
                RecallReportStatus.NOT_AFFECTED -> 3
            }
        }

    fun summary(items: List<RecallReportItem>): RecallReportSummary = RecallReportSummary(
        total = items.size,
        unchecked = items.count { it.status == RecallReportStatus.UNCHECKED },
        open = items.count { it.status == RecallReportStatus.OPEN },
        repaired = items.count { it.status == RecallReportStatus.REPAIRED },
        notAffected = items.count { it.status == RecallReportStatus.NOT_AFFECTED },
    )

    /**
     * A distance the report may print. 0 (or less) means "not recorded" (DECISIONS D11: a blank
     * Mileage is stored as 0), so it returns null and the caller prints a dash or "Not recorded".
     */
    fun knownDistance(miles: Double?): Double? = miles?.takeIf { it > 0.0 }

    /** "2006_Subaru_WRX_Service_History.pdf"; characters file systems reject become underscores. */
    fun fileName(year: Int?, make: String, model: String): String {
        val base = listOfNotNull(year?.toString(), make.trim().ifBlank { null }, model.trim().ifBlank { null })
            .joinToString("_")
            .ifBlank { "Vehicle" }
        val safe = base.replace(Regex("""[\\/:*?"<>|\s]+"""), "_").trim('_')
        return "${safe}_Service_History.pdf"
    }
}
