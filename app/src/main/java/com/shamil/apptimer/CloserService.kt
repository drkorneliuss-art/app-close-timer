package com.shamil.apptimer

import android.accessibilityservice.AccessibilityService
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Служба доступности: для каждого приложения открывает «О приложении» в настройках
 * и нажимает «Остановить» → «ОК» (то же, что делает человек руками). В конце — HOME.
 *
 * Честно о возможностях: это единственный способ закрыть чужое приложение БЕЗ root.
 * Он зависит от оболочки: тексты/id кнопок на разных прошивках отличаются, поэтому
 * мы ищем по нескольким id и по русским/английским подписям. Если кнопка не найдена,
 * приложение считается «не удалось» и мы идём дальше.
 */
class CloserService : AccessibilityService() {

    class Result(val stopped: Int, val skipped: Int, val failed: Int, val total: Int)

    private enum class One { STOPPED, SKIPPED, FAILED }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private var job: Job? = null

    override fun onServiceConnected() {
        super.onServiceConnected()
        instance = this
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        // События не нужны: окно опрашивается вручную во время закрытия.
    }

    override fun onInterrupt() {}

    override fun onUnbind(intent: Intent?): Boolean {
        instance = null
        job?.cancel()
        return super.onUnbind(intent)
    }

    override fun onDestroy() {
        instance = null
        scope.cancel()
        super.onDestroy()
    }

    val busy: Boolean get() = job?.isActive == true

    fun closeAll(packages: List<String>, onDone: (Result) -> Unit) {
        if (busy) {
            onDone(Result(0, 0, 0, 0))
            return
        }
        job = scope.launch {
            var stopped = 0
            var skipped = 0
            var failed = 0
            Notifier.postProgress(this@CloserService, 0, packages.size)
            for ((i, pkg) in packages.withIndex()) {
                when (forceStop(pkg)) {
                    One.STOPPED -> stopped++
                    One.SKIPPED -> skipped++
                    One.FAILED -> failed++
                }
                Notifier.postProgress(this@CloserService, i + 1, packages.size)
            }
            performGlobalAction(GLOBAL_ACTION_HOME)
            Notifier.cancel(this@CloserService, Notifier.ID_PROGRESS)
            onDone(Result(stopped, skipped, failed, packages.size))
        }
    }

    private suspend fun forceStop(pkg: String): One {
        val intent = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", pkg, null))
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK or Intent.FLAG_ACTIVITY_NO_ANIMATION)
        try {
            startActivity(intent)
        } catch (_: Exception) {
            return One.FAILED
        }
        delay(700)
        val btn = waitFor(4000) { findForceStop(rootInActiveWindow) }
        if (btn == null) {
            performGlobalAction(GLOBAL_ACTION_BACK)
            delay(200)
            return One.FAILED
        }
        if (!btn.isEnabled) { // уже остановлено или защищено администратором устройства
            performGlobalAction(GLOBAL_ACTION_BACK)
            delay(200)
            return One.SKIPPED
        }
        click(btn)
        delay(500)
        val ok = waitFor(2500) { findConfirm(rootInActiveWindow) }
        val res = if (ok != null && click(ok)) One.STOPPED else One.FAILED
        delay(400)
        performGlobalAction(GLOBAL_ACTION_BACK)
        delay(250)
        return res
    }

    private suspend fun <T> waitFor(timeoutMs: Long, probe: () -> T?): T? {
        var waited = 0L
        while (waited <= timeoutMs) {
            val r = try { probe() } catch (_: Exception) { null }
            if (r != null) return r
            delay(250)
            waited += 250
        }
        return null
    }

    private fun findForceStop(root: AccessibilityNodeInfo?): AccessibilityNodeInfo? {
        root ?: return null
        for (id in FORCE_STOP_IDS) {
            root.findAccessibilityNodeInfosByViewId(id).firstOrNull()?.let { return clickable(it) }
        }
        return findByExactText(root, FORCE_STOP_TEXTS)
    }

    private fun findConfirm(root: AccessibilityNodeInfo?): AccessibilityNodeInfo? {
        root ?: return null
        root.findAccessibilityNodeInfosByViewId("android:id/button1").firstOrNull()?.let { return it }
        return findByExactText(root, CONFIRM_TEXTS)
    }

    private fun findByExactText(root: AccessibilityNodeInfo, texts: List<String>): AccessibilityNodeInfo? {
        for (t in texts) {
            val hit = root.findAccessibilityNodeInfosByText(t)
                .firstOrNull { it.text?.toString()?.trim().equals(t, ignoreCase = true) }
            if (hit != null) return clickable(hit)
        }
        return null
    }

    private fun clickable(n: AccessibilityNodeInfo): AccessibilityNodeInfo {
        var cur: AccessibilityNodeInfo? = n
        while (cur != null) {
            if (cur.isClickable) return cur
            cur = cur.parent
        }
        return n
    }

    private fun click(n: AccessibilityNodeInfo): Boolean = n.performAction(AccessibilityNodeInfo.ACTION_CLICK)

    companion object {
        @Volatile
        var instance: CloserService? = null

        private val FORCE_STOP_IDS = listOf(
            "com.android.settings:id/force_stop_button",
            "com.android.settings:id/right_button",
            "com.android.settings:id/button_force_stop"
        )
        private val FORCE_STOP_TEXTS = listOf(
            "Остановить", "Принудительно остановить", "Принудительная остановка", "Остановить принудительно",
            "Force stop", "Force Stop", "FORCE STOP"
        )
        private val CONFIRM_TEXTS = listOf(
            "ОК", "OK", "Остановить", "Принудительно остановить", "Force stop", "Да", "Yes"
        )
    }
}
