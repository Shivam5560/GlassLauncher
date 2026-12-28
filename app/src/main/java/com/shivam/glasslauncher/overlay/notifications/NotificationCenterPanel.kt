package com.shivam.glasslauncher.overlay.notifications

import androidx.compose.foundation.horizontalScroll
import androidx.compose.runtime.rememberUpdatedState
import android.content.Intent
import android.provider.Settings
import android.text.format.DateFormat
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.Alignment
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.Modifier
import androidx.compose.ui.zIndex
import androidx.compose.ui.composed
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.layout.layout
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.text.style.LineHeightStyle
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import com.shivam.glasslauncher.launch.flashId
import com.shivam.glasslauncher.overlay.OverlayAppIcon
import com.shivam.glasslauncher.overlay.OverlayIcons
import com.shivam.glasslauncher.GlassApp
import com.shivam.glasslauncher.overlay.PanelHost
import com.shivam.glasslauncher.ui.glass.OverlayWallpaperBackdrop
import com.shivam.glasslauncher.ui.glass.PremiumDim
import com.shivam.glasslauncher.ui.glass.premiumDim
import com.shivam.glasslauncher.overlay.island.AudioBars
import com.shivam.glasslauncher.overlay.island.LinearBar
import com.shivam.glasslauncher.ui.glass.GlassButton
import com.shivam.glasslauncher.ui.glass.GlassChip
import com.shivam.glasslauncher.ui.glass.GlassColors
import com.shivam.glasslauncher.ui.glass.GlassIcon
import com.shivam.glasslauncher.ui.glass.GlassIconButton
import com.shivam.glasslauncher.ui.glass.GlassIcons
import com.shivam.glasslauncher.ui.glass.GlassShape
import com.shivam.glasslauncher.ui.glass.GlassSurface
import com.shivam.glasslauncher.ui.glass.GlassText
import com.shivam.glasslauncher.ui.glass.GlassTextField
import com.shivam.glasslauncher.ui.glass.GlassType
import com.shivam.glasslauncher.ui.glass.GlassVariant
import com.shivam.glasslauncher.ui.glass.SurfaceKind
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.util.Date
import kotlin.math.abs
import kotlin.math.roundToInt
import androidx.compose.ui.semantics.dismiss
import com.shivam.glasslauncher.ui.glass.quietTap
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.foundation.lazy.LazyListLayoutInfo
import androidx.compose.foundation.lazy.LazyListState

/** Where iOS puts things on its lock screen, scaled to this screen's width (1 pt is about 1.24 dp on it). */
private val ClockTop = 141.dp
private val ClockCompact = 116.dp
private val ClockStretch = 315.dp
private val ClockBottomGap = 14.dp
/** How far below the last full card the next ones are kept ready to be tucked behind it. */
private val PileReach = 150.dp
private val CardRadius = 28.dp

/**
 * iOS 27's Notification Centre: the wallpaper sharp behind it, numerals that stretch as you pull down, what
 * arrived since the last visit first, and the rest under "Notification Centre". Each chat is its own card.
 */
@Composable
fun NotificationCenterPanel(host: PanelHost, progress: Float) {
    val context = host.context
    // Cleared sticky notifications are already left out by NotificationHub.
    val all by NotificationHub.entries.collectAsState()
    val (trips, entries) = remember(all) { splitTrips(all) }
    val connected by NotificationHub.connected.collectAsState()
    val media by MediaHub.state.collectAsState()
    var expanded by remember { mutableStateOf(emptySet<String>()) }
    val seenAt = NotificationHub.seenAt
    val (fresh, older) = remember(entries, expanded, seenAt) {
        val (new, old) = NotificationGrouping.visible(entries).partition { it.postTime > seenAt }
        NotificationGrouping.stacks(new, expanded) to NotificationGrouping.stacks(old, expanded)
    }
    val reducedMotion = remember(context, com.shivam.glasslauncher.ui.glass.GlassRuntimeTheme.still) { com.shivam.glasslauncher.widgets.reducedMotion(context) }

    val wallpaper by GlassApp.from(context).wallpaper.snapshot.collectAsState()
    val panelDim = remember(wallpaper) {
        PremiumDim.alphaFor(wallpaper.luminance(0f, 0f, wallpaper.screenWidth.toFloat(), wallpaper.screenHeight.toFloat()))
    }
    val weather = rememberLockWeather()
    // Opens with the clock short, like iOS; pulling down uncovers the rest of it. With only a few
    // cards the list can't scroll that far, and the clock fills the space instead.
    val stretchPx = with(androidx.compose.ui.platform.LocalDensity.current) { ClockStretch.roundToPx() }
    val listState = androidx.compose.foundation.lazy.rememberLazyListState(0, stretchPx)
    // The panel is only hidden when it closes, so the next visit is made ready here.
    val open = progress > 0f
    androidx.compose.runtime.DisposableEffect(open) {
        onDispose {
            if (open) {
                NotificationHub.seenAt = System.currentTimeMillis()
                expanded = emptySet()
                listState.requestScrollToItem(0, stretchPx)
            }
        }
    }
    val springs = rememberCardSprings(!reducedMotion, listState)
    val compactPx = with(androidx.compose.ui.platform.LocalDensity.current) { ClockCompact.toPx() }
    // iOS keeps the wallpaper sharp behind Notification Centre, only darker.
    OverlayWallpaperBackdrop(wallpaper, drawToScreen = true, dimAlpha = { centreDim(1f, squeezed(listState.away(springs, stretchPx.toFloat(), compactPx), stretchPx.toFloat()) / stretchPx) }, evenDim = centreDim(1f, 0f)) {
        Box(
            Modifier
                .fillMaxSize()
                .premiumDim(if (wallpaper.image == null) panelDim * progress else 0f)
                .navigationBarsPadding()
                .imePadding()
                .pointerInput(Unit) { detectTapGestures(onTap = { host.close() }) },
        ) {
            androidx.compose.runtime.SideEffect { springs.live = progress > 0.95f }
            PileTicks(listState, springs)

            fun androidx.compose.foundation.lazy.LazyListScope.cards(prefix: String, stacks: List<NotifStack>) =
                stackCards(prefix, stacks, entries, listState, springs, host, onExpand = { id, open -> expanded = if (open) expanded + id else expanded - id }) { index ->
                    if (reducedMotion) Modifier else Modifier.cascade(index) { progress }
                }

            LazyColumn(
                state = listState,
                modifier = Modifier
                    .arranging(listState, springs)
                    .nestedScroll(springs)
                    .fillMaxSize()
                    .padding(bottom = (if (weather != null) 274.dp else 182.dp) - PileReach)
                    .graphicsLayer {
                        alpha = progress.coerceIn(0f, 1f)
                        // Per-draw alpha: the default strategy rendered the whole list into a
                        // full-screen offscreen buffer every frame of the fade (kept in the GPU cache).
                        compositingStrategy = androidx.compose.ui.graphics.CompositingStrategy.ModulateAlpha
                        translationY = -(1f - progress) * 120.dp.toPx()
                        transformOrigin = TransformOrigin(0f, 0f)
                    },
                contentPadding = PaddingValues(start = 18.dp, end = 18.dp, top = 0.dp, bottom = PileReach),
                verticalArrangement = Arrangement.spacedBy(11.dp),
            ) {
                item("clock") { LockClock(listState, springs, onSwitch = { host.switchPanel() }) }
                if (!connected) {
                    val granted = com.shivam.glasslauncher.badges.BadgeStore.isAccessGranted(host.context)
                    if (granted) item("access") {
                        LaunchedEffect(Unit) { com.shivam.glasslauncher.badges.BadgeStore.reconnect(host.context) }
                        GlassText("Reconnecting to your notifications…", style = GlassType.Callout, secondary = true)
                    } else item("access") {
                        GlassSurface(Modifier.fillMaxWidth(), shape = GlassShape.Card, role = null) {
                            Column(Modifier.padding(16.dp)) {
                                GlassText("Notification access is off", style = GlassType.Headline)
                                GlassText(
                                    "Glass needs notification access to list, group, dismiss and reply to notifications, and to show music. Allow restricted settings first if Android greys it out.",
                                    style = GlassType.Callout, secondary = true,
                                )
                                Spacer(Modifier.height(10.dp))
                                GlassButton("Turn on", onClick = { host.launch(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)) }, prominent = true)
                            }
                        }
                    }
                }
                tripCards(trips, listState, springs, host)
                val m = media
                if (m != null) item("media") { PileItem(listState, "media", springs) { MediaCard(m, host, SurfaceKind.Panel) } }
                if (older.isNotEmpty()) cards("new", fresh)
                item("title") { CentreHeading(entries, springs, Modifier.headingStack(listState, "title", springs)) }
                // Everything is new: the heading (and its clear button) goes first instead of trailing after the list.
                if (older.isEmpty()) cards("new", fresh) else cards("old", older)
                if (connected && trips.isEmpty() && fresh.isEmpty() && older.isEmpty()) {
                    item("empty") {
                        GlassText("No older notifications", Modifier.fillMaxWidth().padding(top = 12.dp), style = GlassType.Callout.copy(textAlign = TextAlign.Center), color = Color.White.copy(alpha = 0.6f))
                    }
                }
            }
            val fade = Modifier.graphicsLayer { alpha = progress.coerceIn(0f, 1f); compositingStrategy = androidx.compose.ui.graphics.CompositingStrategy.ModulateAlpha }
            if (weather != null) LockWeather(weather, Modifier.align(Alignment.BottomStart).padding(start = 41.dp, bottom = 160.dp).then(fade))
            QuickButtons(host, Modifier.align(Alignment.BottomCenter).padding(start = 57.dp, end = 57.dp, bottom = 62.dp).then(fade))
        }
    }
}

