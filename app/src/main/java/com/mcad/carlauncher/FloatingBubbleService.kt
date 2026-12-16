package com.mcad.carlauncher

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.content.pm.ServiceInfo
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.RectF
import android.os.Build
import android.os.IBinder
import android.os.SystemClock
import android.provider.Settings
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.WindowManager
import androidx.core.app.NotificationCompat
import kotlin.math.abs
import kotlin.math.min

/**
 * Burbuja flotante sobre cualquier aplicación para abrir el asistente de voz con un toque.
 * Se inicia automáticamente con el launcher y tras reiniciar el equipo, siempre que el usuario
 * haya concedido el permiso «Mostrar sobre otras aplicaciones».
 */
class FloatingBubbleService : Service() {

    private var windowManager: WindowManager? = null
    private var bubble: BubbleView? = null
    private var params: WindowManager.LayoutParams? = null
    private var prefs: SharedPreferences? = null
    private val touchSlop by lazy { ViewConfiguration.get(this).scaledTouchSlop }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        prefs = getSharedPreferences(LauncherThemes.PREFS, MODE_PRIVATE)
        if (!Settings.canDrawOverlays(this)) {
            stopSelf()
            return
        }
        if (Build.VERSION.SDK_INT >= 34) {
            startForeground(NOTIFICATION_ID, notification(), ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
        } else {
            startForeground(NOTIFICATION_ID, notification())
        }
        addBubble()
        running = bubble != null
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            stopSelf()
            return START_NOT_STICKY
        }
        if (bubble == null && Settings.canDrawOverlays(this)) addBubble()
        return START_STICKY
    }

    private fun addBubble() {
        val wm = getSystemService(Context.WINDOW_SERVICE) as WindowManager
        windowManager = wm
        val p = prefs ?: return
        val theme = LauncherThemes.themeFor(p, p.getInt("theme", 0).coerceIn(0, 5))
        val size = dp(58)
        val view = BubbleView(this, theme.accent)
        val type = WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
        val lp = WindowManager.LayoutParams(
            size, size, type,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = p.getInt("bubble_x", dp(14))
            y = p.getInt("bubble_y", dp(130))
        }
        view.setOnTouchListener(BubbleTouch())
        bubble = view
        params = lp
        try {
            wm.addView(view, lp)
        } catch (_: Exception) {
            bubble = null
            params = null
            stopSelf()
        }
    }

    private fun openVoice() {
        val intent = Intent(this, MainActivity::class.java)
            .setAction(MainActivity.ACTION_VOICE)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        runCatching { startActivity(intent) }.onFailure {
            sendStatus("No se pudo abrir el asistente de voz")
        }
    }

    private fun openLauncher() {
        val intent = Intent(this, MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        runCatching { startActivity(intent) }
    }

    private fun sendStatus(message: String) {
        sendBroadcast(Intent(VoskWakeService.ACTION_STATUS).setPackage(packageName)
            .putExtra(VoskWakeService.EXTRA_STATUS, message))
    }

    private inner class BubbleTouch : View.OnTouchListener {
        private var downRawX = 0f
        private var downRawY = 0f
        private var startX = 0
        private var startY = 0
        private var downAt = 0L
        private var moved = false

        override fun onTouch(v: View, event: MotionEvent): Boolean {
            val lp = params ?: return false
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    downRawX = event.rawX
                    downRawY = event.rawY
                    startX = lp.x
                    startY = lp.y
                    downAt = SystemClock.uptimeMillis()
                    moved = false
                    v.isPressed = true
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = (event.rawX - downRawX).toInt()
                    val dy = (event.rawY - downRawY).toInt()
                    if (abs(dx) > touchSlop || abs(dy) > touchSlop) moved = true
                    if (moved) {
                        val metrics = resources.displayMetrics
                        val maxX = (metrics.widthPixels - lp.width).coerceAtLeast(0)
                        val maxY = (metrics.heightPixels - lp.height).coerceAtLeast(0)
                        lp.x = (startX + dx).coerceIn(0, maxX)
                        lp.y = (startY + dy).coerceIn(0, maxY)
                        runCatching { windowManager?.updateViewLayout(v, lp) }
                    }
                }
                MotionEvent.ACTION_UP -> {
                    v.isPressed = false
                    if (!moved) {
                        if (SystemClock.uptimeMillis() - downAt >= 650L) openLauncher() else openVoice()
                    } else {
                        prefs?.edit()?.putInt("bubble_x", lp.x)?.putInt("bubble_y", lp.y)?.apply()
                    }
                }
                MotionEvent.ACTION_CANCEL -> v.isPressed = false
            }
            return true
        }
    }

    private fun notification(): Notification {
        val manager = getSystemService(NotificationManager::class.java)
        if (Build.VERSION.SDK_INT >= 26) {
            manager.createNotificationChannel(
                NotificationChannel(CHANNEL, "Burbuja flotante", NotificationManager.IMPORTANCE_MIN).apply {
                    setShowBadge(false)
                    setSound(null, null)
                    enableVibration(false)
                }
            )
        }
        val open = PendingIntent.getActivity(
            this, 0,
            Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        return NotificationCompat.Builder(this, CHANNEL)
            .setSmallIcon(android.R.drawable.ic_btn_speak_now)
            .setContentTitle("MCadCarLauncher")
            .setContentText("Burbuja de voz activa · toca para abrir")
            .setContentIntent(open)
            .setOngoing(true)
            .setSilent(true)
            .setShowWhen(false)
            .setPriority(NotificationCompat.PRIORITY_MIN)
            .build()
    }

    override fun onDestroy() {
        running = false
        bubble?.let { view -> runCatching { windowManager?.removeView(view) } }
        bubble = null
        params = null
        stopForeground(STOP_FOREGROUND_REMOVE)
        super.onDestroy()
    }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()

    /** Burbuja circular con un micrófono dibujado; no depende de recursos externos. */
    private class BubbleView(context: Context, private val accent: Int) : View(context) {
        private val density = resources.displayMetrics.density
        private val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb(238, 16, 22, 30)
        }
        private val ring = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 2.5f * density
            color = accent
        }
        private val icon = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            style = Paint.Style.FILL
            strokeCap = Paint.Cap.ROUND
            strokeJoin = Paint.Join.ROUND
        }

        override fun onDraw(canvas: Canvas) {
            val cx = width / 2f
            val cy = height / 2f
            val radius = min(width, height) / 2f - 4f * density
            if (radius <= 0f) return
            setLayerType(LAYER_TYPE_SOFTWARE, null)
            fill.setShadowLayer(6f * density, 0f, 2f * density, 0x66000000)
            canvas.drawCircle(cx, cy, radius, fill)
            canvas.drawCircle(cx, cy, radius, ring)

            val halfWidth = radius * 0.24f
            val top = cy - radius * 0.34f
            val bottom = top + radius * 0.46f
            canvas.drawRoundRect(cx - halfWidth, top, cx + halfWidth, bottom, halfWidth, halfWidth, icon)

            val holder = Paint(icon).apply {
                style = Paint.Style.STROKE
                strokeWidth = radius * 0.11f
            }
            canvas.drawArc(
                RectF(cx - radius * 0.42f, cy - radius * 0.22f, cx + radius * 0.42f, cy + radius * 0.34f),
                0f, 180f, false, holder
            )
            canvas.drawLine(cx, cy + radius * 0.34f, cx, cy + radius * 0.56f, holder)
            canvas.drawLine(cx - radius * 0.18f, cy + radius * 0.56f, cx + radius * 0.18f, cy + radius * 0.56f, holder)
        }
    }

    companion object {
        const val ACTION_START = "com.mcad.carlauncher.bubble.START"
        const val ACTION_STOP = "com.mcad.carlauncher.bubble.STOP"
        private const val CHANNEL = "mcad_carlauncher_bubble"
        private const val NOTIFICATION_ID = 4402

        @Volatile
        var running = false
            private set

        fun start(context: Context) {
            if (!Settings.canDrawOverlays(context)) return
            val intent = Intent(context, FloatingBubbleService::class.java).setAction(ACTION_START)
            runCatching {
                if (Build.VERSION.SDK_INT >= 26) context.startForegroundService(intent)
                else context.startService(intent)
            }
        }

        fun stop(context: Context) {
            context.stopService(Intent(context, FloatingBubbleService::class.java))
            running = false
        }
    }
}
