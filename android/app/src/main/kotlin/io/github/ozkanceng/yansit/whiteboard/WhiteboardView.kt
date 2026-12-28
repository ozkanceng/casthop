package io.github.ozkanceng.yansit.whiteboard

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BlendMode
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import android.os.Build
import android.view.MotionEvent
import android.view.View
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min

enum class Tool { PEN, HIGHLIGHTER, ERASER }

/** What the next touch draws. Widths are in page units. */
data class Brush(val tool: Tool, val color: Int, val width: Float)

/** The visible part of a PDF page in the pixels of the screen: sharp while zoomed in. [part] is in page units. */
class PageDetail(val page: Long, val bitmap: Bitmap, val part: RectF)

/**
 * The page and its lines. One finger or the pen draws, two fingers zoom and move the page.
 *
 * Finished lines are kept in two pictures, markers and pens: markers lie below the pens and darken what is under them,
 * so printed text stays readable. A frame only draws these pictures and the line in progress. When a line is added,
 * erased or undone, only its place in the pictures is drawn again.
 */
class WhiteboardView(context: Context) : View(context) {
    /** After every change of the lines. */
    var onChanged: (InkPage) -> Unit = {}

    /** The page came to rest: the visible part in page units and the pixels per page unit. */
    var onSettled: (page: Long, part: RectF, scale: Float, zoomed: Boolean) -> Unit = { _, _, _, _ -> }

    var onSize: (width: Int, height: Int) -> Unit = { _, _ -> }

    /** A real pen touched the page. */
    var onStylus: () -> Unit = {}

    var brush = Brush(Tool.PEN, Color.BLACK, 6f)

    /** Fingers only move the page: a resting hand leaves no marks. */
    var penOnly = false

    private var info: PageInfo? = null
    private var ink: InkPage? = null
    private var background: Bitmap? = null
    private var detail: PageDetail? = null

    private var scale = 1f
    private var left = 0f
    private var top = 0f

    private class Layer(val highlighter: Boolean) {
        var bitmap: Bitmap? = null
        var used = false
    }

    private val markers = Layer(highlighter = true)
    private val pens = Layer(highlighter = false)

    /** The lines in the layers, and the place of the page when they were drawn. */
    private var drawn: List<Stroke> = emptyList()
    private var drawnScale = 0f
    private var drawnLeft = 0f
    private var drawnTop = 0f

