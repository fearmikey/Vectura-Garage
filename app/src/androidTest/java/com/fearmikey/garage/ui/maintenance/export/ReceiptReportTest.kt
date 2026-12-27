package com.fearmikey.garage.ui.maintenance.export

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.pdf.PdfDocument
import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor
import android.util.Base64
import androidx.exifinterface.media.ExifInterface
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.fearmikey.garage.data.local.entity.MaintenanceAttachment
import com.fearmikey.garage.data.local.entity.MaintenanceCategory
import com.fearmikey.garage.data.local.entity.MaintenanceRecord
import com.fearmikey.garage.data.local.entity.Vehicle
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.util.Random

/** Writes real Service history PDFs with receipts and reads them back with PdfRenderer. */
@RunWith(AndroidJUnit4::class)
class ReceiptReportTest {

    private val context: Context = InstrumentationRegistry.getInstrumentation().targetContext
    private val dir = File(context.cacheDir, "receipt_report_test")
    private val report = File(dir, "report.pdf")

    @Before
    fun setUp() {
        dir.deleteRecursively()
        dir.mkdirs()
    }

    @After
    fun tearDown() {
        dir.deleteRecursively()
    }

    /** A [width] x [height] photo: top half red, bottom half blue. */
    private fun photo(name: String, width: Int, height: Int, orientation: Int? = null) {
        val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        bitmap.eraseColor(Color.BLUE)
        Canvas(bitmap).drawRect(0f, 0f, width.toFloat(), height / 2f, Paint().apply { color = Color.RED })
        val file = File(dir, name)
        file.outputStream().use { bitmap.compress(Bitmap.CompressFormat.JPEG, 90, it) }
        bitmap.recycle()
        if (orientation != null) {
            ExifInterface(file).apply {
                setAttribute(ExifInterface.TAG_ORIENTATION, orientation.toString())
                saveAttributes()
            }
        }
    }

    private fun pdf(name: String, vararg pageColors: Int) {
        val document = PdfDocument()
        pageColors.forEachIndexed { i, color ->
            val page = document.startPage(PdfDocument.PageInfo.Builder(612, 792, i + 1).create())
            page.canvas.drawColor(color)
            document.finishPage(page)
        }
        File(dir, name).outputStream().use { document.writeTo(it) }
        document.close()
    }

    private fun state(vararg files: String, includeReceipts: Boolean = true): ExportUiState {
        val record = MaintenanceRecord(
            id = 1L,
            vehicleId = 1L,
            date = 1_760_000_000_000L,
            mileage = 42_000.0,
            description = "Oil change",
            cost = 75.0,
            category = MaintenanceCategory.FLUIDS,
            attachments = files.map { MaintenanceAttachment(it) },
        )
        return ExportUiState(
            vehicle = Vehicle(id = 1L, make = "Subaru", model = "WRX", year = 2006),
            maintenanceRecords = listOf(record),
            includeReceipts = includeReceipts,
            receipts = ServiceHistoryReport.receipts(listOf(record)) { File(dir, it) },
        )
    }

    private fun <T> readReport(block: (PdfRenderer) -> T): T =
        ParcelFileDescriptor.open(report, ParcelFileDescriptor.MODE_READ_ONLY).use { PdfRenderer(it).use(block) }

