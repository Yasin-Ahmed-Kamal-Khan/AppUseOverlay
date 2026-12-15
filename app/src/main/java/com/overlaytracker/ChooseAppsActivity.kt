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
    private var sort = AppSort.NAME

    /** Which toggle button represents each sort order. */
    private val sortButtons = mapOf(
        AppSort.NAME to R.id.btnSortName,
        AppSort.TODAY to R.id.btnSortToday,
        AppSort.LAST_7_DAYS to R.id.btnSort7Days,
    )

    private val adapter = AppsAdapter()
    private lateinit var tvCount: TextView
    private lateinit var tvEmpty: TextView
    private lateinit var rv: RecyclerView
    private lateinit var savedBadge: SavedBadge

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_choose_apps)
        padContentForSystemBars()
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
        sort = settings.appSort
        val sortGroup = findViewById<MaterialButtonToggleGroup>(R.id.sortGroup)
        sortGroup.check(sortButtons.getValue(sort))
        sortGroup.addOnButtonCheckedListener { _, checkedId, isChecked ->
            if (!isChecked) return@addOnButtonCheckedListener // ignore the "unchecked" half
            sort = sortButtons.entries.first { it.value == checkedId }.key
            settings.appSort = sort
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
     * in the chosen order. [allApps] is already sorted by name, and sortedByDescending is
     * stable, so apps with equal usage stay in name order.
     */
    private fun applyFilter() {
        val matching = if (query.isEmpty()) allApps
        else allApps.filter { it.label.contains(query, ignoreCase = true) }
        val listed = when (sort) {
            AppSort.NAME -> matching
            AppSort.TODAY -> matching.sortedByDescending { it.todayUsageMs }
            AppSort.LAST_7_DAYS -> matching.sortedByDescending { it.last7DaysUsageMs }
        }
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
            holder.usage.text = formatUsage(app)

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

    /** e.g. "Not used in 7 days", "Not used today · 2h 10m in 7 days", "12m today · 1h 05m in 7 days". */
    private fun formatUsage(app: AppEntry): String {
        if (app.last7DaysUsageMs == 0L) return "Not used in 7 days"
        val today = if (app.todayUsageMs == 0L) "Not used today"
        else "${formatDuration(app.todayUsageMs)} today"
        return "$today · ${formatDuration(app.last7DaysUsageMs)} in 7 days"
    }

    /** e.g. "<1m", "12m", "1h 05m". */
    private fun formatDuration(ms: Long): String {
        val totalMin = ms / 60_000
        return when {
            totalMin == 0L -> "<1m"
            totalMin < 60 -> "${totalMin}m"
            else -> "%dh %02dm".format(totalMin / 60, totalMin % 60)
        }
    }
}