/** Keeps the full line height around single lines too, so a name and the text under it are spaced like the text. */
private val EvenLines = LineHeightStyle(LineHeightStyle.Alignment.Center, LineHeightStyle.Trim.None)
private val HeadingStyle get() = GlassType.Title.copy(fontSize = 33.sp, letterSpacing = 0.008.em, fontWeight = FontWeight.Normal, shadow = com.shivam.glasslauncher.ui.glass.screenTextShadow(Color.White))

/** Temperature, sky and range for the lock-screen widget, or null until the weather widget has been set up. */
@Composable
internal fun rememberLockWeather(): Triple<androidx.compose.ui.graphics.vector.ImageVector, String, List<String>>? {
    val context = androidx.compose.ui.platform.LocalContext.current
    val repo = remember { com.shivam.glasslauncher.widgets.WeatherRepository.get(context) }
    val state by repo.state.collectAsState()
    val prefs by repo.prefs.weather.collectAsState()
    LaunchedEffect(Unit) { repo.refreshIfStale() }
    val data = state.data ?: return null
    val f = prefs?.fahrenheit == true
    fun t(c: Double) = com.shivam.glasslauncher.widgets.WeatherCodes.display(c, f)
    val sky = com.shivam.glasslauncher.widgets.WeatherCodes
    return Triple(
        com.shivam.glasslauncher.widgets.WidgetGlyphs.weather(sky.glyph(data.current.code, data.current.isDay)),
        "${t(data.current.tempC)}°",
        listOfNotNull(sky.description(data.current.code), data.daily.firstOrNull()?.let { "H:${t(it.maxC)}° L:${t(it.minC)}°" }),
    )
}

@Composable
private fun LockWeather(w: Triple<androidx.compose.ui.graphics.vector.ImageVector, String, List<String>>, modifier: Modifier) {
    val style = GlassType.Body.copy(fontSize = 18.sp, lineHeight = 27.sp, lineHeightStyle = EvenLines, fontWeight = FontWeight.Medium, shadow = com.shivam.glasslauncher.ui.glass.screenTextShadow(Color.White))
    Column(modifier, verticalArrangement = Arrangement.spacedBy(0.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            GlassIcon(w.first, size = 22.dp, tint = Color.White)
            Spacer(Modifier.width(6.dp))
            GlassText(w.second, style = style.copy(fontWeight = FontWeight.SemiBold), color = Color.White)
        }
        w.third.forEachIndexed { i, line -> GlassText(line, style = style, color = Color.White.copy(alpha = if (i == 0) 0.95f else 0.6f), maxLines = 1) }
    }
}

/**
 * The date over glass numerals. The first [ClockStretch] of scrolling shortens the digits with the date held
 * in place; after that the clock scrolls away with the cards.
 */
@Composable
private fun LockClock(state: androidx.compose.foundation.lazy.LazyListState, springs: CardSprings, onSwitch: () -> Unit) {
    val density = androidx.compose.ui.platform.LocalDensity.current
    val stretch = with(density) { ClockStretch.toPx() }
    val compact = with(density) { ClockCompact.toPx() }
    val away = { state.away(springs, stretch, compact) }
    ClockFace(
        away,
        Modifier.height(ClockTop + ClockCompact + ClockStretch + ClockBottomGap)
            .graphicsLayer {
                val at = away()
                translationY = state.away(null, stretch, compact) - at + squeezed(at, stretch)
                alpha = 1f - gone(at, stretch, compact)
                compositingStrategy = androidx.compose.ui.graphics.CompositingStrategy.ModulateAlpha
            },
    ) {
        ControlsHandle(Modifier.clip(GlassShape.Capsule).clickable(onClick = onSwitch).semantics { contentDescription = "Open system quick settings" })
    }
}

/** iOS's little handle under the status icons: Control Centre is this way. */
@Composable
private fun androidx.compose.foundation.layout.BoxScope.ControlsHandle(touch: Modifier = Modifier) = Box(
    Modifier.align(Alignment.TopEnd).padding(top = 38.dp, end = 14.dp).size(width = 92.dp, height = 40.dp).then(touch),
    contentAlignment = Alignment.Center,
) { Box(Modifier.size(width = 68.dp, height = 3.dp).background(Color.White.copy(alpha = 0.5f), GlassShape.Capsule)) }

/** How far the list has scrolled the clock, in px, until nothing of it is left; it glides with the cards of [springs]. */
private fun androidx.compose.foundation.lazy.LazyListState.away(springs: CardSprings?, stretch: Float, compact: Float): Float {
    val all = stretch + compact * 1.8f
    val at = if (firstVisibleItemIndex == 0) firstVisibleItemScrollOffset.toFloat().coerceIn(0f, all) else all
    return springs?.clock(at) ?: at
}

/** Pixels of the clock's [stretch] that have been scrolled [away]. */
private fun squeezed(away: Float, stretch: Float) = away.coerceIn(0f, stretch)

/** 0..1: how far the short clock has gone up with the cards; it fades on the way. */
private fun gone(away: Float, stretch: Float, compact: Float) = ((away - stretch) / (compact * 1.8f)).coerceIn(0f, 1f)

/** The date and the numerals, as tall as the scrolling ([away], in px) leaves them. The time only runs while [awake]. */
@Composable
private fun ClockFace(
    away: () -> Float,
    modifier: Modifier,
    awake: Boolean = true,
    bright: () -> Float = { 0f },
    small: Modifier? = null,
    /** 1: the compact clock in the corner, 0: the large one. */
    corner: () -> Float = { 0f },
    content: @Composable androidx.compose.foundation.layout.BoxScope.() -> Unit = {},
) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val density = androidx.compose.ui.platform.LocalDensity.current
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(awake) {
        while (awake) {
            now = System.currentTimeMillis()
            delay(60_000 - now % 60_000)
        }
    }
    val time = remember(now) { DateFormat.format(if (DateFormat.is24HourFormat(context)) "H:mm" else "h:mm", now).toString() }
    val date = remember(now) { DateFormat.format("EEE d MMM", Date(now)).toString() }
    val stretch = with(density) { ClockStretch.toPx() }
    val compact = with(density) { ClockCompact.toPx() }
    if (small != null) Box(Modifier.size(150.dp, 60.dp).then(small), contentAlignment = Alignment.Center) {
        GlassText(time, style = GlassType.Body.copy(fontSize = with(density) { 19.dp.toSp() }, fontWeight = FontWeight.SemiBold), color = Color.White, maxLines = 1)
    }
    val room = remember { androidx.compose.runtime.mutableIntStateOf(0) }
    Box(modifier.fillMaxWidth().onSizeChanged { room.intValue = it.width }.semantics(mergeDescendants = false) { contentDescription = "$time, $date" }) {
        // Header sizes follow the screen, not the text size: iOS's clock doesn't grow with Dynamic Type either.
        GlassText(
            date,
            Modifier.align(Alignment.TopCenter).padding(top = 96.dp).graphicsLayer {
                val c = corner()
                if (c == 0f) return@graphicsLayer
                transformOrigin = androidx.compose.ui.graphics.TransformOrigin(0f, 0f)
                scaleX = 1f - 0.42f * c
                scaleY = scaleX
                translationX = c * (CornerLeft.toPx() - (room.intValue - size.width) / 2f)
                translationY = c * (CornerTop - 96.dp).toPx()
            },
            style = GlassType.Title.copy(fontSize = with(density) { 27.dp.toSp() }, fontWeight = FontWeight.SemiBold, shadow = com.shivam.glasslauncher.ui.glass.screenTextShadow(Color.White)),
            color = Color.White.copy(alpha = 0.95f), maxLines = 1,
        )
        val look by com.shivam.glasslauncher.overlay.OverlayPrefs.state(context).collectAsState()
        StretchClock(time, compact, look.clock, height = { compact + (stretch - squeezed(away(), stretch)) * (1f - corner()).coerceIn(0f, 1f) }, bright = bright, corner = corner,
            modifier = Modifier.fillMaxWidth().padding(top = ClockTop).height(ClockCompact + ClockStretch).graphicsLayer { translationY = corner() * (CornerTop + 25.dp - ClockTop).toPx() })
        content()
    }
}

