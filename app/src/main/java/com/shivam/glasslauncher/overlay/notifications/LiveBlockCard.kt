package com.shivam.glasslauncher.overlay.notifications

import android.text.format.DateFormat
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import com.shivam.glasslauncher.overlay.OverlayAppIcon
import com.shivam.glasslauncher.overlay.OverlayIcons
import com.shivam.glasslauncher.overlay.PanelHost
import com.shivam.glasslauncher.overlay.island.jobColor
import com.shivam.glasslauncher.ui.glass.GlassColors
import com.shivam.glasslauncher.ui.glass.GlassIcon
import com.shivam.glasslauncher.ui.glass.GlassIcons
import com.shivam.glasslauncher.ui.glass.GlassShape
import com.shivam.glasslauncher.ui.glass.GlassText
import com.shivam.glasslauncher.ui.glass.GlassType
import com.shivam.glasslauncher.ui.glass.SurfaceKind
import com.shivam.glasslauncher.ui.glass.glassPressable
import com.shivam.glasslauncher.ui.glass.numbers
import kotlinx.coroutines.delay

private val Quiet = Color.White.copy(alpha = 0.62f)
private val Rail = Color.White.copy(alpha = 0.22f)

/** The time, moving on only while a delivered order waits to leave. */
@Composable
internal fun liveNow(entries: List<NotifEntry>): Long {
    val leaving = remember(entries) { entries.any { liveBlock(it)?.done == true } }
    return produceState(System.currentTimeMillis(), entries, leaving) {
        value = System.currentTimeMillis()
        while (leaving) { delay(20_000); value = System.currentTimeMillis() }
    }.value
}

/** The names of the four stages, as people say them for this kind of thing. */
private fun stageName(job: Job, s: TripStage) = when (s) {
    TripStage.Placed -> when (job) { Job.Ride -> "Booked"; Job.Parcel -> "Ordered"; else -> "Placed" }
    TripStage.Preparing -> when (job) { Job.Ride -> "Accepted"; Job.Food -> "Cooking"; else -> "Packed" }
    TripStage.OnTheWay -> "On the way"
    TripStage.Here -> "Here"
}

/**
 * Something that is running, large: what it is doing now, the one number that matters and how far it is. A press
 * opens every update so far and the app's buttons. [small]: one line, for the second one and for what is over.
 */
