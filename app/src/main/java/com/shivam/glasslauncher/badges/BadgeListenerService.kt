package com.shivam.glasslauncher.badges

import android.app.Notification
import android.content.ComponentName
import android.content.Context
import android.provider.Settings
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import com.shivam.glasslauncher.overlay.OverlayRuntime
import com.shivam.glasslauncher.overlay.notifications.MediaHub
import com.shivam.glasslauncher.overlay.notifications.NotificationHub
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** Notification counts per package, published by [BadgeListenerService]. */
object BadgeStore {
    private val _counts = MutableStateFlow<Map<String, Int>>(emptyMap())
    val counts: StateFlow<Map<String, Int>> = _counts.asStateFlow()

    internal fun publish(map: Map<String, Int>) { _counts.value = map }

    fun isAccessGranted(context: Context): Boolean {
        val flat = Settings.Secure.getString(context.contentResolver, "enabled_notification_listeners") ?: return false
        val me = ComponentName(context, BadgeListenerService::class.java)
        return flat.split(':').any { ComponentName.unflattenFromString(it) == me }
    }

    /**
     * Connects the listener again when access is on but Android gave up on it: with Autostart off, HyperOS refuses
     * the one attempt it makes after Glass was killed. Asking alone does nothing for a listener that Android doesn't
     * count as let go, so it is let go first (Android 14+; before, only asking is possible).
     */
    fun reconnect(context: Context) {
        if (NotificationHub.connected.value || !isAccessGranted(context)) return
        val me = ComponentName(context, BadgeListenerService::class.java)
        try {
            if (android.os.Build.VERSION.SDK_INT >= 34) NotificationListenerService.requestUnbind(me)
            NotificationListenerService.requestRebind(me)
        } catch (e: RuntimeException) { android.util.Log.w("GlassBadges", "reconnect", e) }
    }
}

/**
 * Counts active, clearable, non-summary notifications per package for iOS-style red badges.
 * Uses the notification's `number` when an app sets it (e.g. "5 new messages").
 *
 * Phase 3 also feeds the Notification Center and island from here ([NotificationHub]), attaches
 * the media session controller ([MediaHub]) and hosts the display-over-apps island fallback
 * ([OverlayRuntime]), since the system keeps this listener bound.
 */
class BadgeListenerService : NotificationListenerService() {

    override fun onListenerConnected() {
        recount()
        NotificationHub.onConnected(this)
        MediaHub.attach(this)
        OverlayRuntime.onListenerConnected(this)
    }

    override fun onListenerDisconnected() {
        BadgeStore.publish(emptyMap())
        NotificationHub.onDisconnected(this)
        MediaHub.detach()
        OverlayRuntime.onListenerDisconnected(this)
    }

    override fun onNotificationPosted(sbn: StatusBarNotification?, rankingMap: NotificationListenerService.RankingMap?) {
        recount()
        if (sbn != null) NotificationHub.onPosted(this, sbn, rankingMap)
    }

    override fun onNotificationRankingUpdate(rankingMap: NotificationListenerService.RankingMap?) {
        rankingMap?.let { com.shivam.glasslauncher.overlay.notifications.NotificationHub.onRankingUpdated(this, it) }
    }

    override fun onNotificationRemoved(sbn: StatusBarNotification?, rankingMap: NotificationListenerService.RankingMap?) {
        recount()
        if (sbn != null) NotificationHub.onRemoved(sbn)
    }

    override fun onInterruptionFilterChanged(interruptionFilter: Int) = NotificationHub.onInterruptionFilterChanged(interruptionFilter)

    private fun recount() {
        val active = try { activeNotifications } catch (e: Exception) { null } ?: return
        val counts = HashMap<String, Int>()
        for (sbn in active) {
            val n = sbn.notification
            if (!sbn.isClearable || sbn.isOngoing) continue
            if (n.flags and Notification.FLAG_GROUP_SUMMARY != 0) continue
            if (n.category == Notification.CATEGORY_TRANSPORT || n.category == Notification.CATEGORY_PROGRESS) continue
            val add = if (n.number > 0) n.number else 1
            counts[sbn.packageName] = (counts[sbn.packageName] ?: 0) + add
        }
        BadgeStore.publish(counts)
    }
}
