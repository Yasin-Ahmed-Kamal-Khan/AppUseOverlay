package com.overlaytracker

import android.os.Bundle
import android.view.View
import android.widget.Button
import android.widget.CheckBox
import android.widget.SeekBar
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity

class SettingsActivity : AppCompatActivity() {

    companion object {
        /** Overlay size presets, in percent. The slider position is the index. */
        private val SIZE_PRESETS = (60..150 step 10).toList()

        /**
         * Slider position for a saved scale. Saved values from the old
         * free-moving slider (e.g. 1.07) snap to the nearest preset.
         */
        private fun sizeIndexFor(scale: Float): Int {
            val pct = scale * 100
            return SIZE_PRESETS.indices.minBy { kotlin.math.abs(SIZE_PRESETS[it] - pct) }
        }

        private fun sizeScaleAt(index: Int) = SIZE_PRESETS[index] / 100f
    }

    private lateinit var settings: OverlaySettings
    private lateinit var seekOpacity: SeekBar
    private lateinit var tvOpacityValue: TextView
    private lateinit var seekSize: SeekBar
    private lateinit var tvSizeValue: TextView
    private lateinit var switchAppName: CheckBox
    private lateinit var switchOpens: CheckBox
    private lateinit var switchDarkTheme: CheckBox
    private lateinit var preview: View
    private lateinit var savedBadge: SavedBadge

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_settings)
        padContentForSystemBars()

        supportActionBar?.setDisplayHomeAsUpEnabled(true)
        title = "Overlay Settings"

        settings = OverlaySettings(applicationContext)

        seekOpacity = findViewById(R.id.seekOpacity)
        tvOpacityValue = findViewById(R.id.tvOpacityValue)
        seekSize = findViewById(R.id.seekSize)
        tvSizeValue = findViewById(R.id.tvSizeValue)
        switchAppName = findViewById(R.id.switchAppName)
        switchOpens = findViewById(R.id.switchOpens)
        switchDarkTheme = findViewById(R.id.switchDarkTheme)

        // The preview is an <include> of overlay_view, whose root is cardOverlay.
        preview = findViewById(R.id.cardOverlay)
        savedBadge = SavedBadge(findViewById(R.id.savedBadge))
        preview.findViewById<TextView>(R.id.tvAppName).text = "Example App"
        preview.findViewById<TextView>(R.id.tvTime).text = "01:23:45"
        preview.findViewById<TextView>(R.id.tvOpens).text = "Opened 7 times"

        loadSettings()
        setupListeners()

        findViewById<Button>(R.id.btnReset).setOnClickListener {
            settings.reset()
            loadSettings()
            broadcast()
            savedBadge.show()
        }
    }

    private fun loadSettings() {
        val c = settings.config
        seekOpacity.progress = ((c.opacity - 0.3f) * 100).toInt()
        updateOpacityLabel(c.opacity)
        seekSize.progress = sizeIndexFor(c.sizeScale)
        updateSizeLabel(sizeScaleAt(seekSize.progress))
        switchAppName.isChecked = c.showAppName
        switchOpens.isChecked = c.showOpens
        switchDarkTheme.isChecked = c.darkTheme
        updatePreview()
    }

    /** The options as currently set on screen (may not be saved yet). */
    private fun currentConfig() = settings.config.copy(
        opacity = 0.3f + seekOpacity.progress / 100f,
        sizeScale = sizeScaleAt(seekSize.progress),
        showAppName = switchAppName.isChecked,
        showOpens = switchOpens.isChecked,
        darkTheme = switchDarkTheme.isChecked
    )

    private fun updatePreview() = applyOverlayStyle(preview, currentConfig())

    private fun setupListeners() {
        fun simpleListener(onStop: () -> Unit) = object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(sb: SeekBar, p: Int, user: Boolean) {
                when (sb.id) {
                    R.id.seekOpacity -> updateOpacityLabel(0.3f + p / 100f)
                    R.id.seekSize -> updateSizeLabel(sizeScaleAt(p))
                }
                updatePreview() // live while dragging; saving waits for release
            }

            override fun onStartTrackingTouch(sb: SeekBar) {}
            override fun onStopTrackingTouch(sb: SeekBar) = onStop()
        }
        seekOpacity.setOnSeekBarChangeListener(simpleListener(::saveAndBroadcast))
        seekSize.setOnSeekBarChangeListener(simpleListener(::saveAndBroadcast))
        switchAppName.setOnCheckedChangeListener { _, _ -> saveAndBroadcast() }
        switchOpens.setOnCheckedChangeListener { _, _ -> saveAndBroadcast() }
        switchDarkTheme.setOnCheckedChangeListener { _, _ -> saveAndBroadcast() }
    }

    private fun saveAndBroadcast() {
        settings.config = currentConfig()
        updatePreview()
        broadcast()
        savedBadge.show()
    }

    private fun broadcast() = OverlaySettings.notifyChanged(this)

    private fun updateOpacityLabel(v: Float) {
        tvOpacityValue.text = "${(v * 100).toInt()}%"
    }

    private fun updateSizeLabel(v: Float) {
        tvSizeValue.text = "${Math.round(v * 100)}%"
    }

    override fun onSupportNavigateUp(): Boolean {
        onBackPressedDispatcher.onBackPressed()
        return true
    }
}
