package com.overlaytracker

import android.app.*
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ServiceInfo
import android.content.res.Configuration
import android.graphics.PixelFormat
import android.graphics.Rect
import android.hardware.display.DisplayManager
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import android.view.*
import android.widget.ImageView
import android.widget.TextView
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

class OverlayService : Service() {

    companion object {
        private const val CHANNEL_ID = "overlay_tracker"
        private const val NOTIFICATION_ID = 1001
        private const val ACTION_STOP = "ACTION_STOP"

        private val runningState = MutableStateFlow(false)

        /**
         * Whether the service is running: set in onCreate/onDestroy. Starting
         * and stopping are asynchronous, so MainActivity observes this rather
         * than checking it straight after calling start()/stop(). It also picks
         * up stops from the notification's Stop action.
         */
        val running: StateFlow<Boolean> = runningState.asStateFlow()

        val isRunning: Boolean get() = runningState.value

        fun start(context: Context) =
            ContextCompat.startForegroundService(context, Intent(context, OverlayService::class.java))

        fun stop(context: Context) =
            context.stopService(Intent(context, OverlayService::class.java))
    }

    // ── Core components ───────────────────────────────────────────
    /**
     * Context the overlay window lives in. On Android 11+ this is a window
     * context tied to the display, which reports the real current screen size
     * (including after rotation); earlier versions use the service itself.
     */
    private lateinit var uiContext: Context
    private lateinit var windowManager: WindowManager
    private lateinit var overlayView: View
    private lateinit var params: WindowManager.LayoutParams
    private lateinit var settings: OverlaySettings
    private lateinit var tracker: AppUsageTracker
    private val handler = Handler(Looper.getMainLooper())

    // ── Overlay view refs ─────────────────────────────────────────
    private lateinit var tvAppName: TextView
    private lateinit var tvTime: TextView
    private lateinit var tvOpens: TextView

    // ── Tick state (avoids queryEvents on every second) ───────────
    private var displayMs = 0L
    private var lastSyncMs = 0L
    private var syncedApp = ""

    /** Cached copy of the hidden-apps setting; refreshed in applySettings(). */
    private var hiddenApps: Set<String> = emptySet()

    /** Cached position fractions (see OverlayConfig); refreshed in applySettings(). */
    private var posXFrac = 0f
    private var posYFrac = 0f

    // ── Runnables & receivers ─────────────────────────────────────
    private val tickRunnable = object : Runnable {
        override fun run() {
            tick(); handler.postDelayed(this, 1000)
        }
    }

    /**
     * Stops the 1-second tick while the screen is off (nobody can see the
     * overlay, so the usage queries would be wasted battery) and restarts it,
     * with a fresh usage sync, when the screen comes back on.
     */
    private val screenReceiver = object : BroadcastReceiver() {
        override fun onReceive(ctx: Context, intent: Intent) {
            when (intent.action) {
                Intent.ACTION_SCREEN_OFF -> stopTicking()
                Intent.ACTION_SCREEN_ON -> startTicking()
            }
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
        runningState.value = true
        uiContext = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val display = getSystemService(DisplayManager::class.java)
                .getDisplay(Display.DEFAULT_DISPLAY)
            val type = WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                createWindowContext(display, type, null)
            } else {
                // Android 11 only has createWindowContext(type, options), and a
                // service has no display, so attach one first.
                createDisplayContext(display).createWindowContext(type, null)
            }
        } else {
            this
        }
        windowManager = uiContext.getSystemService(WindowManager::class.java)
        settings = OverlaySettings(this)
        tracker = AppUsageTracker(this)

        createNotificationChannel()
        startForegroundCompat()

        ContextCompat.registerReceiver(
            this, settingsReceiver,
            IntentFilter(OverlaySettings.ACTION_SETTINGS_CHANGED),
            ContextCompat.RECEIVER_NOT_EXPORTED
        )

        // Screen on/off are system broadcasts, which are still delivered to a
        // NOT_EXPORTED receiver.
        ContextCompat.registerReceiver(
            this, screenReceiver,
            IntentFilter().apply {
                addAction(Intent.ACTION_SCREEN_OFF)
                addAction(Intent.ACTION_SCREEN_ON)
            },
            ContextCompat.RECEIVER_NOT_EXPORTED
        )