/** Whether the torch is on, and a switch for it. */
@Composable
internal fun rememberTorch(): Pair<Boolean, () -> Unit> {
    val context = androidx.compose.ui.platform.LocalContext.current
    val camera = remember { context.getSystemService(android.hardware.camera2.CameraManager::class.java) }
    val torchId = remember { camera?.flashId() }
    var torchOn by remember { mutableStateOf(false) }
    androidx.compose.runtime.DisposableEffect(camera) {
        val cb = object : android.hardware.camera2.CameraManager.TorchCallback() {
            override fun onTorchModeChanged(cameraId: String, enabled: Boolean) { if (cameraId == torchId) torchOn = enabled }
        }
        camera?.registerTorchCallback(cb, null)
        onDispose { camera?.unregisterTorchCallback(cb) }
    }
    return torchOn to { torchId?.let { try { camera?.setTorchMode(it, !torchOn) } catch (_: Exception) { } } }
}

@Composable
private fun QuickButtons(host: PanelHost, modifier: Modifier) {
    val (torchOn, switchTorch) = rememberTorch()
    // iOS lock-screen corners: torch on the left, camera on the right.
    Row(modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
        GlassIconButton(
            OverlayIcons.FlashlightFill,
            onClick = switchTorch,
            size = 72.dp, glyph = 0.58f,
            contentDescription = if (torchOn) "Turn flashlight off" else "Turn flashlight on",
            tint = if (torchOn) Color.White else null,
            tintGlyph = if (torchOn) Color.Black else null,
        )
        GlassIconButton(
            OverlayIcons.CameraFill,
            onClick = { host.launch(Intent(android.provider.MediaStore.INTENT_ACTION_STILL_IMAGE_CAMERA)) },
            size = 72.dp, glyph = 0.58f,
            contentDescription = "Open camera",
        )
    }
}

