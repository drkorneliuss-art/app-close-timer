package com.shamil.apptimer

import android.content.Context
import android.content.SharedPreferences

/** Небольшая обёртка над SharedPreferences: состояние таймера и список исключений. */
object Prefs {
    private const val FILE = "app_timer"
    private const val K_RUNNING = "running"
    private const val K_END_AT = "end_at"
    private const val K_MINUTES = "minutes"
    private const val K_EXCLUDED = "excluded"

    private fun sp(ctx: Context): SharedPreferences =
        ctx.applicationContext.getSharedPreferences(FILE, Context.MODE_PRIVATE)

    fun isRunning(ctx: Context) = sp(ctx).getBoolean(K_RUNNING, false)
    fun endAt(ctx: Context) = sp(ctx).getLong(K_END_AT, 0L)

    fun setRunning(ctx: Context, running: Boolean, endAt: Long = 0L) {
        sp(ctx).edit().putBoolean(K_RUNNING, running).putLong(K_END_AT, endAt).apply()
    }

    var Context.lastMinutes: Int
        get() = sp(this).getInt(K_MINUTES, 25)
        set(v) = sp(this).edit().putInt(K_MINUTES, v).apply()

    fun excluded(ctx: Context): Set<String> =
        sp(ctx).getStringSet(K_EXCLUDED, emptySet()) ?: emptySet()

    fun setExcluded(ctx: Context, set: Set<String>) {
        sp(ctx).edit().putStringSet(K_EXCLUDED, HashSet(set)).apply()
    }
}
