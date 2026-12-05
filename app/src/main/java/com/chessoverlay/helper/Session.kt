package com.chessoverlay.helper

import android.content.Context
import android.graphics.PointF
import android.graphics.RectF

internal object Session {
    const val PAUSE = 0
    const val ARROWS = 1
    const val AUTO = 2

    @Volatile var mode = PAUSE
    @Volatile var orientation = 0
    @Volatile var depth = 12
    @Volatile var skill = 20
    @Volatile var minDelay = 800
    @Volatile var maxDelay = 3500
    @Volatile var multiPv = true
    @Volatile var calibrating = false
    @Volatile var generation = 0
    @Volatile var bounds = RectF(.06f, .25f, .94f, .70f)
    @Volatile var status = "Откройте доску в стартовой позиции"
    @Volatile var position: RecognizedPosition? = null
    @Volatile var analysis: EngineAnalysis? = null
    @Volatile var lastConfirmedAt = 0L

    fun preferences(context: Context) = context.getSharedPreferences("overlay", Context.MODE_PRIVATE)

    fun reset() {
        generation++
        lastConfirmedAt = 0L
        position = null
        analysis = null
        status = "Откройте доску в стартовой позиции"
    }

    fun saveBounds(context: Context) {
        val r = bounds
        preferences(context).edit().putFloat("left", r.left).putFloat("top", r.top)
            .putFloat("right", r.right).putFloat("bottom", r.bottom).apply()
    }

    fun restoreBounds(context: Context) {
        val p = preferences(context)
        bounds = RectF(p.getFloat("left", .06f), p.getFloat("top", .25f),
            p.getFloat("right", .94f), p.getFloat("bottom", .70f))
    }

    fun square(move: String, whiteBelow: Boolean, width: Int, height: Int): PointF {
        val file = move[0] - 'a'
        val rank = move[1] - '1'
        val column = if (whiteBelow) file else 7 - file
        val row = if (whiteBelow) 7 - rank else rank
        val r = bounds
        return PointF(
            (r.left + (column + .5f) * r.width() / 8) * width,
            (r.top + (row + .5f) * r.height() / 8) * height
        )
    }
}
