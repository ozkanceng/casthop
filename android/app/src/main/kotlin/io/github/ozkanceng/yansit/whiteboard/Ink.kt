package io.github.ozkanceng.yansit.whiteboard

import kotlin.math.ceil
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min

/** A rectangle in page units. */
data class Box(val left: Float, val top: Float, val right: Float, val bottom: Float) {
    fun intersects(o: Box): Boolean = left <= o.right && o.left <= right && top <= o.bottom && o.top <= bottom
    fun union(o: Box): Box = Box(min(left, o.left), min(top, o.top), max(right, o.right), max(bottom, o.bottom))
}

/**
 * One finished line. [points] holds x and y in turn, in page units (the longer side of a page is [PAGE_LONG_SIDE]), so a
 * line keeps its place and thickness on every screen, on the board and in the PDF. Never changes: undo keeps old lists.
 */
class Stroke(val points: FloatArray, val width: Float, val color: Int, val highlighter: Boolean) {
    init {
        require(points.isNotEmpty() && points.size % 2 == 0) { "a line needs whole points" }
    }

    /** What the line covers, its thickness included. */
    val bounds: Box by lazy(LazyThreadSafetyMode.PUBLICATION) {
        var left = points[0]
        var top = points[1]
        var right = left
        var bottom = top
        for (i in points.indices step 2) {
            left = min(left, points[i])
            right = max(right, points[i])
            top = min(top, points[i + 1])
            bottom = max(bottom, points[i + 1])
        }
        val r = width / 2
        Box(left - r, top - r, right + r, bottom + r)
    }
}

/**
 * A line while it is drawn. The curve runs through the middles of the touched points, which are its control points: no
 * corners, and the straight [tailX], [tailY] end keeps the line under the pen. [scale] is in pixels per page unit: a page
 * that is zoomed in gets finer points.
 */
class StrokeBuilder(
    x: Float,
    y: Float,
    private val width: Float,
    private val color: Int,
    private val highlighter: Boolean,
    scale: Float,
) {
    private val minStep = MIN_STEP_PX / scale
    private val curveStep = min(CURVE_STEP_PX / scale, MAX_CURVE_STEP)
    private var data = FloatArray(128)

    var size = 0
        private set
    var tailX = x
        private set
    var tailY = y
        private set

    init {
        append(x, y)
    }

    /** Smoothed points, x and y in turn; only the first [size] values count. */
    val points: FloatArray get() = data

    fun moveTo(x: Float, y: Float) {
        if (hypot(x - tailX, y - tailY) < minStep) return
        curve(tailX, tailY, (tailX + x) / 2, (tailY + y) / 2)
        tailX = x
        tailY = y
    }

    /** The finished line. The builder is not used afterwards. */
    fun finish(): Stroke {
        val x = data[size - 2]
        val y = data[size - 1]
        if (x != tailX || y != tailY) curve((x + tailX) / 2, (y + tailY) / 2, tailX, tailY)
        return Stroke(data.copyOf(size), width, color, highlighter)
    }

    private fun curve(cx: Float, cy: Float, x: Float, y: Float) {
        val fromX = data[size - 2]
        val fromY = data[size - 1]
        val length = hypot(cx - fromX, cy - fromY) + hypot(x - cx, y - cy)
        val steps = ceil(length / curveStep).toInt().coerceIn(1, MAX_CURVE_STEPS)
        for (i in 1..steps) {
            val t = i / steps.toFloat()
            val u = 1 - t
            append(u * u * fromX + 2 * u * t * cx + t * t * x, u * u * fromY + 2 * u * t * cy + t * t * y)
        }
    }

    private fun append(x: Float, y: Float) {
        if (size == data.size) data = data.copyOf(size * 2)
        data[size++] = x
        data[size++] = y
    }

    private companion object {
        /** Closer points are finger tremble. */
        const val MIN_STEP_PX = 1.5f
        const val CURVE_STEP_PX = 4f

        /** The eraser cuts between points, so they may not be far apart either. */
        const val MAX_CURVE_STEP = 3.6f
        const val MAX_CURVE_STEPS = 1000
    }
}

