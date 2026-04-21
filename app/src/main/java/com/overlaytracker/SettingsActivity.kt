package com.overlaytracker

import android.content.Intent
import android.os.Bundle
import android.widget.Button
import android.widget.CheckBox
import android.widget.SeekBar
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity

class SettingsActivity : AppCompatActivity() {
    private lateinit var settings: OverlaySettings
    private lateinit var seekOpacity: SeekBar
    private lateinit var tvOpacityValue: TextView
    private lateinit var seekSize: SeekBar
    private lateinit var tvSizeValue: TextView
    private lateinit var switchAppName: CheckBox
    private lateinit var switchDarkTheme: CheckBox

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_settings)

        supportActionBar?.setDisplayHomeAsUpEnabled(true)
        title = "Overlay Settings"

        settings = OverlaySettings(applicationContext)

        seekOpacity = findViewById(R.id.seekOpacity)
        tvOpacityValue = findViewById(R.id.tvOpacityValue)
        seekSize = findViewById(R.id.seekSize)
        tvSizeValue = findViewById(R.id.tvSizeValue)
        switchAppName = findViewById(R.id.switchAppName)
        switchDarkTheme = findViewById(R.id.switchDarkTheme)

        loadSettings()
        setupListeners()

        findViewById<Button>(R.id.btnReset).setOnClickListener {
            settings.reset()
            loadSettings()
            broadcast()
        }
    }

    private fun loadSettings() {
        val c = settings.config
        seekOpacity.progress = ((c.opacity - 0.3f) * 100).toInt()
        updateOpacityLabel(c.opacity)
        seekSize.progress = ((c.sizeScale - 0.7f) * 100).toInt()
        updateSizeLabel(c.sizeScale)
        switchAppName.isChecked = c.showAppName
        switchDarkTheme.isChecked = c.darkTheme
    }

    private fun setupListeners() {
        fun simpleListener(onStop: () -> Unit) = object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(sb: SeekBar, p: Int, user: Boolean) {
                when (sb.id) {
                    R.id.seekOpacity -> updateOpacityLabel(0.3f + p / 100f)
                    R.id.seekSize -> updateSizeLabel(0.7f + p / 100f)
                }
            }

            override fun onStartTrackingTouch(sb: SeekBar) {}
            override fun onStopTrackingTouch(sb: SeekBar) = onStop()
        }
        seekOpacity.setOnSeekBarChangeListener(simpleListener(::saveAndBroadcast))
        seekSize.setOnSeekBarChangeListener(simpleListener(::saveAndBroadcast))
        switchAppName.setOnCheckedChangeListener { _, _ -> saveAndBroadcast() }
        switchDarkTheme.setOnCheckedChangeListener { _, _ -> saveAndBroadcast() }
    }

    private fun saveAndBroadcast() {
        settings.config = settings.config.copy(
            opacity = 0.3f + seekOpacity.progress / 100f,
            sizeScale = 0.7f + seekSize.progress / 100f,
            showAppName = switchAppName.isChecked,
            darkTheme = switchDarkTheme.isChecked
        )
        broadcast()
    }

    private fun broadcast() = sendBroadcast(
        Intent(OverlaySettings.ACTION_SETTINGS_CHANGED).apply { `package` = packageName }
    )

    private fun updateOpacityLabel(v: Float) {
        tvOpacityValue.text = "${(v * 100).toInt()}%"
    }

    private fun updateSizeLabel(v: Float) {
        tvSizeValue.text = when {
            v < 0.85f -> "Small"
            v < 1.15f -> "Medium"
            v < 1.35f -> "Large"
            else -> "XL"
        }
    }

    override fun onSupportNavigateUp(): Boolean {
        onBackPressedDispatcher.onBackPressed()
        return true
    }
}
