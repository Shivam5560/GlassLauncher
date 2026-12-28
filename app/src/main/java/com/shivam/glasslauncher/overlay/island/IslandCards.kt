package com.shivam.glasslauncher.overlay.island

import android.content.Intent
import android.provider.AlarmClock
import android.provider.MediaStore
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.keyframes
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.text.input.KeyboardCapitalization
import com.shivam.glasslauncher.overlay.notifications.rememberTorch
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import com.shivam.glasslauncher.overlay.OverlayAppIcon
import com.shivam.glasslauncher.overlay.OverlayIcons
import com.shivam.glasslauncher.overlay.ProgressRing
import com.shivam.glasslauncher.overlay.notifications.Job
import com.shivam.glasslauncher.overlay.notifications.JobCard
import com.shivam.glasslauncher.overlay.notifications.NotifAction
import com.shivam.glasslauncher.overlay.notifications.NotifEntry
import com.shivam.glasslauncher.overlay.notifications.NotificationHub
import com.shivam.glasslauncher.overlay.notifications.TripStage
import com.shivam.glasslauncher.overlay.notifications.rememberArtwork
import com.shivam.glasslauncher.overlay.notifications.rest
import com.shivam.glasslauncher.ui.glass.GlassColors
import com.shivam.glasslauncher.ui.glass.GlassIcon
import com.shivam.glasslauncher.ui.glass.GlassIcons
import com.shivam.glasslauncher.ui.glass.GlassShape
import com.shivam.glasslauncher.ui.glass.GlassType
import com.shivam.glasslauncher.ui.glass.glassPressable
import com.shivam.glasslauncher.ui.glass.numbers

/*
 * The open cards. All of one build: who it is beside the camera, up to three lines under it, a picture as tall as both on
 * the left and on the right the one thing the card is about.
 */

internal val CardGrey = Color(0xFF98989F)
private val Line = Color(0xFF2C2C30)
private val Sky = Color(0xFF64D2FF)

/** One colour for each kind of app; the app's own for the rest, made light enough for black. */
internal fun jobColor(card: JobCard, accent: Int = 0): Color = when {
    card.good == false -> GlassColors.Red
    else -> when (card.job) {
        Job.Food -> GlassColors.Orange
        Job.Grocery, Job.Payment -> GlassColors.Green
        Job.Parcel -> Color(0xFFFFB765)
        Job.Show -> Color(0xFFFF8FA6)
        Job.Answer -> Color(0xFFFFB08F)
        Job.Recording -> GlassColors.Red
        Job.Train, Job.Meeting, Job.Machine -> Sky
        Job.Ride, Job.Score -> Color.White
        Job.Other -> if (accent == 0) Color.White else Color(accent).copy(alpha = 1f).let { if (it.luminance() < 0.3f) lerp(it, Color.White, 0.55f) else it }
    }
}

/** What a notification's button does, told by its words, so it can be a round picture. */
internal enum class ButtonGlyph { HangUp, Answer, Pause, Resume, Stop }

internal fun buttonGlyph(title: String): ButtonGlyph? {
    val t = title.lowercase()
    fun any(vararg w: String) = w.any { Regex("\\b$it").containsMatchIn(t) }
    return when {
        any("decline", "reject", "hang", "end\\b", "end call", "dismiss call") -> ButtonGlyph.HangUp
        any("answer", "accept") -> ButtonGlyph.Answer
        any("pause") -> ButtonGlyph.Pause
        any("resume", "start", "continue") -> ButtonGlyph.Resume
        any("stop", "cancel", "reset", "delete", "dismiss", "silence") -> ButtonGlyph.Stop
        else -> null
    }
}

/** At most two round buttons, the harmless one first; empty when Glass doesn't know the words (another language): then they stay words. */
internal fun roundButtons(actions: List<NotifAction>): List<Pair<ButtonGlyph, NotifAction>> =
    actions.mapNotNull { a -> buttonGlyph(a.title)?.let { it to a } }.distinctBy { it.first }.take(2)

@Composable
internal fun entryOf(key: String?): NotifEntry? {
    val entries by NotificationHub.entries.collectAsState()
    return key?.let { k -> entries.firstOrNull { it.key == k } }
}

@Composable
private fun big(size: Dp, weight: FontWeight = FontWeight.Medium): TextStyle =
    // In dp: these are large already and must keep to their place at 150% text.
    GlassType.LargeTitle.copy(fontSize = with(LocalDensity.current) { size.toSp() }, fontWeight = weight, letterSpacing = (-0.01).em).numbers

/**
 * What every open card begins with. [who] stands beside the camera and [text], [rows] lines of it, under it; the [picture]
 * is as tall as both, and the one big thing on the right is centred on it. So no part of the card is empty.
 */
