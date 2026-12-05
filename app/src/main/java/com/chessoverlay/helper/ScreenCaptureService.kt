package com.chessoverlay.helper

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.Bitmap
import android.graphics.Point
import android.graphics.PixelFormat
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.media.ImageReader
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.os.IBinder
import android.os.SystemClock
import android.view.WindowManager
import java.util.concurrent.Executors

class ScreenCaptureService : Service() {
    private val captureThread = HandlerThread("Board capture")
    private val worker = Executors.newSingleThreadExecutor()
    private lateinit var handler: Handler
    private var projection: MediaProjection? = null
    private var reader: ImageReader? = null
    private var display: VirtualDisplay? = null
    private var engine: StockfishEngine? = null
    private var recognizer = BoardRecognizer()
    private var generation = -1
    private var scannedAt = 0L
    private var analyzedKey: String? = null
    @Volatile private var analyzing = false
    @Volatile private var stopping = false

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        captureThread.start()
        handler = Handler(captureThread.looper)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (projection != null) return START_NOT_STICKY
        if (intent == null) {
            stopSelf()
            return START_NOT_STICKY
        }
        @Suppress("DEPRECATION")
        val token = if (Build.VERSION.SDK_INT >= 33) {
            intent.getParcelableExtra("capture", Intent::class.java)
        } else {
            intent.getParcelableExtra<Intent>("capture")
        }
        if (token == null) {
            stopSelf()
            return START_NOT_STICKY
        }
        val notification = notification()
        if (Build.VERSION.SDK_INT >= 29) {
            startForeground(8, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION)
        } else {
            startForeground(8, notification)
        }
        Session.restoreBounds(this)
        Session.reset()
        try {
            val manager = getSystemService(MediaProjectionManager::class.java)
            val mediaProjection = manager.getMediaProjection(intent.getIntExtra("result", 0), token)
            projection = mediaProjection
            val size = screenSize()
            val densityDpi = resources.displayMetrics.densityDpi
            mediaProjection.registerCallback(object : MediaProjection.Callback() {
                override fun onStop() = stopSelf()

                override fun onCapturedContentResize(width: Int, height: Int) {
                    if (reader?.width == width && reader?.height == height) return
                    if (width <= 0 || height <= 0 || stopping) return
                    display?.resize(width, height, resources.displayMetrics.densityDpi)
                    display?.surface = newReader(width, height).surface
                    Session.reset()
                }
            }, handler)
            val capture = newReader(size.x, size.y)
            display = mediaProjection.createVirtualDisplay(
                "Chess board", size.x, size.y, densityDpi,
                DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR, capture.surface, null, handler
            )
            startService(Intent(this, OverlayService::class.java))
        } catch (failure: RuntimeException) {
            Session.status = "Захват недоступен: ${failure.localizedMessage}"
            stopSelf()
        }
        return START_NOT_STICKY
    }

    @Suppress("DEPRECATION")
    private fun screenSize(): Point {
        val windows = getSystemService(WindowManager::class.java)
        if (Build.VERSION.SDK_INT >= 30) {
            val bounds = windows.maximumWindowMetrics.bounds
            return Point(bounds.width(), bounds.height())
        }
        return Point().also { windows.defaultDisplay.getRealSize(it) }
    }

    private fun newReader(width: Int, height: Int): ImageReader {
        val old = reader
        val capture = ImageReader.newInstance(width, height, PixelFormat.RGBA_8888, 2)
        reader = capture
        old?.close()
        capture.setOnImageAvailableListener({ images ->
            if (images === reader && !stopping) scan(images)
        }, handler)
        return capture
    }

    private fun scan(images: ImageReader) {
        images.acquireLatestImage()?.use { image ->
            val now = SystemClock.elapsedRealtime()
            if (now - scannedAt < 400 || Session.calibrating) return
            scannedAt = now
            if (Session.mode == Session.PAUSE) return
            if (generation != Session.generation) {
                generation = Session.generation
                recognizer = BoardRecognizer(Session.preferences(this).getString("piece_templates", null))
                analyzedKey = null
            }
            val r = Session.bounds
            val plane = image.planes[0]
            val buffer = plane.buffer
            val pixels = IntArray(192 * 192)
            for (row in 0 until 192) {
                val y = ((r.top + (row + .5f) * r.height() / 192) * image.height).toInt().coerceIn(0, image.height - 1)
                for (column in 0 until 192) {
                    val x = ((r.left + (column + .5f) * r.width() / 192) * image.width).toInt().coerceIn(0, image.width - 1)
                    val offset = y * plane.rowStride + x * plane.pixelStride
                    pixels[row * 192 + column] = android.graphics.Color.rgb(
                        buffer.get(offset).toInt() and 255, buffer.get(offset + 1).toInt() and 255,
                        buffer.get(offset + 2).toInt() and 255
                    )
                }
            }
            val patch = Bitmap.createBitmap(pixels, 192, 192, Bitmap.Config.ARGB_8888)
            val result = try {
                recognizer.scan(patch, Session.orientation) { templates ->
                    Session.preferences(this).edit().putString("piece_templates", templates).apply()
                }
            } finally {
                patch.recycle()
            }
            if (generation != Session.generation) return
            Session.lastConfirmedAt = if (recognizer.reliable) now else 0L
            if (result != null) {
                Session.position = result
                Session.analysis = null
                Session.status = "Позиция распознана"
            }
            analyze()
        }
    }

    private fun analyze() {
        val position = Session.position ?: return
        if (analyzing) return
        val depth = Session.depth
        val skill = Session.skill
        val multiPv = Session.multiPv
        val key = "${position.fen}/$depth/$skill/$multiPv"
        if (key == analyzedKey) return
        analyzedKey = key
        analyzing = true
        val expectedGeneration = generation
        worker.execute {
            try {
                val currentEngine = engine ?: StockfishEngine(this).also { engine = it }
                val result = currentEngine.analyze(position.fen, depth, skill, multiPv)
                if (Session.position === position && Session.generation == expectedGeneration) {
                    Session.analysis = result
                    Session.status = if (result == null) "Нет легальных ходов" else "Глубина ${result.best.depth}"
                }
            } catch (error: Exception) {
                engine?.close()
                engine = null
                if (!stopping) Session.status = "Stockfish: ${error.localizedMessage}"
            } finally {
                analyzing = false
            }
        }
    }

    private fun notification(): Notification {
        val manager = getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(NotificationChannel("capture", "Захват доски", NotificationManager.IMPORTANCE_LOW))
        val open = PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        return Notification.Builder(this, "capture").setContentTitle("Chess Overlay Helper")
            .setContentText("Захват экрана включён").setSmallIcon(R.drawable.ic_knight)
            .setContentIntent(open).setOngoing(true).build()
    }

    override fun onDestroy() {
        stopping = true
        stopService(Intent(this, OverlayService::class.java))
        worker.shutdownNow()
        engine?.close()
        handler.post {
            display?.release()
            reader?.close()
            projection?.stop()
            captureThread.quitSafely()
        }
        Session.mode = Session.PAUSE
        Session.reset()
        super.onDestroy()
    }
}
