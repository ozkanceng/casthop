package io.github.ozkanceng.yansit.whiteboard

import java.io.BufferedInputStream
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.EOFException
import java.io.File
import java.io.FileNotFoundException
import java.io.FileOutputStream
import java.io.IOException
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.util.UUID
import kotlin.math.roundToInt

/**
 * One page. A page of a PDF or a picture names its file in [source]; a blank one has none. Sizes are in page units.
 */
data class PageInfo(
    val id: Long,
    val width: Float = PAGE_LONG_SIDE,
    val height: Float = PAGE_LONG_SIDE * 9 / 16,
    val source: String? = null,
    val sourcePage: Int = 0,
) {
    val isPdf: Boolean get() = source?.endsWith(PDF_SUFFIX) == true

    companion object {
        const val PDF_SUFFIX = ".pdf"

        /** A page with the shape of a picture or PDF page of [width] by [height]. */
        fun shaped(id: Long, width: Int, height: Int, source: String, sourcePage: Int = 0): PageInfo {
            val scale = PAGE_LONG_SIDE / maxOf(width, height, 1)
            return PageInfo(id, maxOf(width * scale, 1f), maxOf(height * scale, 1f), source, sourcePage)
        }
    }
}

data class Whiteboard(
    val id: String,
    val title: String,
    val modifiedMs: Long,
    val pages: List<PageInfo>,
    val currentPage: Int = 0,
) {
    val nextPageId: Long get() = (pages.maxOfOrNull { it.id } ?: 0) + 1
}

/** The file is there but does not hold what it should. */
class DamagedFileException(message: String) : IOException(message)

/**
 * Whiteboards on this device, one folder each: `board.bin` lists the pages, `<page>.ink` holds the lines of a page, next
 * to the imported PDF and picture files. A file is replaced in one step, so a killed app leaves the old or the new one,
 * never half of it. Blocking; one thread at a time per whiteboard.
 */
class WhiteboardStore(private val root: File) {
    fun folder(id: String): File = File(root, id)
    fun thumbnail(id: String): File = File(folder(id), THUMBNAIL)

    /** Newest first. A folder that cannot be read is left alone and not listed. */
    fun list(): List<Whiteboard> = (root.listFiles().orEmpty())
        .mapNotNull { dir ->
            try {
                load(dir.name)
            } catch (_: IOException) {
                null
            }
        }
        .sortedByDescending { it.modifiedMs }

    fun newId(): String = UUID.randomUUID().toString()

    fun load(id: String): Whiteboard = read(File(folder(id), BOARD), BOARD_MAGIC) { input ->
        val title = input.readUTF()
        val modifiedMs = input.readLong()
        val current = input.readInt()
        val pages = List(input.readCount(MAX_PAGES)) {
            PageInfo(
                id = input.readLong(),
                width = input.readFloat(),
                height = input.readFloat(),
                source = input.readUTF().ifEmpty { null },
                sourcePage = input.readInt(),
            )
        }
        if (pages.isEmpty()) throw DamagedFileException("no pages")
        // The names come from this app, but a path must never lead out of the folder.
        if (pages.any { it.source != null && it.source != File(it.source).name }) throw DamagedFileException("bad name")
        Whiteboard(id, title, modifiedMs, pages, current.coerceIn(pages.indices))
    }

    fun save(board: Whiteboard) = write(File(folder(board.id), BOARD), BOARD_MAGIC) { out ->
        // writeUTF takes 64 KiB at most.
        out.writeUTF(board.title.take(MAX_TITLE))
        out.writeLong(board.modifiedMs)
        out.writeInt(board.currentPage)
        out.writeInt(board.pages.size)
        for (page in board.pages) {
            out.writeLong(page.id)
            out.writeFloat(page.width)
            out.writeFloat(page.height)
            out.writeUTF(page.source.orEmpty())
            out.writeInt(page.sourcePage)
        }
    }

    /** The lines of a page. A damaged file is set aside, so that drawing on does not overwrite it. */
    fun loadInk(id: String, page: Long): List<Stroke> {
        val file = inkFile(id, page)
        return try {
            read(file, INK_MAGIC) { input ->
                List(input.readCount(MAX_STROKES)) {
                    val highlighter = input.readBoolean()
                    val color = input.readInt()
                    val width = input.readFloat()
                    val count = input.readCount(MAX_POINTS)
                    if (count == 0) throw DamagedFileException("empty line")
                    Stroke(FloatArray(count * 2) { input.readShort() / UNIT_STEPS }, width, color, highlighter)
                }
            }
        } catch (_: FileNotFoundException) {
            emptyList()
        } catch (_: DamagedFileException) {
            Files.move(file.toPath(), File(file.path + DAMAGED_SUFFIX).toPath(), StandardCopyOption.REPLACE_EXISTING)
            emptyList()
        }
    }