/** The "Notification Centre" heading with its clear button. */
@Composable
private fun CentreHeading(entries: List<NotifEntry>, springs: CardSprings, modifier: Modifier) {
    val scope = rememberCoroutineScope()
    Row(modifier.fillMaxWidth().padding(start = 8.dp, top = 8.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        GlassText("Notification Centre", Modifier.weight(1f), style = HeadingStyle, color = Color.White, maxLines = 1)
        // Include dismissible summaries so a cleared group cannot return as an empty pile.
        val clear = entries.filter { !it.isMedia && it.canDismiss }.map { it.key }
        if (clear.isNotEmpty()) GlassIconButton(GlassIcons.Close, onClick = { scope.launch { springs.clear { NotificationHub.dismissAll(clear) } } }, size = 40.dp, contentDescription = "Clear all notifications")
    }
}

/**
 * The cards of [stacks], the same in Notification Centre and on the lock screen. On a [locked] phone a card asks
 * for the unlock before it opens, and has no actions.
 */
private fun androidx.compose.foundation.lazy.LazyListScope.stackCards(
    prefix: String,
    stacks: List<NotifStack>,
    entries: List<NotifEntry>,
    state: androidx.compose.foundation.lazy.LazyListState,
    springs: CardSprings,
    host: PanelHost,
    locked: Boolean = false,
    onExpand: (id: String, open: Boolean) -> Unit,
    entrance: (index: Int) -> Modifier = { Modifier },
) = stacks.forEachIndexed { index, stack ->
    if (stack.expanded) {
        item("$prefix:h:" + stack.id) {
            Row(Modifier.headingStack(state, "$prefix:h:" + stack.id, springs).fillMaxWidth().padding(start = 8.dp, top = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                GlassText(stack.appLabel, Modifier.weight(1f), style = HeadingStyle.copy(fontSize = 22.sp), color = Color.White, maxLines = 1)
                GlassChip("Show less", selected = false, onClick = { onExpand(stack.id, false) })
                Spacer(Modifier.width(8.dp))
                val keys = NotificationGrouping.dismissKeys(stack, entries)
                if (keys.isNotEmpty()) GlassIconButton(GlassIcons.Close, onClick = { NotificationHub.dismissAll(keys) }, size = 40.dp, contentDescription = "Clear notifications from ${stack.appLabel}")
            }
        }
        items(stack.items, key = { "$prefix:" + it.key }) { e ->
            PileItem(state, "$prefix:" + e.key, springs, clears = e.canDismiss) {
                SwipeToDismiss(onDismiss = { NotificationHub.dismissAll(listOf(e.key)) }, enabled = e.canDismiss) {
                    NotificationCard(e, host, showActions = !locked, onClick = { openCard(host, e.key, locked) }, kind = SurfaceKind.Panel)
                }
            }
        }
    } else {
        val key = "$prefix:s:" + stack.id
        item(key) {
            PileItem(state, key, springs, entrance(index), edges = stack.visibleLayers - 1, clears = stack.clearableKeys.size == stack.count) {
                SwipeToDismiss(onDismiss = { NotificationHub.dismissAll(NotificationGrouping.dismissKeys(stack, entries)) }, enabled = stack.clearableKeys.isNotEmpty()) {
                    CollapsedStack(stack, host, onExpand = { onExpand(stack.id, true) }, kind = SurfaceKind.Panel, locked = locked)
                }
            }
        }
    }
}

/** Rides and orders on their way come first, apart from the piles; the newest on top. */
private fun splitTrips(entries: List<NotifEntry>): Pair<List<NotifEntry>, List<NotifEntry>> {
    val now = System.currentTimeMillis()
    return entries.partition { liveTrip(it, now) != null }.let { (trips, rest) -> trips.sortedByDescending { it.postTime } to rest }
}

private fun androidx.compose.foundation.lazy.LazyListScope.tripCards(
    trips: List<NotifEntry>,
    state: androidx.compose.foundation.lazy.LazyListState,
    springs: CardSprings,
    host: PanelHost,
    locked: Boolean = false,
    entrance: () -> Modifier = { Modifier },
) = items(trips, key = { "trip:" + it.key }) { e ->
    PileItem(state, "trip:" + e.key, springs, entrance()) {
        SwipeToDismiss(onDismiss = { NotificationHub.dismissAll(listOf(e.key)) }, enabled = true) {
            NotificationCard(e, host, showActions = !locked, onClick = { openCard(host, e.key, locked) }, kind = SurfaceKind.Panel, trip = liveTrip(e))
        }
    }
}

/** A trip's track: how far it is, and where it ends. */
@Composable
fun TripBar(fraction: Float, modifier: Modifier = Modifier) {
    val at by animateFloatAsState(fraction, spring(dampingRatio = 0.9f, stiffness = 60f), label = "trip")
    androidx.compose.foundation.Canvas(modifier.fillMaxWidth().height(22.dp)) {
        val r = 9.dp.toPx()
        val y = size.height / 2
        val line = 6.dp.toPx()
        val end = size.width - r
        val x = r + (end - r) * at
        drawLine(Color.White.copy(alpha = 0.22f), Offset(line / 2, y), Offset(end, y), line, androidx.compose.ui.graphics.StrokeCap.Round)
        drawLine(GlassColors.Orange, Offset(line / 2, y), Offset(x, y), line, androidx.compose.ui.graphics.StrokeCap.Round)
        drawCircle(if (at > 0.99f) GlassColors.Orange else Color.White.copy(alpha = 0.55f), 5.dp.toPx(), Offset(end, y))
        drawCircle(Color.White, r, Offset(x, y))
    }
}

private fun openCard(host: PanelHost, key: String, locked: Boolean) {
    if (locked) UnlockAndOpenActivity.start(host.context, key)
    else if (NotificationHub.open(host.context, key)) host.close()
}

internal fun lockPrivacy(context: android.content.Context) = LockPrivacy(
    deviceSecure = context.getSystemService(android.app.KeyguardManager::class.java)?.isDeviceSecure != false,
    allowPrivate = Settings.Secure.getInt(context.contentResolver, "lock_screen_allow_private_notifications", 1) != 0,
    lockedPackages = GlassApp.from(context).settings.state.value?.locked.orEmpty().mapTo(HashSet()) { it.substringBefore('/') },
)

/** The compact clock's date stands here, its numerals below. */
internal val CornerTop = 58.dp

/** The lock screen's list starts right below the status bar; the clock is in its way only until it is scrolled. */
internal val LockListTop = 60.dp
/** The empty space the list begins with: room for the clock at its tallest. */
private val LockClockRoom = ClockTop + ClockCompact + ClockStretch + ClockBottomGap - LockListTop
/** This much further than the pile's edge the first card has to be to be gone (see [PileCurve]). */
internal val LockSink = 63.dp - LockClockRoom
internal val LockClockStretch = ClockStretch
/** The screen is dark this long after it was switched off. */
internal const val LockSleepMs = 400L
private const val NightMs = 140

/**
 * Notification Centre's clock on the lock screen. HyperOS's own clock can't be moved or resized, so the same
 * [wallpaper] is drawn over it, fading out below the status bar and behind the cards. Like iOS's it is bright
 * until the list is opened, and leaves upwards when the cards need its place; the time then stands in the status bar.
 * [shade] is how much black the row of widgets needs behind it to be read on this wallpaper.
 */
@Composable
fun LockScreenClock(reveal: LockReveal, wallpaper: androidx.compose.ui.graphics.ImageBitmap, awake: Boolean, shade: Float) {
    val screen = androidx.compose.ui.platform.LocalContext.current.getSystemService(android.view.WindowManager::class.java).maximumWindowMetrics.bounds
    val full = ClockTop + ClockCompact + ClockStretch + ClockBottomGap
    val end = full + 74.dp
    val mask = remember {
        androidx.compose.ui.graphics.Brush.verticalGradient(
            0f to Color.Transparent, 60.dp / end to Color.Transparent, 88.dp / end to Color.Black, full / end to Color.Black, 1f to Color.Transparent,
        )
    }
    // The screen lights up from black and goes back to it. HyperOS does the same in its own time, and shows its clock
    // meanwhile: until the light is on, and from when it goes out, the picture covers the whole screen.
    val night = remember { Animatable(1f) }
    val cover = remember { Animatable(1f) }
    LaunchedEffect(awake) {
        if (awake) {
            night.animateTo(0f, androidx.compose.animation.core.tween(260))
            cover.animateTo(0f, androidx.compose.animation.core.tween(160))
        } else {
            cover.snapTo(1f)
            night.animateTo(1f, androidx.compose.animation.core.tween(NightMs))
        }
    }
    com.shivam.glasslauncher.ui.glass.GlassHdr.Keep(awake, com.shivam.glasslauncher.ui.glass.GlassHdr.CLOCK)
    Box(Modifier.fillMaxSize()) {
        androidx.compose.foundation.Canvas(
            Modifier.fillMaxWidth().height(end).graphicsLayer { clip = true; compositingStrategy = androidx.compose.ui.graphics.CompositingStrategy.Offscreen },
        ) {
            drawImage(wallpaper, dstSize = androidx.compose.ui.unit.IntSize(screen.width(), screen.height()))
            drawRect(Color.Black.copy(alpha = night.value))
            drawRect(mask, blendMode = androidx.compose.ui.graphics.BlendMode.DstIn)
        }
        val prefs by com.shivam.glasslauncher.overlay.OverlayPrefs.state(androidx.compose.ui.platform.LocalContext.current).collectAsState()
        val corner = if (prefs.compactClock) 1f else 0f
        val state = reveal.list
        val open = reveal.opened()
        val stretch = reveal.stretch.toFloat()
        val compact = with(androidx.compose.ui.platform.LocalDensity.current) { ClockCompact.toPx() }
        val away = { state.away(reveal.springs, stretch, compact) }
        // HyperOS has its next alarm here; iOS the time, once the clock is gone.
        val small = Modifier.graphicsLayer { alpha = ((gone(away(), stretch, compact) - 0.6f) / 0.4f).coerceIn(0f, 1f) * (1f - night.value) }
        androidx.compose.foundation.Canvas(Modifier.size(150.dp, 60.dp).then(small).graphicsLayer { clip = true }) {
            drawImage(wallpaper, dstSize = androidx.compose.ui.unit.IntSize(screen.width(), screen.height()))
        }
        androidx.compose.foundation.Canvas(Modifier.fillMaxSize()) {
            val a = cover.value
            if (a > 0f && night.value < 1f) drawImage(wallpaper, dstSize = androidx.compose.ui.unit.IntSize(screen.width(), screen.height()), alpha = a)
            if (a > 0f) drawRect(Color.Black, alpha = night.value * a)
        }
        androidx.compose.foundation.Canvas(Modifier.fillMaxSize()) { drawRect(Color.Black, alpha = centreDim(reveal.shown, squeezed(away(), stretch) / stretch, open.value)) }
        ClockFace(
            away,
            Modifier.height(full).graphicsLayer {
                val gone = gone(away(), stretch, compact)
                translationY = -gone * compact * 1.8f
                alpha = (1f - gone) * (1f - night.value)
                compositingStrategy = androidx.compose.ui.graphics.CompositingStrategy.ModulateAlpha
            },
            awake, bright = { 1f - reveal.shown * open.value }, small = small, corner = { corner },
        ) { ControlsHandle() }
        // It comes and goes over a long way, so that no edge of it is seen.
        if (prefs.lockWidgets && shade > 0f) androidx.compose.foundation.Canvas(Modifier.fillMaxSize()) {
            val black = Color.Black.copy(alpha = shade)
            drawRect(androidx.compose.ui.graphics.Brush.verticalGradient(
                0.70f to Color.Transparent, 0.765f to black.copy(alpha = shade * 0.45f), LockListBottom + 0.01f to black, LockWidgetsBottom to black,
                0.905f to black.copy(alpha = shade * 0.45f), 0.97f to Color.Transparent,
            ), alpha = 1f - night.value)
        }
        if (prefs.lockWidgets) LockWidgets(awake, Modifier.graphicsLayer { alpha = 1f - night.value }.align(Alignment.BottomCenter).padding(bottom = with(androidx.compose.ui.platform.LocalDensity.current) { (screen.height() * (1f - LockWidgetsBottom)).toDp() }))
    }
}

/**
 * Notification Centre's list on the lock screen, shown only when the native list is off: under Glass's [clock],
 * which gives way to it, or under the system's. What may be read follows Android's own rules
 * ([lockScreenEntries]); the system keyguard still owns authentication.
 */
@Composable
fun LockScreenNotifications(
    host: PanelHost,
    maxHeight: androidx.compose.ui.unit.Dp,
    reveal: LockReveal,
    clock: Boolean,
    awake: Boolean,
    onSleep: () -> Unit,
    onEmpty: (Boolean) -> Unit,
) {
    val listState = reveal.list
    val all by NotificationHub.entries.collectAsState()
    val media by MediaHub.state.collectAsState()
    // Read once per lock: the window is rebuilt every time the phone locks.
    val privacy = remember { lockPrivacy(host.context) }
    val (trips, entries) = remember(all, privacy) { splitTrips(lockScreenEntries(all, privacy)) }
    val song = media?.takeIf { showsMedia(it.packageName, privacy) }
    var expanded by remember(awake) { mutableStateOf(emptySet<String>()) }
    val seenAt = remember { NotificationHub.seenAt }
    val (fresh, older) = remember(entries, expanded) {
        val (new, old) = NotificationGrouping.visible(entries).partition { it.postTime > seenAt }
        NotificationGrouping.stacks(new, expanded) to NotificationGrouping.stacks(old, expanded)
    }
    // The window wraps its content: emptied to zero height it never draws again and the cleared
    // cards stay frozen on screen until the next lock. The owner hides the window instead.
    val empty = trips.isEmpty() && fresh.isEmpty() && older.isEmpty() && song == null
    LaunchedEffect(empty) { onEmpty(empty) }
    // Older cards wait for a swipe up; with nothing new the clock is alone, as on iOS.
    val news = trips.isNotEmpty() || fresh.isNotEmpty() || song != null
    val scope = rememberCoroutineScope()
    LaunchedEffect(news, empty) { reveal.scope = scope; reveal.news(news, empty) }
    if (empty) return
    val showOlder = if (news || reveal.news == true) reveal.older else true
    // Something new needs room: the clock gets shorter for it, as on iOS.
    LaunchedEffect(trips.size + fresh.size) {
        if (clock && news && !listState.isScrollInProgress && listState.firstVisibleItemIndex == 0) listState.animateScrollToItem(0, reveal.stretch)
    }
    // Without a clock above them the list holds on to its first card, and newer ones would be out of sight above it.
    if (!clock) androidx.compose.runtime.SideEffect {
        androidx.compose.runtime.snapshots.Snapshot.withoutReadObservation {
            if (listState.firstVisibleItemIndex == 0 && listState.firstVisibleItemScrollOffset == 0) listState.requestScrollToItem(0)
        }
    }
    // On every wake the cards come up from the bottom, one after the other.
    val rise = remember { Animatable(0f) }
    LaunchedEffect(awake) {
        if (awake) rise.animateTo(1f, androidx.compose.animation.core.tween(620, easing = androidx.compose.animation.core.LinearEasing))
        else { kotlinx.coroutines.delay(LockSleepMs); rise.snapTo(0f) }
    }
    val dusk = remember { Animatable(1f) }
    LaunchedEffect(awake) { if (awake) dusk.snapTo(1f) else dusk.animateTo(0f, androidx.compose.animation.core.tween(NightMs)) }
    val reducedMotion = remember(com.shivam.glasslauncher.ui.glass.GlassRuntimeTheme.still) { com.shivam.glasslauncher.widgets.reducedMotion(host.context) }
    val springs = rememberCardSprings(!reducedMotion, listState) { reveal.sink }
    androidx.compose.runtime.SideEffect { reveal.springs = springs }
    LaunchedEffect(springs, awake) { androidx.compose.runtime.snapshotFlow { awake && rise.value >= 1f }.collect { springs.live = it } }
    PileTicks(listState, springs)
    fun rising(index: Int) = if (reducedMotion) Modifier else Modifier.cascade(index, from = 130.dp) { rise.value }
    val unlock = remember { UnlockSwipe(moved = { reveal.used }) { UnlockAndOpenActivity.start(host.context, null) } }
    fun androidx.compose.foundation.lazy.LazyListScope.cards(prefix: String, stacks: List<NotifStack>) =
        stackCards(prefix, stacks, entries, listState, springs, host, locked = true, onExpand = { id, open -> expanded = if (open) expanded + id else expanded - id }) { index -> rising(index + 1) }
    // Cards rise from below their place: the window reaches down there, too, but takes no touches there. The fingerprint
    // sensor and the system's buttons stay free. Before Android 13 it can't say so and ends with the cards' place.
    val view = androidx.compose.ui.platform.LocalView.current
    val tall = clock && android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.TIRAMISU
    LazyColumn(
        // The list reaches further down than the cards' place, so the ones deep in the pile exist.
        Modifier.fillMaxWidth().arranging(listState, springs).layout { list, limits ->
            val below = PileReach.roundToPx()
            val height = maxHeight.roundToPx() + below
            // Under Glass's clock always as tall: a few cards stand at the bottom, and none is cut off on its way there.
            val placed = list.measure(limits.copy(minHeight = if (clock) height else 0, maxHeight = height))
            val free = (placed.height - below).coerceAtLeast(0)
            if (tall) view.rootSurfaceControl?.setTouchableRegion(android.graphics.Region(0, 0, placed.width, free))
            layout(placed.width, if (tall) placed.height else free) { placed.place(0, 0) }
        }.nestedScroll(unlock).nestedScroll(reveal).nestedScroll(springs)
            // Under the status bar the window's top edge would cut the cards off: they fade out into it.
            .then(
                if (!clock) Modifier else Modifier.graphicsLayer { alpha = dusk.value; compositingStrategy = androidx.compose.ui.graphics.CompositingStrategy.Offscreen }.drawWithContent {
                    drawContent()
                    drawRect(androidx.compose.ui.graphics.Brush.verticalGradient(listOf(Color.Transparent, Color.Black), 0f, 22.dp.toPx()), blendMode = androidx.compose.ui.graphics.BlendMode.DstIn)
                },
            ),
        state = listState,
        contentPadding = PaddingValues(start = 18.dp, end = 18.dp, top = if (clock) 0.dp else 8.dp, bottom = PileReach + 8.dp),
        verticalArrangement = Arrangement.spacedBy(11.dp, Alignment.Bottom),
    ) {
        // The list covers HyperOS's double tap that switches the screen off.
        if (clock) item("clock") { Spacer(Modifier.fillMaxWidth().height(LockClockRoom).pointerInput(Unit) { detectTapGestures(onDoubleTap = { onSleep() }) }) }
        tripCards(trips, listState, springs, host, locked = true) { rising(0) }
        if (song != null) item("media") {
            PileItem(listState, "media", springs, then = rising(0)) {
                MediaCard(song, host, SurfaceKind.Panel, onOpen = { all.firstOrNull { it.isMedia && it.packageName == song.packageName }?.let { openCard(host, it.key, locked = true) } })
            }
        }
        // The same order as in Notification Centre.
        cards("new", fresh)
        if (older.isNotEmpty() && showOlder) {
            item("title") { CentreHeading(entries, springs, Modifier.headingStack(listState, "title", springs)) }
            cards("old", older)
        }
    }
}

/** The list covers most of the lock screen: a swipe up that has nothing to scroll asks for the unlock, as it does beside it. */
internal class UnlockSwipe(private val distance: Float = 220f, private val moved: () -> Boolean = { false }, private val unlock: () -> Unit) : androidx.compose.ui.input.nestedscroll.NestedScrollConnection {
    private var up = 0f
    private var scrolled = false

    override fun onPostScroll(consumed: Offset, available: Offset, source: androidx.compose.ui.input.nestedscroll.NestedScrollSource): Offset {
        if (source != androidx.compose.ui.input.nestedscroll.NestedScrollSource.UserInput) return Offset.Zero
        if (consumed.y != 0f || moved()) scrolled = true
        up -= available.y
        return Offset.Zero
    }

    override suspend fun onPreFling(available: androidx.compose.ui.unit.Velocity): androidx.compose.ui.unit.Velocity {
        if (!scrolled && up > distance) unlock()
        up = 0f
        scrolled = false
        return androidx.compose.ui.unit.Velocity.Zero
    }
}

/** A long horizontal swipe or a short flick throws the card off screen, then calls [onDismiss]. */
@Composable
private fun SwipeToDismiss(onDismiss: () -> Unit, enabled: Boolean, content: @Composable () -> Unit) {
    val dismiss by rememberUpdatedState(onDismiss)
    val context = androidx.compose.ui.platform.LocalContext.current
    val reducedMotion = remember(context, com.shivam.glasslauncher.ui.glass.GlassRuntimeTheme.still) { com.shivam.glasslauncher.widgets.reducedMotion(context) }
    val offset = remember { Animatable(0f) }
    val scope = rememberCoroutineScope()
    var width by remember { mutableStateOf(1) }
    Box(
        Modifier
            .fillMaxWidth()
            .onSizeChanged { width = it.width.coerceAtLeast(1) }
            .offset { IntOffset(offset.value.roundToInt(), 0) }
            .graphicsLayer { alpha = 1f - (abs(offset.value) / width).coerceIn(0f, 1f) * 0.8f }
            .pointerInput(enabled) {
                if (!enabled) return@pointerInput
                val tracker = androidx.compose.ui.input.pointer.util.VelocityTracker()
                var moved = 0f
                detectHorizontalDragGestures(
                    onDragStart = { tracker.resetTracking(); moved = 0f },
                    onDragEnd = {
                        val speed = tracker.calculateVelocity().x
                        scope.launch {
                            if (abs(offset.value) > width * 0.35f || speed * offset.value > 0f && abs(speed) > 500.dp.toPx()) {
                                // A spring keeps settling off-screen (~0.5 s of empty gap); a short tween hands off as soon as the card is gone.
                                if (!reducedMotion) offset.animateTo(if (offset.value > 0) width * 1.1f else -width * 1.1f, androidx.compose.animation.core.tween(140))
                                dismiss()
                                offset.snapTo(0f)
                            } else {
                                if (reducedMotion) offset.snapTo(0f) else offset.animateTo(0f, spring(dampingRatio = 0.85f, stiffness = 500f))
                            }
                        }
                    },
                    onDragCancel = { scope.launch { if (reducedMotion) offset.snapTo(0f) else offset.animateTo(0f) } },
                ) { change, dx ->
                    change.consume()
                    // The card moves along under the finger: a position in it says nothing about speed.
                    moved += dx
                    tracker.addPosition(change.uptimeMillis, androidx.compose.ui.geometry.Offset(moved, 0f))
                    scope.launch { offset.snapTo(offset.value + dx) }
                }
            },
    ) { CompositionLocalProvider(LocalDismiss provides if (enabled) dismiss else null, content = content) }
}

/** Throws away the card around; a screen reader does it without the swipe. */
private val LocalDismiss = androidx.compose.runtime.compositionLocalOf<(() -> Unit)?> { null }

/** An iOS stack: the newest card in front with up to two smaller glass slivers peeking below. */
@Composable
private fun CollapsedStack(stack: NotifStack, host: PanelHost, onExpand: () -> Unit, kind: SurfaceKind? = null, locked: Boolean = false) {
    val layers = stack.visibleLayers
    val openLatest: () -> Unit = { if (NotificationHub.open(host.context, stack.latest.key)) host.close() }
    Box(Modifier.fillMaxWidth().padding(bottom = (10 * (layers - 1)).dp)) {
        for (i in (layers - 1) downTo 1) {
            NotifSurface(
                Modifier
                    .matchParentSize()
                    .graphicsLayer {
                        val s = 1f - 0.065f * i
                        scaleX = s
                        translationY = (10 * i).dp.toPx()
                        alpha = 1f - 0.2f * i
                    }
                    .drawWithContent { drawBelowCard(size.height - 10.dp.toPx(), size.width * (1f - 0.065f * (i - 1)) / (1f - 0.065f * i)) },
                onClick = null,
                kind = kind,
            ) {}
        }
        NotificationCard(
            stack.latest,
            host,
            showActions = stack.count == 1 && !locked,
            badge = if (stack.count > 1) "${stack.count}" else null,
            onClick = when {
                stack.count > 1 -> onExpand
                locked -> { { UnlockAndOpenActivity.start(host.context, stack.latest.key) } }
                else -> openLatest
            },
            kind = kind,
        )
    }
}

/**
 * iOS card: the sender's photo with the app's icon on it (or the app icon with the stack's count), sender in
 * bold with the time on the right, the chat's name, the message, and a picture at the end if there is one.
 * Actions and replies stay tucked away until a long press.
 */
@Composable
private fun NotificationCard(e: NotifEntry, host: PanelHost, showActions: Boolean, onClick: () -> Unit, badge: String? = null, kind: SurfaceKind? = null, trip: LiveTrip? = null) {
    val context = host.context
    var replyIndex by remember(e.key) { mutableStateOf<Int?>(null) }
    var reply by remember(e.key) { mutableStateOf("") }
    var actionsOpen by remember(e.key) { mutableStateOf(false) }
    val focus = remember { FocusRequester() }
    val canAct = showActions && (e.actions.isNotEmpty() || e.isClearable)
    val artwork = rememberArtwork(e)
    val line = GlassType.Callout.copy(fontSize = 16.sp, lineHeight = 24.sp, letterSpacing = 0.022.em, lineHeightStyle = EvenLines)
    val pile = LocalPile.current
    val picture: @Composable () -> Unit = {
        if (e.artwork == NotifArtwork.Avatar && artwork != null) {
            Image(artwork, null, Modifier.size(IconSize).clip(GlassShape.Circle))
            OverlayAppIcon(e.packageName, 21.dp, Modifier.offset(x = IconSize - 17.dp, y = IconSize - 18.dp))
        } else OverlayAppIcon(e.packageName, IconSize)
    }
    NotifSurface(Modifier.fillMaxWidth(), onClick = onClick, onLongClick = if (canAct) ({ actionsOpen = !actionsOpen }) else null, kind = kind) { Box {
        val tucked by remember(pile) { androidx.compose.runtime.derivedStateOf { pile != null && pile().let { it.full < 1f } } }
        if (tucked) Row(
            Modifier.matchParentSize().graphicsLayer { alpha = pile!!().line; compositingStrategy = androidx.compose.ui.graphics.CompositingStrategy.ModulateAlpha }
                .padding(start = 16.dp, end = 20.dp).clearAndSetSemantics {},
            verticalAlignment = Alignment.Bottom,
        ) {
            Box(Modifier.padding(bottom = 16.dp)) { picture() }
            Spacer(Modifier.width(15.dp))
            androidx.compose.material3.Text(
                androidx.compose.ui.text.buildAnnotatedString {
                    withStyle(androidx.compose.ui.text.SpanStyle(fontWeight = FontWeight.SemiBold)) { append(e.title.ifBlank { e.appLabel }) }
                    append("  " + e.text.replace('\n', ' '))
                }, Modifier.padding(bottom = 11.dp), style = line, color = Color.White, maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
            )
        }
        Row(Modifier.graphicsLayer { alpha = pile?.invoke()?.full ?: 1f; compositingStrategy = androidx.compose.ui.graphics.CompositingStrategy.ModulateAlpha }.fillMaxWidth().heightIn(min = 92.dp).padding(start = 16.dp, end = 20.dp, top = 13.dp, bottom = 13.dp), verticalAlignment = Alignment.CenterVertically) {
            Box {
                picture()
                if (badge != null) {
                    // iOS: black count badge on the icon's top-right corner.
                    Box(
                        Modifier.align(Alignment.TopEnd).offset(x = 8.dp, y = (-7).dp).heightIn(min = 22.dp).widthIn(min = 22.dp)
                            .clip(GlassShape.Capsule).background(Color.Black, GlassShape.Capsule).padding(horizontal = 6.dp),
                        contentAlignment = Alignment.Center,
                    ) { GlassText(badge, style = GlassType.Caption.copy(fontSize = 15.sp, fontWeight = FontWeight.SemiBold), color = Color.White, maxLines = 1) }
                }
            }
            Spacer(Modifier.width(15.dp))
            Column(Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.Top) {
                    GlassText(e.title.ifBlank { e.appLabel }, Modifier.weight(1f), style = line.copy(fontWeight = FontWeight.SemiBold), color = Color.White, maxLines = 1)
                    Spacer(Modifier.width(8.dp))
                    if (trip?.minutes != null) GlassText("${trip.minutes} min", style = line.copy(fontSize = 19.sp, fontWeight = FontWeight.SemiBold), color = GlassColors.Orange, maxLines = 1)
                    else GlassText(
                        notificationTime(e.postTime, System.currentTimeMillis(), DateFormat.is24HourFormat(context)),
                        style = line, color = Color(0x8CE6EEFF), maxLines = 1,
                    )
                }
                Row(verticalAlignment = Alignment.Top) {
                    Column(Modifier.weight(1f)) {
                        if (e.subtitle.isNotBlank()) GlassText(e.subtitle, style = line.copy(fontWeight = FontWeight.SemiBold), color = Color.White, maxLines = 1)
                        if (e.text.isNotBlank()) GlassText(e.text, style = line, color = Color.White.copy(alpha = 0.92f), maxLines = if (actionsOpen) 8 else 4)
                    }
                    if (e.artwork == NotifArtwork.Thumbnail && artwork != null) {
                        Spacer(Modifier.width(12.dp))
                        Image(artwork, null, Modifier.size(41.dp).clip(GlassShape.rounded(9.dp)))
                    }
                }
                if (trip != null) {
                    Spacer(Modifier.height(6.dp))
                    TripBar(TripTrack.fraction(e, trip))
                } else if (e.progressMax > 0 || e.progressIndeterminate) {
                    Spacer(Modifier.height(8.dp))
                    LinearBar(if (e.progressIndeterminate || e.progressMax <= 0) null else e.progress.toFloat() / e.progressMax, GlassColors.Accent)
                }
                if (canAct && actionsOpen) {
                    Spacer(Modifier.height(10.dp))
                    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        e.actions.take(3).forEach { a ->
                            GlassChip(
                                a.title,
                                selected = replyIndex == a.index,
                                onClick = {
                                    if (a.hasRemoteInput) {
                                        replyIndex = if (replyIndex == a.index) null else a.index
                                    } else if (NotificationHub.runAction(context, e.key, a.index)) {
                                        host.close()
                                    }
                                },
                            )
                        }
                        if (e.isClearable) {
                            val (label, ms) = remember { com.shivam.glasslauncher.overlay.island.Cards.later(java.time.LocalDateTime.now()) }
                            GlassChip("In an hour", selected = false, onClick = { NotificationHub.remindLater(e.key, com.shivam.glasslauncher.overlay.island.Cards.HOUR_MS) })
                            GlassChip("$label at 8", selected = false, onClick = { NotificationHub.remindLater(e.key, ms) })
                        }
                    }
                }
                val ri = replyIndex
                if (ri != null) {
                    Spacer(Modifier.height(10.dp))
                    LaunchedEffect(ri) { try { focus.requestFocus() } catch (_: Exception) { } }
                    fun send() {
                        if (reply.isBlank()) return
                        if (NotificationHub.reply(context, e.key, ri, reply)) {
                            reply = ""
                            replyIndex = null
                            actionsOpen = false
                        }
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        GlassTextField(
                            reply, { reply = it },
                            Modifier.weight(1f),
                            placeholder = "Reply",
                            leadingIcon = OverlayIcons.Reply,
                            focusRequester = focus,
                            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                            keyboardActions = KeyboardActions(onSend = { send() }),
                            variant = GlassVariant.Clear,
                        )
                        Spacer(Modifier.width(8.dp))
                        GlassIconButton(OverlayIcons.Send, onClick = { send() }, size = 44.dp, tint = GlassColors.Accent)
                    }
                }
            }
        }
    } }
}

