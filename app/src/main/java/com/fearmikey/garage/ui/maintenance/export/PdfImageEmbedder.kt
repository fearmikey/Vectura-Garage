package com.fearmikey.garage.ui.maintenance.export

import java.io.File
import java.io.OutputStream

/** A receipt page rendered to a JPEG file, waiting to be put into the report. */
internal data class ReceiptImage(val jpeg: File, val width: Int, val height: Int)

/**
 * Puts JPEG files into a PDF written by [android.graphics.pdf.PdfDocument].
 *
 * PdfDocument keeps every drawn bitmap in memory until the whole document is written and stores it
 * losslessly, so 20 receipt photos would need well over 100 MB of memory and make a file too big to
 * email. The report therefore draws a tiny placeholder bitmap per receipt page ([placeholderWidth] x
 * [PLACEHOLDER_HEIGHT] px, a size nothing else in the report has), and [embed] swaps each placeholder's
 * image object for the JPEG. A PDF scales an image to the rectangle it was drawn in, whatever its pixel
 * size, so the page layout stays as drawn.
 */
internal object PdfImageEmbedder {
    const val PLACEHOLDER_HEIGHT = 2

    fun placeholderWidth(index: Int): Int = 100 + index

    private const val XREF_ENTRY_LENGTH = 20
    private const val DICTIONARY_SEARCH_LENGTH = 2048
    private val latin1 = Charsets.ISO_8859_1
    private val startXref = Regex("""startxref\s+(\d+)\s+%%EOF\s*$""")
    private val xrefHeader = Regex("""^xref\s+0 (\d+)\s*?\r?\n""")
    private val imageType = Regex("""/Subtype\s*/Image\b""")
    private val imageWidth = Regex("""/Width\s+(\d+)""")
    private val imageHeight = Regex("""/Height\s+(\d+)""")

    private class PdfObject(val number: Int, val start: Int, val end: Int)

    /**
     * Writes [pdf] to [out] with placeholder n replaced by [images]\[n]. Returns false, with nothing
     * written, when the PDF isn't laid out as expected or a placeholder isn't there exactly once.
     */
    fun embed(pdf: ByteArray, images: List<ReceiptImage>, out: OutputStream): Boolean {
        val tailStart = maxOf(0, pdf.size - DICTIONARY_SEARCH_LENGTH)
        val xrefStart = startXref.find(pdf.text(tailStart, pdf.size))?.groupValues?.get(1)?.toIntOrNull() ?: return false
        if (xrefStart !in 1 until pdf.size) return false
        val header = xrefHeader.find(pdf.text(xrefStart, minOf(pdf.size, xrefStart + 64))) ?: return false
        val entryCount = header.groupValues[1].toIntOrNull() ?: return false
        val entriesStart = xrefStart + header.value.length
        val trailerStart = entriesStart.toLong() + entryCount.toLong() * XREF_ENTRY_LENGTH
        if (trailerStart >= pdf.size) return false
        val trailer = pdf.text(trailerStart.toInt(), pdf.size).substringBeforeLast("startxref")
        if (!trailer.startsWith("trailer") || "/Prev" in trailer) return false

        val entries = (0 until entryCount).map { i ->
            pdf.text(entriesStart + i * XREF_ENTRY_LENGTH, entriesStart + (i + 1) * XREF_ENTRY_LENGTH)
        }
        val offsets = entries.mapIndexedNotNull { number, entry ->
            if (entry.getOrNull(17) != 'n') return@mapIndexedNotNull null
            number to (entry.take(10).toIntOrNull() ?: return false)
        }.sortedBy { it.second }
        if (offsets.isEmpty()) return false
        val objects = offsets.mapIndexed { i, (number, start) ->
            val end = offsets.getOrNull(i + 1)?.second ?: xrefStart
            if ((start >= end) || (end > xrefStart)) return false
            PdfObject(number, start, end)
        }

        val replacements = mutableMapOf<Int, ReceiptImage>()
        for (obj in objects) {
            val head = pdf.text(obj.start, minOf(obj.end, obj.start + DICTIONARY_SEARCH_LENGTH))
            if (!head.startsWith("${obj.number} 0 obj")) return false
            val index = placeholderIndex(head.substringBefore("stream")) ?: continue
            val image = images.getOrNull(index) ?: continue
            if (image in replacements.values) return false
            replacements[obj.number] = image
        }
        if (replacements.size != images.size) return false

        write(pdf, objects, entries, replacements, trailer, out)
        return true
    }

    private fun placeholderIndex(dictionary: String): Int? {
        if (!imageType.containsMatchIn(dictionary)) return null
        if ("/DeviceGray" in dictionary) return null // the mask of an image, which has the same size
        if (imageHeight.find(dictionary)?.groupValues?.get(1)?.toIntOrNull() != PLACEHOLDER_HEIGHT) return null
        val width = imageWidth.find(dictionary)?.groupValues?.get(1)?.toIntOrNull() ?: return null
        return (width - placeholderWidth(0)).takeIf { it >= 0 }
    }

    private fun write(
        pdf: ByteArray,
        objects: List<PdfObject>,
        entries: List<String>,
        replacements: Map<Int, ReceiptImage>,
        trailer: String,
        out: OutputStream,
    ) {
        var position = 0L
        fun writeText(text: String) {
            val bytes = text.toByteArray(latin1)
            out.write(bytes)
            position += bytes.size
        }
        fun copy(start: Int, end: Int) {
            out.write(pdf, start, end - start)
            position += end - start
        }

        copy(0, objects.first().start)
        val newOffsets = mutableMapOf<Int, Long>()
        for (obj in objects) {
            newOffsets[obj.number] = position
            val image = replacements[obj.number]
            if (image == null) {
                copy(obj.start, obj.end)
            } else {
                writeText(
                    "${obj.number} 0 obj\n<</Type /XObject\n/Subtype /Image\n/Width ${image.width}\n/Height ${image.height}\n" +
                        "/ColorSpace /DeviceRGB\n/BitsPerComponent 8\n/Filter /DCTDecode\n/Length ${image.jpeg.length()}>> stream\n",
                )
                position += image.jpeg.inputStream().use { it.copyTo(out) }
                writeText("\nendstream\nendobj\n")
            }
        }
        val newXrefStart = position
        writeText("xref\n0 ${entries.size}\n")
        entries.forEachIndexed { number, entry ->
            val offset = newOffsets[number]
            writeText(if (offset == null) entry else offset.toString().padStart(10, '0') + entry.drop(10))
        }
        writeText("${trailer}startxref\n$newXrefStart\n%%EOF\n")
    }

    private fun ByteArray.text(start: Int, end: Int): String = String(this, start, end - start, latin1)
}