    fun saveInk(id: String, page: Long, strokes: List<Stroke>) = write(inkFile(id, page), INK_MAGIC) { out ->
        out.writeInt(strokes.size)
        for (stroke in strokes) {
            out.writeBoolean(stroke.highlighter)
            out.writeInt(stroke.color)
            out.writeFloat(stroke.width)
            out.writeInt(stroke.points.size / 2)
            for (v in stroke.points) out.writeShort((v * UNIT_STEPS).roundToInt().coerceIn(0, Short.MAX_VALUE.toInt()))
        }
    }

    fun deleteInk(id: String, page: Long) {
        inkFile(id, page).delete()
    }

    /**
     * Removes what no page uses any more: deleted pages, and imports that were cut off. Only while nothing is being
     * imported into [board]. Damaged files stay.
     */
    fun removeUnused(board: Whiteboard) {
        val used = board.pages.flatMapTo(HashSet()) { listOfNotNull("${it.id}$INK_SUFFIX", it.source) }
        for (file in folder(board.id).listFiles().orEmpty()) {
            val name = file.name
            if (name in used || name == BOARD || name == THUMBNAIL || name.endsWith(DAMAGED_SUFFIX)) continue
            file.delete()
        }
    }

    /** Folders of a first import that never finished. [nowMs] keeps one that is running. */
    fun removeUnfinished(nowMs: Long) {
        for (dir in root.listFiles().orEmpty()) {
            if (!File(dir, BOARD).exists() && nowMs - dir.lastModified() > UNFINISHED_MS) dir.deleteRecursively()
        }
    }

    fun delete(id: String) {
        // Without its list the whiteboard is gone, even if the app is killed before the rest is.
        File(folder(id), BOARD).delete()
        if (!folder(id).deleteRecursively()) throw IOException("cannot delete")
    }

    private fun inkFile(id: String, page: Long) = File(folder(id), "$page$INK_SUFFIX")

    private fun DataInputStream.readCount(max: Int): Int =
        readInt().also { if (it !in 0..max) throw DamagedFileException("count $it") }

    private fun <T> read(file: File, magic: Int, body: (DataInputStream) -> T): T =
        DataInputStream(BufferedInputStream(file.inputStream())).use { input ->
            try {
                if (input.readInt() != magic) throw DamagedFileException("not ours")
                body(input)
            } catch (_: EOFException) {
                throw DamagedFileException("cut off")
            }
        }

    private fun write(file: File, magic: Int, body: (DataOutputStream) -> Unit) {
        val bytes = ByteArrayOutputStream()
        DataOutputStream(bytes).use {
            it.writeInt(magic)
            body(it)
        }
        writeFile(file) { bytes.writeTo(it) }
    }

    companion object {
        private const val BOARD = "board.bin"
        private const val THUMBNAIL = "thumb.jpg"
        private const val INK_SUFFIX = ".ink"
        private const val DAMAGED_SUFFIX = ".damaged"
        private const val TEMP_SUFFIX = ".tmp"

        // The last byte is the version.
        private const val BOARD_MAGIC = 0x43485701
        private const val INK_MAGIC = 0x43484901

        /** Points are kept in 1/20 page unit: a page of 1600 fits into 16 bits. */
        private const val UNIT_STEPS = 20f
        private const val MAX_TITLE = 200
        private const val MAX_PAGES = 100_000
        private const val MAX_STROKES = 10_000_000
        private const val MAX_POINTS = 10_000_000
        private const val UNFINISHED_MS = 60 * 60 * 1000L

        /** Writes next to [file] first and then takes its place. */
        fun writeFile(file: File, body: (FileOutputStream) -> Unit) {
            val dir = checkNotNull(file.parentFile)
            if (!dir.isDirectory && !dir.mkdirs()) throw IOException("cannot create the folder")
            val temp = File(dir, file.name + TEMP_SUFFIX)
            try {
                FileOutputStream(temp).use {
                    body(it)
                    it.fd.sync()
                }
                Files.move(temp.toPath(), file.toPath(), StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE)
            } finally {
                temp.delete()
            }
        }
    }
}
