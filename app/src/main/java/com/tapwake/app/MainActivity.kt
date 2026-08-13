package com.tapwake.app

import android.Manifest
import android.app.AlertDialog
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.widget.Button
import android.widget.SeekBar
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import rikka.shizuku.Shizuku

class MainActivity : AppCompatActivity() {

    private lateinit var shizukuStatusLabel: TextView

    private val permissionResultListener =
        Shizuku.OnRequestPermissionResultListener { requestCode, grantResult ->
            if (requestCode == ShizukuCommandExecutor.PERMISSION_REQUEST_CODE) {
                runOnUiThread { updateShizukuStatus() }
            }
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        shizukuStatusLabel = findViewById(R.id.shizukuStatusLabel)
        val shizukuButton = findViewById<Button>(R.id.shizukuButton)
        val accessibilityButton = findViewById<Button>(R.id.accessibilityButton)
        val tapCountLabel = findViewById<TextView>(R.id.tapCountLabel)
        val tapCountSeek = findViewById<SeekBar>(R.id.tapCountSeek)
        val startButton = findViewById<Button>(R.id.startButton)
        val stopButton = findViewById<Button>(R.id.stopButton)
        val batteryButton = findViewById<Button>(R.id.batteryButton)
        val powerButton = findViewById<Button>(R.id.powerButton)
        val restartButton = findViewById<Button>(R.id.restartButton)

        val prefs = getSharedPreferences(Prefs.NAME, MODE_PRIVATE)
        val savedTaps = prefs.getInt(Prefs.TAP_COUNT, 2)
        tapCountSeek.max = 3
        tapCountSeek.progress = savedTaps - 2
        tapCountLabel.text = "Taps required: $savedTaps"

        tapCountSeek.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(seekBar: SeekBar?, progress: Int, fromUser: Boolean) {
                val taps = progress + 2
                tapCountLabel.text = "Taps required: $taps"
                prefs.edit().putInt(Prefs.TAP_COUNT, taps).apply()
            }
            override fun onStartTrackingTouch(seekBar: SeekBar?) {}
            override fun onStopTrackingTouch(seekBar: SeekBar?) {}
        })

        shizukuButton.setOnClickListener {
            if (!ShizukuCommandExecutor.isShizukuAvailable()) {
                Toast.makeText(
                    this,
                    "Shizuku isn't running. Open the Shizuku app and start the service first.",
                    Toast.LENGTH_LONG
                ).show()
            } else if (ShizukuCommandExecutor.hasPermission()) {
                Toast.makeText(this, "Shizuku permission already granted", Toast.LENGTH_SHORT).show()
            } else {
                ShizukuCommandExecutor.requestPermission()
            }
        }

        accessibilityButton.setOnClickListener {
            startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
            Toast.makeText(this, "Enable \"Tap Wake\" in the list, then come back", Toast.LENGTH_LONG).show()
        }

        startButton.setOnClickListener {
            requestNotificationPermissionIfNeeded()
            startForegroundService(Intent(this, TapWakeService::class.java))
            Toast.makeText(this, "Tap-to-wake service started", Toast.LENGTH_SHORT).show()
        }

        stopButton.setOnClickListener {
            stopService(Intent(this, TapWakeService::class.java))
            Toast.makeText(this, "Service stopped", Toast.LENGTH_SHORT).show()
        }

        batteryButton.setOnClickListener {
            val intent = Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS)
            intent.data = Uri.parse("package:$packageName")
            startActivity(intent)
        }

        // Short press = real power-button toggle. Long press = our own dialog
        // instead of trying to hold open the OEM's flaky global-actions menu.
        powerButton.setOnClickListener {
            if (!ShizukuCommandExecutor.shortPressPower()) {
                Toast.makeText(this, "Failed -- check Shizuku permission above", Toast.LENGTH_SHORT).show()
            }
        }
        powerButton.setOnLongClickListener {
            showPowerMenu()
            true
        }

        restartButton.setOnClickListener {
            confirmAndRun("Restart the phone now?", "reboot")
        }

        Shizuku.addRequestPermissionResultListener(permissionResultListener)
    }

    private fun showPowerMenu() {
        AlertDialog.Builder(this)
            .setTitle("Power")
            .setItems(arrayOf("Restart", "Power off")) { _, which ->
                when (which) {
                    0 -> confirmAndRun("Restart the phone now?", "reboot")
                    1 -> confirmAndRun("Power off the phone now?", "reboot", "-p")
                }
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun confirmAndRun(message: String, vararg command: String) {
        AlertDialog.Builder(this)
            .setMessage(message)
            .setPositiveButton("Confirm") { _, _ ->
                Thread {
                    val ok = ShizukuCommandExecutor.runCommand(*command)
                    if (!ok) runOnUiThread {
                        Toast.makeText(this, "Command failed -- check Shizuku permission", Toast.LENGTH_SHORT).show()
                    }
                }.start()
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    override fun onResume() {
        super.onResume()
        updateShizukuStatus()
    }

    override fun onDestroy() {
        super.onDestroy()
        Shizuku.removeRequestPermissionResultListener(permissionResultListener)
    }

    private fun updateShizukuStatus() {
        shizukuStatusLabel.text = when {
            !ShizukuCommandExecutor.isShizukuAvailable() -> "Shizuku: not running"
            ShizukuCommandExecutor.hasPermission() -> "Shizuku: permission granted"
            else -> "Shizuku: running, permission not granted"
        }
    }

    private fun requestNotificationPermissionIfNeeded() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            if (ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS)
                != PackageManager.PERMISSION_GRANTED
            ) {
                ActivityCompat.requestPermissions(
                    this, arrayOf(Manifest.permission.POST_NOTIFICATIONS), 100
                )
            }
        }
    }
}