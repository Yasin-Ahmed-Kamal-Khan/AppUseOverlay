package com.overlaytracker

import android.annotation.SuppressLint
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.ImageView
import android.widget.ProgressBar
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.core.widget.doAfterTextChanged
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.button.MaterialButtonToggleGroup
import com.google.android.material.switchmaterial.SwitchMaterial
import com.google.android.material.textfield.TextInputEditText
import com.google.android.material.textfield.TextInputLayout
import kotlinx.coroutines.launch

/**
 * Lets the user choose, per app, whether the overlay is shown.
 * Switch on = shown (default); switch off = package is in OverlaySettings.hiddenApps.
 */
class ChooseAppsActivity : AppCompatActivity() {

    private lateinit var settings: OverlaySettings

    /** Working copy of the hidden set; saved on every toggle. */
    private val hidden = mutableSetOf<String>()

    /** Every loaded app; the adapter shows the subset matching [query]. */
    private var allApps: List<AppEntry> = emptyList()
    private var query = ""
    private var sortByUsage = false

    private val adapter = AppsAdapter()
    private lateinit var tvCount: TextView
    private lateinit var tvEmpty: TextView
    private lateinit var rv: RecyclerView
    private lateinit var savedBadge: SavedBadge

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_choose_apps)
        supportActionBar?.setDisplayHomeAsUpEnabled(true)

        settings = OverlaySettings(applicationContext)
        hidden += settings.hiddenApps

        rv = findViewById(R.id.rvApps)
        val progress = findViewById<ProgressBar>(R.id.progress)
        val searchLayout = findViewById<TextInputLayout>(R.id.searchLayout)
        val btnSelectAll = findViewById<Button>(R.id.btnSelectAll)
        val btnDeselectAll = findViewById<Button>(R.id.btnDeselectAll)
        tvCount = findViewById(R.id.tvCount)
        tvEmpty = findViewById(R.id.tvEmpty)
        savedBadge = SavedBadge(findViewById(R.id.savedBadge))

        rv.layoutManager = LinearLayoutManager(this)
        rv.adapter = adapter

        findViewById<TextInputEditText>(R.id.etSearch).doAfterTextChanged {
            query = it?.toString().orEmpty().trim()
            applyFilter()
        }
        // Restore the last sort choice, then listen for changes.
        sortByUsage = settings.sortByUsage
        val sortGroup = findViewById<MaterialButtonToggleGroup>(R.id.sortGroup)
        sortGroup.check(if (sortByUsage) R.id.btnSortUsage else R.id.btnSortName)
        sortGroup.addOnButtonCheckedListener { _, checkedId, isChecked ->
            if (!isChecked) return@addOnButtonCheckedListener // ignore the "unchecked" half
            sortByUsage = checkedId == R.id.btnSortUsage
            settings.sortByUsage = sortByUsage
            applyFilter()
            rv.scrollToPosition(0)
        }

        btnSelectAll.setOnClickListener { setShownForListed(true) }
        btnDeselectAll.setOnClickListener { setShownForListed(false) }

        // Load in the background; lifecycleScope cancels this if the screen closes.
        // Search and buttons stay disabled until there is something to act on.
        lifecycleScope.launch {
            allApps = InstalledApps.load(applicationContext)
            applyFilter()
            progress.visibility = View.GONE
            rv.visibility = View.VISIBLE
            searchLayout.isEnabled = true
            btnSelectAll.isEnabled = true
            btnDeselectAll.isEnabled = true
        }
    }

    /**
     * Shows only apps whose name contains the search text (case-insensitive),
     * in the chosen order. [allApps] is already sorted by name, and sortedBy is
     * stable, so apps with equal usage stay in name order.
     */
    private fun applyFilter() {
        val matching = if (query.isEmpty()) allApps
        else allApps.filter { it.label.contains(query, ignoreCase = true) }
        val listed = if (sortByUsage) matching.sortedByDescending { it.todayUsageMs }
        else matching
        adapter.apps = listed

        tvCount.text = if (query.isEmpty()) "${allApps.size} apps"
        else "Showing ${listed.size} of ${allApps.size} apps"
        tvEmpty.visibility = if (listed.isEmpty() && query.isNotEmpty()) View.VISIBLE else View.GONE
    }

    private fun setShown(packageName: String, shown: Boolean) {
        if (shown) hidden -= packageName else hidden += packageName
        save()
    }

    /** Select all / Deselect all: applies only to the apps currently listed. */
    private fun setShownForListed(shown: Boolean) {
        val packages = adapter.apps.map { it.packageName }
        if (shown) hidden -= packages.toSet() else hidden += packages
        save()
        adapter.refresh()
    }

    private fun save() {
        settings.hiddenApps = hidden
        OverlaySettings.notifyChanged(this)
        savedBadge.show()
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
                refresh()
            }

        /** Re-binds every row, e.g. after the list or many switches change at once. */
        @SuppressLint("NotifyDataSetChanged")
        fun refresh() = notifyDataSetChanged()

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
