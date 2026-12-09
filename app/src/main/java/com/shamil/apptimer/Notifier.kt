package com.shamil.apptimer

import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat

/** Все уведомления приложения: обратный отсчёт, прогресс закрытия, итог. */
object Notifier {
    const val CH_TIMER = "timer"
    const val CH_RESULT = "result"
    const val ID_TIMER = 1
    const val ID_PROGRESS = 2
    const val ID_RESULT = 3

    fun ensureChannels(ctx: Context) {
        if (Build.VERSION.SDK_INT < 26) return
        val nm = ctx.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        nm.createNotificationChannel(
            NotificationChannel(CH_TIMER, ctx.getString(R.string.channel_timer), NotificationManager.IMPORTANCE_LOW)
        )
        nm.createNotificationChannel(
            NotificationChannel(CH_RESULT, ctx.getString(R.string.channel_result), NotificationManager.IMPORTANCE_DEFAULT)
        )
    }

    private fun openApp(ctx: Context): PendingIntent = PendingIntent.getActivity(
        ctx, 0, Intent(ctx, MainActivity::class.java),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
    )

    /** PendingIntent на службу; getForegroundService появился только в API 26. */
    fun servicePi(ctx: Context, action: String, req: Int): PendingIntent {
        val i = Intent(ctx, TimerService::class.java).setAction(action)
        val f = PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        return if (Build.VERSION.SDK_INT >= 26) PendingIntent.getForegroundService(ctx, req, i, f)
        else PendingIntent.getService(ctx, req, i, f)
    }

    private fun serviceIntent(ctx: Context, action: String, req: Int) = servicePi(ctx, action, req)

    /** Уведомление с обратным отсчётом: системный хронометр сам тикает, мы не будим CPU каждую секунду. */
    fun timer(ctx: Context, endAt: Long): Notification {
        ensureChannels(ctx)
        return NotificationCompat.Builder(ctx, CH_TIMER)
            .setSmallIcon(R.drawable.ic_stat)
            .setContentTitle(ctx.getString(R.string.notif_timer_title))
            .setContentText(ctx.getString(R.string.notif_timer_text))
            .setWhen(endAt)
            .setShowWhen(true)
            .setUsesChronometer(true)
            .setChronometerCountDown(true)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setContentIntent(openApp(ctx))
            .addAction(0, ctx.getString(R.string.notif_action_stop), serviceIntent(ctx, TimerService.ACTION_STOP, 1))
            .build()
    }

    fun progress(ctx: Context, done: Int, total: Int): Notification {
        ensureChannels(ctx)
        return NotificationCompat.Builder(ctx, CH_TIMER)
            .setSmallIcon(R.drawable.ic_stat)
            .setContentTitle(ctx.getString(R.string.notif_progress_title, total))
            .setContentText(ctx.getString(R.string.notif_progress_text, done, total))
            .setProgress(total.coerceAtLeast(1), done, total == 0)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setContentIntent(openApp(ctx))
            .build()
    }

    @SuppressLint("MissingPermission")
    fun postProgress(ctx: Context, done: Int, total: Int) {
        try {
            NotificationManagerCompat.from(ctx).notify(ID_PROGRESS, progress(ctx, done, total))
        } catch (_: SecurityException) {
        }
    }

    @SuppressLint("MissingPermission")
    fun postResult(ctx: Context, text: String, offerFullClose: Boolean) {
        ensureChannels(ctx)
        val b = NotificationCompat.Builder(ctx, CH_RESULT)
            .setSmallIcon(R.drawable.ic_stat)
            .setContentTitle(ctx.getString(R.string.notif_result_title))
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setAutoCancel(true)
            .setContentIntent(openApp(ctx))
        if (offerFullClose) {
            b.addAction(0, ctx.getString(R.string.notif_action_full), serviceIntent(ctx, TimerService.ACTION_CLOSE_NOW, 2))
        }
        try {
            NotificationManagerCompat.from(ctx).notify(ID_RESULT, b.build())
        } catch (_: SecurityException) {
        }
    }

    fun cancel(ctx: Context, id: Int) = NotificationManagerCompat.from(ctx).cancel(id)
}
