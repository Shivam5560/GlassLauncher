package com.shivam.glasslauncher.overlay.notifications

import android.text.format.DateFormat
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.shivam.glasslauncher.overlay.OverlayIcons
import com.shivam.glasslauncher.overlay.ProgressRing
import com.shivam.glasslauncher.ui.glass.GlassIcon
import com.shivam.glasslauncher.ui.glass.GlassText
import com.shivam.glasslauncher.ui.glass.GlassType
import com.shivam.glasslauncher.ui.glass.screenTextShadow
import com.shivam.glasslauncher.widgets.BatteryRepository
import com.shivam.glasslauncher.widgets.CalendarEvent
import com.shivam.glasslauncher.widgets.CalendarRepository

/** Where the row ends, as a share of the screen's height: just above HyperOS's fingerprint ring. */
internal const val LockWidgetsBottom = 0.865f
/** With the row there, the cards end above it. */
internal const val LockListBottom = 0.805f

/** The next thing in the calendar within half a day, or null; all-day events have no time to show. */
internal fun nextEvent(events: List<CalendarEvent>, now: Long): CalendarEvent? =
    events.filter { !it.allDay && it.begin > now - 10 * 60_000L && it.begin < now + 12 * 3_600_000L }.minByOrNull { it.begin }

/** Battery, weather and the next event in one quiet row. Only looks: a touch there belongs to the fingerprint sensor. */
@Composable
internal fun LockWidgets(awake: Boolean, modifier: Modifier) {
    val context = LocalContext.current
    val battery by remember { BatteryRepository.phone(context) }.collectAsState(null)
    val weather = rememberLockWeather()
    val event by produceState<CalendarEvent?>(null, awake) {
        if (awake) value = nextEvent(CalendarRepository.upcoming(context, days = 1), System.currentTimeMillis())
    }
    val privacy = remember { lockPrivacy(context) }
    val big = GlassType.Body.copy(fontSize = 17.sp, lineHeight = 22.sp, fontWeight = FontWeight.SemiBold, shadow = screenTextShadow(Color.White))
    val small = big.copy(fontSize = 14.sp, lineHeight = 19.sp, fontWeight = FontWeight.Medium)
    @Composable
    fun lines(top: String, below: String) = Column(Modifier.widthIn(max = 130.dp)) {
        GlassText(top, style = big, color = Color.White, maxLines = 1)
        GlassText(below, style = small, color = Color.White.copy(alpha = 0.92f), maxLines = 1)
    }
    Row(modifier.fillMaxWidth().height(50.dp).padding(horizontal = 30.dp), Arrangement.SpaceEvenly, Alignment.CenterVertically) {
        battery?.let { b ->
            Box(contentAlignment = Alignment.Center) {
                ProgressRing(b.percent / 100f, Color.White, 46.dp, stroke = 4.5.dp, track = Color.White.copy(alpha = 0.28f))
                if (b.charging) GlassIcon(OverlayIcons.Bolt, size = 20.dp, tint = Color.White)
                else GlassText("${b.percent}", style = big.copy(fontSize = 16.sp), color = Color.White, maxLines = 1)
            }
        }
        weather?.let { (icon, temperature, more) ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                GlassIcon(icon, size = 28.dp, tint = Color.White)
                Spacer(Modifier.width(8.dp))
                lines(temperature, more.lastOrNull().orEmpty())
            }
        }
        event?.let { e ->
            val time = DateFormat.format(if (DateFormat.is24HourFormat(context)) "H:mm" else "h:mm a", e.begin).toString()
            // An event's name is as private as a notification.
            lines(time, if (privacy.deviceSecure && !privacy.allowPrivate) "Event" else e.title)
        }
    }
}
