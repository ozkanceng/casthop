package io.github.ozkanceng.yansit.whiteboard

import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path

/** Draws lines in page units: the canvas brings the scale. Not thread-safe. */
class InkRenderer {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }
    private val path = Path()

    /** Only the markers or only the pens, and only what touches [part]. */
    fun draw(canvas: Canvas, strokes: List<Stroke>, highlighter: Boolean, part: Box? = null) {
        for (stroke in strokes) {
            if (stroke.highlighter != highlighter || (part != null && !stroke.bounds.intersects(part))) continue
            draw(canvas, stroke.points, stroke.points.size, stroke.width, stroke.color)
        }
    }

    fun draw(canvas: Canvas, points: FloatArray, size: Int, width: Float, color: Int, tailX: Float = Float.NaN, tailY: Float = 0f) {
        paint.color = color
        paint.strokeWidth = width
        path.rewind()
        path.moveTo(points[0], points[1])
        // A dot is a line to itself: the round ends make it visible.
        for (i in (if (size == 2) 0 else 2) until size step 2) path.lineTo(points[i], points[i + 1])
        if (!tailX.isNaN()) path.lineTo(tailX, tailY)
        canvas.drawPath(path, paint)
    }
}
