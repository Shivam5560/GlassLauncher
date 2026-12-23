package com.shivam.glasslauncher.overlay

import android.text.format.DateFormat
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.shivam.glasslauncher.ui.glass.numbers
import com.shivam.glasslauncher.overlay.notifications.StretchClock
import com.shivam.glasslauncher.overlay.notifications.rememberLockWeather
import com.shivam.glasslauncher.ui.glass.GlassColors
import com.shivam.glasslauncher.ui.glass.GlassIcon
import com.shivam.glasslauncher.ui.glass.GlassShape
import com.shivam.glasslauncher.ui.glass.GlassText
import com.shivam.glasslauncher.ui.glass.GlassType
import com.shivam.glasslauncher.ui.home.clockFace
import com.shivam.glasslauncher.ui.home.hands
import com.shivam.glasslauncher.widgets.BatteryRepository
import com.shivam.glasslauncher.widgets.CalendarEvent
import com.shivam.glasslauncher.widgets.CalendarRepository
import com.shivam.glasslauncher.widgets.PhotoStore
import com.shivam.glasslauncher.widgets.WidgetKind
import com.shivam.glasslauncher.widgets.WidgetRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import java.io.File
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import com.shivam.glasslauncher.ui.glass.quietTap

private val NightRed = Color(0xFFE0382B)

/**
 * The faces of StandBy, side by side: the clock with your day, the time alone, and your photos. [turn] turns them for
 * a phone on its side; [night] shows them in dim red.
 */
@Composable
fun StandBy(turn: Int, night: Boolean, onLeave: () -> Unit) {
    val context = LocalContext.current
    var now by remember { mutableStateOf(LocalDateTime.now()) }
    LaunchedEffect(Unit) {
        while (true) {
            now = LocalDateTime.now()
            delay(1_000L - System.currentTimeMillis() % 1_000)
        }
    }
    val prefs = remember { context.getSharedPreferences("standby", android.content.Context.MODE_PRIVATE) }
    // The photos picked for a Photos widget; Glass sees no others.
    val photos by produceState(emptyList<File>()) {
        val widgets = WidgetRepository.get(context).state
        value = withContext(Dispatchers.IO) { widgets.value?.instances?.values.orEmpty().filter { it.kind == WidgetKind.PHOTOS }.flatMap { PhotoStore.files(context, it.id) } }
    }
    val pages = if (photos.isEmpty()) 2 else 3
    val pager = rememberPagerState(prefs.getInt("page", 0).coerceIn(0, 1)) { pages }
    LaunchedEffect(pager.settledPage) { prefs.edit().putInt("page", pager.settledPage).apply() }
    val ink = if (night) NightRed else Color.White
    val accent = if (night) NightRed else GlassColors.Orange
    val dim by animateFloatAsState(if (night) 0.75f else 1f, tween(900), label = "night")
    // Nothing stays on the same pixels for more than a minute.
    val drift = listOf(0 to 0, 5 to 3, 8 to -2, 3 to -6, -4 to -5, -8 to 1, -5 to 5, 1 to 7)[now.minute % 8]
    Box(
        Modifier.fillMaxSize().background(Color.Black)
            .layout { m, c ->
                val side = turn != 0 && c.maxHeight > c.maxWidth
                val p = m.measure(if (side) Constraints.fixed(c.maxHeight, c.maxWidth) else Constraints.fixed(c.maxWidth, c.maxHeight))
                layout(c.maxWidth, c.maxHeight) {
                    p.placeWithLayer((c.maxWidth - p.width) / 2, (c.maxHeight - p.height) / 2) { rotationZ = if (side) turn.toFloat() else 0f }
                }
            }
            .quietTap(Unit, "Close StandBy", onLeave)
            .graphicsLayer { alpha = dim }
            .offset(drift.first.dp, drift.second.dp),
    ) {
        HorizontalPager(pager, Modifier.fillMaxSize(), beyondViewportPageCount = 0) { page ->
            BoxWithConstraints(Modifier.fillMaxSize()) {
                val wide = maxWidth > maxHeight
                when (page) {
                    0 -> DayFace(now, wide, ink, accent)
                    1 -> TimeFace(now, ink, accent)
                    else -> PhotoFace(photos, now, night)
                }
            }
        }
    }
}

@Composable
private fun DayFace(now: LocalDateTime, wide: Boolean, ink: Color, accent: Color) {
    val dial: @Composable (Modifier) -> Unit = { m ->
        Canvas(m.aspectRatio(1f)) {
            val r = size.minDimension / 2
            clockFace(r, ink)
            hands(now.toLocalTime(), r, ink, accent)
        }
    }
    if (wide) Row(Modifier.fillMaxSize().padding(horizontal = 64.dp, vertical = 40.dp), Arrangement.SpaceEvenly, Alignment.CenterVertically) {
        dial(Modifier.fillMaxHeight())
        Spacer(Modifier.width(56.dp))
        Day(now, ink, accent, Modifier.weight(1f))
    } else Column(Modifier.fillMaxSize().padding(horizontal = 40.dp, vertical = 90.dp), Arrangement.SpaceEvenly, Alignment.CenterHorizontally) {
        dial(Modifier.fillMaxWidth())
        Day(now, ink, accent, Modifier.fillMaxWidth())
    }
}