@Composable
private fun CardRow(
    textTop: Dp, rows: Int, who: String, picture: @Composable (Dp) -> Unit, trailing: (@Composable () -> Unit)? = null,
    whoStyle: TextStyle = GlassType.Subhead.copy(fontWeight = FontWeight.SemiBold), whoColor: Color = CardGrey, end: String = "",
    /** The hole is beside [who]; false on a card below the pill. */
    camera: Boolean = true, text: @Composable () -> Unit,
) {
    val height = IslandGeometry.rowHeight(textTop.value, LocalDensity.current.fontScale, rows).dp
    Row(Modifier.fillMaxWidth().height(height).padding(top = IslandGeometry.EDGE.dp, bottom = IslandGeometry.BOTTOM.dp), verticalAlignment = Alignment.CenterVertically) {
        picture(IslandGeometry.face(rows).dp)
        Spacer(Modifier.width(15.dp))
        Column(Modifier.weight(1f).fillMaxHeight(), verticalArrangement = if (camera) Arrangement.Top else Arrangement.Center) {
            Row(Modifier.fillMaxWidth().height(textTop - IslandGeometry.EDGE.dp), verticalAlignment = Alignment.CenterVertically) {
                // Nothing beside the camera may be wider: the hole is next.
                IslandLabel(who, if (camera) Modifier.widthIn(max = 100.dp) else Modifier.weight(1f), style = whoStyle, color = whoColor)
                if (camera) Spacer(Modifier.weight(1f)) else if (end.isNotEmpty()) Spacer(Modifier.width(10.dp))
                if (end.isNotEmpty()) IslandLabel(end, style = GlassType.Footnote, color = CardGrey)
            }
            text()
        }
        if (trailing != null) { Spacer(Modifier.width(10.dp)); trailing() }
    }
}

private val NameStyle @Composable get() = GlassType.Headline.copy(lineHeight = 22.sp)

/** The app beside the camera, in the colour of what it is for. */
@Composable
private fun JobRow(a: IslandActivity, card: JobCard, appLabel: String, title: String, text: String, color: Color, textTop: Dp, trailing: @Composable () -> Unit) {
    val sub = IslandText.clean(card.rest(text))
    CardRow(textTop, if (sub.isEmpty()) 1 else 2, IslandText.whose(appLabel, card.job), picture = { Portrait(a, card, it) }, trailing = trailing,
        whoColor = if (color == Color.White) CardGrey else color) { TwoLines(title, sub) }
}

@Composable
private fun TwoLines(title: String, sub: String, subLines: Int = 1) {
    IslandLabel(title, style = GlassType.Headline, maxLines = 1)
    if (sub.isNotEmpty()) IslandLabel(sub, style = GlassType.Callout, color = CardGrey, maxLines = subLines)
}

@Composable
private fun RoundButton(glyph: ButtonGlyph, label: String, onClick: () -> Unit) {
    val (fill, icon, tint) = when (glyph) {
        ButtonGlyph.HangUp -> Triple(GlassColors.Red, IslandIcons.HangUp, Color.White)
        ButtonGlyph.Answer -> Triple(GlassColors.Green, IslandIcons.Phone, Color.White)
        ButtonGlyph.Pause -> Triple(Color(0xFF4A2E05), IslandIcons.Pause, GlassColors.Orange)
        ButtonGlyph.Resume -> Triple(Color(0xFF4A2E05), OverlayIcons.Play, GlassColors.Orange)
        ButtonGlyph.Stop -> Triple(Line, GlassIcons.Close, Color.White)
    }
    Box(
        Modifier.size(52.dp).clip(GlassShape.Circle).background(fill).semantics { contentDescription = label }.glassPressable(onClick, shape = GlassShape.Circle),
        contentAlignment = Alignment.Center,
    ) { GlassIcon(icon, size = if (glyph == ButtonGlyph.HangUp) 31.dp else 27.dp, tint = tint) }
}

/** The app's own buttons as round pictures. */
@Composable
private fun RoundButtons(key: String?) {
    val context = LocalContext.current
    val buttons = roundButtons(entryOf(key)?.actions.orEmpty())
    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        buttons.forEach { (glyph, a) -> RoundButton(glyph, a.title) { key?.let { NotificationHub.runAction(context, it, a.index) } } }
    }
}

@Composable
private fun Pill(text: String, fill: Color, ink: Color, modifier: Modifier = Modifier.height(46.dp).widthIn(min = 70.dp, max = 130.dp), onClick: () -> Unit) {
    Box(
        modifier.clip(GlassShape.Circle).background(fill).glassPressable(onClick, shape = GlassShape.Circle).padding(horizontal = 20.dp),
        contentAlignment = Alignment.Center,
    ) { IslandLabel(text, style = GlassType.Headline.copy(fontSize = 16.sp), color = ink) }
}

/** A coloured picture of the island's own, cut like an app icon. */
@Composable
internal fun Tile(icon: ImageVector, size: Dp) =
    Image(icon, contentDescription = null, modifier = Modifier.size(size).clip(GlassShape.rounded(size * 0.23f)))

/** What the app is for, or the app itself where Glass doesn't know. */
@Composable
internal fun JobIcon(card: JobCard?, pkg: String?, size: Dp) {
    val tile = IslandIcons.of(card?.job)
    if (card?.job == Job.Payment && card.good != null) Tick(card.good, if (card.good) GlassColors.Green else GlassColors.Red, size)
    else if (tile != null) Tile(tile, size)
    else if (pkg != null) OverlayAppIcon(pkg, size)
    else GlassIcon(GlassIcons.Bell, size = size)
}