/** The lines of one page with undo and redo. Used on the main thread only. */
class InkPage(strokes: List<Stroke> = emptyList()) {
    /** In drawing order. A change makes a new list, so an old one may be saved on another thread. */
    var strokes: List<Stroke> = strokes
        private set

    private val undone = ArrayDeque<List<Stroke>>()
    private val done = ArrayDeque<List<Stroke>>()
    private var eraserX = 0f
    private var eraserY = 0f
    private var eraserChanged = false

    val canUndo: Boolean get() = done.isNotEmpty()
    val canRedo: Boolean get() = undone.isNotEmpty()

    fun add(stroke: Stroke) {
        remember()
        strokes = strokes + stroke
    }

    fun beginErase(x: Float, y: Float, width: Float): Boolean {
        eraserX = x
        eraserY = y
        eraserChanged = false
        return eraseTo(x, y, width)
    }

    /** Cuts what the eraser touches on its way to ([x], [y]). One wipe is one undo step. True if anything went. */
    fun eraseTo(x: Float, y: Float, width: Float): Boolean {
        val fromX = eraserX
        val fromY = eraserY
        eraserX = x
        eraserY = y
        val r = width / 2
        val path = Box(min(fromX, x) - r, min(fromY, y) - r, max(fromX, x) + r, max(fromY, y) + r)
        val left = ArrayList<Stroke>(strokes.size)
        var changed = false
        for (stroke in strokes) {
            val pieces = if (stroke.bounds.intersects(path)) cut(stroke, fromX, fromY, x, y, r) else null
            if (pieces == null) {
                left += stroke
            } else {
                changed = true
                left += pieces
            }
        }
        if (!changed) return false
        if (!eraserChanged) {
            eraserChanged = true
            remember()
        }
        strokes = left
        return true
    }

    /** The wipe was the start of something else: puts back what it took. */
    fun cancelErase() {
        if (!eraserChanged) return
        eraserChanged = false
        strokes = done.removeLast()
    }

    fun clear() {
        if (strokes.isEmpty()) return
        eraserChanged = false
        remember()
        strokes = emptyList()
    }

    fun undo() {
        eraserChanged = false // a wipe that goes on is a new step
        undone.addLast(strokes)
        strokes = done.removeLastOrNull() ?: run {
            undone.removeLast()
            return
        }
    }

    fun redo() {
        eraserChanged = false
        done.addLast(strokes)
        strokes = undone.removeLastOrNull() ?: run {
            done.removeLast()
            return
        }
    }

    private fun remember() {
        if (done.size == MAX_UNDO) done.removeFirst()
        done.addLast(strokes)
        undone.clear()
    }

    /** What is left of [stroke], or null if the eraser does not touch it. */
    private fun cut(stroke: Stroke, ax: Float, ay: Float, bx: Float, by: Float, r: Float): List<Stroke>? {
        val p = stroke.points
        val reach = r + stroke.width / 2
        val limit = reach * reach
        val pieces = ArrayList<Stroke>()
        var start = 0
        var touched = false
        for (i in p.indices step 2) {
            if (distanceSquared(p[i], p[i + 1], ax, ay, bx, by) >= limit) continue
            touched = true
            if (i > start) pieces += stroke.part(start, i)
            start = i + 2
        }
        if (!touched) return null
        if (start < p.size) pieces += stroke.part(start, p.size)
        return pieces
    }

    private fun Stroke.part(from: Int, to: Int) = Stroke(points.copyOfRange(from, to), width, color, highlighter)

    private fun distanceSquared(px: Float, py: Float, ax: Float, ay: Float, bx: Float, by: Float): Float {
        val dx = bx - ax
        val dy = by - ay
        val length = dx * dx + dy * dy
        val t = if (length == 0f) 0f else (((px - ax) * dx + (py - ay) * dy) / length).coerceIn(0f, 1f)
        val x = px - (ax + t * dx)
        val y = py - (ay + t * dy)
        return x * x + y * y
    }

    companion object {
        const val MAX_UNDO = 100
    }
}

/** Length of the longer side of every page. */
const val PAGE_LONG_SIDE = 1600f
