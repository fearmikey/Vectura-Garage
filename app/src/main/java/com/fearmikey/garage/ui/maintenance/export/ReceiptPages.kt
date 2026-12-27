package com.fearmikey.garage.ui.maintenance.export

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorSpace
import android.graphics.ImageDecoder
import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor
import android.util.Log
import androidx.core.graphics.createBitmap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import java.util.UUID

/** Why an attachment can't be printed in the report. */
internal enum class ReceiptProblem { UNSUPPORTED, MISSING, PROTECTED, DAMAGED }

/** One report page: page [pageNumber] of [pageCount] of a receipt (a photo has one page). */
internal data class ReceiptPage(val receipt: ReportReceipt, val pageNumber: Int, val pageCount: Int, val image: ReceiptImage)

internal data class OmittedReceipt(val receipt: ReportReceipt, val problem: ReceiptProblem)

/**
 * The attachments of the report's service records, rendered to JPEG files in the app cache so only one
 * page is in memory at a time. Re-encoding also drops photo metadata such as the GPS position.
 * Call [delete] when the report is written.
 */
internal class ReceiptPages private constructor(
    private val dir: File?,
    val receipts: List<ReportReceipt>,
    val pages: List<ReceiptPage>,
    /** Files that can't be printed; the report lists them instead. */
    val omitted: List<OmittedReceipt>,
) {
    fun delete() {
        dir?.deleteRecursively()
    }

    private class UnreadableReceipt(val problem: ReceiptProblem, cause: Throwable) : Exception(cause)

    companion object {
        private const val TAG = "ServiceHistory"
        private const val DIR_NAME = "report_receipts"
        private const val JPEG_QUALITY = 85

        val NONE = ReceiptPages(null, emptyList(), emptyList(), emptyList())

        /**
         * Renders [receipts]. A file that can't be read ends up in [omitted]; only a failure to write
         * the temporary files throws ([IOException]).
         */
        suspend fun render(
            cacheDir: File,
            receipts: List<ReportReceipt>,
            onProgress: (current: Int, total: Int) -> Unit,
        ): ReceiptPages = withContext(Dispatchers.IO) {
            val root = File(cacheDir, DIR_NAME)
            root.deleteRecursively() // left over when the app was killed during an earlier report
            val dir = File(root, UUID.randomUUID().toString())
            if (!dir.mkdirs()) throw IOException("Can't create $dir")

            val pages = mutableListOf<ReceiptPage>()
            val omitted = mutableListOf<OmittedReceipt>()
            try {
                receipts.forEachIndexed { index, receipt ->
                    ensureActive()
                    onProgress(index + 1, receipts.size)
                    val images = mutableListOf<ReceiptImage>()
                    val onPage = { bitmap: Bitmap ->
                        ensureActive()
                        images += save(bitmap, File(dir, "${receipt.number}_${images.size}.jpg"))
                    }
                    try {
                        when {
                            !receipt.isSupported -> omitted += OmittedReceipt(receipt, ReceiptProblem.UNSUPPORTED)
                            !receipt.file.exists() -> omitted += OmittedReceipt(receipt, ReceiptProblem.MISSING)
                            receipt.attachment.isPdf -> renderPdf(receipt.file, onPage)
                            else -> onPage(reading { decodeImage(receipt.file) })
                        }
                        images.mapIndexedTo(pages) { i, image -> ReceiptPage(receipt, i + 1, images.size, image) }
                    } catch (e: UnreadableReceipt) {
                        Log.w(TAG, "Receipt ${receipt.number} can't be printed", e)
                        omitted += OmittedReceipt(receipt, e.problem)
                    }
                }
            } catch (t: Throwable) {
                dir.deleteRecursively()
                throw t
            }
            ReceiptPages(dir, receipts, pages, omitted)
        }

        /** Runs code that reads the user's file; whatever a broken file throws becomes [UnreadableReceipt]. */
        private inline fun <T> reading(block: () -> T): T = try {
            block()
        } catch (e: SecurityException) {
            throw UnreadableReceipt(ReceiptProblem.PROTECTED, e) // PdfRenderer: needs a password
        } catch (e: IOException) {
            throw UnreadableReceipt(ReceiptProblem.DAMAGED, e)
        } catch (e: RuntimeException) {
            throw UnreadableReceipt(ReceiptProblem.DAMAGED, e)
        } catch (e: OutOfMemoryError) {
            throw UnreadableReceipt(ReceiptProblem.DAMAGED, e)
        }

        /** ImageDecoder applies the EXIF orientation and scales while decoding. */
        private fun decodeImage(file: File): Bitmap =
            ImageDecoder.decodeBitmap(ImageDecoder.createSource(file)) { decoder, info, _ ->
                val (width, height) = ReceiptLayout.pixelSize(info.size.width, info.size.height, enlarge = false)
                decoder.setTargetSize(width, height)
                decoder.setTargetColorSpace(ColorSpace.get(ColorSpace.Named.SRGB))
                decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
            }

        private fun renderPdf(file: File, onPage: (Bitmap) -> Unit) {
            val descriptor = reading { ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY) }
            descriptor.use {
                reading { PdfRenderer(descriptor) }.use { renderer ->
                    val pageCount = reading { renderer.pageCount.also { require(it > 0) { "No pages" } } }
                    for (i in 0 until pageCount) {
                        val bitmap = reading {
                            renderer.openPage(i).use { page ->
                                val (width, height) = ReceiptLayout.pixelSize(page.width, page.height, enlarge = true)
                                createBitmap(width, height).also {
                                    it.eraseColor(Color.WHITE)
                                    page.render(it, null, null, PdfRenderer.Page.RENDER_MODE_FOR_PRINT)
                                }
                            }
                        }
                        onPage(bitmap)
                    }
                }
            }
        }

        /** Writes [bitmap] as a JPEG on a white background and recycles it. */
        private fun save(bitmap: Bitmap, file: File): ReceiptImage {
            val opaque = if (bitmap.hasAlpha()) {
                createBitmap(bitmap.width, bitmap.height).also {
                    it.eraseColor(Color.WHITE)
                    Canvas(it).drawBitmap(bitmap, 0f, 0f, null)
                    bitmap.recycle()
                }
            } else {
                bitmap
            }
            try {
                val written = file.outputStream().use { opaque.compress(Bitmap.CompressFormat.JPEG, JPEG_QUALITY, it) }
                if (!written) throw IOException("Can't write $file")
                return ReceiptImage(file, opaque.width, opaque.height)
            } finally {
                opaque.recycle()
            }
        }
    }
}
