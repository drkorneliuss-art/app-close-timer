package com.shamil.apptimer

import android.app.usage.UsageStatsManager
import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.os.Build
import android.provider.Settings

/** Определяет, какие приложения нужно закрывать. */
object TargetFinder {
    /** Флаг ApplicationInfo.FLAG_STOPPED (скрытая константа): приложение уже остановлено, закрывать нечего. */
    private const val FLAG_STOPPED = 1 shl 21

    private const val RECENT_WINDOW_MS = 24L * 60 * 60 * 1000

    /**
     * Принудительная остановка стирает и будильники/задания самого приложения,
     * поэтому часы, звонилки, СМС и т.п. по умолчанию никогда не трогаем,
     * даже если это «обновлённые системные» приложения.
     */
    private val NEVER_TOUCH = listOf(
        "clock", "alarm", "dialer", "phone", "telecom", "mms", "messag", "contacts",
        "launcher", "inputmethod", "keyboard", "settings", "systemui", "camera.gms"
    )

    class Result(val packages: List<String>, val usedUsageStats: Boolean)

    fun launchable(ctx: Context): List<String> {
        val pm = ctx.packageManager
        val i = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        return pm.queryIntentActivities(i, 0).map { it.activityInfo.packageName }.distinct()
    }

    fun find(ctx: Context): Result {
        val pm = ctx.packageManager
        val me = ctx.packageName
        val excluded = Prefs.excluded(ctx)
        val launcher = pm.resolveActivity(
            Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME), PackageManager.MATCH_DEFAULT_ONLY
        )?.activityInfo?.packageName
        val ime = Settings.Secure.getString(ctx.contentResolver, Settings.Secure.DEFAULT_INPUT_METHOD)
            ?.substringBefore('/')
        val recent = recentlyUsed(ctx)

        val out = launchable(ctx).filter { pkg ->
            if (pkg == me || pkg == launcher || pkg == ime || pkg in excluded) return@filter false
            val info = try {
                pm.getApplicationInfo(pkg, 0)
            } catch (_: PackageManager.NameNotFoundException) {
                return@filter false
            }
            if (info.flags and FLAG_STOPPED != 0) return@filter false
            val system = info.flags and ApplicationInfo.FLAG_SYSTEM != 0
            val updatedSystem = info.flags and ApplicationInfo.FLAG_UPDATED_SYSTEM_APP != 0
            if (system && !updatedSystem) return@filter false
            if (system && NEVER_TOUCH.any { pkg.contains(it, ignoreCase = true) }) return@filter false
            recent == null || pkg in recent
        }
        return Result(out, recent != null)
    }

    /** Приложения, которыми пользовались за последние 24 ч; null — если нет доступа к статистике. */
    private fun recentlyUsed(ctx: Context): Set<String>? {
        if (!Perms.usageAccess(ctx)) return null
        val usm = ctx.getSystemService(Context.USAGE_STATS_SERVICE) as UsageStatsManager
        val now = System.currentTimeMillis()
        val stats = usm.queryUsageStats(UsageStatsManager.INTERVAL_BEST, now - RECENT_WINDOW_MS, now)
        if (stats.isNullOrEmpty()) return null
        return stats.filter {
            var last = it.lastTimeUsed
            if (Build.VERSION.SDK_INT >= 29) last = maxOf(last, it.lastTimeForegroundServiceUsed)
            last >= now - RECENT_WINDOW_MS
        }.map { it.packageName }.toSet()
    }
}
