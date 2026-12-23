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
        app.scope.launch { delay(NORMAL_BIND_MS); ensureRunning(app); delay(2_500); BadgeStore.reconnect(app) }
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
                withTimeoutOrNull(if (round == 0) 1_500 else 3_000) { while (GlassGestureService.instance == null) delay(50) }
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

    private fun isMissing(context: Context) = GlassGestureService.instance == null && !isPaused(context) &&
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
            // ponytail: 2 s poll only while paused; a usage-events callback would need a bound service.
            var away = 0
            while (isPaused(app)) {
                delay(2_000)
                val front = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { foregroundPackage(app) }
                val launchable = front != null && app.packageManager.getLaunchIntentForPackage(front) != null
                away = if (hasLeftPayment(front, launchable, payment, app.packageName)) away + 1 else 0
                // Three looks in a row: a glance at Messages for the OTP must not switch the service on mid-payment.
                if (away >= 3) GlassGestureService.resumeAfterPaymentApp(app)
            }
            PauseService.stop(app)
        }
    }

    /**
     * Permission prompts, Play services, the UPI app chooser and the device-PIN screen come up over a
     * payment and aren't leaving it: they have no launcher icon, except Settings, which hosts the PIN.
     */
    internal fun hasLeftPayment(front: String?, launchable: Boolean, payment: Set<String>, self: String): Boolean =
        front != null && launchable && front !in payment && front != self && front != "com.android.settings"

    private fun prefs(context: Context) = context.getSharedPreferences("gesture_pause", Context.MODE_PRIVATE)
    fun isPaused(context: Context) = prefs(context).getBoolean("paused", false)

    fun canSeeForeground(context: Context): Boolean {
        val ops = context.getSystemService(AppOpsManager::class.java) ?: return false
        return ops.unsafeCheckOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(), context.packageName) == AppOpsManager.MODE_ALLOWED
    }

    /** The app most recently brought to front in the last [windowMs], from usage events. */
    fun foregroundPackage(context: Context, windowMs: Long = 60_000): String? {
        val usm = context.getSystemService(UsageStatsManager::class.java) ?: return null
        val now = System.currentTimeMillis()
        val events = usm.queryEvents(now - windowMs, now)
        val e = UsageEvents.Event()
        var last: String? = null
        while (events.hasNextEvent()) {
            events.getNextEvent(e)
            if (e.eventType == UsageEvents.Event.ACTIVITY_RESUMED) last = e.packageName
        }
        return last
    }
}

/** Starting the process is all it is for: [GestureGuard.register] does the rest. */
class WakeReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) = Unit
}
