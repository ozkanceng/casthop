package io.github.ozkanceng.yansit.whiteboard

import java.io.ByteArrayOutputStream
import java.io.Closeable
import java.io.OutputStream
import java.util.zip.DeflaterOutputStream
import kotlin.math.abs
import kotlin.math.roundToLong

/** A JPEG that fills the page, below the lines. */
class PageJpeg(val data: ByteArray, val width: Int, val height: Int)

/**
 * Writes a whiteboard as PDF, page by page: nothing of a finished page stays in memory. (Android's PdfDocument keeps
 * every page until the end, which a long PDF with its page pictures does not survive.) Lines stay lines, so they are
 * sharp in print. Call [page] for each page, then [close].
 */
class PdfWriter(private val out: OutputStream) : Closeable {
    private var position = 0L
    private val offsets = ArrayList<Long>()
    private val pageRefs = ArrayList<Int>()

    init {
        write("%PDF-1.4\n")
        // Tells transfer programs that the file is not text.
        write(byteArrayOf('%'.code.toByte(), -30, -29, -49, -45, '\n'.code.toByte()))
        repeat(RESERVED) { offsets += 0L }
        obj(NORMAL) { write("<</Type/ExtGState/BM/Normal>>") }
        obj(MULTIPLY) { write("<</Type/ExtGState/BM/Multiply>>") }
    }

    fun page(page: PageInfo, background: PageJpeg?, strokes: List<Stroke>) {
        val w = number(page.width * POINTS_PER_UNIT)
        val h = number(page.height * POINTS_PER_UNIT)
        val image = background?.let { jpeg ->
            stream(
                "/Type/XObject/Subtype/Image/Width ${jpeg.width}/Height ${jpeg.height}" +
                    "/ColorSpace/DeviceRGB/BitsPerComponent 8/Filter/DCTDecode",
                jpeg.data,
            )
        }
        val packed = ByteArrayOutputStream()
        DeflaterOutputStream(packed).bufferedWriter(Charsets.US_ASCII).use { text ->
            if (image != null) text.append("q $w 0 0 $h 0 0 cm/Im Do Q\n")
            // Page units grow downwards, PDF points upwards.
            val s = number(POINTS_PER_UNIT, 100_000)
            text.append("$s 0 0 -$s 0 $h cm 1 J 1 j\n")
            text.append("/M gs\n")
            for (stroke in strokes) if (stroke.highlighter) text.line(stroke)
            text.append("/N gs\n")
            for (stroke in strokes) if (!stroke.highlighter) text.line(stroke)
        }
        val content = stream("/Filter/FlateDecode", packed.toByteArray())
        val images = if (image != null) "/XObject<</Im $image 0 R>>" else ""
        offsets += 0L
        val ref = offsets.size
        obj(ref) {
            write(
                "<</Type/Page/Parent $PAGES 0 R/MediaBox[0 0 $w $h]/Contents $content 0 R" +
                    "/Resources<</ExtGState<</N $NORMAL 0 R/M $MULTIPLY 0 R>>$images>>>>",
            )
        }
        pageRefs += ref
    }

    /** Finishes the file and closes the stream. */
    override fun close() = out.use {
        obj(CATALOG) { write("<</Type/Catalog/Pages $PAGES 0 R>>") }
        obj(PAGES) { write("<</Type/Pages/Count ${pageRefs.size}/Kids[${pageRefs.joinToString(" ") { "$it 0 R" }}]>>") }
        val table = position
        write("xref\n0 ${offsets.size + 1}\n0000000000 65535 f \n")
        for (offset in offsets) write(offset.toString().padStart(10, '0') + " 00000 n \n")
        write("trailer\n<</Size ${offsets.size + 1}/Root $CATALOG 0 R>>\nstartxref\n$table\n%%EOF\n")
    }

    private fun Appendable.line(stroke: Stroke) {
        val c = stroke.color
        for (shift in listOf(16, 8, 0)) append(number((c shr shift and 0xFF) / 255f, 1000)).append(' ')
        append("RG ").append(number(stroke.width)).append(" w\n")
        val p = stroke.points
        append(number(p[0])).append(' ').append(number(p[1])).append(" m\n")
        // A dot is a line to itself: the round ends make it visible.
        for (i in (if (p.size == 2) 0 else 2) until p.size step 2) {
            append(number(p[i])).append(' ').append(number(p[i + 1])).append(" l\n")
        }
        append("S\n")
    }

    private fun stream(entries: String, data: ByteArray): Int {
        offsets += 0L
        val ref = offsets.size
        obj(ref) {
            write("<<$entries/Length ${data.size}>>stream\n")
            write(data)
            write("\nendstream")
        }
        return ref
    }

    private inline fun obj(ref: Int, body: () -> Unit) {
        offsets[ref - 1] = position
        write("$ref 0 obj\n")
        body()
        write("\nendobj\n")
    }

    private fun write(text: String) = write(text.toByteArray(Charsets.US_ASCII))

    private fun write(data: ByteArray) {
        out.write(data)
        position += data.size
    }

    /** PDF knows no exponents, and the decimal sign must not follow the language of the device. */
    private fun number(value: Float, precision: Int = 100): String {
        val scaled = (value.toDouble() * precision).roundToLong()
        val rest = (abs(scaled) % precision).toString().padStart(precision.toString().length - 1, '0').trimEnd('0')
        val whole = (if (scaled < 0) "-" else "") + abs(scaled) / precision
        return if (rest.isEmpty()) whole else "$whole.$rest"
    }

    private companion object {
        const val CATALOG = 1
        const val PAGES = 2
        const val NORMAL = 3
        const val MULTIPLY = 4
        const val RESERVED = 4

        /** The longer side of every page is that of A4. */
        const val POINTS_PER_UNIT = 842f / PAGE_LONG_SIDE
    }
}
