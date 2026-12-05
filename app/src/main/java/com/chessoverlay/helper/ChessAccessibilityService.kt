package com.chessoverlay.helper

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.graphics.Path
import android.graphics.PointF
import android.view.accessibility.AccessibilityEvent
import kotlin.math.hypot
import kotlin.random.Random

class ChessAccessibilityService : AccessibilityService() {
    companion object {
        var active: ChessAccessibilityService? = null
            private set
    }

    override fun onServiceConnected() {
        active = this
    }

    override fun onDestroy() {
        if (active === this) active = null
        super.onDestroy()
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) = Unit
    override fun onInterrupt() = Unit

    fun swipe(from: PointF, to: PointF, cell: Float, completed: () -> Unit): Boolean {
        fun jitter() = Random.nextFloat() * cell * .5f - cell * .25f
        val begin = PointF(from.x + jitter(), from.y + jitter())
        val end = PointF(to.x + jitter(), to.y + jitter())
        val dx = end.x - begin.x
        val dy = end.y - begin.y
        val length = hypot(dx, dy).coerceAtLeast(1f)
        val arc = Random.nextInt(6, 15) * if (Random.nextBoolean()) 1f else -1f
        val path = Path().apply {
            moveTo(begin.x, begin.y)
            quadTo((begin.x + end.x) / 2 - dy / length * arc, (begin.y + end.y) / 2 + dx / length * arc, end.x, end.y)
        }
        return dispatchGesture(
            GestureDescription.Builder().addStroke(GestureDescription.StrokeDescription(path, 0, Random.nextLong(140, 281))).build(),
            object : GestureResultCallback() {
                override fun onCompleted(gestureDescription: GestureDescription?) = completed()
            },
            null
        )
    }

    fun tap(point: PointF) {
        val path = Path().apply { moveTo(point.x, point.y) }
        dispatchGesture(
            GestureDescription.Builder().addStroke(GestureDescription.StrokeDescription(path, 0, 65)).build(),
            null,
            null
        )
    }
}