    /** Page [index] at one pixel per point. */
    private fun PdfRenderer.bitmap(index: Int): Bitmap = openPage(index).use { page ->
        Bitmap.createBitmap(page.width, page.height, Bitmap.Config.ARGB_8888).also {
            it.eraseColor(Color.WHITE)
            page.render(it, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
        }
    }

    private fun assertColor(expected: Int, actual: Int) {
        val close = listOf(Color.red(expected) - Color.red(actual), Color.green(expected) - Color.green(actual), Color.blue(expected) - Color.blue(actual))
            .all { it in -12..12 }
        assertTrue("expected #${Integer.toHexString(expected)}, was #${Integer.toHexString(actual)}", close)
    }

    /** The JPEGs went in as they are; the fallback (images drawn into the document) wasn't needed. */
    private fun assertJpegs(count: Int) {
        val text = report.readBytes().toString(Charsets.ISO_8859_1)
        assertEquals(count, text.split("/Filter /DCTDecode").size - 1)
    }

    private fun assertNoLeftovers() {
        assertTrue(File(context.cacheDir, "report_receipts").listFiles().orEmpty().isEmpty())
    }

    @Test
    fun receiptsFollowTheReportUprightAndInOrder() = runBlocking {
        photo("portrait.jpg", 900, 1200)
        // Stored sideways; the EXIF orientation turns it a quarter clockwise, so red ends up on the right.
        photo("rotated.jpg", 1200, 900, ExifInterface.ORIENTATION_ROTATE_90)
        pdf("invoice.pdf", Color.GREEN, Color.YELLOW, Color.CYAN)
        val progress = mutableListOf<Int>()

        assertTrue(generatePdf(context, report, state("portrait.jpg", "rotated.jpg", "invoice.pdf")) { current, _ -> progress += current })

        assertEquals(listOf(1, 2, 3), progress)
        assertJpegs(5)
        readReport { renderer ->
            assertEquals(1 + 1 + 1 + 3, renderer.pageCount)
            val portrait = renderer.bitmap(1)
            assertColor(Color.RED, portrait.getPixel(306, 200))
            assertColor(Color.BLUE, portrait.getPixel(306, 650))
            val rotated = renderer.bitmap(2)
            assertColor(Color.BLUE, rotated.getPixel(150, 400))
            assertColor(Color.RED, rotated.getPixel(460, 400))
            assertColor(Color.GREEN, renderer.bitmap(3).getPixel(306, 400))
            assertColor(Color.YELLOW, renderer.bitmap(4).getPixel(306, 400))
            assertColor(Color.CYAN, renderer.bitmap(5).getPixel(306, 400))
        }
        assertNoLeftovers()
    }

    @Test
    fun unreadableFilesAreListedInsteadOfFailingTheReport() = runBlocking {
        photo("good.jpg", 600, 800)
        File(dir, "damaged.pdf").writeText("%PDF-1.4 cut off")
        File(dir, "damaged.jpg").writeText("not a photo")
        File(dir, "notes.docx").writeText("text")
        File(dir, "locked.pdf").writeBytes(Base64.decode(PASSWORD_PROTECTED_PDF, Base64.DEFAULT))
        val state = state("damaged.pdf", "damaged.jpg", "notes.docx", "missing.jpg", "locked.pdf", "good.jpg")

        val pages = ReceiptPages.render(context.cacheDir, state.receipts) { _, _ -> }
        assertEquals(listOf(6), pages.pages.map { it.receipt.number })
        assertEquals(
            listOf(ReceiptProblem.DAMAGED, ReceiptProblem.DAMAGED, ReceiptProblem.UNSUPPORTED, ReceiptProblem.MISSING, ReceiptProblem.PROTECTED),
            pages.omitted.map { it.problem },
        )
        pages.delete()

        assertTrue(generatePdf(context, report, state))
        assertJpegs(1)
        readReport { assertEquals(1 + 1 + 1, it.pageCount) }
        assertNoLeftovers()
    }

    @Test
    fun switchedOffPrintsNoReceipts() = runBlocking {
        photo("portrait.jpg", 900, 1200)
        assertTrue(generatePdf(context, report, state("portrait.jpg", includeReceipts = false)))
        readReport { assertEquals(1, it.pageCount) }
    }

    /** Photos with noise, which PdfDocument alone would store losslessly at about 5 MB a page. */
    @Test
    fun manyDetailedReceiptsStaySmall() = runBlocking {
        val random = Random(1)
        val names = (1..25).map { "noisy$it.jpg" }
        val pixels = IntArray(1536 * 2048)
        for (name in names) {
            for (i in pixels.indices) {
                val v = 200 + random.nextInt(24)
                pixels[i] = Color.rgb(v, v - 4, v - 8)
            }
            val bitmap = Bitmap.createBitmap(pixels, 1536, 2048, Bitmap.Config.ARGB_8888)
            File(dir, name).outputStream().use { bitmap.compress(Bitmap.CompressFormat.JPEG, 88, it) }
            bitmap.recycle()
        }
        assertTrue(generatePdf(context, report, state(*names.toTypedArray())))
        readReport { assertEquals(1 + 25, it.pageCount) }
        assertJpegs(25)
        println("25 receipts: ${report.length()} bytes")
        assertTrue("${report.length()} bytes", report.length() < 25 * 1_000_000L)
    }

    /** The fallback for a PDF the embedder can't read. */
    @Test
    fun imagesCanBeDrawnIntoTheDocument() = runBlocking {
        photo("portrait.jpg", 900, 1200)
        val state = state("portrait.jpg")
        val pages = ReceiptPages.render(context.cacheDir, state.receipts) { _, _ -> }
        assertTrue(
            generatePdf(
                context = context,
                file = report,
                vehicle = state.vehicle!!,
                maintenanceRecords = state.maintenanceRecords,
                receiptPages = pages,
                inlineReceiptImages = true,
            ),
        )
        pages.delete()
        assertFalse(report.readBytes().toString(Charsets.ISO_8859_1).contains("/DCTDecode"))
        readReport {
            assertEquals(2, it.pageCount)
            assertColor(Color.RED, it.bitmap(1).getPixel(306, 200))
            assertColor(Color.BLUE, it.bitmap(1).getPixel(306, 650))
        }
    }

    private companion object {
        /** A blank page that needs the password "secret". */
        const val PASSWORD_PROTECTED_PDF =
            "JVBERi0xLjMKJeLjz9MKMSAwIG9iago8PAovUHJvZHVjZXIgPGFiNjNkODIxMTE+Cj4+CmVuZG9iagoyIDAgb2JqCjw8Ci9UeXBlIC9QYWdlcw" +
                "ovQ291bnQgMQovS2lkcyBbIDQgMCBSIF0KPj4KZW5kb2JqCjMgMCBvYmoKPDwKL1R5cGUgL0NhdGFsb2cKL1BhZ2VzIDIgMCBSCj4+CmVuZG9i" +
                "ago0IDAgb2JqCjw8Ci9UeXBlIC9QYWdlCi9SZXNvdXJjZXMgPDwKPj4KL01lZGlhQm94IFsgMC4wIDAuMCAyMDAgMjAwIF0KL1BhcmVudCAyID" +
                "AgUgo+PgplbmRvYmoKNSAwIG9iago8PAovViAyCi9SIDMKL0xlbmd0aCAxMjgKL1AgNDI5NDk2NzI5MgovRmlsdGVyIC9TdGFuZGFyZAovTyA8" +
                "MGU1MjI5MjVhM2U0ZTg3NGMzY2ZhY2JlZjUxMWE3M2FjNGVjMmJkODY1ZGNkM2Q0NjI3NjE0OTE3YWJmZDdlND4KL1UgPDk1N2M0M2M2NTcyYm" +
                "U3ZjM2ZTE2YWVmMzJiYTBlZGI4MjhiZjRlNWU0ZTc1OGE0MTY0MDA0ZTU2ZmZmYTAxMDg+Cj4+CmVuZG9iagp4cmVmCjAgNgowMDAwMDAwMDAw" +
                "IDY1NTM1IGYgCjAwMDAwMDAwMTUgMDAwMDAgbiAKMDAwMDAwMDA1OSAwMDAwMCBuIAowMDAwMDAwMTE4IDAwMDAwIG4gCjAwMDAwMDAxNjcgMD" +
                "AwMDAgbiAKMDAwMDAwMDI2MSAwMDAwMCBuIAp0cmFpbGVyCjw8Ci9TaXplIDYKL1Jvb3QgMyAwIFIKL0luZm8gMSAwIFIKL0lEIFsgPDM1Mzk2" +
                "MzMyMzA2MjYyNjE2NTYzMzgzMjY1MzE2MjM1NjMzNjMzNjM2MTYyNjU2NjM1NjE2NjYxNjU2NjMxMzE+IDwzNTM5NjMzMjMwNjI2MjYxNjU2Mz" +
                "M4MzI2NTMxNjIzNTYzMzYzMzYzNjE2MjY1NjYzNTYxNjY2MTY1NjYzMTMxPiBdCi9FbmNyeXB0IDUgMCBSCj4+CnN0YXJ0eHJlZgo0NzYKJSVF" +
                "T0YK"
    }
}
