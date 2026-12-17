package com.h1161.driver.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.widget.AdapterView
import android.widget.ArrayAdapter
import android.widget.LinearLayout
import android.widget.SeekBar
import android.widget.Spinner
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import com.h1161.driver.R
import com.h1161.driver.config.DeviceProfile
import com.h1161.driver.config.ProfileStore
import com.h1161.driver.databinding.ActivityConfigBinding
import com.h1161.driver.input.CoordinateMapper

/**
 * Stage 08-09 Configuration UI:
 * Configures pointer mapping mode, sensitivity, touch strip behavior,
 * Pen B1/B2 bindings, and K1-K10 express key shortcuts with live persistence and JSON export.
 */
class ConfigActivity : AppCompatActivity() {

    private lateinit var binding: ActivityConfigBinding
    private lateinit var profileStore: ProfileStore

    private val rotationOptions = listOf(
        0 to "0° — Standard (Right-Handed, K1–K10 Left)",
        180 to "180° — Left-Handed (K1–K10 Right)",
        90 to "90° — Portrait (K1–K10 Top)",
        270 to "270° — Portrait (K1–K10 Bottom)"
    )
    private val stripModes = DeviceProfile.TouchStripMode.entries
    private val allPresets = DeviceProfile.ActionPreset.entries
    private val keyOnlyPresets = allPresets.filter {
        it.type == DeviceProfile.ActionType.NONE || it.type == DeviceProfile.ActionType.KEYBOARD
    }

    private val keySpinners = LinkedHashMap<String, Spinner>()
    private var suppressRotationAutoToggle = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityConfigBinding.inflate(layoutInflater)
        setContentView(binding.root)