private val IconSize = 48.dp

/** The entry's own picture, loaded off the main thread; the card is laid out without it until then. */
@Composable
internal fun rememberArtwork(e: NotifEntry): androidx.compose.ui.graphics.ImageBitmap? {
    if (e.artwork == NotifArtwork.None) return null
    val context = androidx.compose.ui.platform.LocalContext.current
    val px = with(androidx.compose.ui.platform.LocalDensity.current) { IconSize.roundToPx() }
    val image by androidx.compose.runtime.produceState<androidx.compose.ui.graphics.ImageBitmap?>(null, e.key, e.postTime, e.artwork) {
        value = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { NotificationHub.artwork(context, e, px)?.asImageBitmap() }
    }
    return image
}

/** The current media session, pinned above the notifications as a live card. */
@Composable
private fun MediaCard(m: MediaInfo, host: PanelHost, kind: SurfaceKind? = null, onOpen: () -> Unit = { if (MediaHub.openPlayer(host.context)) host.close() }) {
    NotifSurface(Modifier.fillMaxWidth(), onClick = onOpen, kind = kind) {
        Column(Modifier.fillMaxWidth().padding(14.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                val bmp = remember(m.art) { m.art?.asImageBitmap() }
                if (bmp != null) {
                    Image(bmp, null, contentScale = ContentScale.Crop, modifier = Modifier.size(56.dp).clip(GlassShape.rounded(12.dp)))
                } else {
                    OverlayAppIcon(m.packageName, 56.dp)
                }
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    GlassText(m.title.ifBlank { m.appLabel }, style = GlassType.Headline, color = Color.White, maxLines = 1)
                    GlassText(m.artist.ifBlank { m.appLabel }, style = GlassType.Callout, color = Color.White.copy(alpha = 0.7f), maxLines = 1)
                }
                AudioBars(m.playing, Modifier.size(width = 24.dp, height = 18.dp), m.art)
            }
            if (m.durationMs > 0) {
                Spacer(Modifier.height(6.dp))
                com.shivam.glasslauncher.overlay.island.SeekBar(m, Color.White)
            }
            Spacer(Modifier.height(8.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly, verticalAlignment = Alignment.CenterVertically) {
                // Bare white glyphs, no circles (iOS 26).
                BareGlyph(OverlayIcons.Previous, "Previous", 30.dp) { MediaHub.previous() }
                BareGlyph(if (m.playing) OverlayIcons.Pause else OverlayIcons.Play, if (m.playing) "Pause" else "Play", 38.dp) { MediaHub.toggle() }
                BareGlyph(OverlayIcons.Next, "Next", 30.dp) { MediaHub.next() }
            }
        }
    }
}