/** The person's photo; without one, or with only a letter on a colour, a drawn portrait that stays theirs. */
@Composable
private fun Person(key: String?, name: String, size: Dp) {
    val entry = entryOf(key)
    val photo = (if (entry?.artwork == com.shivam.glasslauncher.overlay.notifications.NotifArtwork.Avatar) rememberArtwork(entry) else null)
        ?.takeUnless { p -> remember(p) { isLetterTile(p.asAndroidBitmap()) } }
    if (photo != null) Image(photo, contentDescription = null, modifier = Modifier.size(size).clip(GlassShape.Circle))
    else Image(IslandIcons.faceOf(name), contentDescription = null, modifier = Modifier.size(size).clip(GlassShape.Circle))
}

private fun isLetterTile(photo: android.graphics.Bitmap): Boolean {
    val small = android.graphics.Bitmap.createScaledBitmap(photo, 24, 24, true)
    // The middle, so that a round picture's corners don't count.
    return isFlat(IntArray(256).also { small.getPixels(it, 0, 16, 4, 4, 16, 16) })
}

/** Mostly one colour: a letter or a silhouette, not a photo. */
internal fun isFlat(pixels: IntArray): Boolean {
    fun far(a: Int, b: Int) = listOf(0, 8, 16).maxOf { kotlin.math.abs((a shr it and 0xFF) - (b shr it and 0xFF)) }
    val most = pixels.groupBy { it and 0xF0F0F0 }.maxBy { it.value.size }.value.first()
    return pixels.count { far(it, most) <= 10 } > pixels.size * 0.55f
}

/** The app, small, in the corner of a bigger picture. */
@Composable
private fun Badged(pkg: String?, badge: Dp = 18.dp, picture: @Composable () -> Unit) = Box {
    picture()
    if (pkg != null) Box(Modifier.align(Alignment.BottomEnd).offset(x = 5.dp, y = 5.dp).clip(GlassShape.rounded(badge * 0.36f)).background(Color.Black).padding(2.dp)) { OverlayAppIcon(pkg, badge) }
}

/** The person's photo or the picture of the [card]'s job, with the app as a badge; else the app itself. */
@Composable
private fun Portrait(a: IslandActivity, card: JobCard, size: Dp) {
    val photo = entryOf(a.notificationKey)?.artwork == com.shivam.glasslauncher.overlay.notifications.NotifArtwork.Avatar
    when {
        photo -> Badged(a.sourcePackage) { Person(a.notificationKey, "", size) }
        IslandIcons.of(card.job) != null -> Badged(a.sourcePackage) { JobIcon(card, a.sourcePackage, size) }
        else -> JobIcon(card, a.sourcePackage, size)
    }
}

@Composable
private fun Tick(good: Boolean, color: Color, size: Dp = 48.dp) {
    val pop = remember { Animatable(0.4f) }
    LaunchedEffect(Unit) { pop.animateTo(1f, androidx.compose.animation.core.spring(dampingRatio = 0.55f, stiffness = 380f)) }
    Box(
        Modifier.size(size).graphicsLayer { scaleX = pop.value; scaleY = pop.value }.clip(GlassShape.Circle).background(color),
        contentAlignment = Alignment.Center,
    ) { GlassIcon(if (good) GlassIcons.Check else GlassIcons.Close, size = size * 0.62f, tint = if (good) Color.Black else Color.White) }
}

/** The way there: the part behind, the stops, and what is on its way. */
@Composable
internal fun Track(fraction: Float, steps: List<Float>, color: Color, glyph: ImageVector?) {
    val at by androidx.compose.animation.core.animateFloatAsState(fraction, androidx.compose.animation.core.spring(dampingRatio = 0.9f, stiffness = 60f), label = "track")
    Box(Modifier.fillMaxWidth().height(34.dp)) {
        Canvas(Modifier.fillMaxWidth().height(34.dp)) {
            val edge = 17.dp.toPx()
            val y = size.height / 2
            fun x(f: Float) = edge + (size.width - 2 * edge) * f
            drawLine(Line, Offset(4.dp.toPx(), y), Offset(size.width - 4.dp.toPx(), y), 6.dp.toPx(), StrokeCap.Round)
            drawLine(color, Offset(4.dp.toPx(), y), Offset(x(at), y), 6.dp.toPx(), StrokeCap.Round)
            (steps + 1f).forEach { s ->
                drawCircle(Color.Black, 9.dp.toPx(), Offset(x(s), y))
                drawCircle(if (s <= at + 0.001f) color else Line, 6.5.dp.toPx(), Offset(x(s), y))
            }
            val r = (if (glyph != null) 17 else 10).dp.toPx()
            drawCircle(Color.Black, r + 3.dp.toPx(), Offset(x(at), y))
            drawCircle(color, r, Offset(x(at), y))
        }
        if (glyph != null) androidx.compose.foundation.layout.BoxWithConstraints(Modifier.fillMaxWidth()) {
            GlassIcon(glyph, Modifier.offset { androidx.compose.ui.unit.IntOffset(((17.dp + (maxWidth - 34.dp) * at) - 11.dp).roundToPx(), 6.dp.roundToPx()) }, size = 22.dp, tint = Color.Black)
        }
    }
}