@Composable
internal fun LiveBlockCard(e: NotifEntry, b: LiveBlock, host: PanelHost, locked: Boolean, small: Boolean, onBig: () -> Unit, onOpenApp: () -> Unit) {
    val context = LocalContext.current
    val color = jobColor(b.card, b.accent)
    var open by remember(e.liveId) { mutableStateOf(false) }
    // On a locked phone the list may only say what the card itself may say.
    val log = NotificationHub.updates(e).takeIf { it.lastOrNull()?.text == b.line || !locked }.orEmpty()
    val pile = LocalPile.current
    NotifSurface(
        Modifier.fillMaxWidth().semantics { if (!small) stateDescription = if (open) "Open" else "Closed" },
        onClick = { if (small) onBig() else open = !open }, onLongClick = onOpenApp, kind = SurfaceKind.Panel,
    ) { Box {
        // Tucked into the pile only its lowest edge is seen: the name moves down there, like on every card.
        val tucked by remember(pile) { derivedStateOf { pile != null && pile().full < 1f } }
        if (tucked) Row(
            Modifier.matchParentSize().graphicsLayer { alpha = pile!!().line; compositingStrategy = CompositingStrategy.ModulateAlpha }
                .padding(start = 18.dp, end = 18.dp, bottom = 11.dp).clearAndSetSemantics {},
            verticalAlignment = Alignment.Bottom,
        ) {
            OverlayAppIcon(e.packageName, 28.dp)
            Spacer(Modifier.width(11.dp))
            GlassText(b.line, Modifier.weight(1f).padding(bottom = 3.dp), style = GlassType.Callout.copy(fontWeight = FontWeight.SemiBold), color = Color.White, maxLines = 1)
        }
        Column(
            Modifier.graphicsLayer { alpha = pile?.invoke()?.full ?: 1f; compositingStrategy = CompositingStrategy.ModulateAlpha }
                .fillMaxWidth().animateContentSize(spring(dampingRatio = 0.86f, stiffness = 420f)).padding(horizontal = 18.dp, vertical = 15.dp),
        ) {
            if (small) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    OverlayAppIcon(e.packageName, 28.dp)
                    Spacer(Modifier.width(11.dp))
                    GlassText(b.line, Modifier.weight(1f), style = GlassType.Callout.copy(fontWeight = FontWeight.SemiBold), color = Color.White, maxLines = 1)
                    Spacer(Modifier.width(10.dp))
                    if (b.hero.isNotEmpty()) GlassText(listOf(b.hero, b.unit).filter { it.isNotEmpty() }.joinToString(" "), style = GlassType.Callout.copy(fontWeight = FontWeight.SemiBold), color = color, maxLines = 1)
                    else if (b.at == 1f || b.done) GlassIcon(GlassIcons.Check, size = 20.dp, tint = if (color == Color.White) GlassColors.Green else color)
                }
                return@Column
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                OverlayAppIcon(e.packageName, 28.dp)
                Spacer(Modifier.width(9.dp))
                GlassText(e.appLabel, style = GlassType.Subhead.copy(fontWeight = FontWeight.SemiBold), color = Color.White, maxLines = 1)
                Spacer(Modifier.width(8.dp))
                GlassText(e.subText, Modifier.weight(1f), style = GlassType.Subhead, color = Quiet, maxLines = 1)
                Spacer(Modifier.width(8.dp))
                GlassText(notificationTime(e.postTime, System.currentTimeMillis(), DateFormat.is24HourFormat(context)), style = GlassType.Subhead, color = Quiet, maxLines = 1)
            }
            Row(Modifier.padding(top = 9.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    GlassText(b.line, style = GlassType.Title.copy(fontSize = 21.sp, lineHeight = 26.sp, fontWeight = FontWeight.SemiBold), color = Color.White, maxLines = 2)
                    val sub = b.sub.ifEmpty { b.minutes?.let { "Arrives about " + DateFormat.getTimeFormat(context).format(java.util.Date(e.postTime + it * 60_000L)) }.orEmpty() }
                    if (sub.isNotEmpty()) GlassText(sub, Modifier.padding(top = 2.dp), style = GlassType.Callout, color = Quiet, maxLines = 2)
                }
                Spacer(Modifier.width(12.dp))
                if (b.hero.isNotEmpty()) Row {
                    // In dp: it is large already and must keep to its place at 150% text.
                    val size = with(LocalDensity.current) { (if (b.hero.length > 3) 30.dp else 44.dp).toSp() }
                    GlassText(b.hero, Modifier.alignByBaseline(), style = GlassType.LargeTitle.copy(fontSize = size, lineHeight = size, fontWeight = FontWeight.Medium, letterSpacing = (-0.01).em).numbers, color = color, maxLines = 1)
                    if (b.unit.isNotEmpty()) GlassText(b.unit, Modifier.alignByBaseline().padding(start = 4.dp), style = GlassType.Callout.copy(fontWeight = FontWeight.Medium), color = color, maxLines = 1)
                } else if (b.at == 1f || b.done) Box(Modifier.size(44.dp).clip(GlassShape.Circle).background(if (color == Color.White) GlassColors.Green else color), contentAlignment = Alignment.Center) {
                    GlassIcon(GlassIcons.Check, size = 27.dp, tint = Color.Black)
                }
            }
            if (b.at != null) {
                val stages = TripStage.entries.takeIf { b.stage != null }
                val glyph = when { b.stage == null -> null; b.stage == TripStage.Here -> GlassIcons.Check; b.card.job == Job.Ride -> OverlayIcons.Car; else -> OverlayIcons.Scooter }
                Way(b.at, stages?.map { it.ordinal / 3f } ?: b.steps, color, glyph, Modifier.padding(top = 10.dp))
                if (stages != null) {
                    val times = remember(log, b.stage) { LiveLog.times(log, b.stage!!) }
                    val clock = DateFormat.getTimeFormat(context)
                    Stops(Modifier.padding(top = 3.dp)) {
                        stages.forEach { s ->
                            Column(horizontalAlignment = when (s.ordinal) { 0 -> Alignment.Start; 3 -> Alignment.End; else -> Alignment.CenterHorizontally }) {
                                val on = s <= b.stage!!
                                GlassText(stageName(b.card.job, s), style = GlassType.Footnote.copy(fontWeight = if (on) FontWeight.SemiBold else FontWeight.Normal), color = if (on) Color.White else Quiet, maxLines = 1)
                                times[s]?.let { GlassText(clock.format(java.util.Date(it)), style = GlassType.Footnote, color = Quiet, maxLines = 1) }
                            }
                        }
                    }
                }
            }
            if (b.card.facts.isNotEmpty()) Row(Modifier.fillMaxWidth().padding(top = 12.dp), horizontalArrangement = Arrangement.SpaceBetween) {
                b.card.facts.take(5).forEach { f ->
                    Column {
                        GlassText(f.label, style = GlassType.Footnote, color = Quiet, maxLines = 1)
                        GlassText(f.value, style = GlassType.Headline.copy(fontSize = 19.sp), color = Color.White, maxLines = 1)
                    }
                }
            }
            if (open) {
                Box(Modifier.padding(top = 13.dp, bottom = 5.dp).fillMaxWidth().height(1.dp).background(Color.White.copy(alpha = 0.16f)))
                log.asReversed().take(6).forEachIndexed { i, u ->
                    Row(Modifier.fillMaxWidth().padding(vertical = 5.dp), verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.size(9.dp).clip(GlassShape.Circle).background(if (i == 0) color else Color.White.copy(alpha = 0.4f)))
                        Spacer(Modifier.width(11.dp))
                        GlassText(u.text, Modifier.weight(1f), style = GlassType.Callout.copy(fontWeight = if (i == 0) FontWeight.SemiBold else FontWeight.Normal), color = if (i == 0) Color.White else Quiet, maxLines = 1)
                        Spacer(Modifier.width(10.dp))
                        GlassText(DateFormat.getTimeFormat(context).format(java.util.Date(u.at)), style = GlassType.Callout, color = Quiet, maxLines = 1)
                    }
                }
                // The app's own buttons wait for the unlock, like everywhere on the lock screen.
                val own = e.actions.filterNot { it.hasRemoteInput }.take(2)
                val opens = own.any { a -> OPENS.containsMatchIn(a.title) }
                Row(Modifier.fillMaxWidth().padding(top = 9.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    own.forEach { a -> BlockButton(sentence(a.title), OPENS.containsMatchIn(a.title), Modifier.weight(1f)) { if (NotificationHub.runAction(context, e.key, a.index)) host.close() } }
                    if (!opens) BlockButton("Open ${e.appLabel}", true, Modifier.weight(1f), onOpenApp)
                }
            }
        }
    } }
}

