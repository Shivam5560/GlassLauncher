package com.shivam.glasslauncher.gestures

import android.app.AppOpsManager
import android.app.usage.UsageEvents
import android.app.usage.UsageStatsManager
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.os.Process
import android.provider.Settings
import com.shivam.glasslauncher.GlassApp
import com.shivam.glasslauncher.badges.BadgeStore
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Keeps Glass Gestures alive, since without it there is no Home or Back:
 *  - a service the user left on but that isn't bound (crashed, killed by "clear all", or dropped from Android's
 *    list by a force-stop) is re-registered when Glass starts, on unlock and when Home resumes;
 *  - after a payment-app pause it comes back as soon as another app is in front (usage access),
 *    or when the screen turns off if Glass can't see the foreground app.
 * Needs WRITE_SECURE_SETTINGS; a service the user switched off (a clean onDestroy) is left alone.
 */
object GestureGuard {

    /** Android binds the service within this time after Glass starts, unless it has marked it as crashed. */
    const val NORMAL_BIND_MS = 500L

    private var watch: Job? = null
    private var repair: Job? = null

    /** Registered once per process (GlassApp.onCreate). */
    fun register(app: GlassApp) {
        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_USER_PRESENT)
            addAction(Intent.ACTION_SCREEN_OFF)
        }
        androidx.core.content.ContextCompat.registerReceiver(app, object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) {
                when (intent.action) {
                    Intent.ACTION_SCREEN_OFF -> if (!canSeeForeground(context)) GlassGestureService.resumeAfterPaymentApp(context)
                    Intent.ACTION_USER_PRESENT -> { com.shivam.glasslauncher.ui.home.HomeArrival.unlocked(); ensureRunning(context); BadgeStore.reconnect(context) }
                }
            }
        }, filter, androidx.core.content.ContextCompat.RECEIVER_NOT_EXPORTED)
        if (isPaused(app)) watchPaymentExit(app)
        // Killed behind another app, Glass comes back without Home resuming. A normal start binds within the first wait;
        // one that takes longer is only bound anew.
        app.scope.launch { delay(NORMAL_BIND_MS); ensureRunning(app); delay(2_500); BadgeStore.reconnect(app); ensureRunning(app) }
    }

    /** Whether the user wants the service on. A force-stop removes it from Android's list without telling us. */
    fun setWanted(context: Context, on: Boolean) {
        val p = prefs(context)
        if (!on && p.getBoolean("paused", false)) return
        p.edit().putBoolean("wanted", on).apply()
    }

    /** Re-registers the service when the setting says on but nothing is bound, until it is. */
    fun ensureRunning(context: Context) {
        if (repair?.isActive == true || !isMissing(context)) return
        val app = GlassApp.from(context)
        repair = app.scope.launch {
            repeat(6) { round ->
                if (!isMissing(app)) return@launch
                // The list without and then with us makes Android drop the "crashed" mark and bind again. It reads the
                // list only after a write, in its own time: without a pause it finds us in it both times and does nothing.
                list(app, on = false)
                delay(if (round == 0) 150 else 500)
                list(app, on = true)
                withTimeoutOrNull(if (round == 0) 1_500 else 3_000) { while (isDead()) delay(50) }
            }
        }
    }

    /**
     * "Clear all" ends Glass about 0.1 s after it takes Home down. With little memory free Android then waits
     * 40-90 s before it starts our services again, and until then there are no gestures; an alarm isn't held back.
     */
    fun comeBackIfKilled(context: Context) {
        val alarms = context.getSystemService(android.app.AlarmManager::class.java) ?: return
        val wake = android.app.PendingIntent.getBroadcast(context, 0, Intent(context, WakeReceiver::class.java), android.app.PendingIntent.FLAG_IMMUTABLE)
        // The shortest Android allows an app.
        val at = android.os.SystemClock.elapsedRealtime() + 5_000
        // Exact without its own permission, because Glass is exempt from battery optimisation.
        if (alarms.canScheduleExactAlarms()) alarms.setExactAndAllowWhileIdle(android.app.AlarmManager.ELAPSED_REALTIME_WAKEUP, at, wake)
        else alarms.setAndAllowWhileIdle(android.app.AlarmManager.ELAPSED_REALTIME_WAKEUP, at, wake)
    }

    /**
     * After an update Android may bind the service twice and close one of the two (HyperOS 4, 2026-12-28): it then still
     * runs, but its connection is dead and it can show no window, so there are no gestures. Only its info tells.
     */
    private fun isDead(): Boolean = GlassGestureService.instance?.let { s -> runCatching { s.serviceInfo }.getOrNull() == null } ?: true

    private fun isMissing(context: Context) = isDead() && !isPaused(context) &&
        (GlassGestureService.isEnabled(context) || prefs(context).getBoolean("wanted", false)) &&
        context.checkSelfPermission(android.Manifest.permission.WRITE_SECURE_SETTINGS) == PackageManager.PERMISSION_GRANTED

    private fun list(context: Context, on: Boolean) {
        try {
            val cr = context.contentResolver
            val me = ComponentName(context, GlassGestureService::class.java)
            val others = Settings.Secure.getString(cr, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES).orEmpty()
                .split(':').filter { it.isNotBlank() && ComponentName.unflattenFromString(it) != me }
            Settings.Secure.putString(cr, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES, (if (on) others + me.flattenToString() else others).joinToString(":"))
            if (on) Settings.Secure.putInt(cr, Settings.Secure.ACCESSIBILITY_ENABLED, 1)
        } catch (_: RuntimeException) { }
    }

    /** While paused, polls the foreground app and resumes once it's no longer a payment app. */
    fun watchPaymentExit(context: Context) {
        val app = GlassApp.from(context)
        if (!canSeeForeground(app)) return
        watch?.cancel()
        PauseService.start(app)
        watch = app.scope.launch {
            val payment = app.settings.state.filterNotNull().first().gestures.pauseForApps
            fun left(front: String?) = hasLeftPayment(app, front, payment)
            // The app used before the payment, also with Home or Recents in between. Not the one that shows the OTP.
            var front: String? = null
            val cameFrom = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                runCatching { resumedPackages(app, 10 * 60_000L).also { front = it.lastOrNull() }.lastOrNull(::left).takeIf { it != android.provider.Telephony.Sms.getDefaultSmsPackage(app) } }.getOrNull()
            }
            // ponytail: polled, but only while paused; a usage-events callback would need a bound service.
            var away = 0
            // The pause may begin before the payment app is up: until then the app in front is not one gone back to.
            var opened = false
            while (isPaused(app)) {
                delay(500)
                // None if the app in front has been there for longer than the look goes back.
                front = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { foregroundPackage(app) } ?: front
                if (front in payment) opened = true
                away = if (left(front)) away + 1 else 0
                if (away >= looksUntilOver(front, cameFrom.takeIf { opened })) GlassGestureService.resumeAfterPaymentApp(app)
            }
            PauseService.stop(app)
        }
    }

    private fun hasLeftPayment(context: Context, front: String?, payment: Set<String>) =
        hasLeftPayment(front, front != null && context.packageManager.getLaunchIntentForPackage(front) != null, payment, context.packageName)

    /** Whether an app that opened the payment is waiting behind it. Blocking. */
    fun isAppWaiting(context: Context, payment: Set<String>): Boolean = runCatching {
        waitingApp(resumedPackages(context, 60 * 60_000L), context.packageName) { hasLeftPayment(context, it, payment) } != null
    }.getOrDefault(false)

    /** The app a payment was opened from; none if it was opened from Home ([self]). */
    internal fun waitingApp(resumed: List<String>, self: String, isApp: (String) -> Boolean): String? =
        resumed.lastOrNull { it == self || isApp(it) }?.takeIf { it != self }

    /**
     * Permission prompts, Play services, the UPI app chooser and the device-PIN screen come up over a
     * payment and aren't leaving it: they have no launcher icon, and [resumedPackages] leaves the PIN out.
     */
    internal fun hasLeftPayment(front: String?, launchable: Boolean, payment: Set<String>, self: String): Boolean =
        front != null && launchable && front !in payment && front != self

    /**
     * Half-second looks in a row that make the payment over: one back in the app it started from, 4 s in any other,
     * because a glance at Messages for the OTP must not switch the service on mid-payment.
     */
    internal fun looksUntilOver(front: String?, cameFrom: String?): Int = if (front != null && front == cameFrom) 1 else 8

    /** The phone's PIN screen, which a payment may ask for: part of Settings, but not a visit to it. */
    internal fun isPinScreen(className: String?): Boolean =
        className != null && className.startsWith("com.android.settings.") && "Confirm" in className

    private fun prefs(context: Context) = context.getSharedPreferences("gesture_pause", Context.MODE_PRIVATE)
    fun isPaused(context: Context) = prefs(context).getBoolean("paused", false)

    fun canSeeForeground(context: Context): Boolean {
        val ops = context.getSystemService(AppOpsManager::class.java) ?: return false
        return ops.unsafeCheckOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(), context.packageName) == AppOpsManager.MODE_ALLOWED
    }

    /** The app most recently brought to front in the last [windowMs], from usage events. */
    fun foregroundPackage(context: Context, windowMs: Long = 60_000): String? = resumedPackages(context, windowMs).lastOrNull()

    private fun resumedPackages(context: Context, windowMs: Long): List<String> {
        val usm = context.getSystemService(UsageStatsManager::class.java) ?: return emptyList()
        val now = System.currentTimeMillis()
        val events = usm.queryEvents(now - windowMs, now)
        val e = UsageEvents.Event()
        val resumed = mutableListOf<String>()
        while (events.hasNextEvent()) {
            events.getNextEvent(e)
            if (e.eventType == UsageEvents.Event.ACTIVITY_RESUMED) if (!isPinScreen(e.className)) resumed += e.packageName
        }
        return resumed
    }
}

/** Starting the process is all it is for, [GestureGuard.register] does the rest; or the pause notification was tapped. */
class WakeReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action == SHOW_BUTTONS && GestureGuard.isPaused(context)) GlassGestureService.showSystemButtons(context)
    }

    companion object { const val SHOW_BUTTONS = "com.shivam.glasslauncher.SHOW_BUTTONS" }
}
