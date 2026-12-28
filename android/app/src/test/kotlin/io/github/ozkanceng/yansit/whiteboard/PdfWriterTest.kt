package io.github.ozkanceng.yansit.whiteboard

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.awt.Color
import java.awt.image.BufferedImage
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.Locale
import java.util.zip.InflaterInputStream
import javax.imageio.ImageIO

class PdfWriterTest {
    private val pen = Stroke(floatArrayOf(100f, 100f, 1500f, 800f), 12.6f, 0xFFE02424.toInt(), false)
    private val marker = Stroke(floatArrayOf(100f, 450f, 1500f, 450f), 50f, 0xFFFFE100.toInt(), true)
    private val dot = Stroke(floatArrayOf(800f, 200f), 40f, 0xFF111111.toInt(), false)

    private fun document(): ByteArray {
        val picture = BufferedImage(400, 566, BufferedImage.TYPE_INT_RGB)
        picture.createGraphics().apply {
            color = Color(0x99CCFF)
            fillRect(0, 0, 400, 566)
        }
        val jpeg = ByteArrayOutputStream().also { ImageIO.write(picture, "jpg", it) }.toByteArray()
        val out = ByteArrayOutputStream()
        PdfWriter(out).use {
            it.page(PageInfo(1), null, listOf(pen, marker, dot))
            it.page(PageInfo.shaped(2, 400, 566, "x.pdf"), PageJpeg(jpeg, 400, 566), listOf(marker))
            it.page(PageInfo(3), null, emptyList())
        }
        return out.toByteArray()
    }

    @Test
    fun everyObjectIsWhereTheTableSaysItIs() {
        val text = String(document(), Charsets.ISO_8859_1)
        val table = Regex("startxref\n(\\d+)\n%%EOF\n$").find(text)!!.groupValues[1].toInt()
        assertTrue(text.startsWith("xref\n", table))
        val entries = Regex("(\\d{10}) 00000 n ").findAll(text, table).map { it.groupValues[1].toInt() }.toList()
        entries.forEachIndexed { i, offset -> assertTrue(text.startsWith("${i + 1} 0 obj\n", offset), "object ${i + 1}") }
        assertTrue(text.contains("/Count 3/"))
        // Set to look at the result: PDF_OUT=/tmp/x.pdf
        System.getenv("PDF_OUT")?.let { File(it).writeBytes(document()) }
    }

    @Test
    fun numbersDoNotFollowTheLanguageAndMarkersLieBelow() {
        val before = Locale.getDefault()
        try {
            Locale.setDefault(Locale.forLanguageTag("tr-TR"))
            val bytes = document()
            val text = String(bytes, Charsets.ISO_8859_1)
            val start = text.indexOf("stream\n", text.indexOf("/FlateDecode")) + "stream\n".length
            val content = InflaterInputStream(bytes.inputStream(start, bytes.size - start)).bufferedReader().readText()
            assertEquals(
                """
                0.52625 0 0 -0.52625 0 473.63 cm 1 J 1 j
                /M gs
                1 0.882 0 RG 50 w
                100 450 m
                1500 450 l
                S
                /N gs
                0.878 0.141 0.141 RG 12.6 w
                100 100 m
                1500 800 l
                S
                0.067 0.067 0.067 RG 40 w
                800 200 m
                800 200 l
                S

                """.trimIndent(),
                content,
            )
        } finally {
            Locale.setDefault(before)
        }
    }
}
