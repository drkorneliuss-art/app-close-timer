package com.shamil.apptimer

import android.Manifest
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.view.View
import android.view.inputmethod.InputMethodManager
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import com.google.android.material.snackbar.Snackbar
import com.shamil.apptimer.Prefs.lastMinutes
import com.shamil.apptimer.databinding.ActivityMainBinding

class MainActivity : AppCompatActivity() {
    private lateinit var b: ActivityMainBinding
    private val handler = Handler(Looper.getMainLooper())
    private val tick = object : Runnable {
        override fun run() {
            render()
            handler.postDelayed(this, 500)
        }
    }

    private val notifLauncher =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { renderPerms() }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        b = ActivityMainBinding.inflate(layoutInflater)
        setContentView(b.root)
        Notifier.ensureChannels(this)

        b.minutes.setText(lastMinutes.toString())
        b.start.setOnClickListener { onStartClicked() }
        b.stop.setOnClickListener {
            startService(Intent(this, TimerService::class.java).setAction(TimerService.ACTION_STOP))
            // startService из активности на переднем плане разрешён; служба сама снимет foreground.
            Prefs.setRunning(this, false)
            render()
        }
        b.exclusions.setOnClickListener { startActivity(Intent(this, ExclusionsActivity::class.java)) }

        b.permA11yBtn.setOnClickListener { startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)) }
        b.permUsageBtn.setOnClickListener { startActivity(Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS)) }
        b.permNotifBtn.setOnClickListener {
            if (Build.VERSION.SDK_INT >= 33) {
                notifLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            } else if (Build.VERSION.SDK_INT < 26) {
                startActivity(
                    Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", packageName, null))
                )
            } else {
                startActivity(
                    Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                        .putExtra(Settings.EXTRA_APP_PACKAGE, packageName)
                )
            }
        }
        b.permBatteryBtn.setOnClickListener {
            startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))
        }
        b.permNotifBtn.setOnLongClickListener {
            startActivity(
                Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", packageName, null))
            )
            true
        }
    }

    override fun onResume() {
        super.onResume()
        renderPerms()
        handler.post(tick)
    }

    override fun onPause() {
        handler.removeCallbacks(tick)
        super.onPause()
    }

    private fun onStartClicked() {
        val minutes = b.minutes.text.toString().toIntOrNull()
        if (minutes == null || minutes !in 1..720) {
            b.minutes.error = getString(R.string.bad_minutes)
            return
        }
        lastMinutes = minutes
        (getSystemService(INPUT_METHOD_SERVICE) as InputMethodManager).hideSoftInputFromWindow(b.minutes.windowToken, 0)
        if (!Perms.notifications(this) && Build.VERSION.SDK_INT >= 33) {
            notifLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
        Prefs.setRunning(this, true, System.currentTimeMillis() + minutes * 60_000L)
        ContextCompat.startForegroundService(
            this, Intent(this, TimerService::class.java).setAction(TimerService.ACTION_START)
        )
        if (!Perms.accessibilityEnabled(this)) {
            Snackbar.make(b.root, R.string.no_a11y_warning, Snackbar.LENGTH_LONG).show()
        }
        render()
    }

    private fun render() {
        val running = Prefs.isRunning(this)
        val left = if (running) (Prefs.endAt(this) - System.currentTimeMillis()).coerceAtLeast(0) else 0L
        if (running) {
            val s = (left + 999) / 1000
            val h = s / 3600
            val m = (s % 3600) / 60
            val sec = s % 60
            b.countdown.text = if (h > 0) "%d:%02d:%02d".format(h, m, sec) else "%02d:%02d".format(m, sec)
            b.hint.setText(R.string.running_hint)
        } else {
            b.countdown.text = getString(R.string.countdown_idle)
            b.hint.setText(R.string.idle_hint)
        }
        b.minutes.isEnabled = !running
        b.start.isEnabled = !running
        b.stop.visibility = if (running) View.VISIBLE else View.INVISIBLE
    }

    private fun renderPerms() {
        fun row(status: android.widget.TextView, ok: Boolean) {
            status.setText(if (ok) R.string.status_on else R.string.status_off)
            status.setTextColor(if (ok) 0xFF2E7D32.toInt() else 0xFFC62828.toInt())
        }
        row(b.permA11yStatus, Perms.accessibilityEnabled(this))
        row(b.permUsageStatus, Perms.usageAccess(this))
        row(b.permNotifStatus, Perms.notifications(this))
        row(b.permBatteryStatus, Perms.batteryUnrestricted(this))
    }
}
