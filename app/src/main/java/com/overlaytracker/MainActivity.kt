package com.overlaytracker

import android.app.AppOpsManager
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.os.Process
import android.provider.Settings
import android.widget.Button
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity

class MainActivity : AppCompatActivity() {

    private lateinit var tvOverlayStatus: TextView
    private lateinit var tvUsageStatus: TextView
    private lateinit var btnGrantOverlay: Button
    private lateinit var btnGrantUsage: Button
    private lateinit var btnStartStop: Button
    private lateinit var btnSettings: Button

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        tvOverlayStatus = findViewById(R.id.tvOverlayStatus)
        tvUsageStatus = findViewById(R.id.tvUsageStatus)
        btnGrantOverlay = findViewById(R.id.btnGrantOverlay)
        btnGrantUsage = findViewById(R.id.btnGrantUsage)
        btnStartStop = findViewById(R.id.btnStartStop)
        btnSettings = findViewById(R.id.btnSettings)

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
            if (OverlayService.isRunning) OverlayService.stop(this)
            else if (hasAllPermissions()) OverlayService.start(this)
            updateUI()
        }
        btnSettings.setOnClickListener {
            startActivity(Intent(this, SettingsActivity::class.java))
        }
    }

    override fun onResume() {
        super.onResume(); updateUI()
    }

    private fun hasAllPermissions() =
        Settings.canDrawOverlays(this) && hasUsageStatsPermission()

    private fun hasUsageStatsPermission(): Boolean {
        val appOps = getSystemService(APP_OPS_SERVICE) as AppOpsManager
        return appOps.checkOpNoThrow(
            AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(), packageName
        ) == AppOpsManager.MODE_ALLOWED
    }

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
