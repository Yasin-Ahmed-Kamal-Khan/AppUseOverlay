package com.overlaytracker

import android.annotation.SuppressLint
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.ProgressBar
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.switchmaterial.SwitchMaterial
import kotlinx.coroutines.launch

/**
 * Lets the user choose, per app, whether the overlay is shown.
 * Switch on = shown (default); switch off = package is in OverlaySettings.hiddenApps.
 */
class ChooseAppsActivity : AppCompatActivity() {

    private lateinit var settings: OverlaySettings

    /** Working copy of the hidden set; saved on every toggle. */
    private val hidden = mutableSetOf<String>()

    private val adapter = AppsAdapter()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_choose_apps)
        supportActionBar?.setDisplayHomeAsUpEnabled(true)

        settings = OverlaySettings(applicationContext)
        hidden += settings.hiddenApps

        val rv = findViewById<RecyclerView>(R.id.rvApps)
        val progress = findViewById<ProgressBar>(R.id.progress)
        rv.layoutManager = LinearLayoutManager(this)
        rv.adapter = adapter

        // Load in the background; lifecycleScope cancels this if the screen closes.
        lifecycleScope.launch {
            adapter.apps = InstalledApps.load(applicationContext)
            progress.visibility = View.GONE
            rv.visibility = View.VISIBLE
        }
    }

    private fun setShown(packageName: String, shown: Boolean) {
        if (shown) hidden -= packageName else hidden += packageName
        settings.hiddenApps = hidden
        OverlaySettings.notifyChanged(this)
    }

    override fun onSupportNavigateUp(): Boolean {
        onBackPressedDispatcher.onBackPressed()
        return true
    }

    // ── List adapter ──────────────────────────────────────────────

    private inner class AppsAdapter : RecyclerView.Adapter<AppViewHolder>() {
        var apps: List<AppEntry> = emptyList()
            set(value) {
                field = value
                @SuppressLint("NotifyDataSetChanged") // whole list replaced at once
                notifyDataSetChanged()
            }

        override fun getItemCount() = apps.size

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int) = AppViewHolder(
            LayoutInflater.from(parent.context).inflate(R.layout.item_app, parent, false)
        )

        override fun onBindViewHolder(holder: AppViewHolder, position: Int) {
            val app = apps[position]
            holder.icon.setImageDrawable(app.icon)
            holder.label.text = app.label
            holder.usage.text = formatUsage(app.todayUsageMs)

            // Rows are recycled: clear the old listener before setting the
            // checked state, or it would fire for the previous app.
            holder.switch.setOnCheckedChangeListener(null)
            holder.switch.isChecked = app.packageName !in hidden
            holder.switch.setOnCheckedChangeListener { _, checked ->
                setShown(app.packageName, checked)
            }
            // Tapping anywhere on the row toggles the switch.
            holder.itemView.setOnClickListener { holder.switch.toggle() }
        }
    }

    private class AppViewHolder(view: View) : RecyclerView.ViewHolder(view) {
        val icon: ImageView = view.findViewById(R.id.ivIcon)
        val label: TextView = view.findViewById(R.id.tvLabel)
        val usage: TextView = view.findViewById(R.id.tvUsage)
        val switch: SwitchMaterial = view.findViewById(R.id.switchShow)
    }

    /** e.g. "Not used today", "Under 1m today", "12m today", "1h 05m today". */
    private fun formatUsage(ms: Long): String {
        val totalMin = ms / 60_000
        return when {
            ms == 0L -> "Not used today"
            totalMin == 0L -> "Under 1m today"
            totalMin < 60 -> "${totalMin}m today"
            else -> "%dh %02dm today".format(totalMin / 60, totalMin % 60)
        }
    }
}