    private val renderer = InkRenderer()
    private val paper = Paint().apply { color = Color.WHITE }
    private val picture = Paint(Paint.FILTER_BITMAP_FLAG)
    private val multiply = Paint(Paint.FILTER_BITMAP_FLAG).apply { blendMode = BlendMode.MULTIPLY }
    private val eraserRing = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        color = Color.DKGRAY
        strokeWidth = resources.displayMetrics.density * 1.5f
    }
    private val matrix = Matrix()
    private val target = RectF()

    private enum class Mode { NONE, DRAW, ERASE, MOVE, IGNORE }

    private var mode = Mode.NONE
    private var pointer = MotionEvent.INVALID_POINTER_ID
    private var byStylus = false
    private var downTime = 0L
    private var live: StrokeBuilder? = null
    private var liveBrush = brush
    private var eraserX = 0f
    private var eraserY = 0f
    private var focusX = 0f
    private var focusY = 0f
    private var spread = 0f
    private var fingers = 0

    /** Shows a page. A null [ink] means its lines are still being read: nothing can be drawn yet. */
    fun show(info: PageInfo, ink: InkPage?, background: Bitmap?, detail: PageDetail?) {
        val newPage = this.info?.id != info.id
        val newInk = this.ink !== ink
        if (newPage || newInk) cancelTouch()
        this.info = info
        this.ink = ink
        this.background = background
        this.detail = detail?.takeIf { it.page == info.id }
        if (newPage) fit()
        // Two fingers may be moving the page: the lines are drawn again when they let go.
        if (newPage || newInk || mode != Mode.MOVE) syncInk(whole = newPage || newInk)
        invalidate()
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        cancelTouch()
        for (layer in listOf(markers, pens)) {
            layer.bitmap = null
            layer.used = false
        }
        onSize(w, h)
        fit()
        syncInk(whole = true)
        // The sides belong to the page here, not to the back gesture; the system allows this for 200 dp.
        systemGestureExclusionRects = listOf(Rect(0, 0, w, h))
    }

    // --- Place of the page ---

    private fun fitScale(page: PageInfo): Float = min(width / page.width, height / page.height).coerceAtLeast(0.01f)

    private fun fit() {
        val page = info ?: return
        if (width == 0 || height == 0) return
        scale = fitScale(page)
        place(0f, 0f)
        settled()
    }

    /** Keeps the page in view: centred where it is smaller than the screen, without a gap where it is larger. */
    private fun place(x: Float, y: Float) {
        val page = info ?: return
        val w = page.width * scale
        val h = page.height * scale
        left = if (w <= width) (width - w) / 2 else x.coerceIn(width - w, 0f)
        top = if (h <= height) (height - h) / 2 else y.coerceIn(height - h, 0f)
    }

    private fun settled() {
        val page = info ?: return
        val part = RectF(
            max(0f, -left / scale),
            max(0f, -top / scale),
            min(page.width, (width - left) / scale),
            min(page.height, (height - top) / scale),
        )
        onSettled(page.id, part, scale, scale > fitScale(page) * ZOOMED)
    }

    // --- Layers ---

    private fun syncInk(whole: Boolean) {
        if (width == 0 || height == 0) return
        val now = ink?.strokes.orEmpty()
        val moved = drawnScale != scale || drawnLeft != left || drawnTop != top
        val before = drawn
        drawn = now
        if (whole || moved) {
            drawnScale = scale
            drawnLeft = left
            drawnTop = top
            redraw(null)
            return
        }
        if (now === before) return
        if (now.size > before.size && before.indices.all { now[it] === before[it] }) {
            for (stroke in now.subList(before.size, now.size)) {
                onLayer(if (stroke.highlighter) markers else pens) {
                    renderer.draw(it, stroke.points, stroke.points.size, stroke.width, stroke.color)
                }
            }
            return
        }
        // Lines have no equals: this compares by identity.
        val kept = before.toHashSet().apply { retainAll(now.toHashSet()) }
        (before.asSequence() + now.asSequence())
            .filter { it !in kept }
            .map { it.bounds }
            .reduceOrNull(Box::union)
            ?.let(::redraw)
    }

    /** Draws a part of the layers again, or all of them. */
    private fun redraw(part: Box?) {
        val clip = if (part == null) {
            Rect(0, 0, width, height)
        } else {
            // Whole pixels, so that the smooth edges of lines that cross the border fit together.
            Rect(
                floor(part.left * scale + left).toInt() - 1,
                floor(part.top * scale + top).toInt() - 1,
                ceil(part.right * scale + left).toInt() + 1,
                ceil(part.bottom * scale + top).toInt() + 1,
            )
        }
        val area = Box(
            (clip.left - left) / scale,
            (clip.top - top) / scale,
            (clip.right - left) / scale,
            (clip.bottom - top) / scale,
        )
        for (layer in listOf(markers, pens)) {
            val any = drawn.any { it.highlighter == layer.highlighter }
            if (!any && !layer.used) continue
            onLayer(layer, clip) {
                it.drawColor(Color.TRANSPARENT, BlendMode.CLEAR)
                renderer.draw(it, drawn, layer.highlighter, area)
            }
            layer.used = any
        }
    }

    private inline fun onLayer(layer: Layer, clip: Rect? = null, body: (Canvas) -> Unit) {
        val bitmap = layer.bitmap ?: Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888).also { layer.bitmap = it }
        layer.used = true
        val canvas = Canvas(bitmap)
        if (clip != null) canvas.clipRect(clip)
        canvas.translate(left, top)
        canvas.scale(scale, scale)
        body(canvas)
    }

    // --- Drawing ---

    override fun onDraw(canvas: Canvas) {
        val page = info ?: return
        target.set(left, top, left + page.width * scale, top + page.height * scale)
        canvas.save()
        canvas.clipRect(target)
        canvas.drawRect(target, paper)
        background?.let { canvas.drawBitmap(it, null, target, picture) }
        detail?.let {
            target.set(
                left + it.part.left * scale,
                top + it.part.top * scale,
                left + it.part.right * scale,
                top + it.part.bottom * scale,
            )
            canvas.drawBitmap(it.bitmap, null, target, picture)
        }
        drawLayer(canvas, markers, multiply)
        if (liveBrush.tool == Tool.HIGHLIGHTER) drawLive(canvas)
        drawLayer(canvas, pens, picture)
        if (liveBrush.tool == Tool.PEN) drawLive(canvas)
        canvas.restore()
        if (mode == Mode.ERASE) {
            canvas.drawCircle(left + eraserX * scale, top + eraserY * scale, liveBrush.width * scale / 2, eraserRing)
        }
    }

    private fun drawLayer(canvas: Canvas, layer: Layer, paint: Paint) {
        val bitmap = layer.bitmap?.takeIf { layer.used } ?: return
        // While two fingers move the page, the old picture moves along; it is drawn sharp when they let go.
        val zoom = scale / drawnScale
        matrix.setScale(zoom, zoom)
        matrix.postTranslate(left - drawnLeft * zoom, top - drawnTop * zoom)
        canvas.drawBitmap(bitmap, matrix, paint)
    }

    private fun drawLive(canvas: Canvas) {
        val line = live ?: return
        canvas.save()
        canvas.translate(left, top)
        canvas.scale(scale, scale)
        val color = liveBrush.color
        // The marker must not cover the page while it is drawn either.
        if (liveBrush.tool == Tool.HIGHLIGHTER) canvas.saveLayer(null, multiply)
        renderer.draw(canvas, line.points, line.size, liveBrush.width, color, line.tailX, line.tailY)
        if (liveBrush.tool == Tool.HIGHLIGHTER) canvas.restore()
        canvas.restore()
    }

    // --- Touch ---

    override fun performClick(): Boolean = super.performClick()

    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (info == null) return false
        val index = event.actionIndex
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                parent?.requestDisallowInterceptTouchEvent(true)
                // Every touch point at once instead of once per frame: the line stays closer to the pen.
                requestUnbufferedDispatch(event)
                mode = Mode.NONE
                begin(event, index)
            }

            MotionEvent.ACTION_POINTER_DOWN -> pointerDown(event, index)

            MotionEvent.ACTION_MOVE -> move(event)

            MotionEvent.ACTION_POINTER_UP -> {
                if (event.getPointerId(index) == pointer) {
                    finish(event, index)
                    // The other fingers are a resting hand: they do not go on with the line.
                    mode = Mode.IGNORE
                } else if (mode == Mode.MOVE) {
                    startMove(event, without = index)
                }
            }

            MotionEvent.ACTION_UP -> {
                if (event.getPointerId(index) == pointer) finish(event, index)
                endGesture()
                performClick()
            }

            MotionEvent.ACTION_CANCEL -> {
                cancelTouch()
                endGesture()
            }
        }
        return true
    }

    private fun begin(event: MotionEvent, index: Int) {
        val type = event.getToolType(index)
        byStylus = type == MotionEvent.TOOL_TYPE_STYLUS || type == MotionEvent.TOOL_TYPE_ERASER
        if (byStylus) onStylus()
        val page = info ?: return
        val x = pageX(event.getX(index))
        val y = pageY(event.getY(index))
        val outside = x < 0 || y < 0 || x > page.width || y > page.height
        if ((penOnly && !byStylus && type != MotionEvent.TOOL_TYPE_MOUSE) || outside) {
            if (byStylus) mode = Mode.IGNORE else startMove(event)
            return
        }
        val page0 = ink ?: run {
            mode = Mode.IGNORE
            return
        }
        pointer = event.getPointerId(index)
        downTime = event.eventTime
        val erasing = type == MotionEvent.TOOL_TYPE_ERASER || event.buttonState and MotionEvent.BUTTON_STYLUS_PRIMARY != 0
        liveBrush = if (erasing && brush.tool != Tool.ERASER) Brush(Tool.ERASER, 0, STYLUS_ERASER_WIDTH) else brush
        if (liveBrush.tool == Tool.ERASER) {
            mode = Mode.ERASE
            eraserX = x
            eraserY = y
            if (page0.beginErase(x, y, liveBrush.width)) syncInk(whole = false)
        } else {
            mode = Mode.DRAW
            live = StrokeBuilder(x, y, liveBrush.width, liveBrush.color, liveBrush.tool == Tool.HIGHLIGHTER, scale)
        }
        invalidate()
    }

    private fun pointerDown(event: MotionEvent, index: Int) {
        val type = event.getToolType(index)
        val stylus = type == MotionEvent.TOOL_TYPE_STYLUS || type == MotionEvent.TOOL_TYPE_ERASER
        when {
            // The hand touched first and the pen followed: the pen counts.
            stylus && !byStylus -> {
                cancelTouch()
                begin(event, index)
            }
            byStylus -> Unit
            mode == Mode.MOVE -> startMove(event)
            // A second finger right after the first is a zoom, not a line. Later it is a resting hand.
            (mode == Mode.DRAW || mode == Mode.ERASE) && event.eventTime - downTime < ZOOM_WINDOW_MS -> {
                if (mode == Mode.ERASE) {
                    ink?.cancelErase()
                    syncInk(whole = false)
                }
                cancelTouch()
                startMove(event)
            }
        }
    }

    private fun move(event: MotionEvent) {
        when (mode) {
            Mode.DRAW, Mode.ERASE -> {
                val index = event.findPointerIndex(pointer)
                if (index < 0) return
                for (h in 0 until event.historySize) {
                    extend(event.getHistoricalX(index, h), event.getHistoricalY(index, h))
                }
                extend(event.getX(index), event.getY(index))
                if (mode == Mode.ERASE) syncInk(whole = false)
                invalidate()
            }

            Mode.MOVE -> {
                val oldX = focusX
                val oldY = focusY
                val oldSpread = spread
                measure(event)
                val page = info ?: return
                val fit = fitScale(page)
                // The point between the fingers stays between the fingers.
                val x = (oldX - left) / scale
                val y = (oldY - top) / scale
                if (fingers > 1 && oldSpread > 0) scale = (scale * spread / oldSpread).coerceIn(fit, fit * MAX_ZOOM)
                place(focusX - x * scale, focusY - y * scale)
                invalidate()
            }

            Mode.NONE, Mode.IGNORE -> Unit
        }
    }

    private fun extend(screenX: Float, screenY: Float) {
        val page = info ?: return
        val x = pageX(screenX).coerceIn(0f, page.width)
        val y = pageY(screenY).coerceIn(0f, page.height)
        if (mode == Mode.ERASE) {
            ink?.eraseTo(x, y, liveBrush.width)
            eraserX = x
            eraserY = y
        } else {
            live?.moveTo(x, y)
        }
    }

    private fun finish(event: MotionEvent, index: Int) {
        // The system recognised a palm.
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && event.flags and MotionEvent.FLAG_CANCELED != 0) {
            cancelTouch()
            return
        }
        val page = ink
        when (mode) {
            Mode.DRAW -> {
                extend(event.getX(index), event.getY(index))
                val line = live
                live = null
                if (page != null && line != null) {
                    page.add(line.finish())
                    syncInk(whole = false)
                    onChanged(page)
                }
            }
            Mode.ERASE -> page?.let(onChanged)
            else -> return
        }
        pointer = MotionEvent.INVALID_POINTER_ID
        mode = Mode.IGNORE
        invalidate()
    }

    /** Drops the line in progress. What an eraser already took stays gone; undo brings it back. */
    private fun cancelTouch() {
        if (mode == Mode.ERASE) ink?.let(onChanged)
        live = null
        pointer = MotionEvent.INVALID_POINTER_ID
        mode = Mode.IGNORE
        invalidate()
    }

    private fun startMove(event: MotionEvent, without: Int = -1) {
        mode = Mode.MOVE
        pointer = MotionEvent.INVALID_POINTER_ID
        measure(event, without)
    }

    private fun measure(event: MotionEvent, without: Int = -1) {
        var x = 0f
        var y = 0f
        var count = 0
        for (i in 0 until event.pointerCount) {
            if (i == without) continue
            x += event.getX(i)
            y += event.getY(i)
            count++
        }
        x /= count
        y /= count
        var distance = 0f
        for (i in 0 until event.pointerCount) if (i != without) distance += hypot(event.getX(i) - x, event.getY(i) - y)
        focusX = x
        focusY = y
        spread = distance / count
        fingers = count
    }

    private fun endGesture() {
        mode = Mode.NONE
        byStylus = false
        if (drawnScale != scale || drawnLeft != left || drawnTop != top) {
            syncInk(whole = false)
            settled()
        }
        invalidate()
    }

    private fun pageX(x: Float) = (x - left) / scale
    private fun pageY(y: Float) = (y - top) / scale

    private companion object {
        const val MAX_ZOOM = 6f
        const val ZOOMED = 1.05f
        const val ZOOM_WINDOW_MS = 250L

        /** For the button or the back end of a pen, whatever tool is chosen. */
        const val STYLUS_ERASER_WIDTH = 32f
    }
}
