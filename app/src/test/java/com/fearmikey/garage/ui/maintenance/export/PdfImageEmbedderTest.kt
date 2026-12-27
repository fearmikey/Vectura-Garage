package com.fearmikey.garage.ui.maintenance.export

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayOutputStream

class PdfImageEmbedderTest {

    @get:Rule
    val folder = TemporaryFolder()

    private val latin1 = Charsets.ISO_8859_1

    /** A PDF laid out like PdfDocument's: a free entry 0, objects in file order, one xref table. */
    private fun pdf(vararg bodies: String): ByteArray {
        val text = StringBuilder("%PDF-1.4\n")
        val offsets = bodies.mapIndexed { i, body ->
            text.length.also { text.append("${i + 1} 0 obj\n$body\nendobj\n") }
        }
        val xref = text.length
        text.append("xref\n0 ${bodies.size + 1}\n0000000000 65535 f \n")
        offsets.forEach { text.append("${it.toString().padStart(10, '0')} 00000 n \n") }
        text.append("trailer\n<</Size ${bodies.size + 1}\n/Root 1 0 R>>\nstartxref\n$xref\n%%EOF\n")
        return text.toString().toByteArray(latin1)
    }

    private fun image(width: Int, height: Int, data: String = "pixels") =
        "<</Type /XObject\n/Subtype /Image\n/Width $width\n/Height $height\n/ColorSpace /DeviceRGB\n/Length ${data.length}>> stream\n$data\nendstream"

    private fun placeholder(index: Int) = image(PdfImageEmbedder.placeholderWidth(index), PdfImageEmbedder.PLACEHOLDER_HEIGHT)

    private fun jpeg(name: String, bytes: ByteArray) =
        ReceiptImage(folder.newFile(name).apply { writeBytes(bytes) }, 1500, 1800)

    /** Reads the objects back through the xref table, as a PDF viewer does. */
    private fun objects(pdf: ByteArray): Map<Int, String> {
        val text = String(pdf, latin1)
        val xref = Regex("""startxref\n(\d+)\n%%EOF\n$""").find(text)!!.groupValues[1].toInt()
        assertTrue(text.startsWith("xref\n", xref))
        val lines = text.substring(xref).lines()
        val count = lines[1].removePrefix("0 ").toInt()
        return (1 until count).associateWith { number ->
            val offset = lines[2 + number].take(10).toInt()
            assertTrue("object $number", text.startsWith("$number 0 obj\n", offset))
            text.substring(offset, text.indexOf("endobj", offset))
        }
    }

    @Test
    fun `placeholders become the JPEGs and every offset stays right`() {
        val first = ByteArray(5000) { it.toByte() }
        val second = byteArrayOf(-1, -40, 1, 2, 3)
        val source = pdf("<</Type /Catalog>>", placeholder(1), image(640, 480, "vehicle photo"), placeholder(0), "<</Type /Page>>")
        val out = ByteArrayOutputStream()

        assertTrue(PdfImageEmbedder.embed(source, listOf(jpeg("a.jpg", first), jpeg("b.jpg", second)), out))

        val objects = objects(out.toByteArray())
        assertEquals(5, objects.size)
        assertTrue("vehicle photo" in objects.getValue(3))
        assertTrue("/Type /Page" in objects.getValue(5))
        for ((number, bytes) in mapOf(4 to first, 2 to second)) {
            val body = objects.getValue(number)
            assertTrue("/Width 1500\n/Height 1800\n" in body)
            assertTrue("/Filter /DCTDecode\n/Length ${bytes.size}>>" in body)
            assertArrayEquals(bytes, body.substringAfter("stream\n").substringBeforeLast("\nendstream").toByteArray(latin1))
        }
    }

    @Test
    fun `the mask of a placeholder is not taken for the placeholder`() {
        val mask = placeholder(0).replace("/DeviceRGB", "/DeviceGray")
        val masked = placeholder(0).replace("/ColorSpace", "/SMask 2 0 R\n/ColorSpace")
        val out = ByteArrayOutputStream()

        assertTrue(PdfImageEmbedder.embed(pdf(masked, mask), listOf(jpeg("a.jpg", byteArrayOf(7))), out))

        val objects = objects(out.toByteArray())
        assertFalse("/SMask" in objects.getValue(1))
        assertTrue("/DCTDecode" in objects.getValue(1))
        assertTrue("/DeviceGray" in objects.getValue(2))
    }

    @Test
    fun `a missing or doubled placeholder is refused and nothing is written`() {
        val image = jpeg("a.jpg", byteArrayOf(1))
        for (source in listOf(pdf("<<>>", image(640, 480)), pdf(placeholder(0), placeholder(0)))) {
            val out = ByteArrayOutputStream()
            assertFalse(PdfImageEmbedder.embed(source, listOf(image), out))
            assertEquals(0, out.size())
        }
    }

    @Test
    fun `an unexpected file layout is refused`() {
        val image = jpeg("a.jpg", byteArrayOf(1))
        val good = String(pdf(placeholder(0)), latin1)
        val broken = listOf(
            "",
            "not a pdf",
            good.replace("xref\n0 2", "xref\n5 2"),
            good.replace("/Root 1 0 R", "/Prev 10"),
            good.replace("0000000009 00000 n", "0000000011 00000 n"),
            good.replace("0000000009 00000 n", "9999999999 00000 n"),
            good.replace(Regex("startxref\n\\d+"), "startxref\n999999"),
        )
        broken.forEach { text ->
            assertFalse(text, PdfImageEmbedder.embed(text.toByteArray(latin1), listOf(image), ByteArrayOutputStream()))
        }
    }
}
