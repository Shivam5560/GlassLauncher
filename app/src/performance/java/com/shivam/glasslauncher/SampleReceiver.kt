package com.shivam.glasslauncher

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.shivam.glasslauncher.overlay.notifications.NotifAction
import com.shivam.glasslauncher.overlay.notifications.NotifEntry
import com.shivam.glasslauncher.overlay.notifications.NotificationHub

/**
 * Made-up notifications of any app, to look at each island card on a phone:
 * `adb shell am broadcast -a com.shivam.glasslauncher.SAMPLE -n com.shivam.glasslauncher/.SampleReceiver --es id ride --es pkg com.ubercab --es title '…'`
 * Without an id all samples go. An action that ends in * takes an answer; none gets anywhere, since no app sent these.
 */
class SampleReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, i: Intent) {
        fun s(k: String) = i.getStringExtra(k).orEmpty()
        val id = i.getStringExtra("id") ?: return NotificationHub.sample(null)
        val ongoing = i.getBooleanExtra("ongoing", false)
        val now = System.currentTimeMillis()
        NotificationHub.sample(NotifEntry(
            key = "sample-$id", packageName = s("pkg").ifEmpty { context.packageName }, appLabel = s("label").ifEmpty { "Sample" },
            title = s("title"), text = s("text").replace("|", "\n"), subtitle = s("chat"), subText = s("sub"), critical = s("short"), postTime = now,
            isOngoing = ongoing, isClearable = !ongoing, category = i.getStringExtra("category"), channelId = i.getStringExtra("channel"), conversation = i.getStringExtra("conv"), template = i.getStringExtra("template"),
            callType = i.getIntExtra("call", 0), progress = i.getIntExtra("progress", 0), progressMax = i.getIntExtra("max", 0),
            usesChronometer = i.hasExtra("clock"), chronometerCountDown = i.getIntExtra("clock", 0) > 0, whenTime = now + i.getIntExtra("clock", 0) * 1000L,
            isLiveUpdate = i.getBooleanExtra("live", false), accent = i.getIntExtra("accent", 0),
            steps = s("steps").split(',').mapNotNull { it.toFloatOrNull() },
            actions = s("actions").split(',').filter { it.isNotEmpty() }.mapIndexed { n, t -> NotifAction(n, t.removeSuffix("*"), t.endsWith("*")) },
        ))
    }
}