@Composable
private fun BareGlyph(icon: androidx.compose.ui.graphics.vector.ImageVector, label: String, size: androidx.compose.ui.unit.Dp, onClick: () -> Unit) {
    Box(
        Modifier.size(52.dp).clip(GlassShape.Circle)
            .quietTap(onClick, label, onClick),
        contentAlignment = Alignment.Center,
    ) { GlassIcon(icon, size = size, tint = Color.White) }
}

/**
 * iOS-style entrance: each card rises and fades in a little after the one above it as the panel
 * opens ([progress] 0→1), so the list flows in instead of appearing at once.
 */
private fun Modifier.cascade(index: Int, from: androidx.compose.ui.unit.Dp = 28.dp, progress: () -> Float): Modifier = graphicsLayer {
    val delay = (index.coerceAtMost(6) * 0.08f)
    val t = ((progress() - delay) / (1f - delay)).coerceIn(0f, 1f)
    val eased = 1f - (1f - t) * (1f - t) * (1f - t)
    alpha = eased
    compositingStrategy = androidx.compose.ui.graphics.CompositingStrategy.ModulateAlpha
    translationY = (1f - eased) * from.toPx()
}

/** Shared adaptive glass keeps text legible and follows the user's material settings. */
@Composable
private fun NotifSurface(modifier: Modifier, onClick: (() -> Unit)?, kind: SurfaceKind?, onLongClick: (() -> Unit)? = null, content: @Composable () -> Unit) {
    val away = LocalDismiss.current
    GlassSurface(
        modifier = if (away == null || onClick == null) modifier else modifier.semantics { dismiss { away(); true } },
        // Same glass as the home widgets, at iOS's round corner.
        shape = GlassShape.rounded(CardRadius),
        variant = GlassVariant.Regular,
        onClick = onClick,
        onLongClick = onLongClick,
        role = if (onClick != null) androidx.compose.ui.semantics.Role.Button else null,
        kind = SurfaceKind.Widget,
    ) { content() }
}