/** The date in large, then what comes next and the weather. */
@Composable
private fun Day(now: LocalDateTime, ink: Color, accent: Color, modifier: Modifier) {
    val context = LocalContext.current
    val events by produceState(emptyList<CalendarEvent>(), now.toLocalDate(), now.minute / 5) {
        value = CalendarRepository.upcoming(context, days = 1).filter { !it.allDay }.take(2)
    }
    val battery by remember { BatteryRepository.phone(context) }.collectAsState(null)
    val weather = rememberLockWeather()
    val line = GlassType.Body.copy(fontSize = 19.sp, lineHeight = 26.sp, fontWeight = FontWeight.Medium)
    Column(modifier) {
        GlassText(now.format(DateTimeFormatter.ofPattern("EEEE")), style = GlassType.Title.copy(fontSize = 30.sp, lineHeight = 36.sp, fontWeight = FontWeight.SemiBold), color = accent, maxLines = 1)
        GlassText("${now.dayOfMonth}", style = GlassType.LargeTitle.copy(fontSize = 112.sp, lineHeight = 116.sp, letterSpacing = (-4).sp, fontWeight = FontWeight.SemiBold).numbers, color = ink, maxLines = 1)
        val pattern = if (DateFormat.is24HourFormat(context)) "H:mm" else "h:mm a"
        if (events.isEmpty()) GlassText("Nothing more today", style = line, color = ink.copy(alpha = 0.6f), maxLines = 1)
        events.forEach { e -> GlassText("${DateFormat.format(pattern, e.begin)}  ${e.title}", style = line, color = ink.copy(alpha = 0.9f), maxLines = 1) }
        Spacer(Modifier.height(12.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            weather?.let { (icon, temperature) ->
                GlassIcon(icon, size = 22.dp, tint = ink)
                GlassText(temperature, Modifier.padding(start = 6.dp, end = 20.dp), style = line, color = ink, maxLines = 1)
            }
            battery?.let { b ->
                GlassIcon(OverlayIcons.Bolt, size = 20.dp, tint = if (ink == Color.White) GlassColors.Green else ink)
                GlassText("${b.percent}%", Modifier.padding(start = 4.dp), style = line, color = ink, maxLines = 1)
            }
        }
    }
}

@Composable
private fun TimeFace(now: LocalDateTime, ink: Color, accent: Color) {
    val context = LocalContext.current
    val time = now.format(DateTimeFormatter.ofPattern(if (DateFormat.is24HourFormat(context)) "H:mm" else "h:mm"))
    val look = OverlayPrefs.state(context).collectAsState().value.clock
    BoxWithConstraints(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        // The lock screen's numerals, as large as the screen lets them be.
        val scale = minOf(maxWidth / 400.dp, maxHeight / 250.dp)
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            GlassText(now.format(DateTimeFormatter.ofPattern("EEE d MMM")), style = GlassType.Title.copy(fontSize = 26.sp, fontWeight = FontWeight.SemiBold), color = accent, maxLines = 1)
            Spacer(Modifier.height(18.dp))
            Box(Modifier.size(380.dp * scale, 170.dp * scale), contentAlignment = Alignment.Center) {
                val h = with(LocalDensity.current) { 170.dp.toPx() }
                StretchClock(
                    time, h, look.copy(color = if (ink == Color.White) look.color.takeIf { it != ClockColor.Glass } ?: ClockColor.White else ClockColor.White), { h },
                    Modifier.size(380.dp, 170.dp).graphicsLayer { scaleX = scale; scaleY = scale }.then(if (ink == Color.White) Modifier else Modifier.tinted(ink)),
                )
            }
        }
    }
}

internal fun Modifier.tinted(color: Color) = graphicsLayer { compositingStrategy = androidx.compose.ui.graphics.CompositingStrategy.Offscreen }
    .drawWithContent { drawContent(); drawRect(color, blendMode = androidx.compose.ui.graphics.BlendMode.SrcAtop) }

@Composable
private fun PhotoFace(files: List<File>, now: LocalDateTime, night: Boolean) {
    val file = files[(now.minute / 2 + now.hour * 30) % files.size]
    val image by produceState<ImageBitmap?>(null, file) { value = PhotoStore.load(file, 1600)?.asImageBitmap() ?: value }
    Box(Modifier.fillMaxSize().padding(14.dp).clip(GlassShape.rounded(34.dp))) {
        Crossfade(image, animationSpec = tween(900), label = "photo") { img ->
            if (img != null) Image(img, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop, colorFilter = if (night) ColorFilter.tint(NightRed, androidx.compose.ui.graphics.BlendMode.Modulate) else null)
        }
        val context = LocalContext.current
        val time = now.format(DateTimeFormatter.ofPattern(if (DateFormat.is24HourFormat(context)) "H:mm" else "h:mm"))
        GlassText(
            time, Modifier.align(Alignment.BottomStart).padding(28.dp),
            style = GlassType.LargeTitle.copy(fontSize = 64.sp, lineHeight = 68.sp, fontWeight = FontWeight.SemiBold, shadow = com.shivam.glasslauncher.ui.glass.screenTextShadow(Color.White)).numbers,
            color = if (night) NightRed else Color.White, maxLines = 1,
        )
    }
}
