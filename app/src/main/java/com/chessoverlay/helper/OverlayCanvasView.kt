package com.chessoverlay.helper

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PointF
import android.graphics.RectF
import android.view.MotionEvent
import android.view.View
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin

class OverlayCanvasView(context: Context) : View(context) {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private var dragged = 0

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val board = screenBounds()
        val cell = minOf(board.width(), board.height()) / 8
        if (Session.calibrating) {
            paint.color = 0x3835d7ba
            canvas.drawRect(board, paint)
            paint.color = Color.WHITE
            paint.strokeWidth = resources.displayMetrics.density
            for (i in 0..8) {
                val x = board.left + board.width() * i / 8
                val y = board.top + board.height() * i / 8
                canvas.drawLine(x, board.top, x, board.bottom, paint)
                canvas.drawLine(board.left, y, board.right, y, paint)
            }
            paint.color = 0xff3de3bb.toInt()
            val radius = 17 * resources.displayMetrics.density
            canvas.drawCircle(board.left, board.top, radius, paint)
            canvas.drawCircle(board.right, board.bottom, radius, paint)
        } else if (Session.mode != Session.PAUSE) {
            val position = Session.position ?: return
            val analysis = Session.analysis ?: return
            analysis.alternative?.let {
                arrow(canvas, it.move, position.whiteBelow, board, cell * .08f, 0x9937aeff.toInt(), false)
            }
            arrow(canvas, analysis.best.move, position.whiteBelow, board, cell * .12f, 0xdf36e0a8.toInt(), true)
        }
    }

    private fun screenBounds(): RectF {
        val r = Session.bounds
        return RectF(r.left * width, r.top * height, r.right * width, r.bottom * height)
    }

    private fun arrow(canvas: Canvas, move: String, white: Boolean, board: RectF, stroke: Float, color: Int, primary: Boolean) {
        val start = Session.square(move, white, width, height)
        val end = Session.square(move.substring(2), white, width, height)
        if (primary) {
            paint.color = 0x3036e0a8
            for (point in listOf(start, end)) {
                val halfWidth = board.width() / 16
                val halfHeight = board.height() / 16
                canvas.drawRect(point.x - halfWidth, point.y - halfHeight, point.x + halfWidth, point.y + halfHeight, paint)
            }
        }
        val gap = hypot(end.x - start.x, end.y - start.y)
        if (gap < 1) return
        val normal = PointF(-(end.y - start.y) / gap, (end.x - start.x) / gap)
        val middle = PointF((start.x + end.x) / 2 + normal.x * stroke * 2, (start.y + end.y) / 2 + normal.y * stroke * 2)
        val angle = atan2(end.y - middle.y, end.x - middle.x)
        val shaft = Path().apply {
            moveTo(start.x, start.y)
            quadTo(middle.x, middle.y, end.x - cos(angle) * stroke, end.y - sin(angle) * stroke)
        }
        paint.color = color
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = stroke
        paint.strokeCap = Paint.Cap.ROUND
        canvas.drawPath(shaft, paint)
        paint.style = Paint.Style.FILL
        val head = Path().apply {
            moveTo(end.x, end.y)
            lineTo(end.x - cos(angle - .54f) * stroke * 3, end.y - sin(angle - .54f) * stroke * 3)
            lineTo(end.x - cos(angle + .54f) * stroke * 3, end.y - sin(angle + .54f) * stroke * 3)
            close()
        }
        canvas.drawPath(head, paint)
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (!Session.calibrating) return false
        val r = screenBounds()
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                val first = hypot(event.x - r.left, event.y - r.top)
                val second = hypot(event.x - r.right, event.y - r.bottom)
                dragged = if (first < second) 1 else 2
            }
            MotionEvent.ACTION_MOVE -> {
                val next = RectF(Session.bounds)
                val x = event.x / width
                val y = event.y / height
                if (dragged == 1) {
                    next.left = x.coerceIn(0f, next.right - .12f)
                    next.top = y.coerceIn(0f, next.bottom - .12f)
                } else if (dragged == 2) {
                    next.right = x.coerceIn(next.left + .12f, 1f)
                    next.bottom = y.coerceIn(next.top + .12f, 1f)
                }
                Session.bounds = next
                invalidate()
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                dragged = 0
                Session.saveBounds(context)
                performClick()
            }
        }
        return true
    }

    override fun performClick(): Boolean = super.performClick()
}
