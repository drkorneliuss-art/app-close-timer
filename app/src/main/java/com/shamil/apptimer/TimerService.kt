package com.shamil.apptimer

import android.app.ActivityManager
import android.app.AlarmManager
import android.app.PendingIntent
import android.app.Service
import android.app.KeyguardManager
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import androidx.core.app.ServiceCompat

/**
 * Служба переднего плана: держит таймер, пока приложение свёрнуто, и по окончании запускает закрытие.
 * Запасной вариант на случай, если систему «усыпит» процесс, — точный будильник AlarmManager.
 */
class TimerService : Service() {
    private val handler = Handler(Looper.getMainLooper())
    private var wakeLock: PowerManager.WakeLock? = null
    private val finishRunnable = Runnable { finishTimer() }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_START -> {
                val endAt = Prefs.endAt(this)
                startFg(Notifier.ID_TIMER, Notifier.timer(this, endAt))
                scheduleAlarm(endAt)
                handler.removeCallbacks(finishRunnable)
                handler.postDelayed(finishRunnable, (endAt - System.currentTimeMillis()).coerceAtLeast(0))
            }
            ACTION_STOP -> {
                cancelAlarm()
                handler.removeCallbacksAndMessages(null)
                Prefs.setRunning(this, false)
                // На Android 12+ foreground-службу, запущенную из уведомления, всё равно надо перевести в foreground.
                startFg(Notifier.ID_TIMER, Notifier.timer(this, System.currentTimeMillis()))
                stopForeground(STOP_FOREGROUND_REMOVE)
                stopSelf()
            }
            ACTION_FINISH -> {
                startFg(Notifier.ID_PROGRESS, Notifier.progress(this, 0, 0))
                if (Prefs.isRunning(this)) finishTimer() else endService()
            }
            ACTION_CLOSE_NOW -> {
                startFg(Notifier.ID_PROGRESS, Notifier.progress(this, 0, 0))
                runClosing()
            }
            else -> stopSelf()
        }
        return START_NOT_STICKY
    }

    private fun startFg(id: Int, n: android.app.Notification) {
        val type = if (Build.VERSION.SDK_INT >= 34) ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE else 0
        ServiceCompat.startForeground(this, id, n, type)
    }

    private fun finishTimer() {
        if (!Prefs.isRunning(this)) return
        handler.removeCallbacks(finishRunnable)
        Prefs.setRunning(this, false)
        cancelAlarm()
        startFg(Notifier.ID_PROGRESS, Notifier.progress(this, 0, 0))
        Notifier.cancel(this, Notifier.ID_TIMER)
        runClosing()
    }

    private fun runClosing() {
        val pm = getSystemService(Context.POWER_SERVICE) as PowerManager
        wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "apptimer:closing").apply {
            acquire(10 * 60 * 1000L)
        }
        val targets = TargetFinder.find(this).packages

        // (a) Мягкая часть: убивает только кешированные фоновые процессы, и они могут перезапуститься.
        val am = getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
        targets.forEach { runCatching { am.killBackgroundProcesses(it) } }

        val kg = getSystemService(Context.KEYGUARD_SERVICE) as KeyguardManager
        val locked = kg.isKeyguardLocked || !pm.isInteractive
        val svc = CloserService.instance

        when {
            targets.isEmpty() -> {
                Notifier.postResult(this, getString(R.string.notif_result_nothing), false)
                endService()
            }
            svc == null -> {
                Notifier.postResult(this, getString(R.string.notif_result_no_a11y, targets.size), false)
                endService()
            }
            locked -> {
                // Пока экран выключен/заблокирован, нажимать кнопки в настройках нельзя.
                Notifier.postResult(this, getString(R.string.notif_result_locked, targets.size), true)
                endService()
            }
            else -> svc.closeAll(targets) { r ->
                val text = if (r.total == 0) getString(R.string.notif_result_nothing)
                else getString(R.string.notif_result_text, r.stopped, r.skipped, r.failed, r.total)
                Notifier.postResult(this, text, false)
                endService()
            }
        }
    }

    private fun endService() {
        Notifier.cancel(this, Notifier.ID_PROGRESS)
        runCatching { wakeLock?.takeIf { it.isHeld }?.release() }
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    private fun alarmIntent(): PendingIntent = Notifier.servicePi(this, ACTION_FINISH, 10)

    private fun scheduleAlarm(endAt: Long) {
        val am = getSystemService(Context.ALARM_SERVICE) as AlarmManager
        val pi = alarmIntent()
        if (Build.VERSION.SDK_INT < 31 || am.canScheduleExactAlarms()) {
            am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, endAt, pi)
        } else {
            am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, endAt, pi) // неточно, но сработает
        }
    }

    private fun cancelAlarm() {
        (getSystemService(Context.ALARM_SERVICE) as AlarmManager).cancel(alarmIntent())
    }

    override fun onDestroy() {
        handler.removeCallbacksAndMessages(null)
        runCatching { wakeLock?.takeIf { it.isHeld }?.release() }
        super.onDestroy()
    }

    companion object {
        const val ACTION_START = "com.shamil.apptimer.START"
        const val ACTION_STOP = "com.shamil.apptimer.STOP"
        const val ACTION_FINISH = "com.shamil.apptimer.FINISH"
        const val ACTION_CLOSE_NOW = "com.shamil.apptimer.CLOSE_NOW"
    }
}
