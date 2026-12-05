package com.chessoverlay.helper

import android.accessibilityservice.AccessibilityServiceInfo
import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.ComponentName
import android.content.Intent
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.PointF
import android.media.projection.MediaProjectionConfig
import android.media.projection.MediaProjectionManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.accessibility.AccessibilityManager
import android.widget.Button
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast

class MainActivity : Activity() {
    private lateinit var overlay: Button
    private lateinit var accessibility: Button

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.statusBarColor = 0xff101620.toInt()
        window.navigationBarColor = 0xff101620.toInt()
        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(22), dp(30), dp(22), dp(24))
            setBackgroundColor(0xff101620.toInt())
        }
        content.addView(ImageView(this).apply {
            setImageResource(R.drawable.ic_knight)
            scaleType = ImageView.ScaleType.FIT_START
        }, LinearLayout.LayoutParams(dp(52), dp(52)))
        content.addView(text("Chess Overlay Helper", 26))
        content.addView(text("Откройте стартовую позицию, запустите оверлей и обведите доску двумя маркерами.", 16))
        overlay = action("") {
            openSettings(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.fromParts("package", packageName, null)))
        }.also(content::addView)
        accessibility = action("") {
            openSettings(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
        }.also(content::addView)
        content.addView(action("3. Запустить захват и оверлей") { requestCapture() })
        content.addView(action("Тест стрелки и свайпа (e2→e4)") { testBoard(content) })
        setContentView(ScrollView(this).apply {
            isFillViewport = true
            addView(content)
        })
    }

    override fun onResume() {
        super.onResume()
        overlay.text = if (Settings.canDrawOverlays(this)) "✓ Поверх других окон"
            else "1. Разрешить показ поверх других окон"
        val component = ComponentName(this, ChessAccessibilityService::class.java)
        val manager = getSystemService(AccessibilityManager::class.java)
        val enabled = manager.getEnabledAccessibilityServiceList(AccessibilityServiceInfo.FEEDBACK_ALL_MASK)
            .any { entry ->
                val info = entry.resolveInfo.serviceInfo
                ComponentName(info.packageName, info.name) == component
            }
        accessibility.text = if (enabled) "✓ Специальные возможности"
            else "2. Включить специальные возможности"
    }

    private fun requestCapture() {
        if (!Settings.canDrawOverlays(this)) {
            overlay.performClick()
            return
        }
        val manager = getSystemService(MediaProjectionManager::class.java)
        val request = if (Build.VERSION.SDK_INT >= 34) {
            manager.createScreenCaptureIntent(MediaProjectionConfig.createConfigForDefaultDisplay())
        } else manager.createScreenCaptureIntent()
        startActivityForResult(request, 42)
    }

    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == 42 && resultCode == RESULT_OK && data != null) {
            startForegroundService(Intent(this, ScreenCaptureService::class.java).apply {
                putExtra("capture", data)
                putExtra("result", resultCode)
            })
            moveTaskToBack(true)
        }
    }

    private fun testBoard(content: LinearLayout) {
        val old = content.findViewWithTag<View>("gesture-board")
        if (old != null) content.removeView(old)
        val message = text("Стрелка e2 → e4", 15)
        val demo = object : View(this) {
            private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
            private var moved = false

            override fun onDraw(canvas: Canvas) {
                val cell = width / 8f
                for (row in 0..7) for (column in 0..7) {
                    paint.color = if ((row + column) % 2 == 0) 0xffc9d7cd.toInt() else 0xff587864.toInt()
                    canvas.drawRect(column * cell, row * cell, (column + 1) * cell, (row + 1) * cell, paint)
                }
                paint.color = 0xff132820.toInt()
                paint.textSize = cell * .8f
                paint.textAlign = Paint.Align.CENTER
                canvas.drawText("♙", cell * 4.5f, cell * if (moved) 4.8f else 6.8f, paint)
                paint.color = 0xff23e8aa.toInt()
                paint.strokeWidth = cell * .11f
                paint.strokeCap = Paint.Cap.ROUND
                canvas.drawLine(cell * 4.5f, cell * 6.5f, cell * 4.5f, cell * 4.5f, paint)
                canvas.drawLine(cell * 4.5f, cell * 4.5f, cell * 4.22f, cell * 4.85f, paint)
                canvas.drawLine(cell * 4.5f, cell * 4.5f, cell * 4.78f, cell * 4.85f, paint)
            }

            override fun onTouchEvent(event: MotionEvent): Boolean {
                if (event.actionMasked == MotionEvent.ACTION_UP) {
                    val cell = width / 8f
                    moved = event.x in cell * 4..cell * 5 && event.y in cell * 4..cell * 5
                    if (moved) message.text = "Свайп e2 → e4 принят"
                    invalidate()
                }
                return true
            }
        }
        val side = minOf(resources.displayMetrics.widthPixels - dp(44), dp(230))
        val demoSection = LinearLayout(this).apply {
            tag = "gesture-board"
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            addView(message)
            addView(demo, LinearLayout.LayoutParams(side, side))
        }
        content.addView(demoSection, 3)
        demo.postDelayed({
            if (!demo.isAttachedToWindow) return@postDelayed
            val service = ChessAccessibilityService.active
            if (service == null) {
                message.text = "Стрелка готова. Для свайпа включите специальные возможности."
                return@postDelayed
            }
            val location = IntArray(2)
            demo.getLocationOnScreen(location)
            val cell = demo.width / 8f
            service.swipe(
                PointF(location[0] + cell * 4.5f, location[1] + cell * 6.5f),
                PointF(location[0] + cell * 4.5f, location[1] + cell * 4.5f), cell
            ) { }
        }, 450)
    }

    private fun text(value: String, size: Int) = TextView(this).apply {
        text = value
        textSize = size.toFloat()
        setTextColor(Color.WHITE)
        setPadding(0, dp(5), 0, dp(8))
    }

    private fun action(value: String, click: () -> Unit) = Button(this).apply {
        text = value
        isAllCaps = false
        setOnClickListener { click() }
    }

    private fun openSettings(intent: Intent) {
        try {
            startActivity(intent)
        } catch (_: ActivityNotFoundException) {
            Toast.makeText(this, R.string.settings_unavailable, Toast.LENGTH_LONG).show()
        }
    }

    private fun dp(value: Int) = (value * resources.displayMetrics.density).toInt()
}