        profileStore = ProfileStore(this)
        binding.configToolbar.setNavigationOnClickListener { finish() }
        setupSpinners()
        setupListeners()
        applyProfileToUi(profileStore.load())
    }

    private fun setupSpinners() {
        binding.rotationSpinner.adapter = ArrayAdapter(
            this,
            android.R.layout.simple_spinner_dropdown_item,
            rotationOptions.map { it.second }
        )

        binding.touchStripSpinner.adapter = ArrayAdapter(
            this,
            android.R.layout.simple_spinner_dropdown_item,
            stripModes.map { it.label }
        )

        val penAdapter = ArrayAdapter(
            this,
            android.R.layout.simple_spinner_dropdown_item,
            allPresets.map { it.label }
        )
        binding.penB1Spinner.adapter = penAdapter
        binding.penB2Spinner.adapter = ArrayAdapter(
            this,
            android.R.layout.simple_spinner_dropdown_item,
            allPresets.map { it.label }
        )

        binding.keysContainer.removeAllViews()
        keySpinners.clear()
        val density = resources.displayMetrics.density
        val padH = (10 * density).toInt()
        val rowPadV = (5 * density).toInt()
        val spinnerHeight = (42 * density).toInt()
        val labelWidth = (56 * density).toInt()
        val secondaryColor = ContextCompat.getColor(this, R.color.text_secondary)

        for (i in 1..10) {
            val keyName = "K$i"
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(0, rowPadV, 0, rowPadV)
            }
            val label = TextView(this).apply {
                text = keyName
                width = labelWidth
                setTextColor(secondaryColor)
                setTypeface(null, android.graphics.Typeface.BOLD)
            }
            val spinner = Spinner(this).apply {
                layoutParams = LinearLayout.LayoutParams(0, spinnerHeight, 1f)
                setBackgroundResource(R.drawable.bg_recessed_log)
                setPadding(padH, 0, padH, 0)
                adapter = ArrayAdapter(
                    this@ConfigActivity,
                    android.R.layout.simple_spinner_dropdown_item,
                    keyOnlyPresets.map { it.label }
                )
            }
            row.addView(label)
            row.addView(spinner)
            binding.keysContainer.addView(row)
            keySpinners[keyName] = spinner
        }
    }

    private fun setupListeners() {
        binding.rotationSpinner.onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
            override fun onItemSelected(parent: AdapterView<*>?, view: View?, position: Int, id: Long) {
                if (suppressRotationAutoToggle) return
                val degrees = rotationOptions[position].first
                if (degrees == 180) {
                    binding.invertKeysCheckBox.isChecked = true
                } else if (degrees == 0) {
                    binding.invertKeysCheckBox.isChecked = false
                }
            }

            override fun onNothingSelected(parent: AdapterView<*>?) = Unit
        }

        binding.pointerModeGroup.setOnCheckedChangeListener { _, checkedId ->
            val isRelative = checkedId == binding.modeRelativeRadio.id
            binding.sensitivitySeekBar.isEnabled = isRelative
            binding.sensitivityLabel.alpha = if (isRelative) 1.0f else 0.5f
        }

        binding.sensitivitySeekBar.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(seekBar: SeekBar?, progress: Int, fromUser: Boolean) {
                val pct = 25 + progress
                binding.sensitivityLabel.text = "Relative Sensitivity: $pct%"
            }

            override fun onStartTrackingTouch(seekBar: SeekBar?) = Unit
            override fun onStopTrackingTouch(seekBar: SeekBar?) = Unit
        })

        binding.saveProfileButton.setOnClickListener {
            val profile = readProfileFromUi()
            profileStore.save(profile)
            Toast.makeText(this, "Profile saved and applied live.", Toast.LENGTH_SHORT).show()
        }

        binding.exportJsonButton.setOnClickListener {
            val profile = readProfileFromUi()
            profileStore.save(profile)
            val file = runCatching { profileStore.exportToFile(profile) }.getOrNull()
            val clipboard = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
            clipboard.setPrimaryClip(ClipData.newPlainText("H1161 Profile JSON", profile.toJson()))
            val msg = if (file != null) {
                "Copied JSON & saved to ${file.name}"
            } else {
                "Copied JSON to clipboard."
            }
            Toast.makeText(this, msg, Toast.LENGTH_LONG).show()
        }

        binding.resetDefaultsButton.setOnClickListener {
            val defaults = DeviceProfile()
            profileStore.save(defaults)
            applyProfileToUi(defaults)
            Toast.makeText(this, "Reset to default H1161 profile.", Toast.LENGTH_SHORT).show()
        }
    }

    private fun applyProfileToUi(profile: DeviceProfile) {
        when (profile.pointerMode) {
            CoordinateMapper.Mode.ABSOLUTE -> binding.modeAbsoluteRadio.isChecked = true
            CoordinateMapper.Mode.PROPORTIONAL -> binding.modeProportionalRadio.isChecked = true
            CoordinateMapper.Mode.RELATIVE -> binding.modeRelativeRadio.isChecked = true
        }

        val pct = (profile.pointerSensitivity * 100).toInt().coerceIn(25, 300)
        binding.sensitivitySeekBar.progress = pct - 25
        binding.sensitivityLabel.text = "Relative Sensitivity: $pct%"
        val isRelative = profile.pointerMode == CoordinateMapper.Mode.RELATIVE
        binding.sensitivitySeekBar.isEnabled = isRelative
        binding.sensitivityLabel.alpha = if (isRelative) 1.0f else 0.5f

        suppressRotationAutoToggle = true
        val rotIdx = rotationOptions.indexOfFirst { it.first == profile.rotationDegrees }.coerceAtLeast(0)
        binding.rotationSpinner.setSelection(rotIdx, false)
        binding.invertKeysCheckBox.isChecked = profile.invertKeyOrder
        binding.autoStartCheckBox.isChecked = profile.autoStartOnUsbAttach
        binding.rotationSpinner.post { suppressRotationAutoToggle = false }

        binding.touchStripSpinner.setSelection(stripModes.indexOf(profile.touchStripMode).coerceAtLeast(0))

        val b1Idx = allPresets.indexOfFirst { it.id == profile.penB1Action }.coerceAtLeast(0)
        val b2Idx = allPresets.indexOfFirst { it.id == profile.penB2Action }.coerceAtLeast(0)
        binding.penB1Spinner.setSelection(b1Idx)
        binding.penB2Spinner.setSelection(b2Idx)

        for ((keyName, spinner) in keySpinners) {
            val actionId = profile.keyBindings[keyName]
            val idx = keyOnlyPresets.indexOfFirst { it.id == actionId }.coerceAtLeast(0)
            spinner.setSelection(idx)
        }
    }

    private fun readProfileFromUi(): DeviceProfile {
        val mode = when (binding.pointerModeGroup.checkedRadioButtonId) {
            binding.modeProportionalRadio.id -> CoordinateMapper.Mode.PROPORTIONAL
            binding.modeRelativeRadio.id -> CoordinateMapper.Mode.RELATIVE
            else -> CoordinateMapper.Mode.ABSOLUTE
        }
        val sensitivity = (25 + binding.sensitivitySeekBar.progress) / 100f
        val rotationDegrees = rotationOptions[binding.rotationSpinner.selectedItemPosition].first
        val invertKeys = binding.invertKeysCheckBox.isChecked
        val autoStart = binding.autoStartCheckBox.isChecked
        val stripMode = stripModes[binding.touchStripSpinner.selectedItemPosition]
        val b1Action = allPresets[binding.penB1Spinner.selectedItemPosition].id
        val b2Action = allPresets[binding.penB2Spinner.selectedItemPosition].id

        val bindings = LinkedHashMap<String, String>()
        for ((keyName, spinner) in keySpinners) {
            bindings[keyName] = keyOnlyPresets[spinner.selectedItemPosition].id
        }

        return DeviceProfile(
            name = "H1161 Custom",
            pointerMode = mode,
            pointerSensitivity = sensitivity,
            rotationDegrees = rotationDegrees,
            invertKeyOrder = invertKeys,
            autoStartOnUsbAttach = autoStart,
            touchStripMode = stripMode,
            penB1Action = b1Action,
            penB2Action = b2Action,
            keyBindings = bindings
        )
    }
}