        setupOverlay()
        // Usually on (started from the app), but may be off when started at boot.
        if (getSystemService(PowerManager::class.java).isInteractive) startTicking()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            stopSelf(); return START_NOT_STICKY
        }
        return START_STICKY
    }

    /** Rotation (or a screen-size change): re-place the overlay in the new area. */
    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        if (::overlayView.isInitialized) overlayView.post { placeOverlay() }
    }

    override fun onDestroy() {
        super.onDestroy()
        runningState.value = false
        stopTicking()
        unregisterReceiver(screenReceiver)
        unregisterReceiver(settingsReceiver)
        if (::overlayView.isInitialized) windowManager.removeView(overlayView)
    }

    private fun startTicking() {
        handler.removeCallbacks(tickRunnable) // never run two tick loops
        lastSyncMs = 0L // usage may have changed while paused: resync on the first tick
        handler.post(tickRunnable)
    }

    private fun stopTicking() = handler.removeCallbacks(tickRunnable)

    // ── Overlay setup ─────────────────────────────────────────────

    private fun setupOverlay() {
        overlayView = LayoutInflater.from(uiContext).inflate(R.layout.overlay_view, null)
        tvAppName = overlayView.findViewById(R.id.tvAppName)
        tvTime = overlayView.findViewById(R.id.tvTime)
        tvOpens = overlayView.findViewById(R.id.tvOpens)

        // x/y are plain screen coordinates: we work out the safe area ourselves
        // (overlaySafeArea), so tell Android not to shift the window for system
        // bars or the cutout. FLAG_LAYOUT_NO_LIMITS was removed: it allowed the
        // window to sit off-screen.
        params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                    WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                    WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                fitInsetsTypes = 0
                layoutInDisplayCutoutMode =
                    WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
            } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                layoutInDisplayCutoutMode =
                    WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
            }
        }

        setupDrag()

        overlayView.findViewById<ImageView>(R.id.btnSettings).setOnClickListener {
            // Reuse an open Settings screen instead of stacking another copy:
            // SINGLE_TOP does nothing if it's already showing, CLEAR_TOP returns
            // to it if it's further back.
            startActivity(Intent(this, SettingsActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or
                    Intent.FLAG_ACTIVITY_CLEAR_TOP or
                    Intent.FLAG_ACTIVITY_SINGLE_TOP
            })
        }

        // Whenever the overlay's size changes (size setting, app name length,
        // first layout), re-place it so it stays in position and on screen.
        // Posted, because moving the window from inside a layout pass isn't allowed.
        overlayView.addOnLayoutChangeListener { _, l, t, r, b, oldL, oldT, oldR, oldB ->
            if (r - l != oldR - oldL || b - t != oldB - oldT) overlayView.post { placeOverlay() }
        }

        windowManager.addView(overlayView, params)
        applySettings()
    }

    // ── Positioning ───────────────────────────────────────────────

    /**
     * Moves the window to the saved fractional position within the safe area.
     * Because the position is a fraction of the space the overlay can move in,
     * the result is always fully on screen.
     */
    private fun placeOverlay() {
        val w = overlayView.width
        val h = overlayView.height
        if (w == 0 || h == 0) return // hidden or not laid out yet

        val area = overlaySafeArea(uiContext, windowManager)
        params.x = area.left + (posXFrac * (area.width() - w).coerceAtLeast(0)).roundToInt()
        params.y = area.top + (posYFrac * (area.height() - h).coerceAtLeast(0)).roundToInt()
        windowManager.updateViewLayout(overlayView, params)
    }

    /** Converts a window position back into fractions of the movable space. */
    private fun fractionsFor(x: Int, y: Int, area: Rect): Pair<Float, Float> {
        val travelX = area.width() - overlayView.width
        val travelY = area.height() - overlayView.height
        val fx = if (travelX > 0) (x - area.left).toFloat() / travelX else 0f
        val fy = if (travelY > 0) (y - area.top).toFloat() / travelY else 0f
        return fx.coerceIn(0f, 1f) to fy.coerceIn(0f, 1f)
    }

    private fun setupDrag() {
        var initX = 0;
        var initY = 0
        var initTouchX = 0f;
        var initTouchY = 0f
        var dragging = false
        var area = Rect()

        overlayView.setOnTouchListener { v, event ->
            when (event.action) {
                MotionEvent.ACTION_DOWN -> {
                    initX = params.x; initY = params.y
                    initTouchX = event.rawX; initTouchY = event.rawY
                    area = overlaySafeArea(uiContext, windowManager)
                    dragging = false; true
                }

                MotionEvent.ACTION_MOVE -> {
                    val dx = (event.rawX - initTouchX).toInt()
                    val dy = (event.rawY - initTouchY).toInt()
                    if (abs(dx) > 5 || abs(dy) > 5) dragging = true
                    if (dragging) {
                        // Clamp so it can't be dragged off screen or under the bars.
                        val maxX = (area.right - overlayView.width).coerceAtLeast(area.left)
                        val maxY = (area.bottom - overlayView.height).coerceAtLeast(area.top)
                        params.x = (initX + dx).coerceIn(area.left, maxX)
                        params.y = (initY + dy).coerceIn(area.top, maxY)
                        windowManager.updateViewLayout(overlayView, params)
                    }
                    true
                }

                MotionEvent.ACTION_UP -> {
                    if (dragging) {
                        // Save the dragged position as fractions of the movable space.
                        val (fx, fy) = fractionsFor(params.x, params.y, area)
                        posXFrac = fx; posYFrac = fy
                        settings.config = settings.config.copy(posXFrac = fx, posYFrac = fy)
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

        // Hide the overlay window in apps the user has switched off, and in this
        // app's own screens (where it would only cover the settings, which have
        // their own preview). A GONE root view also makes the window
        // untouchable, so it can't block taps.
        if (app in hiddenApps || app == packageName) {
            overlayView.visibility = View.GONE
            syncedApp = "" // force a fresh usage query when we're shown again
            return
        }
        overlayView.visibility = View.VISIBLE

        val appChanged = app != syncedApp
        val stale = now - lastSyncMs >= 30_000L

        if (appChanged || stale) {
            // Opens only change when you switch apps, so they're refreshed here,
            // on syncs; the time ticks up locally in between.
            val usage = tracker.getTodayUsage(app)
            displayMs = usage.timeMs
            tvOpens.text = tracker.formatOpens(usage.opens)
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
        posXFrac = cfg.posXFrac
        posYFrac = cfg.posYFrac

        applyOverlayStyle(overlayView, cfg)
        windowManager.updateViewLayout(overlayView, params)
        overlayView.post { placeOverlay() } // e.g. after "Reset", which resets the position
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
            CHANNEL_ID, "Screen Time Overlay",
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
            .setContentTitle("Screen Time Overlay")
            .setContentText("Overlay running — tap to manage")
            .setSmallIcon(R.drawable.ic_timer)
            .setContentIntent(tapPi)
            .addAction(0, "Stop", stopPi)
            .setOngoing(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .build()
    }
}