/**
 * Draws only what a card in front, ending at [bottom] and [frontWidth] wide, leaves uncovered. iOS's glass is
 * so clear that a card tucked behind another would otherwise show its text through it.
 */
private fun androidx.compose.ui.graphics.drawscope.ContentDrawScope.drawBelowCard(bottom: Float, frontWidth: Float, edges: Int = 0, edge: Float = 0f) {
    if (bottom <= 0f) { drawContent(); return }
    val corner = androidx.compose.ui.geometry.CornerRadius(CardRadius.toPx())
    val card = androidx.compose.ui.graphics.Path().apply {
        // The [edges] of a stack in front are narrower than its card: what is behind shows beside them.
        for (i in 0..edges) {
            val w = frontWidth * (1f - 0.065f * i)
            val y = bottom - (edges - i) * edge
            addRoundRect(androidx.compose.ui.geometry.RoundRect((size.width - w) / 2f, minOf(-2f * size.height, y - 3f * size.height), (size.width + w) / 2f, y, corner))
        }
    }
    clipPath(card, androidx.compose.ui.graphics.ClipOp.Difference) { this@drawBelowCard.drawContent() }
}

/**
 * Where a list item is drawn instead of where it is laid out: its bottom edge, size and opacity; and how opaque its
 * [full] content and the single [line] standing in for it are.
 */
internal class Tucked(val bottom: Float, val scale: Float, val alpha: Float, val moved: Boolean, val full: Float = 1f, val line: Float = 0f)

/** How the card around this is tucked right now; null outside a pile. Read it while drawing only. */
private val LocalPile = androidx.compose.runtime.staticCompositionLocalOf<(() -> Tucked)?> { null }

/** What shows of a card that rests behind another: one line of text with room around it (dp, as on an iPhone). */
private const val Strip = 39f
private const val EdgeHeight = 10f
private const val CardGap = 11f

/**
 * The pile at rest under the clock, as on iOS: a card partly covered by the one in front becomes one line, the
 * strips are equally high, and there are two of them at most. [cards] are the tucked cards from top to bottom (null
 * for what isn't a card), [sizes] their heights and [edges] the thin edges of a stack below each. No holes: a long
 * card that is mostly in sight stays when a line in its place would leave one, and a heading without room for itself
 * leaves none behind.
 */
internal fun settle(cards: List<Tucked?>, sizes: List<Int>, edges: List<Int>, end: Int, density: Float): List<Tucked?> {
    var front: Tucked? = null
    var behind = 0
    return cards.mapIndexed { i, card ->
        val f = front
        val tall = sizes[i] * (card?.scale ?: 1f)
        val placed = when {
            card == null -> return@mapIndexed null
            f == null -> card
            behind == 0 && card.bottom - f.bottom >= tall - 10f * density -> {
                val gap = card.bottom - tall - f.bottom
                val heading = i >= 2 && cards[i - 1] == null && cards[i - 2] != null
                if (heading && gap > CardGap * density && gap < sizes[i - 1] + 2f * density) Tucked(f.bottom + CardGap * density + tall, card.scale, 1f, true) else card
            }
            behind == 0 && (card.bottom - f.bottom) * 2 >= tall &&
                end - f.bottom - Strip * density * minOf(2, cards.drop(i).count { it != null }) > 48f * density -> card
            else -> {
                behind++
                val scale = if (behind == 1) 0.944f else 0.878f
                val own = edges[i] * EdgeHeight * scale * density
                val room = end - f.bottom
                // No room for the text: an empty edge, so that nothing is ever cut in half.
                val line = room - own >= (Strip - 5f) * density
                when {
                    behind > 2 || room < 8f * density -> Tucked(f.bottom, scale, 0f, true, 0f)
                    line -> Tucked(f.bottom + minOf(room, Strip * density + own), scale, 1f, true, 0f, 1f)
                    else -> Tucked(f.bottom + minOf(room, EdgeHeight * density + own), scale, 1f, true, 0f)
                }
            }
        }
        front = placed
        placed
    }
}

/**
 * iOS's pile, measured on an iPhone (dp here): a card whose bottom edge is this far past the pile's → where that
 * edge is drawn, how large, how opaque. Cards slow down as they near the pile, slip behind the one in front with
 * their text still showing, get smaller, and the ones after the third are gone.
 */
private val PileCurve = arrayOf(
    floatArrayOf(-62f, -62f, 1f, 1f), floatArrayOf(-43f, -54.5f, 0.988f, 1f), floatArrayOf(-25f, -46.5f, 0.978f, 1f),
    floatArrayOf(-6f, -39f, 0.973f, 1f), floatArrayOf(15f, -30.5f, 0.968f, 1f), floatArrayOf(47f, -19.5f, 0.952f, 1f),
    floatArrayOf(83f, -9.5f, 0.93f, 1f), floatArrayOf(107f, -3f, 0.891f, 1f), floatArrayOf(126f, 0f, 0.868f, 1f),
    floatArrayOf(147f, 0f, 0.84f, 1f), floatArrayOf(160f, -1.5f, 0.82f, 0.95f), floatArrayOf(176f, -3f, 0.805f, 0.75f),
    floatArrayOf(190f, -4.5f, 0.775f, 0.35f), floatArrayOf(205f, -6.5f, 0.745f, 0.08f), floatArrayOf(212f, -7f, 0.73f, 0f),
)

/**
 * The last card before a heading or the end has nothing pushing up behind it: it stays as it is down to the pile's
 * edge. So does the first one after a heading, or it would leave the heading half gone above it.
 */
private val LastCurve = arrayOf(floatArrayOf(0f, 0f, 1f, 1f), floatArrayOf(45f, -4f, 0.99f, 1f)) + PileCurve.filter { it[0] >= 126f }

internal fun tucked(offset: Int, size: Int, end: Int, density: Float, last: Boolean): Tucked {
    val curve = if (last) LastCurve else PileCurve
    val over = (offset + size - end) / density
    if (over <= curve[0][0] || offset <= 0) return Tucked((offset + size).toFloat(), 1f, 1f, false)
    val at = curve.indexOfFirst { it[0] >= over }
    if (at < 0) return curve.last().let { Tucked(end + it[1] * density, it[2], 0f, true) }
    val a = curve[at - 1]
    val b = curve[at]
    val t = (over - a[0]) / (b[0] - a[0])
    fun mix(i: Int) = a[i] + (b[i] - a[i]) * t
    return Tucked(end + mix(1) * density, mix(2), mix(3), true)
}

/** Far outside the screen. */
private const val Away = 100_000f

/** Headings lie between cards and are not part of the pile. */
private fun isHeading(key: Any) = key == "title" || (key as? String)?.drop(3)?.startsWith(":h:") == true
private fun isCard(key: Any) = !isHeading(key) && key != "clock"

/** [tucked], and at rest under the clock [settle]d. */
private fun androidx.compose.foundation.lazy.LazyListLayoutInfo.placed(at: Int, density: Float, springs: CardSprings): Tucked {
    val now = tucked(at, density, springs)
    val t = springs.rest
    if (t <= 0f) return now
    val rest = settle(
        visibleItemsInfo.mapIndexed { i, item -> if (isCard(item.key)) tucked(i, density, springs) else null },
        visibleItemsInfo.map { it.size }, visibleItemsInfo.map { springs.edges[it.key] ?: 0 }, viewportEndOffset - afterContentPadding, density,
    )[at] ?: return now
    fun mix(a: Float, b: Float) = a + (b - a) * t
    return Tucked(mix(now.bottom, rest.bottom), mix(now.scale, rest.scale), mix(now.alpha, rest.alpha), now.moved || rest.moved, mix(now.full, rest.full), mix(now.line, rest.line))
}

