package io.github.ozkanceng.yansit.whiteboard

import android.content.ContentResolver
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ImageDecoder
import android.graphics.Matrix
import android.graphics.RectF
import android.graphics.pdf.PdfRenderer
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.provider.OpenableColumns
import java.io.ByteArrayOutputStream
import java.io.Closeable
import java.io.File
import java.io.IOException
import kotlin.math.max
import kotlin.math.roundToInt

/** The PDF asks for a password. */
class LockedPdfException : IOException("password")

/** Pictures of the PDF and photo pages of one whiteboard. One thread at a time. */
class PageImages(private val folder: File) : Closeable {
    private val renderers = HashMap<String, PdfRenderer>()

    /** The whole page, about [longSide] pixels long. */
    fun page(page: PageInfo, longSide: Int): Bitmap {
        val source = checkNotNull(page.source)
        if (!page.isPdf) {
            return BitmapFactory.decodeFile(File(folder, source).path) ?: throw IOException("unreadable picture")
        }
        val scale = longSide / PAGE_LONG_SIDE
        return pdf(page, RectF(0f, 0f, page.width, page.height), scale)
    }

    /** A part of a PDF page, [scale] pixels per page unit. */
    fun detail(page: PageInfo, part: RectF, scale: Float): Bitmap = pdf(page, part, scale)

    private fun pdf(page: PageInfo, part: RectF, scale: Float): Bitmap {
        val source = checkNotNull(page.source)
        val renderer = renderers.getOrPut(source) { open(File(folder, source)) }
        val width = max(1, (part.width() * scale).roundToInt())
        val height = max(1, (part.height() * scale).roundToInt())
        val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        bitmap.eraseColor(Color.WHITE)
        renderer.openPage(page.sourcePage).use {
            val matrix = Matrix()
            matrix.setScale(page.width / it.width * scale, page.height / it.height * scale)
            matrix.postTranslate(-part.left * scale, -part.top * scale)
            it.render(bitmap, null, matrix, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
        }
        return bitmap
    }

    override fun close() {
        renderers.values.forEach(PdfRenderer::close)
        renderers.clear()
    }

    companion object {
        /** A photo of a sheet stays readable; three of them fit into memory. */
        private const val PHOTO_LONG_SIDE = 2560
        private const val PHOTO_QUALITY = 92

        private fun open(file: File): PdfRenderer {
            val fd = ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY)
            try {
                return PdfRenderer(fd)
            } catch (_: SecurityException) {
                fd.close()
                throw LockedPdfException()
            } catch (e: IOException) {
                fd.close()
                throw e
            }
        }

        /** Copies a PDF into [folder] and lists its pages. The original may be gone tomorrow. */
        fun importPdf(resolver: ContentResolver, uri: Uri, folder: File, name: String, firstId: Long): List<PageInfo> {
            val file = File(folder, name + PageInfo.PDF_SUFFIX)
            try {
                val input = resolver.openInputStream(uri) ?: throw IOException("cannot open")
                input.use { from -> WhiteboardStore.writeFile(file) { from.copyTo(it) } }
                return open(file).use { renderer ->
                    List(renderer.pageCount) { i ->
                        renderer.openPage(i).use { PageInfo.shaped(firstId + i, it.width, it.height, file.name, i) }
                    }.ifEmpty { throw IOException("no pages") }
                }
            } catch (e: IOException) {
                file.delete()
                throw e
            }
        }

        /** Saves a picture upright and not larger than needed, on white where it is transparent. */
        fun importPhoto(resolver: ContentResolver, uri: Uri, folder: File, name: String, id: Long): PageInfo {
            val decoded = ImageDecoder.decodeBitmap(ImageDecoder.createSource(resolver, uri)) { decoder, info, _ ->
                decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
                val scale = PHOTO_LONG_SIDE / max(info.size.width, info.size.height).toFloat()
                if (scale < 1) {
                    decoder.setTargetSize(
                        max(1, (info.size.width * scale).roundToInt()),
                        max(1, (info.size.height * scale).roundToInt()),
                    )
                }
            }
            val file = File(folder, "$name.jpg")
            WhiteboardStore.writeFile(file) { onWhite(decoded).compress(Bitmap.CompressFormat.JPEG, PHOTO_QUALITY, it) }
            return PageInfo.shaped(id, decoded.width, decoded.height, file.name)
        }

        private fun onWhite(bitmap: Bitmap): Bitmap {
            if (!bitmap.hasAlpha()) return bitmap
            return Bitmap.createBitmap(bitmap.width, bitmap.height, Bitmap.Config.ARGB_8888).also {
                val canvas = Canvas(it)
                canvas.drawColor(Color.WHITE)
                canvas.drawBitmap(bitmap, 0f, 0f, null)
            }
        }

        fun jpeg(bitmap: Bitmap, quality: Int): PageJpeg {
            val out = ByteArrayOutputStream()
            bitmap.compress(Bitmap.CompressFormat.JPEG, quality, out)
            return PageJpeg(out.toByteArray(), bitmap.width, bitmap.height)
        }

        /** The name of the picked file without its ending, for the list. */
        fun displayName(resolver: ContentResolver, uri: Uri): String? =
            resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
                if (cursor.moveToFirst()) cursor.getString(0)?.substringBeforeLast('.')?.trim()?.ifEmpty { null } else null
            }
    }
}
