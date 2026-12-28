package io.github.ozkanceng.yansit.whiteboard

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertSame
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import kotlin.math.hypot

class InkTest {
    private fun line(fromX: Float, y: Float, toX: Float, width: Float = 4f, scale: Float = 1f): Stroke {
        val b = StrokeBuilder(fromX, y, width, RED, false, scale)
        b.moveTo(toX, y)
        return b.finish()
    }

    private val Stroke.xs get() = points.filterIndexed { i, _ -> i % 2 == 0 }

    @Test
    fun aLineStartsAndEndsWhereThePenDid() {
        val b = StrokeBuilder(10f, 20f, 4f, RED, false, 1f)
        b.moveTo(50f, 40f)
        b.moveTo(90f, 20f)
        val s = b.finish()
        assertEquals(listOf(10f, 20f), s.points.take(2))
        assertEquals(listOf(90f, 20f), s.points.takeLast(2))
        for (i in 2 until s.points.size step 2) {
            // Points are up to twice as far apart where the pen was fast; the thinnest eraser is 32 wide.
            assertTrue(hypot(s.points[i] - s.points[i - 2], s.points[i + 1] - s.points[i - 1]) < 8f)
        }
    }

    @Test
    fun aTapIsADotAndTrembleIsIgnored() {
        val b = StrokeBuilder(10f, 20f, 4f, RED, false, 1f)
        b.moveTo(10.5f, 20.5f)
        assertEquals(listOf(10f, 20f), b.finish().points.toList())
    }

    @Test
    fun aZoomedPageGetsFinerPoints() {
        assertTrue(line(0f, 0f, 100f, scale = 6f).points.size > 3 * line(0f, 0f, 100f).points.size)
    }

    @Test
    fun boundsCoverTheThickness() {
        assertEquals(Box(8f, 18f, 102f, 22f), Stroke(floatArrayOf(100f, 20f, 10f, 20f), 4f, RED, false).bounds)
    }

    @Test
    fun theEraserCutsALineInTwo() {
        val page = InkPage(listOf(line(0f, 0f, 100f), line(0f, 200f, 100f)))
        assertTrue(page.beginErase(50f, 0f, 20f))
        assertEquals(3, page.strokes.size)
        val (a, b, untouched) = page.strokes
        assertTrue(a.xs.max() in 34f..38f)
        assertTrue(b.xs.min() in 62f..66f)
        assertEquals(200f, untouched.points[1])
    }

    @Test
    fun aFastWipeLeavesNoGapsAndIsOneUndoStep() {
        val before = listOf(line(0f, 0f, 100f), line(0f, 100f, 100f))
        val page = InkPage(before)
        assertFalse(page.beginErase(50f, -50f, 20f))
        assertFalse(page.canUndo)
        assertTrue(page.eraseTo(50f, 50f, 20f))
        assertTrue(page.eraseTo(50f, 150f, 20f))
        assertEquals(4, page.strokes.size)
        page.undo()
        assertSame(before, page.strokes)
        assertFalse(page.canUndo)
    }

    @Test
    fun aCancelledWipeTakesNothing() {
        val before = listOf(line(0f, 0f, 100f))
        val page = InkPage(before)
        page.beginErase(50f, 0f, 20f)
        page.cancelErase()
        page.cancelErase()
        assertSame(before, page.strokes)
        assertFalse(page.canUndo)
    }

    @Test
    fun undoAndRedoWalkThroughTheSteps() {
        val page = InkPage()
        page.undo()
        page.redo()
        page.add(line(0f, 0f, 10f))
        page.add(line(0f, 5f, 10f))
        page.clear()
        assertEquals(0, page.strokes.size)
        page.undo()
        page.undo()
        assertEquals(1, page.strokes.size)
        page.redo()
        assertEquals(2, page.strokes.size)
        page.add(line(0f, 9f, 10f))
        assertFalse(page.canRedo)
        assertEquals(3, page.strokes.size)
    }

    @Test
    fun undoIsLimited() {
        val page = InkPage()
        repeat(InkPage.MAX_UNDO + 20) { page.add(line(0f, 0f, 10f)) }
        while (page.canUndo) page.undo()
        assertEquals(20, page.strokes.size)
    }

    private companion object {
        const val RED = 0xFFE02424.toInt()
    }
}