/** Platform, coach, seat: a small word over each value. A number plate looks like one. */
@Composable
private fun Facts(card: JobCard) {
    Column(Modifier.fillMaxWidth()) {
        Box(Modifier.fillMaxWidth().height(1.dp).background(Line))
        Row(Modifier.fillMaxWidth().padding(top = 9.dp), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            card.facts.take(5).forEach { f ->
                if (f.label == "Plate") Box(Modifier.clip(GlassShape.rounded(7.dp)).background(Color(0xFFF6F3EA)).padding(horizontal = 11.dp, vertical = 5.dp)) {
                    IslandLabel(f.value, style = GlassType.Headline.copy(fontSize = 19.sp, fontWeight = FontWeight.Bold, letterSpacing = 0.04.em), color = Color(0xFF14161A))
                } else if (f.label == "PIN") Row(verticalAlignment = Alignment.CenterVertically) {
                    IslandLabel("PIN", style = GlassType.Callout, color = CardGrey)
                    Spacer(Modifier.width(8.dp))
                    IslandLabel(f.value, style = big(34.dp))
                } else Column {
                    IslandLabel(f.label, style = GlassType.Footnote, color = CardGrey)
                    IslandLabel(f.value, style = GlassType.Headline.copy(fontSize = 19.sp))
                }
            }
        }
    }
}

/** The right side of a card: a tick, a big number, or the app's own button when it is what one wants next. */
@Composable
private fun Hero(card: JobCard, key: String?, color: Color) {
    val context = LocalContext.current
    val action = if (card.job == Job.Meeting || card.job == Job.Answer || card.good == false)
        entryOf(key)?.actions?.firstOrNull { a -> !a.hasRemoteInput && listOf("join", "read", "view", "open", "retry", "try").any { a.title.lowercase().startsWith(it) } } else null
    when {
        action != null && card.good != null -> Pill(action.title, if (card.job == Job.Meeting) GlassColors.Green else Color.White, Color.Black) { key?.let { NotificationHub.runAction(context, it, action.index) } }
        card.hero.isNotEmpty() -> Row(verticalAlignment = Alignment.Bottom) {
            IslandLabel(card.hero, style = big(if (card.hero.length > 6) 28.dp else 38.dp), color = color)
            if (card.unit.isNotEmpty()) IslandLabel(card.unit, Modifier.padding(start = 5.dp, bottom = 5.dp), style = GlassType.Callout, color = color)
        }
        // A payment has its tick on the left.
        card.good != null && card.job != Job.Payment -> Tick(card.good, if (card.good) (if (color == Color.White) GlassColors.Green else color) else color)
    }
}

@Composable
private fun MinutesRing(minutes: Int?, fraction: Float, color: Color) = Box(contentAlignment = Alignment.Center) {
    ProgressRing(fraction, color, 52.dp, stroke = 5.dp)
    if (minutes != null) IslandLabel("$minutes", style = big(22.dp))
}

@Composable
internal fun TripCard(a: IslandActivity, c: IslandContent.Trip, textTop: Dp) = Column {
    val color = jobColor(c.card)
    val ring = c.card.job == Job.Grocery
    JobRow(a, c.card, entryOf(a.notificationKey)?.appLabel.orEmpty(), IslandText.clean(c.title), c.text, color, textTop,
        trailing = {
            if (ring) MinutesRing(c.minutes, c.fraction, color)
            else if (c.minutes != null) Hero(JobCard(c.card.job, "${c.minutes}", "min"), null, color)
            else if (c.fraction >= 1f) Tick(true, if (color == Color.White) GlassColors.Green else color)
        })
    if (c.card.facts.isNotEmpty()) Facts(c.card)
    else if (!ring) Track(c.fraction, TripStage.entries.map { it.start }.dropLast(1), color, if (c.card.job == Job.Ride) OverlayIcons.Car else OverlayIcons.Scooter)
}

@Composable
internal fun LiveCard(a: IslandActivity, c: IslandContent.Live, textTop: Dp) = Column {
    val color = jobColor(c.card, c.accent)
    JobRow(a, c.card, entryOf(a.notificationKey)?.appLabel.orEmpty(), IslandText.clean(c.title), c.text, color, textTop,
        trailing = {
            when {
                c.card.hero.isNotEmpty() || c.card.good != null -> Hero(c.card, a.notificationKey, color)
                c.clock > 0 -> LiveClock(c.clock, c.countDown, big(36.dp, FontWeight.Light), color)
                c.short.isNotBlank() -> IslandLabel(IslandText.clean(c.short), Modifier.widthIn(max = 130.dp), style = big(if (c.short.length > 6) 24.dp else 34.dp), color = color)
                c.fraction != null && c.steps.isEmpty() -> ProgressRing(c.fraction, color, 48.dp, stroke = 4.5.dp)
            }
        })
    if (c.card.facts.isNotEmpty()) Facts(c.card)
    else if (c.fraction != null && c.steps.isNotEmpty()) Track(c.fraction, c.steps, color, null)
}

