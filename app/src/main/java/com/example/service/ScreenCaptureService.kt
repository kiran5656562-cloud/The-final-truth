package com.example.service

import android.app.Activity
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.Bitmap
import android.graphics.PixelFormat
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.media.Image
import android.media.ImageReader
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.os.IBinder
import android.util.DisplayMetrics
import android.view.WindowManager
import androidx.core.app.NotificationCompat
import com.example.MainActivity
import com.example.R
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Foreground service owning the explicit user-granted MediaProjection session.
 * All captured frames stay strictly in volatile RAM and are never transmitted externally.
 */
class ScreenCaptureService : Service() {

    private var mediaProjection: MediaProjection? = null
    private var virtualDisplay: VirtualDisplay? = null
    private var imageReader: ImageReader? = null
    private var captureThread: HandlerThread? = null
    private var captureHandler: Handler? = null
    private var displayWidth: Int = 1080
    private var displayHeight: Int = 2400
    private var displayDensity: Int = DisplayMetrics.DENSITY_HIGH

    private val projectionCallback = object : MediaProjection.Callback() {
        override fun onStop() {
            stopProjectionInternal()
            ServiceBridge.onNotificationStop?.invoke()
            stopSelf()
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        createNotificationChannel()
        captureThread = HandlerThread("BoardPilotCapture").apply { start() }
        captureHandler = Handler(captureThread!!.looper)
        ServiceBridge.captureServiceInstance = this
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_START_PROJECTION -> {
                val resultCode = intent.getIntExtra(EXTRA_RESULT_CODE, Activity.RESULT_CANCELED)
                val dataIntent: Intent? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    intent.getParcelableExtra(EXTRA_RESULT_DATA, Intent::class.java)
                } else {
                    @Suppress("DEPRECATION")
                    intent.getParcelableExtra(EXTRA_RESULT_DATA)
                }

                startForegroundWithType(buildNotification(getString(R.string.notification_title_capturing), false))

                if (resultCode == Activity.RESULT_OK && dataIntent != null) {
                    initMediaProjection(resultCode, dataIntent)
                } else {
                    stopSelf()
                }
            }
            ACTION_UPDATE_STATUS -> {
                val title = intent.getStringExtra(EXTRA_STATUS_TITLE)
                    ?: getString(R.string.notification_title_active)
                val isPaused = intent.getBooleanExtra(EXTRA_IS_PAUSED, false)
                updateNotification(title, isPaused)
            }
            ACTION_PAUSE -> ServiceBridge.onNotificationPause?.invoke()
            ACTION_RESUME -> ServiceBridge.onNotificationResume?.invoke()
            ACTION_STOP -> {
                ServiceBridge.onNotificationStop?.invoke()
                stopProjectionInternal()
                stopSelf()
            }
        }
        return START_NOT_STICKY
    }

    private fun initMediaProjection(resultCode: Int, dataIntent: Intent) {
        stopProjectionInternal()

        val wm = getSystemService(Context.WINDOW_SERVICE) as WindowManager
        val metrics = DisplayMetrics()
        @Suppress("DEPRECATION")
        wm.defaultDisplay.getRealMetrics(metrics)
        displayWidth = metrics.widthPixels.coerceAtLeast(320)
        displayHeight = metrics.heightPixels.coerceAtLeast(480)
        displayDensity = metrics.densityDpi
        ServiceBridge.updateScreenSize(displayWidth, displayHeight)

        val mpManager = getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
        val projection = mpManager.getMediaProjection(resultCode, dataIntent) ?: run {
            ServiceBridge.setCaptureReady(false)
            stopSelf()
            return
        }
        mediaProjection = projection
        // Android 14+ requires registering a callback BEFORE createVirtualDisplay()
        projection.registerCallback(projectionCallback, captureHandler)

        val reader = ImageReader.newInstance(
            displayWidth,
            displayHeight,
            PixelFormat.RGBA_8888,
            2
        )
        imageReader = reader

        virtualDisplay = projection.createVirtualDisplay(
            "BoardPilotScreenCapture",
            displayWidth,
            displayHeight,
            displayDensity,
            DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR,
            reader.surface,
            null,
            captureHandler
        )

        ServiceBridge.setCaptureReady(true)
    }

    /**
     * Acquires the latest screen frame as an ARGB_8888 [Bitmap].
     * Always copies pixels cleanly handling rowStride/pixelStride and immediately closes the Image.
     */
    suspend fun captureSingleFrame(): Bitmap? = withContext(Dispatchers.IO) {
        val reader = imageReader ?: return@withContext null
        var image: Image? = null
        try {
            image = reader.acquireLatestImage() ?: return@withContext null
            val plane = image.planes[0]
            val buffer = plane.buffer
            val pixelStride = plane.pixelStride
            val rowStride = plane.rowStride
            val rowPadding = rowStride - pixelStride * image.width

            val rawWidth = image.width + rowPadding / pixelStride
            val temp = Bitmap.createBitmap(rawWidth, image.height, Bitmap.Config.ARGB_8888)
            temp.copyPixelsFromBuffer(buffer)

            val cropped = if (rawWidth != image.width) {
                val c = Bitmap.createBitmap(temp, 0, 0, image.width, image.height)
                temp.recycle()
                c
            } else {
                temp
            }
            ServiceBridge.publishFrame(cropped)
            cropped
        } catch (_: Throwable) {
            null
        } finally {
            runCatching { image?.close() }
        }
    }

    private fun stopProjectionInternal() {
        ServiceBridge.setCaptureReady(false)
        ServiceBridge.clearFrame()
        runCatching { virtualDisplay?.release() }
        virtualDisplay = null
        runCatching { imageReader?.close() }
        imageReader = null
        runCatching { mediaProjection?.unregisterCallback(projectionCallback) }
        runCatching { mediaProjection?.stop() }
        mediaProjection = null
    }

    override fun onDestroy() {
        stopProjectionInternal()
        ServiceBridge.captureServiceInstance = null
        captureThread?.quitSafely()
        captureThread = null
        captureHandler = null
        super.onDestroy()
    }

    private fun startForegroundWithType(notification: Notification) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(
                NOTIFICATION_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION
            )
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
    }

    private fun updateNotification(title: String, isPaused: Boolean) {
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        nm.notify(NOTIFICATION_ID, buildNotification(title, isPaused))
    }

    private fun buildNotification(title: String, isPaused: Boolean): Notification {
        val openIntent = PendingIntent.getActivity(
            this, 0,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val stopIntent = PendingIntent.getService(
            this, 1,
            Intent(this, ScreenCaptureService::class.java).apply { action = ACTION_STOP },
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val toggleAction = if (isPaused) {
            ACTION_RESUME to getString(R.string.notification_action_resume)
        } else {
            ACTION_PAUSE to getString(R.string.notification_action_pause)
        }
        val toggleIntent = PendingIntent.getService(
            this, 2,
            Intent(this, ScreenCaptureService::class.java).apply { action = toggleAction.first },
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )

        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_menu_view)
            .setContentTitle(title)
            .setContentText("On-device capture • Tap STOP to halt immediately")
            .setOngoing(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setContentIntent(openIntent)
            .addAction(0, toggleAction.second, toggleIntent)
            .addAction(0, getString(R.string.notification_action_stop), stopIntent)
            .build()
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                getString(R.string.notification_channel_name),
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = getString(R.string.notification_channel_description)
            }
            val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            nm.createNotificationChannel(channel)
        }
    }

    companion object {
        const val CHANNEL_ID = "boardpilot_capture_channel"
        const val NOTIFICATION_ID = 4102

        const val ACTION_START_PROJECTION = "com.example.action.START_PROJECTION"
        const val ACTION_UPDATE_STATUS = "com.example.action.UPDATE_STATUS"
        const val ACTION_PAUSE = "com.example.action.PAUSE"
        const val ACTION_RESUME = "com.example.action.RESUME"
        const val ACTION_STOP = "com.example.action.STOP"

        const val EXTRA_RESULT_CODE = "result_code"
        const val EXTRA_RESULT_DATA = "result_data"
        const val EXTRA_STATUS_TITLE = "status_title"
        const val EXTRA_IS_PAUSED = "is_paused"

        fun startProjection(context: Context, resultCode: Int, data: Intent) {
            val intent = Intent(context, ScreenCaptureService::class.java).apply {
                action = ACTION_START_PROJECTION
                putExtra(EXTRA_RESULT_CODE, resultCode)
                putExtra(EXTRA_RESULT_DATA, data)
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                context.startForegroundService(intent)
            } else {
                context.startService(intent)
            }
        }

        fun updateStatus(context: Context, title: String, isPaused: Boolean) {
            if (!ServiceBridge.captureReady.value) return
            val intent = Intent(context, ScreenCaptureService::class.java).apply {
                action = ACTION_UPDATE_STATUS
                putExtra(EXTRA_STATUS_TITLE, title)
                putExtra(EXTRA_IS_PAUSED, isPaused)
            }
            context.startService(intent)
        }

        fun stop(context: Context) {
            context.stopService(Intent(context, ScreenCaptureService::class.java))
        }
    }
}