/** A heading goes behind the card above it, fading, as the next card is drawn up over its place. */
private fun LazyListLayoutInfo.heading(at: Int, density: Float, springs: CardSprings): Tucked {
    val item = visibleItemsInfo[at]
    val next = (at + 1 until visibleItemsInfo.size).firstOrNull { isCard(visibleItemsInfo[it].key) }
    val sink = springs.sink()
    val up = if (next == null) 0f else {
        val t = placed(next, density, springs)
        if (t.moved) (visibleItemsInfo[at + 1].offset + sink - (t.bottom - visibleItemsInfo[next].size * t.scale)).coerceAtLeast(0f) else 0f
    }
    val trail = if (up > 0f) 0f else springs.lag * (item.offset / viewportEndOffset.toFloat().coerceAtLeast(1f)).coerceIn(0f, 1f)
    // The first 20 dp only take the air around it.
    val gone = ((up / density - 20f) / 25f).coerceIn(0f, 1f)
    return Tucked(item.offset + item.size + trail + sink - up * 0.75f, 1f, 1f - gone, up > 0f)
}

/** Where the item is drawn now: its place, or on its way there after the list has changed. Everything asks this. */
private fun LazyListLayoutInfo.shown(at: Int, density: Float, springs: CardSprings): Tucked {
    val item = visibleItemsInfo[at]
    val place = when {
        isHeading(item.key) -> heading(at, density, springs)
        // Leaving at the top: slide under and fade, barely shrinking.
        item.offset < 0 -> {
            val p = (-item.offset / item.size.toFloat().coerceAtLeast(1f)).coerceIn(0f, 1f)
            val scale = 1f - 0.04f * p
            Tucked(item.offset * 0.65f + item.size * scale, scale, 1f - p, false)
        }
        else -> placed(at, density, springs)
    }
    return springs.onTheWay(item.key, item.offset, place)
}

/** Tells [springs] about every new arrangement of the list, before it is drawn. */
private fun Modifier.arranging(state: LazyListState, springs: CardSprings) = layout { list, limits ->
    val placed = list.measure(limits)
    androidx.compose.runtime.snapshots.Snapshot.withoutReadObservation {
        val info = state.layoutInfo
        springs.arranged(info.visibleItemsInfo.map { Spot(it.key, it.offset, it.size, it.index) }, info.totalItemsCount)
    }
    layout(placed.width, placed.height) { placed.place(0, 0) }
}

/** A soft tick when a card leaves or joins the pile under the finger, and one when the clock is at its tallest. */
@Composable
private fun PileTicks(state: androidx.compose.foundation.lazy.LazyListState, springs: CardSprings) {
    val density = androidx.compose.ui.platform.LocalDensity.current.density
    val view = androidx.compose.ui.platform.LocalView.current
    LaunchedEffect(state, springs, view) {
        var before: Pair<Boolean, Int>? = null
        var last = 0L
        androidx.compose.runtime.snapshotFlow {
            val info = state.layoutInfo
            val items = info.visibleItemsInfo
            // Only while it moves by hand: nothing ticks on its own when cards arrive or the screen wakes.
            if (!state.isScrollInProgress || items.isEmpty()) null
            else (state.firstVisibleItemIndex == 0 && state.firstVisibleItemScrollOffset == 0 && springs.sink() <= 0f) to
                (items.indices.firstOrNull { isCard(items[it].key) && info.tucked(it, density, springs).moved }?.let { items[it].index } ?: info.totalItemsCount)
        }.collect { now ->
            val was = before
            before = now
            if (now == null || was == null) return@collect
            val time = android.os.SystemClock.uptimeMillis()
            if (now.first && !was.first) view.performHapticFeedback(android.view.HapticFeedbackConstants.CONTEXT_CLICK)
            // A fling would buzz.
            else if (now.second != was.second && time - last > 70) view.performHapticFeedback(android.view.HapticFeedbackConstants.CLOCK_TICK)
            else return@collect
            last = time
        }
    }
}

/** A card in the list, tucked into the pile at the bottom; [edges] are the thin edges its own stack shows below it. */
@Composable
private fun PileItem(
    state: androidx.compose.foundation.lazy.LazyListState, key: Any, springs: CardSprings,
    then: Modifier = Modifier, edges: Int = 0, clears: Boolean = false, content: @Composable () -> Unit,
) {
    androidx.compose.runtime.SideEffect { springs.edges[key] = edges }
    val density = androidx.compose.ui.platform.LocalDensity.current.density
    val pile = remember(state, key, springs, density) {
        val alone = Tucked(0f, 1f, 1f, false);
        { state.layoutInfo.let { info -> info.visibleItemsInfo.indexOfFirst { it.key == key }.let { if (it < 0) alone else info.shown(it, density, springs) } } }
    }
    androidx.compose.runtime.CompositionLocalProvider(LocalPile provides pile) {
        Box(Modifier.scrollStack(state, key, springs, clears).then(then)) { content() }
    }
}

private fun androidx.compose.foundation.lazy.LazyListLayoutInfo.tucked(at: Int, density: Float, springs: CardSprings): Tucked {
    val item = visibleItemsInfo[at]
    val next = visibleItemsInfo.getOrNull(at + 1)
    val last = if (next == null) item.index == totalItemsCount - 1 else isHeading(next.key) || at > 0 && isHeading(visibleItemsInfo[at - 1].key)
    // A card trails the finger by more the further down it is, and the pile sees it where it is drawn.
    val trail = (springs.lag * (item.offset / viewportEndOffset.toFloat().coerceAtLeast(1f)).coerceIn(0f, 1f) + springs.sink()).roundToInt()
    return tucked(item.offset + trail, item.size, viewportEndOffset - afterContentPadding, density, last)
}

/**
 * iOS scrolling: cards slide up under the clock and fade; at the bottom they come out of the pile ([PileCurve]).
 * Positions are read while drawing only; the behind/in-front order changes only when a card enters the pile.
 */
private fun Modifier.scrollStack(state: LazyListState, key: Any, springs: CardSprings, clears: Boolean): Modifier = composed {
    val density = androidx.compose.ui.platform.LocalDensity.current.density
    fun LazyListLayoutInfo.me() = visibleItemsInfo.indexOfFirst { it.key == key }
    val inPile by remember(state, key) {
        androidx.compose.runtime.derivedStateOf { state.layoutInfo.let { i -> i.me().let { it >= 0 && i.shown(it, density, springs).moved } } }
    }
    zIndex(if (inPile) -1f else 0f).graphicsLayer {
        val info = state.layoutInfo
        val at = info.me()
        val item = info.visibleItemsInfo.getOrNull(at) ?: return@graphicsLayer
        val t = info.shown(at, density, springs)
        springs.drawn[key] = t
        // What can't be seen can't be touched either.
        translationY = if (t.alpha <= 0f) Away else t.bottom - (item.offset + item.size)
        scaleX = t.scale; scaleY = t.scale
        alpha = t.alpha * if (clears) 1f - springs.clearing else 1f
        transformOrigin = TransformOrigin(0.5f, 1f)
    }.drawWithContent {
        val info = state.layoutInfo
        val at = info.me()
        val me = if (at < 0) null else info.shown(at, density, springs)
        val front = (at - 1 downTo 0).firstOrNull { isCard(info.visibleItemsInfo[it].key) }
        if (me == null || !me.moved || front == null) drawContent()
        else {
            val f = info.shown(front, density, springs)
            val s = f.scale / me.scale
            drawBelowCard(size.height - (me.bottom - f.bottom) / me.scale, size.width * s, springs.edges[info.visibleItemsInfo[front].key] ?: 0, EdgeHeight * density * s)
        }
    }
}

/** A heading ([heading]): blurred while it fades. */
private fun Modifier.headingStack(state: LazyListState, key: Any, springs: CardSprings): Modifier = composed {
    val density = androidx.compose.ui.platform.LocalDensity.current.density
    fun shown(): Tucked? = state.layoutInfo.let { info -> info.visibleItemsInfo.indexOfFirst { it.key == key }.let { if (it < 0) null else info.shown(it, density, springs) } }
    val behind by remember(state, key) { androidx.compose.runtime.derivedStateOf { shown()?.moved == true } }
    zIndex(if (behind) -2f else 0f).graphicsLayer {
        val item = state.layoutInfo.visibleItemsInfo.firstOrNull { it.key == key } ?: return@graphicsLayer
        val t = shown() ?: return@graphicsLayer
        springs.drawn[key] = t
        translationY = if (t.alpha <= 0f) Away else t.bottom - (item.offset + item.size)
        alpha = t.alpha
        val r = if (t.moved) 9.dp.toPx() * (1f - t.alpha) else 0f
        renderEffect = if (r > 0.5f && t.alpha > 0f) androidx.compose.ui.graphics.BlurEffect(r, r, androidx.compose.ui.graphics.TileMode.Decal) else null
    }
}