@Composable
internal fun PeekCard(a: IslandActivity, c: IslandContent.Peek, textTop: Dp) {
    val card = c.card
    val title = IslandText.orFallback(c.title, c.appLabel)
    if (card != null) return Column {
        val sub = IslandText.clean(card.rest(c.text))
        CardRow(textTop, if (sub.isEmpty()) 0 else 1, title, picture = { Portrait(a, card, it) }, trailing = { Hero(card, a.notificationKey, jobColor(card)) },
            whoStyle = NameStyle, whoColor = Color.White, camera = false) {
            if (sub.isNotEmpty()) IslandLabel(sub, style = GlassType.Callout, color = CardGrey)
        }
        if (card.facts.isNotEmpty()) Facts(card)
    }
    val rows = IslandGeometry.messageRows(c, LocalDensity.current.fontScale)
    CardRow(textTop, rows, title,
        picture = { From(a, c, it) }, whoStyle = NameStyle, whoColor = Color.White, end = newness(c), camera = false) { Message(c, rows) }
}

private fun newness(c: IslandContent.Peek) = if (c.count > 1) "${c.count} new" else "now"

@Composable
private fun From(a: IslandActivity, c: IslandContent.Peek, size: Dp) =
    if (c.person) Badged(a.sourcePackage, 21.dp) { Person(a.notificationKey, c.title, size) } else if (c.card != null) Portrait(a, c.card, size) else JobIcon(null, a.sourcePackage, size)

/** The card pulled down: the whole message, and under it what to do with it, always in the same place. */
@Composable
internal fun PulledCard(a: IslandActivity, c: IslandContent.Peek, stage: CardStage, draft: String, onDraft: (String) -> Unit, calls: IslandCallbacks) {
    val scale = LocalDensity.current.fontScale.coerceAtLeast(1f)
    val textTop = IslandGeometry.cardTextTop(scale).dp
    val name = IslandText.orFallback(c.title, c.appLabel)
    if (stage == CardStage.Sent) return CardRow(textTop, 2, "Sent to $name", picture = { Tick(true, GlassColors.Green, it) }, whoStyle = NameStyle, whoColor = Color.White, camera = false) {
        IslandLabel(IslandText.clean(draft), style = GlassType.Callout, color = CardGrey)
    }
    var failed by remember { mutableStateOf(false) }
    Column(Modifier.fillMaxSize().padding(top = IslandGeometry.EDGE.dp, bottom = IslandGeometry.BOTTOM.dp)) {
        Row(Modifier.fillMaxWidth().weight(1f)) {
            From(a, c, IslandGeometry.face(2).dp)
            Spacer(Modifier.width(15.dp))
            Column(Modifier.weight(1f)) {
                Row(Modifier.fillMaxWidth().height(textTop - IslandGeometry.EDGE.dp), verticalAlignment = Alignment.CenterVertically) {
                    IslandLabel(name, Modifier.weight(1f), style = NameStyle)
                    if (failed) IslandLabel("Not sent", style = GlassType.Footnote, color = GlassColors.Red)
                    else if (c.count > 1) IslandLabel(newness(c), style = GlassType.Footnote, color = CardGrey)
                    if (stage != CardStage.Write) {
                        Spacer(Modifier.width(12.dp))
                        // Small to look at, large enough for a finger.
                        Box(Modifier.width(22.dp), contentAlignment = Alignment.Center) {
                            Box(Modifier.requiredSize(48.dp).semantics { contentDescription = "Remind me later" }
                                .glassPressable({ calls.onStage(if (stage == CardStage.Later) CardStage.Open else CardStage.Later) }, shape = GlassShape.Circle), contentAlignment = Alignment.Center) {
                                GlassIcon(OverlayIcons.Clock, size = 22.dp, tint = if (stage == CardStage.Later) Sky else CardGrey)
                            }
                        }
                    }
                }
                val rows = IslandGeometry.wholeRows(c, scale)
                // Only a letter scrolls: a scrolling text would take the swipe that puts the card away.
                Column(if (rows > IslandGeometry.MOST_ROWS) Modifier.verticalScroll(rememberScrollState()) else Modifier) { Message(c, rows, whole = true) }
            }
        }
        Spacer(Modifier.height(IslandGeometry.EDGE.dp))
        Row(Modifier.fillMaxWidth().height((IslandGeometry.BUTTONS * scale).dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            val half = Modifier.weight(1f).fillMaxHeight()
            when (stage) {
                CardStage.Later -> {
                    val (label, ms) = remember { Cards.later(java.time.LocalDateTime.now()) }
                    Pill("In an hour", Line, Color.White, half) { calls.onRemind(Cards.HOUR_MS) }
                    Pill("$label at 8", Line, Color.White, half) { calls.onRemind(ms) }
                }
                CardStage.Write -> AnswerField(name, draft, { failed = false; onDraft(it) }) { if (draft.isNotBlank()) failed = !calls.onReply(draft.trim()) }
                else -> {
                    val buttons = entryOf(a.notificationKey)?.let(Cards::buttons) ?: listOf(CardButton("Clear", CardAct.Clear), CardButton("Open", CardAct.Open))
                    buttons.forEachIndexed { i, b ->
                        val main = i == buttons.lastIndex
                        Pill(b.title, if (!main) Line else if (c.missed) GlassColors.Green else Color.White, if (main) Color.Black else Color.White, half) { calls.onButton(b) }
                    }
                }
            }
        }
    }
}

/** Nothing is sent but by the blue arrow: the keyboard's own key only closes the keyboard. */
@Composable
private fun AnswerField(name: String, text: String, onText: (String) -> Unit, onSend: () -> Unit) {
    val focus = remember { FocusRequester() }
    val keyboard = LocalSoftwareKeyboardController.current
    val windowFocused = LocalWindowInfo.current.isWindowFocused
    // The keyboard only comes to a window that has the focus, and this one gets it a moment later.
    LaunchedEffect(windowFocused) { if (windowFocused) { try { focus.requestFocus() } catch (_: Exception) { }; keyboard?.show() } }
    val style = GlassType.Headline.copy(fontWeight = FontWeight.Normal, color = Color.White)
    Row(Modifier.fillMaxSize().clip(GlassShape.Circle).background(Line).padding(start = 18.dp, end = 5.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
            if (text.isEmpty()) IslandLabel("Reply to $name", style = style, color = CardGrey)
            BasicTextField(text, onText, Modifier.fillMaxWidth().focusRequester(focus).semantics { contentDescription = "Reply to $name" }, textStyle = style, singleLine = true,
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences), cursorBrush = SolidColor(Sky))
        }
        Spacer(Modifier.width(8.dp))
        Box(Modifier.fillMaxHeight().padding(vertical = 5.dp).aspectRatio(1f).clip(GlassShape.Circle).background(if (text.isBlank()) CardGrey.copy(alpha = 0.4f) else Color(0xFF0A84FF))
            .semantics { contentDescription = "Send" }.glassPressable(onSend, shape = GlassShape.Circle, enabled = text.isNotBlank()), contentAlignment = Alignment.Center) {
            GlassIcon(OverlayIcons.ArrowUp, size = 22.dp, tint = Color.White)
        }
    }
}

