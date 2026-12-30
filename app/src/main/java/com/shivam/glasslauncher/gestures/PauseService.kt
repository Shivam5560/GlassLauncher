package com.shivam.glasslauncher.gestures

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
import com.shivam.glasslauncher.R

/**
 * Runs only while Glass Gestures is paused for a payment app. With the accessibility service off, HyperOS
 * freezes Glass the moment another app opens (even with "No restrictions"), so [GestureGuard] could never
 * notice that the payment was over. It has no overlay and no access to other apps.
 */
class PauseService : Service() {

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        getSystemService(NotificationManager::class.java)
            .createNotificationChannel(NotificationChannel(CHANNEL, "Payment pause", NotificationManager.IMPORTANCE_MIN))
        startForeground(
            1,
            Notification.Builder(this, CHANNEL).setSmallIcon(R.mipmap.ic_launcher_monochrome)
                .setContentTitle("Koi Gestures is paused").setContentText("Tap for Back and Home buttons. Swipes return when you leave the payment app.")
                // The whole of it: HyperOS folds it up, and an action of its own would not be seen.
                .setContentIntent(showButtons()).build(),
        )
        // A resume may have beaten this start; stopping only after startForeground is what Android requires.
        if (!GestureGuard.isPaused(this)) stopSelf()
        return START_NOT_STICKY
    }

    /** Back and Home for a payment that has to be left by hand. The app that waits for it may then load its page again. */
    private fun showButtons() = android.app.PendingIntent.getBroadcast(
        this, 1, Intent(this, WakeReceiver::class.java).setAction(WakeReceiver.SHOW_BUTTONS), android.app.PendingIntent.FLAG_IMMUTABLE)

    override fun onBind(intent: Intent?) = null

    companion object {
        private const val CHANNEL = "payment_pause"

        /** Without it (Android refuses background starts) gestures still come back at Home. */
        fun start(context: Context) { runCatching { context.startForegroundService(Intent(context, PauseService::class.java)) } }
        fun stop(context: Context) { runCatching { context.stopService(Intent(context, PauseService::class.java)) } }
    }
}
