package com.overlaytracker

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import android.widget.Button
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.launch

class MainActivity : AppCompatActivity() {

    private lateinit var tvOverlayStatus: TextView
    private lateinit var tvUsageStatus: TextView
    private lateinit var btnGrantOverlay: Button
    private lateinit var btnGrantUsage: Button
    private lateinit var btnStartStop: Button
    private lateinit var btnSettings: Button
    private lateinit var btnChooseApps: Button

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)
        padContentForSystemBars()

        tvOverlayStatus = findViewById(R.id.tvOverlayStatus)
        tvUsageStatus = findViewById(R.id.tvUsageStatus)
        btnGrantOverlay = findViewById(R.id.btnGrantOverlay)
        btnGrantUsage = findViewById(R.id.btnGrantUsage)
        btnStartStop = findViewById(R.id.btnStartStop)
        btnSettings = findViewById(R.id.btnSettings)
        btnChooseApps = findViewById(R.id.btnChooseApps)

        btnGrantOverlay.setOnClickListener {
            startActivity(
                Intent(
                    Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                    Uri.parse("package:$packageName")
                )
            )
        }
        btnGrantUsage.setOnClickListener {
            startActivity(Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS))
        }
        btnStartStop.setOnClickListener {
            // The button updates when the service has actually started or
            // stopped (see the collector below), not straight away.
            if (OverlayService.isRunning) OverlayService.stop(this)
            else if (hasAllPermissions()) OverlayService.start(this)
        }
        btnSettings.setOnClickListener {
            startActivity(Intent(this, SettingsActivity::class.java))
        }
        btnChooseApps.setOnClickListener {
            startActivity(Intent(this, ChooseAppsActivity::class.java))
        }

        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                OverlayService.running.collect { updateUI() }
            }
        }
    }

    override fun onResume() {
        super.onResume(); updateUI()
    }

    private fun hasAllPermissions() =
        Settings.canDrawOverlays(this) && hasUsageStatsPermission()

    private fun hasUsageStatsPermission() = AppUsageTracker(this).hasUsageStatsPermission()

    private fun updateUI() {
        val overlayOk = Settings.canDrawOverlays(this)
        val usageOk = hasUsageStatsPermission()
        val running = OverlayService.isRunning

        fun statusColor(ok: Boolean) = getColor(if (ok) R.color.status_ok else R.color.status_error)

        tvOverlayStatus.text = if (overlayOk) "✓ Overlay permission granted" else "✗ Overlay permission required"
        tvOverlayStatus.setTextColor(statusColor(overlayOk))

        tvUsageStatus.text = if (usageOk) "✓ Usage access granted" else "✗ Usage access required"
        tvUsageStatus.setTextColor(statusColor(usageOk))

        btnGrantOverlay.isEnabled = !overlayOk
        btnGrantUsage.isEnabled = !usageOk
        btnStartStop.isEnabled = if (running) true else hasAllPermissions()
        btnStartStop.text = if (running) "Stop Tracker" else "Start Tracker"
    }
}