/** Under the empty pill: torch, a five-minute timer and the recorder. */
@Composable
internal fun QuickCard(a: IslandActivity) {
    val context = LocalContext.current
    val (torch, switchTorch) = rememberTorch()
    fun start(intent: Intent) {
        try { context.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) } catch (_: Exception) { }
        IslandEngine.get(context).dismiss(a.id)
    }
    Row(Modifier.fillMaxWidth().padding(top = IslandGeometry.EDGE.dp), horizontalArrangement = Arrangement.SpaceEvenly) {
        QuickButton("Torch", OverlayIcons.FlashlightFill, torch, switchTorch)
        QuickButton("5 minutes", IslandIcons.Dial, false) {
            start(Intent(AlarmClock.ACTION_SET_TIMER).putExtra(AlarmClock.EXTRA_LENGTH, 300).putExtra(AlarmClock.EXTRA_SKIP_UI, true))
        }
        QuickButton("Record", OverlayIcons.Mic, false) { start(Intent(MediaStore.Audio.Media.RECORD_SOUND_ACTION)) }
    }
}

@Composable
private fun QuickButton(label: String, icon: ImageVector, on: Boolean, onClick: () -> Unit) = Column(horizontalAlignment = Alignment.CenterHorizontally) {
    Box(Modifier.size(60.dp).clip(GlassShape.Circle).background(if (on) Color.White else Line).semantics { contentDescription = if (on) "$label, on" else label }.glassPressable(onClick, shape = GlassShape.Circle),
        contentAlignment = Alignment.Center) { GlassIcon(icon, size = 28.dp, tint = if (on) Color.Black else Color.White) }
    Spacer(Modifier.height(6.dp))
    IslandLabel(label, style = GlassType.Footnote, color = CardGrey)
}

