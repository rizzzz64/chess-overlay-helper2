package com.chessoverlay.helper

import android.app.Service
import android.content.Intent
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.SystemClock
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.Button
import android.widget.CheckBox
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.TextView
import java.util.Locale
import kotlin.math.abs
import kotlin.random.Random

class OverlayService : Service() {
    private val handler = Handler(Looper.getMainLooper())
    private lateinit var windows: WindowManager
    private lateinit var canvas: OverlayCanvasView
    private lateinit var canvasParams: WindowManager.LayoutParams
    private lateinit var widget: LinearLayout
    private lateinit var widgetParams: WindowManager.LayoutParams
    private var expanded = false
    private var score: TextView? = null
    private var bar: ProgressBar? = null
    private var icon: ImageView? = null
    private var pending: RecognizedPosition? = null
    private var played: RecognizedPosition? = null
    private var startX = 0f
    private var startY = 0f
    private var widgetX = 0
    private var widgetY = 0
    private val tick = object : Runnable {
        override fun run() {
            render()
            handler.postDelayed(this, 150)
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        windows = getSystemService(WindowManager::class.java)
        canvas = OverlayCanvasView(this)
        canvasParams = params(-1, -1, WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE).apply { alpha = .76f }
        widget = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val p = Session.preferences(this)
        widgetParams = params(dp(48), dp(48)).apply {
            x = p.getInt("widget_x", dp(16))
            y = p.getInt("widget_y", dp(80))
        }
        try {
            windows.addView(canvas, canvasParams)
            windows.addView(widget, widgetParams)
            rebuild()
            handler.post(tick)
        } catch (_: RuntimeException) {
            stopService(Intent(this, ScreenCaptureService::class.java))
            stopSelf()
        }
    }

    private fun params(width: Int, height: Int, flags: Int = 0) = WindowManager.LayoutParams(
        width, height, WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
        flags or WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
            WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
        PixelFormat.TRANSLUCENT
    ).apply {
        gravity = Gravity.TOP or Gravity.LEFT
        if (Build.VERSION.SDK_INT >= 28) {
            layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
        }
    }

    private fun rebuild() {
        widget.removeAllViews()
        icon = null
        score = null
        bar = null
        widgetParams.width = if (expanded) minOf(dp(278), resources.displayMetrics.widthPixels) else dp(48)
        widgetParams.height = if (expanded) WindowManager.LayoutParams.WRAP_CONTENT else dp(48)
        widget.alpha = 1f
        widget.background = rounded(if (expanded) 0xee151c28.toInt() else 0xff151c28.toInt(), if (expanded) 16 else 48)
        if (expanded) {
            widget.setPadding(dp(10), dp(4), dp(10), dp(6))
            widget.addView(button("♞  Chess Overlay   −") { toggle() })
            widget.addView(spinner(listOf("Пауза", "Только стрелки", "Автоигра"), Session.mode) { Session.mode = it })
            widget.addView(spinner(listOf("Автоопределение", "Белые снизу", "Чёрные снизу"), Session.orientation) {
                if (Session.orientation != it) {
                    Session.orientation = it
                    Session.reset()
                }
            })
            slider("Skill Level", 1, 20, Session.skill) { Session.skill = it }
            slider("Depth", 8, 18, Session.depth) { Session.depth = it }
            slider("Мин. задержка", 5, 30, Session.minDelay / 100, true) {
                Session.minDelay = it * 100
            }
            slider("Макс. задержка", 10, 60, Session.maxDelay / 100, true) {
                Session.maxDelay = it * 100
            }
            widget.addView(CheckBox(this).apply {
                text = "Вторая линия"
                isChecked = Session.multiPv
                setOnCheckedChangeListener { _, checked -> Session.multiPv = checked }
            })
            score = label(Session.status).also(widget::addView)
            bar = ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal).apply {
                max = 100
                progress = 50
            }.also(widget::addView)
            widget.addView(button(if (Session.calibrating) "Сохранить границы" else "Калибровка доски") {
                calibrate()
                rebuild()
            })
            widget.addView(button("Закрыть оверлей") { stopService(Intent(this, ScreenCaptureService::class.java)) })
            val items = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
            while (widget.childCount > 0) {
                val child = widget.getChildAt(0)
                widget.removeViewAt(0)
                items.addView(child)
            }
            widget.addView(ScrollView(this).apply {
                isFillViewport = false
                addView(items)
            }, LinearLayout.LayoutParams(-1, -2))
        } else {
            widget.setPadding(0, 0, 0, 0)
            icon = ImageView(this).apply {
                setImageResource(R.drawable.ic_knight)
                setPadding(dp(9), dp(9), dp(9), dp(9))
                contentDescription = "Открыть настройки шахматного оверлея"
                setOnClickListener { toggle() }
                setOnTouchListener { view, event -> drag(view, event) }
            }.also { widget.addView(it, LinearLayout.LayoutParams(-1, -1)) }
        }
        val metrics = resources.displayMetrics
        widgetParams.x = widgetParams.x.coerceIn(0, (metrics.widthPixels - widgetParams.width).coerceAtLeast(0))
        if (expanded) {
            widget.measure(View.MeasureSpec.makeMeasureSpec(widgetParams.width, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(metrics.heightPixels - dp(24), View.MeasureSpec.AT_MOST))
        }
        val height = if (expanded) widget.measuredHeight else dp(48)
        widgetParams.height = height
        widgetParams.y = widgetParams.y.coerceIn(0, (metrics.heightPixels - height).coerceAtLeast(0))
        windows.updateViewLayout(widget, widgetParams)
    }

    private fun toggle() {
        if (expanded && Session.calibrating) calibrate()
        expanded = !expanded
        rebuild()
        widget.alpha = .45f
        widget.animate().alpha(1f).setDuration(150).start()
    }

    private fun calibrate() {
        Session.calibrating = !Session.calibrating
        if (Session.calibrating) {
            canvasParams.flags = canvasParams.flags and WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE.inv()
        } else {
            canvasParams.flags = canvasParams.flags or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
            Session.saveBounds(this)
            Session.reset()
        }
        windows.updateViewLayout(canvas, canvasParams)
    }

    private fun drag(view: View, event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                startX = event.rawX
                startY = event.rawY
                widgetX = widgetParams.x
                widgetY = widgetParams.y
            }
            MotionEvent.ACTION_MOVE -> {
                val metrics = resources.displayMetrics
                widgetParams.x = (widgetX + event.rawX - startX).toInt().coerceIn(0, (metrics.widthPixels - dp(48)).coerceAtLeast(0))
                widgetParams.y = (widgetY + event.rawY - startY).toInt().coerceIn(0, (metrics.heightPixels - dp(48)).coerceAtLeast(0))
                windows.updateViewLayout(widget, widgetParams)
            }
            MotionEvent.ACTION_UP -> {
                Session.preferences(this).edit().putInt("widget_x", widgetParams.x).putInt("widget_y", widgetParams.y).apply()
                if (abs(event.rawX - startX) < dp(6) && abs(event.rawY - startY) < dp(6)) view.performClick()
            }
        }
        return true
    }

    private fun render() {
        val colors = intArrayOf(0xffabb6c5.toInt(), 0xff36e0a8.toInt(), 0xff50a7ff.toInt())
        icon?.setColorFilter(colors[Session.mode])
        val position = Session.position
        val analysis = Session.analysis
        val line = analysis?.best
        val confirmed = SystemClock.elapsedRealtime() - Session.lastConfirmedAt <= 900
        val whiteTurn = position?.fen?.split(' ')?.getOrNull(1) == "w"
        if (line != null && position != null) {
            val value = if (whiteTurn) line.score else -line.score
            val evaluation = if (line.mate) (if (value < 0) "−M" else "M") + abs(value)
                else String.format(Locale.US, "%+.2f", value / 100.0)
            val status = if (confirmed) Session.status else "Проверка позиции"
            score?.text = "$evaluation   ${line.move.take(2)} → ${line.move.drop(2)}   •   $status"
            bar?.progress = if (line.mate) (if (value > 0) 100 else 0) else (50 + value / 12).coerceIn(0, 100)
            if (confirmed && !expanded && !Session.calibrating && Session.mode == Session.AUTO && whiteTurn == position.whiteBelow) {
                schedule(position, analysis)
            }
        } else {
            score?.text = Session.status
            bar?.progress = 50
        }
        canvas.invalidate()
    }

    private fun schedule(position: RecognizedPosition, analysis: EngineAnalysis) {
        if (played === position || pending === position || ChessAccessibilityService.active == null) return
        pending = position
        val min = Session.minDelay.coerceAtMost(Session.maxDelay)
        val max = Session.maxDelay.coerceAtLeast(Session.minDelay)
        val board = position.fen.substringBefore(' ').replace("/", "").flatMap {
            if (it in '1'..'8') List(it - '0') { '.' } else listOf(it)
        }
        val move = analysis.best.move
        val target = (8 - (move[3] - '0')) * 8 + (move[2] - 'a')
        val easy = board.count { it != '.' } <= 10 || board.getOrNull(target) != '.'
        val high = if (easy) min + (max - min) / 2 else max
        val delay = Random.nextLong(min.toLong(), high.toLong() + 1)
        handler.postDelayed({
            if (pending === position) pending = null
            if (Session.position !== position || Session.mode != Session.AUTO ||
                Session.calibrating || expanded || played === position || Session.analysis !== analysis) return@postDelayed
            if (SystemClock.elapsedRealtime() - Session.lastConfirmedAt > 900) return@postDelayed
            val service = ChessAccessibilityService.active ?: return@postDelayed
            val start = Session.square(move, position.whiteBelow, canvas.width, canvas.height)
            val finish = Session.square(move.drop(2), position.whiteBelow, canvas.width, canvas.height)
            val cell = canvas.width * Session.bounds.width() / 8
            if (service.swipe(start, finish, cell) {
                if (move.endsWith("q")) handler.postDelayed({
                    if (Session.position === position && Session.mode == Session.AUTO) service.tap(finish)
                }, 200)
            }) played = position
        }, delay)
    }

    private fun slider(name: String, min: Int, max: Int, value: Int, seconds: Boolean = false, change: (Int) -> Unit) {
        fun format(v: Int) = if (seconds) String.format(Locale.US, "%s  %.1f с", name, v / 10.0) else "$name  $v"
        val title = label(format(value))
        widget.addView(title)
        widget.addView(SeekBar(this).apply {
            this.max = max - min
            progress = value - min
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onStartTrackingTouch(view: SeekBar) = Unit
                override fun onStopTrackingTouch(view: SeekBar) = Unit
                override fun onProgressChanged(view: SeekBar, progress: Int, fromUser: Boolean) {
                    if (fromUser) {
                        change(progress + min)
                        title.text = format(progress + min)
                    }
                }
            })
        })
    }

    private fun spinner(options: List<String>, selection: Int, change: (Int) -> Unit) =
        android.widget.Spinner(this).apply {
            adapter = android.widget.ArrayAdapter(this@OverlayService, android.R.layout.simple_spinner_dropdown_item, options)
            setSelection(selection)
            onItemSelectedListener = object : android.widget.AdapterView.OnItemSelectedListener {
                override fun onNothingSelected(parent: android.widget.AdapterView<*>?) = Unit
                override fun onItemSelected(parent: android.widget.AdapterView<*>?, view: View?, position: Int, id: Long) =
                    change(position)
            }
        }

    private fun label(value: String) = TextView(this).apply {
        text = value
        setTextColor(Color.WHITE)
    }

    private fun button(value: String, click: () -> Unit) = Button(this).apply {
        text = value
        isAllCaps = false
        setOnClickListener { click() }
    }

    private fun rounded(color: Int, radius: Int) = GradientDrawable().apply {
        setColor(color)
        cornerRadius = dp(radius).toFloat()
    }

    private fun dp(value: Int) = (value * resources.displayMetrics.density).toInt()

    override fun onDestroy() {
        handler.removeCallbacksAndMessages(null)
        Session.calibrating = false
        if (::widget.isInitialized && widget.isAttachedToWindow) windows.removeView(widget)
        if (::canvas.isInitialized && canvas.isAttachedToWindow) windows.removeView(canvas)
        super.onDestroy()
    }
}