private val OPENS = Regex("""\b(track|open|view)\b""", RegexOption.IGNORE_CASE)

/** "TRACK ORDER" is "Track order". */
private fun sentence(title: String) = if (title.any { it.isLowerCase() }) title else title.lowercase().replaceFirstChar(Char::uppercase)

@Composable
private fun BlockButton(text: String, main: Boolean, modifier: Modifier, onClick: () -> Unit) = Box(
    modifier.height(46.dp).clip(GlassShape.Capsule).background(if (main) Color.White else Color.White.copy(alpha = 0.18f)).glassPressable(onClick, shape = GlassShape.Capsule).padding(horizontal = 12.dp),
    contentAlignment = Alignment.Center,
) { GlassText(text, style = GlassType.Callout.copy(fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center), color = if (main) Color.Black else Color.White, maxLines = 1) }

private val Edge = 12.dp

/** The way there: the part behind, the [stops], and what is on its way. */
@Composable
private fun Way(at: Float, stops: List<Float>, color: Color, glyph: ImageVector?, modifier: Modifier) {
    val x by animateFloatAsState(at, spring(dampingRatio = 0.9f, stiffness = 60f), label = "way")
    val marker: Dp = if (glyph != null) 15.dp else 9.dp
    BoxWithConstraints(modifier.fillMaxWidth().height(32.dp)) {
        Canvas(Modifier.fillMaxWidth().height(32.dp)) {
            val edge = Edge.toPx()
            val y = size.height / 2
            fun px(f: Float) = edge + (size.width - 2 * edge) * f
            val thick = 6.dp.toPx()
            drawLine(Rail, Offset(px(0f), y), Offset(px(1f), y), thick, StrokeCap.Round)
            drawLine(color, Offset(px(0f), y), Offset(px(x), y), thick, StrokeCap.Round)
            stops.forEach { s -> drawCircle(if (s <= x + 0.001f) color else Color(0xFF8E939B), 6.5.dp.toPx(), Offset(px(s), y)) }
            drawCircle(Color.Black.copy(alpha = 0.18f), marker.toPx() + 1.5.dp.toPx(), Offset(px(x), y))
            drawCircle(Color.White, marker.toPx(), Offset(px(x), y))
        }
        if (glyph != null) GlassIcon(glyph, Modifier.offset { IntOffset((Edge + (maxWidth - Edge * 2) * x - 10.dp).roundToPx(), 6.dp.roundToPx()) }, size = 20.dp, tint = Color(0xFF14161A))
    }
}

/** Each name under its stop; the first and the last keep inside the card. */
@Composable
private fun Stops(modifier: Modifier, content: @Composable () -> Unit) = Layout(content, modifier.fillMaxWidth()) { all, limits ->
    val placed = all.map { it.measure(Constraints(maxWidth = limits.maxWidth / all.size.coerceAtLeast(1))) }
    val edge = Edge.roundToPx()
    layout(limits.maxWidth, placed.maxOfOrNull { it.height } ?: 0) {
        placed.forEachIndexed { i, p ->
            val centre = edge + (limits.maxWidth - 2 * edge) * i / (placed.size - 1).coerceAtLeast(1)
            p.place((centre - p.width / 2).coerceIn(0, limits.maxWidth - p.width), 0)
        }
    }
}
