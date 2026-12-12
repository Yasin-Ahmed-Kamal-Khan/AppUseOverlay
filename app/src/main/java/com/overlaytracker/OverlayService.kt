package com.overlaytracker

import android.app.*
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ServiceInfo
import android.graphics.PixelFormat
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.view.*
import android.widget.ImageView
import android.widget.TextView
import androidx.cardview.widget.CardView
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import kotlin.math.abs

class OverlayService : Service() {

    companion object {
        private const val CHANNEL_ID = "overlay_tracker"
        private const val NOTIFICATION_ID = 1001
        private const val ACTION_STOP = "ACTION_STOP"

        /** Set by onCreate/onDestroy so MainActivity can reflect live state. */
        var isRunning = false

        fun start(context: Context) =
            ContextCompat.startForegroundService(context, Intent(context, OverlayService::class.java))

        fun stop(context: Context) =
            context.stopService(Intent(context, OverlayService::class.java))
    }

    // ── Core components ───────────────────────────────────────────
    private lateinit var windowManager: WindowManager
    private lateinit var overlayView: View
    private lateinit var params: WindowManager.LayoutParams
    private lateinit var settings: OverlaySettings
    private lateinit var tracker: AppUsageTracker
    private val handler = Handler(Looper.getMainLooper())

    // ── Overlay view refs ─────────────────────────────────────────
    private lateinit var cardOverlay: CardView
    private lateinit var tvAppName: TextView
    private lateinit var tvTime: TextView

    // ── Tick state (avoids queryEvents on every second) ───────────
    private var displayMs = 0L
    private var lastSyncMs = 0L
    private var syncedApp = ""

    /** Cached copy of the hidden-apps setting; refreshed in applySettings(). */
    private var hiddenApps: Set<String> = emptySet()

    // ── Runnables & receivers ─────────────────────────────────────
    private val tickRunnable = object : Runnable {
        override fun run() {
            tick(); handler.postDelayed(this, 1000)
        }
    }

    private val settingsReceiver = object : BroadcastReceiver() {
        override fun onReceive(ctx: Context, intent: Intent) {
            if (::overlayView.isInitialized) applySettings()
        }
    }

    // ── Lifecycle ─────────────────────────────────────────────────

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        isRunning = true
        windowManager = getSystemService(WINDOW_SERVICE) as WindowManager
        settings = OverlaySettings(this)
        tracker = AppUsageTracker(this)

        createNotificationChannel()
        startForegroundCompat()

        ContextCompat.registerReceiver(
            this, settingsReceiver,
            IntentFilter(OverlaySettings.ACTION_SETTINGS_CHANGED),
            ContextCompat.RECEIVER_NOT_EXPORTED
        )

