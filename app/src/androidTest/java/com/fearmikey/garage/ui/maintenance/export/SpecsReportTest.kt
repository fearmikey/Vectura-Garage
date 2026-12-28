package com.fearmikey.garage.ui.maintenance.export

import android.content.Context
import android.graphics.Color
import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor
import androidx.core.graphics.createBitmap
import androidx.core.graphics.get
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.fearmikey.garage.data.local.entity.CustomSpec
import com.fearmikey.garage.data.local.entity.Vehicle
import com.fearmikey.garage.data.local.entity.VehicleSpecs
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/** Writes real Service history PDFs with the Specifications section (issue #168) and measures them with PdfRenderer. */
@RunWith(AndroidJUnit4::class)
class SpecsReportTest {

    private val context: Context = InstrumentationRegistry.getInstrumentation().targetContext
    private val report = File(context.cacheDir, "specs_report_test.pdf")

    @After
    fun tearDown() {
        report.delete()
    }

    private fun state(specs: List<CustomSpec>, include: Boolean = true) = ExportUiState(
        vehicle = Vehicle(id = 1L, make = "Volt", model = "Scooter", year = 2024),
        specs = VehicleSpecs(vehicleId = 1L, customSpecs = specs),
        includeSpecs = include,
        includeRecalls = false,
    )

    private fun rows(count: Int, value: String = "value") =
        List(count) { CustomSpec("Spec $it", "$value $it", if (it % 2 == 0) "engine" else "custom:Panel", if (it % 3 == 0) "Locked" else null) }

    /** Page count, and the lowest line with any ink above the footer on any page (points from the top). */
    private fun write(state: ExportUiState): Pair<Int, Int> {
        assertTrue(runBlocking { generatePdf(context, report, state) })
        return ParcelFileDescriptor.open(report, ParcelFileDescriptor.MODE_READ_ONLY).use { fd ->
            PdfRenderer(fd).use { renderer ->
                renderer.pageCount to (0 until renderer.pageCount).maxOf { index ->
                    renderer.openPage(index).use { page ->
                        val bitmap = createBitmap(page.width, page.height)
                        bitmap.eraseColor(Color.WHITE)
                        page.render(bitmap, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                        (0 until 758).last { y -> (40 until 570).any { x -> Color.luminance(bitmap[x, y]) < 0.6f } }
                    }
                }
            }
        }
    }

    @Test
    fun switchedOffOrEmpty_addsNothing() {
        val without = write(state(rows(60), include = false))
        assertEquals(without, write(state(emptyList())))
        assertEquals(1, without.first)
    }

    @Test
    fun longLists_breakAcrossPagesAboveTheFooter() {
        val (pages, lowest) = write(state(rows(120)))
        assertTrue("$pages pages", pages in 3..5)
        assertTrue("ink at $lowest", lowest <= 750)
    }

    @Test
    fun longValues_wrapAndNeverOutgrowAPage() {
        val (pages, lowest) = write(state(rows(12, value = "one grid 46V-48V, two grids 48V-50V, ".repeat(100))))
        assertTrue("$pages pages", pages in 4..8)
        assertTrue("ink at $lowest", lowest <= 750)
    }
}
