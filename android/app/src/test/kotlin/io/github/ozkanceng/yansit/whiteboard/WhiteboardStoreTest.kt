package io.github.ozkanceng.yansit.whiteboard

import org.junit.jupiter.api.Assertions.assertArrayEquals
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.File
import java.io.IOException

class WhiteboardStoreTest {
    @TempDir
    lateinit var root: File
    private val store by lazy { WhiteboardStore(File(root, "whiteboards")) }

    private fun board(id: String, modifiedMs: Long, vararg pages: PageInfo) =
        Whiteboard(id, "9-B Şekiller", modifiedMs, pages.toList())

    private val stroke = Stroke(floatArrayOf(0f, 0.05f, 1600f, 899.95f), 6.75f, 0xFFE02424.toInt(), true)

    @Test
    fun boardsComeBackNewestFirst() {
        assertEquals(emptyList<Whiteboard>(), store.list())
        val old = board("a", 1, PageInfo(1))
        val new = board("b", 2, PageInfo(1), PageInfo.shaped(2, 595, 842, "x.pdf", 7)).copy(currentPage = 1)
        store.save(old)
        store.save(new)
        assertEquals(listOf(new, old), store.list())
        assertEquals(3, new.nextPageId)
    }

    @Test
    fun aPortraitPageKeepsItsShape() {
        val page = PageInfo.shaped(1, 595, 842, "x.pdf")
        assertEquals(1600f, page.height)
        assertEquals(595f / 842, page.width / page.height, 0.0001f)
        assertTrue(page.isPdf)
        assertFalse(PageInfo.shaped(1, 40, 30, "x.jpg").isPdf)
    }

    @Test
    fun linesComeBackTheSame() {
        store.save(board("a", 1, PageInfo(1)))
        assertEquals(0, store.loadInk("a", 1).size)
        store.saveInk("a", 1, listOf(stroke))
        val back = store.loadInk("a", 1).single()
        assertArrayEquals(stroke.points, back.points, 0.001f)
        assertEquals(stroke.width, back.width)
        assertEquals(stroke.color, back.color)
        assertTrue(back.highlighter)
    }

    @Test
    fun aFailedWriteKeepsTheOldFile() {
        store.saveInk("a", 1, listOf(stroke))
        val file = File(store.folder("a"), "1.ink")
        assertThrows(IOException::class.java) {
            WhiteboardStore.writeFile(file) {
                it.write(1)
                throw IOException("disk full")
            }
        }
        assertEquals(1, store.loadInk("a", 1).size)
        assertEquals(listOf("1.ink"), store.folder("a").list()?.toList())
    }

    @Test
    fun aDamagedPageIsSetAsideNotOverwritten() {
        store.saveInk("a", 1, listOf(stroke, stroke))
        val file = File(store.folder("a"), "1.ink")
        val cut = file.readBytes().dropLast(3).toByteArray()
        file.writeBytes(cut)
        assertEquals(0, store.loadInk("a", 1).size)
        store.saveInk("a", 1, listOf(stroke))
        store.save(board("a", 1, PageInfo(1)))
        store.removeUnused(store.load("a"))
        assertArrayEquals(cut, File(store.folder("a"), "1.ink.damaged").readBytes())
    }

    @Test
    fun aDamagedBoardIsNotListedAndNotDeleted() {
        store.save(board("a", 1, PageInfo(1)))
        val file = File(store.folder("a"), "board.bin")
        file.writeBytes(byteArrayOf(1, 2, 3, 4, 5))
        assertEquals(0, store.list().size)
        store.removeUnfinished(Long.MAX_VALUE)
        assertTrue(file.exists())
    }

    @Test
    fun aSourceCannotPointOutOfTheFolder() {
        store.save(board("a", 1, PageInfo(1, source = "../b/x.pdf")))
        assertThrows(DamagedFileException::class.java) { store.load("a") }
    }

    @Test
    fun onlyUnusedFilesAreRemoved() {
        val board = board("a", 1, PageInfo(1), PageInfo(2, source = "used.pdf"))
        store.save(board)
        for (page in 1L..3L) store.saveInk("a", page, listOf(stroke))
        for (name in listOf("used.pdf", "gone.pdf", "thumb.jpg", "x.pdf.tmp")) File(store.folder("a"), name).writeText("x")
        store.removeUnused(board)
        assertEquals(
            setOf("board.bin", "1.ink", "2.ink", "used.pdf", "thumb.jpg"),
            store.folder("a").list()?.toSet(),
        )
    }

    @Test
    fun anUnfinishedImportIsRemovedLater() {
        val dir = store.folder("half").apply { mkdirs() }
        File(dir, "x.pdf").writeText("x")
        store.removeUnfinished(dir.lastModified() + 1000)
        assertTrue(dir.exists())
        store.removeUnfinished(dir.lastModified() + 2 * 60 * 60 * 1000)
        assertFalse(dir.exists())
    }

    @Test
    fun deleteRemovesTheFolder() {
        store.save(board("a", 1, PageInfo(1)))
        store.delete("a")
        assertFalse(store.folder("a").exists())
    }
}