        setupOverlay()
        handler.post(tickRunnable)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            stopSelf(); return START_NOT_STICKY
        }
        return START_STICKY
    }

    override fun onDestroy() {
        super.onDestroy()
        isRunning = false
        handler.removeCallbacks(tickRunnable)
        unregisterReceiver(settingsReceiver)
        if (::overlayView.isInitialized) windowManager.removeView(overlayView)
    }

    // ── Overlay setup ─────────────────────────────────────────────

    private fun setupOverlay() {
        overlayView = LayoutInflater.from(this).inflate(R.layout.overlay_view, null)
        cardOverlay = overlayView.findViewById(R.id.cardOverlay)
        tvAppName = overlayView.findViewById(R.id.tvAppName)
        tvTime = overlayView.findViewById(R.id.tvTime)

        val cfg = settings.config
        params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                    WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS or
                    WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = cfg.posX
            y = cfg.posY
        }

        setupDrag()

        overlayView.findViewById<ImageView>(R.id.btnSettings).setOnClickListener {
            startActivity(Intent(this, SettingsActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK
            })
        }

        windowManager.addView(overlayView, params)
        applySettings()
    }

    private fun setupDrag() {
        var initX = 0;
        var initY = 0
        var initTouchX = 0f;
        var initTouchY = 0f
        var dragging = false

        overlayView.setOnTouchListener { v, event ->
            when (event.action) {
                MotionEvent.ACTION_DOWN -> {
                    initX = params.x; initY = params.y
                    initTouchX = event.rawX; initTouchY = event.rawY
                    dragging = false; true
                }

                MotionEvent.ACTION_MOVE -> {
                    val dx = (event.rawX - initTouchX).toInt()
                    val dy = (event.rawY - initTouchY).toInt()
                    if (abs(dx) > 5 || abs(dy) > 5) dragging = true
                    if (dragging) {
                        params.x = initX + dx
                        params.y = initY + dy
                        windowManager.updateViewLayout(overlayView, params)
                    }
                    true
                }

                MotionEvent.ACTION_UP -> {
                    if (dragging) {
                        // Persist dragged position
                        settings.config = settings.config.copy(posX = params.x, posY = params.y)
                    } else {
                        v.performClick()
                    }
                    true
                }

                else -> false
            }
        }
    }

    // ── Tick logic ────────────────────────────────────────────────

    /**
     * Called every second. Syncs against UsageStatsManager every 30 s;
     * in-between it increments a local counter to avoid expensive queries.
     */
    private fun tick() {
        val now = System.currentTimeMillis()
        val app = tracker.getCurrentForegroundApp() ?: return

        // Hide the overlay window in apps the user has switched off. A GONE
        // root view also makes the window untouchable, so it can't block taps.
        if (app in hiddenApps) {
            overlayView.visibility = View.GONE
            syncedApp = "" // force a fresh usage query when we're shown again
            return
        }
        overlayView.visibility = View.VISIBLE

        val appChanged = app != syncedApp
        val stale = now - lastSyncMs >= 30_000L

        if (appChanged || stale) {
            displayMs = tracker.getTodayUsageTime(app)
            lastSyncMs = now
            if (appChanged) {
                syncedApp = app
                tvAppName.text = tracker.getAppLabel(app)
            }
        } else {
            displayMs += 1000L
        }

        tvTime.text = tracker.formatTime(displayMs)
    }

    // ── Apply settings ────────────────────────────────────────────

    private fun applySettings() {
        if (!::overlayView.isInitialized) return
        val cfg = settings.config
        hiddenApps = settings.hiddenApps

        overlayView.alpha = cfg.opacity
        overlayView.scaleX = cfg.sizeScale
        overlayView.scaleY = cfg.sizeScale
        tvAppName.visibility = if (cfg.showAppName) View.VISIBLE else View.GONE

        if (cfg.darkTheme) {
            cardOverlay.setCardBackgroundColor(0xCC1A1A2E.toInt())
            tvTime.setTextColor(0xFF4FC3F7.toInt())
            tvAppName.setTextColor(0xFFFFFFFF.toInt())
        } else {
            cardOverlay.setCardBackgroundColor(0xCCF8F9FA.toInt())
            tvTime.setTextColor(0xFF1565C0.toInt())
            tvAppName.setTextColor(0xFF212121.toInt())
        }

        windowManager.updateViewLayout(overlayView, params)
    }

    // ── Notification ──────────────────────────────────────────────

    private fun startForegroundCompat() {
        val n = buildNotification()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            startForeground(NOTIFICATION_ID, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
        } else {
            startForeground(NOTIFICATION_ID, n)
        }
    }

    private fun createNotificationChannel() {
        val ch = NotificationChannel(
            CHANNEL_ID, "App Usage Tracker",
            NotificationManager.IMPORTANCE_LOW
        ).apply {
            description = "Persistent overlay tracking app usage"; setShowBadge(false)
        }
        getSystemService(NotificationManager::class.java).createNotificationChannel(ch)
    }

    private fun buildNotification(): Notification {
        val tapPi = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE
        )
        val stopPi = PendingIntent.getService(
            this, 1,
            Intent(this, OverlayService::class.java).apply { action = ACTION_STOP },
            PendingIntent.FLAG_IMMUTABLE
        )

        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setContentTitle("Usage Tracker Active")
            .setContentText("Overlay running — tap to manage")
            .setSmallIcon(R.drawable.ic_timer)
            .setContentIntent(tapPi)
            .addAction(0, "Stop", stopPi)
            .setOngoing(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .build()
    }
}