/** A mail's subject and how it begins, or a message with the group it was written in; [rows] lines in all, or the [whole] of it. */
@Composable
private fun Message(c: IslandContent.Peek, rows: Int, whole: Boolean = false) {
    if (rows == 0) return
    val style = GlassType.Callout.copy(lineHeight = 20.sp)
    if (c.subject.isNotEmpty()) IslandLabel(IslandText.clean(c.subject), style = style.copy(fontWeight = FontWeight.SemiBold))
    val text = if (whole) IslandText.truncate(c.text.trim(), 5000) else IslandText.clean(c.text)
    if (text.isEmpty()) return
    val line = androidx.compose.ui.text.buildAnnotatedString {
        if (c.chat.isNotEmpty()) { pushStyle(androidx.compose.ui.text.SpanStyle(color = CardGrey)); append(IslandText.clean(c.chat, 24) + ": "); pop() }
        append(text)
    }
    androidx.compose.material3.Text(line, style = style, color = if (c.missed) GlassColors.Red else if (c.subject.isEmpty() || whole) Color(0xFFE4E4E8) else CardGrey,
        maxLines = if (whole) Int.MAX_VALUE else if (c.subject.isEmpty()) rows else 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
}

@Composable
internal fun CodeCard(a: IslandActivity, c: IslandContent.Code, textTop: Dp) = Column {
    val engine = IslandEngine.get(LocalContext.current)
    Row(Modifier.fillMaxWidth().height(textTop).padding(top = 12.dp), verticalAlignment = Alignment.CenterVertically) {
        Tile(IslandIcons.Key, 24.dp)
        IslandLabel(IslandText.clean(c.from), Modifier.padding(horizontal = 9.dp).weight(1f), style = GlassType.Subhead)
        IslandLabel("One-time code", style = GlassType.Footnote, color = CardGrey)
    }
    Row(Modifier.fillMaxWidth().height(58.dp), verticalAlignment = Alignment.CenterVertically) {
        IslandLabel(c.spaced, Modifier.weight(1f).semantics { contentDescription = c.code.toList().joinToString(" ") }, style = big(if (c.spaced.length > 7) 36.dp else 44.dp).copy(letterSpacing = 0.05.em))
        Pill("Copy", Sky, Color.Black) { engine.copyCode(a) }
    }
    if (c.purpose.isNotEmpty()) IslandLabel("For " + c.purpose, style = GlassType.Footnote, color = CardGrey)
}

@Composable
internal fun CallCard(a: IslandActivity, c: IslandContent.Call, textTop: Dp, plainButtons: @Composable () -> Unit) = Column {
    val round = roundButtons(entryOf(a.notificationKey)?.actions.orEmpty()).isNotEmpty()
    val name = IslandText.shortName(c.name, IslandGeometry.beside(LocalDensity.current.fontScale))
    CardRow(textTop, 1, name ?: if (c.incoming) "Calling you" else "Call", picture = { Person(a.notificationKey, c.name, it) }, trailing = { if (round) RoundButtons(a.notificationKey) },
        whoStyle = if (name == null) GlassType.Subhead else NameStyle, whoColor = if (name == null) CardGrey else Color.White) {
        val quiet = GlassType.Callout
        if (name == null) IslandLabel(IslandText.clean(c.name), style = NameStyle)
        else if (c.incoming) IslandLabel("Incoming call", style = quiet, color = CardGrey)
        else if (c.since == 0L) IslandLabel("Calling…", style = quiet, color = CardGrey)
        else LiveClock(c.since, false, quiet, GlassColors.Green)
    }
    if (!round) plainButtons()
}

@Composable
internal fun ClockCard(a: IslandActivity, c: IslandContent.Clock, textTop: Dp, plainButtons: @Composable () -> Unit) = Column {
    val round = roundButtons(entryOf(a.notificationKey)?.actions.orEmpty()).isNotEmpty()
    val height = IslandGeometry.rowHeight(textTop.value, LocalDensity.current.fontScale, 2).dp
    Row(Modifier.fillMaxWidth().height(height), verticalAlignment = Alignment.CenterVertically) {
        if (round) RoundButtons(a.notificationKey) else GlassIcon(IslandIcons.Dial, size = 48.dp, tint = GlassColors.Orange)
        // The time stands right of the camera, what it is for under it.
        Column(Modifier.weight(1f).padding(start = 14.dp), horizontalAlignment = Alignment.End) {
            if (c.hasChronometer) LiveClock(c.base, c.countDown, big(46.dp, FontWeight.Light).copy(lineHeight = 1.em), GlassColors.Orange)
            else IslandLabel(IslandText.clean(c.text), Modifier.widthIn(max = 170.dp), style = big(28.dp), color = GlassColors.Orange)
            IslandLabel(IslandText.clean(c.label), style = GlassType.Callout, color = GlassColors.Orange)
        }
    }
    if (!round) plainButtons()
}

/** Maps sends the arrow for this very turn as its picture; else the words tell the way. */
@Composable
internal fun TurnArrow(a: IslandActivity, c: IslandContent.Navigation, size: Dp) {
    val turn = entryOf(a.notificationKey)?.let { rememberArtwork(it) }
    if (turn != null) return Image(turn, contentDescription = null, modifier = Modifier.size(size))
    val left = turnsLeft(c.primary, c.secondary) ?: return GlassIcon(OverlayIcons.Navigate, size = size * 0.85f, tint = Sky)
    GlassIcon(IslandIcons.TurnLeft, Modifier.graphicsLayer { scaleX = if (left) 1f else -1f }, size = size * 0.95f, tint = Sky)
}

@Composable
internal fun NavigationCard(a: IslandActivity, c: IslandContent.Navigation, textTop: Dp) = Column {
    val scale = LocalDensity.current.fontScale
    val far = IslandGeometry.distanceBeside(c, scale)
    val rows = IslandGeometry.turnRows(c, scale)
    CardRow(textTop, rows, far ?: IslandText.whose(entryOf(a.notificationKey)?.appLabel.orEmpty()), picture = {
        Box(Modifier.size(it).clip(GlassShape.Circle).background(Color(0xFF0D3A4D)), contentAlignment = Alignment.Center) { TurnArrow(a, c, it * 0.66f) }
    }, whoStyle = if (far == null) GlassType.Subhead else big(22.dp, FontWeight.SemiBold).copy(lineHeight = 1.1.em), whoColor = if (far == null) CardGrey else Color.White) {
        if (far == null) IslandLabel(IslandText.clean(c.primary), style = NameStyle)
        val second = IslandText.clean(c.secondary)
        if (second.isNotEmpty()) IslandLabel(second, style = GlassType.Callout.copy(lineHeight = 20.sp), maxLines = if (far == null) 1 else rows)
    }
    val rest = IslandText.clean(c.rest)
    if (rest.isNotEmpty()) {
        Box(Modifier.fillMaxWidth().height(1.dp).background(Line))
        IslandLabel(rest, Modifier.padding(top = 8.dp), style = GlassType.Footnote, color = CardGrey)
    }
}

@Composable
internal fun ProgressCard(a: IslandActivity, c: IslandContent.Progress, textTop: Dp) = CardRow(textTop, 2, IslandText.whose(entryOf(a.notificationKey)?.appLabel.orEmpty()),
    picture = { Badged(a.sourcePackage) { Tile(IslandIcons.File, it) } },
    whoColor = Sky,
    trailing = {
        val cancel = roundButtons(entryOf(a.notificationKey)?.actions.orEmpty()).firstOrNull { it.first == ButtonGlyph.Stop }?.second
        val context = LocalContext.current
        val stop = if (cancel != null) Modifier.semantics { contentDescription = cancel.title }.glassPressable({ a.notificationKey?.let { NotificationHub.runAction(context, it, cancel.index) } }, shape = GlassShape.Circle) else Modifier
        Box(stop, contentAlignment = Alignment.Center) {
            ProgressRing(if (c.indeterminate) 0.25f else c.fraction, Sky, 52.dp, stroke = 4.5.dp)
            if (cancel != null) Box(Modifier.size(14.dp).clip(GlassShape.rounded(3.dp)).background(Sky))
            else GlassIcon(if (c.upload) OverlayIcons.ArrowUp else OverlayIcons.ArrowDown, size = 24.dp, tint = Sky)
        }
    }) {
    TwoLines(IslandText.clean(c.title), if (c.indeterminate) (if (c.upload) "Sending" else "In progress") else "${(c.fraction * 100).toInt()}% done")
}

@Composable
internal fun ChargingCard(c: IslandContent.Charging, watts: String, textTop: Dp) = CardRow(textTop, 1, "Charging",
    picture = { Box(Modifier.size(it).clip(GlassShape.Circle).background(Color(0xFF0D3A1A)), contentAlignment = Alignment.Center) { GlassIcon(IslandIcons.Bolt, size = 30.dp, tint = GlassColors.Green) } },
    trailing = { IslandLabel("${c.level}%", style = big(38.dp), color = GlassColors.Green) }, whoStyle = NameStyle, whoColor = Color.White,
) { IslandLabel(watts, style = GlassType.Callout, color = CardGrey) }

@Composable
internal fun EarbudsCard(c: IslandContent.Earbuds, textTop: Dp) {
    val low = c.level <= IslandEngine.LOW_EARBUDS
    val color = if (low) GlassColors.Red else GlassColors.Green
    val name = IslandText.shortName(c.name, IslandGeometry.beside(LocalDensity.current.fontScale))?.takeIf { it == IslandText.clean(c.name) }
    CardRow(textTop, 1, name ?: if (low) "Battery low" else "Connected", picture = { Tile(IslandIcons.Buds, it) },
        trailing = { Box(contentAlignment = Alignment.Center) { ProgressRing(c.level / 100f, color, 52.dp, stroke = 5.dp); IslandLabel("${c.level}", style = big(20.dp)) } },
        whoStyle = if (name == null) GlassType.Subhead else NameStyle, whoColor = if (name == null) CardGrey else Color.White,
    ) { if (name == null) IslandLabel(IslandText.clean(c.name), style = NameStyle) else IslandLabel(if (low) "Battery low" else "Connected", style = GlassType.Callout, color = CardGrey) }
}

/** The bell swings once. */
@Composable
internal fun SwingingBell(size: Dp, icon: ImageVector, quiet: Boolean) {
    val turn = remember { Animatable(0f) }
    LaunchedEffect(quiet) { turn.animateTo(0f, keyframes { durationMillis = 800; 18f at 160; -14f at 360; 8f at 560 }) }
    if (!quiet) return GlassIcon(icon, Modifier.graphicsLayer { rotationZ = turn.value }, size = size * 0.85f)
    Box(Modifier.size(size).clip(GlassShape.Circle).background(GlassColors.Red), contentAlignment = Alignment.Center) {
        GlassIcon(icon, Modifier.graphicsLayer { rotationZ = turn.value }, size = size * 0.68f, tint = Color.White)
    }
}
