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
import androidx.compose.ui.Alignment
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.contentDescription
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
    val entries by NotificationHub.entries.collectAsState()
    val connected by NotificationHub.connected.collectAsState()
    val media by MediaHub.state.collectAsState()
    var expanded by remember { mutableStateOf(emptySet<String>()) }
    val seenAt = remember { NotificationHub.seenAt }
    androidx.compose.runtime.DisposableEffect(Unit) { onDispose { NotificationHub.seenAt = System.currentTimeMillis() } }
    val (fresh, older) = remember(entries, expanded) {
        val (new, old) = NotificationGrouping.visible(entries).partition { it.postTime > seenAt }
        NotificationGrouping.stacks(new, expanded) to NotificationGrouping.stacks(old, expanded)
    }
    val reducedMotion = remember(context) { com.shivam.glasslauncher.widgets.reducedMotion(context) }

    val wallpaper by GlassApp.from(context).wallpaper.snapshot.collectAsState()
    val panelDim = remember(wallpaper) {
        PremiumDim.alphaFor(wallpaper.luminance(0f, 0f, wallpaper.screenWidth.toFloat(), wallpaper.screenHeight.toFloat()))
    }
    val weather = rememberLockWeather()
    // iOS keeps the wallpaper sharp behind Notification Centre; only a faint dim for text.
    OverlayWallpaperBackdrop(wallpaper, drawToScreen = true, dimAlpha = 0.12f) {
        Box(
            Modifier
                .fillMaxSize()
                .premiumDim(if (wallpaper.image == null) panelDim * progress else 0f)
                .navigationBarsPadding()
                .imePadding()
                .pointerInput(Unit) { detectTapGestures(onTap = { host.close() }) },
        ) {
            // Opens with the clock short, like iOS; pulling down uncovers the rest of it. With only a few
            // cards the list can't scroll that far, and the clock fills the space instead.
            val stretchPx = with(androidx.compose.ui.platform.LocalDensity.current) { ClockStretch.roundToPx() }
            val listState = androidx.compose.foundation.lazy.rememberLazyListState(0, stretchPx)

            fun androidx.compose.foundation.lazy.LazyListScope.cards(prefix: String, stacks: List<NotifStack>) = stacks.forEachIndexed { index, stack ->
                if (stack.expanded) {
                    item("$prefix:h:" + stack.id) {
                        Row(Modifier.fillMaxWidth().padding(start = 8.dp, top = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                            GlassText(stack.appLabel, Modifier.weight(1f), style = HeadingStyle.copy(fontSize = 22.sp), color = Color.White, maxLines = 1)
                            GlassChip("Show less", selected = false, onClick = { expanded = expanded - stack.id })
                            Spacer(Modifier.width(8.dp))
                            val keys = NotificationGrouping.dismissKeys(stack, entries)
                            if (keys.isNotEmpty()) GlassIconButton(GlassIcons.Close, onClick = { NotificationHub.dismissAll(keys) }, size = 40.dp, contentDescription = "Clear notifications from ${stack.appLabel}")
                        }
                    }
                    items(stack.items, key = { "$prefix:" + it.key }) { e ->
                        Box(Modifier.animateItem().scrollStack(listState, "$prefix:" + e.key)) {
                            SwipeToDismiss(onDismiss = { NotificationHub.dismissAll(listOf(e.key)) }, enabled = e.canDismiss) {
                                NotificationCard(e, host, showActions = true, onClick = { if (NotificationHub.open(context, e.key)) host.close() }, kind = SurfaceKind.Panel)
                            }
                        }
                    }
                } else {
                    val key = "$prefix:s:" + stack.id
                    item(key) {
                        Box(Modifier.animateItem().scrollStack(listState, key).then(if (reducedMotion) Modifier else Modifier.cascade(progress, index))) {
                            SwipeToDismiss(onDismiss = { NotificationHub.dismissAll(NotificationGrouping.dismissKeys(stack, entries)) }, enabled = stack.clearableKeys.isNotEmpty()) {
                                CollapsedStack(stack, host, onExpand = { expanded = expanded + stack.id }, kind = SurfaceKind.Panel)
                            }
                        }
                    }
                }
            }

            LazyColumn(
                state = listState,
                modifier = Modifier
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
                item("clock") { LockClock(listState, onSwitch = { host.switchPanel() }) }
                if (!connected) {
                    item("access") {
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
                val m = media
                if (m != null) item("media") { MediaCard(m, host, SurfaceKind.Panel) }
                if (older.isNotEmpty()) cards("new", fresh)
                item("title") {
                    Row(Modifier.fillMaxWidth().padding(start = 8.dp, top = 8.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                        GlassText("Notification Centre", Modifier.weight(1f), style = HeadingStyle, color = Color.White, maxLines = 1)
                        // Include dismissible summaries so a cleared group cannot return as an empty pile.
                        val clear = entries.filter { !it.isMedia && it.canDismiss }.map { it.key }
                        if (clear.isNotEmpty()) GlassIconButton(GlassIcons.Close, onClick = { NotificationHub.dismissAll(clear) }, size = 40.dp, contentDescription = "Clear all notifications")
                    }
                }
                // Everything is new: the heading (and its clear button) goes first instead of trailing after the list.
                if (older.isEmpty()) cards("new", fresh) else cards("old", older)
                if (connected && fresh.isEmpty() && older.isEmpty()) {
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
private fun rememberLockWeather(): Triple<androidx.compose.ui.graphics.vector.ImageVector, String, List<String>>? {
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
private fun LockClock(state: androidx.compose.foundation.lazy.LazyListState, onSwitch: () -> Unit) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val density = androidx.compose.ui.platform.LocalDensity.current
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) {
        while (true) {
            now = System.currentTimeMillis()
            delay(60_000 - now % 60_000)
        }
    }
    val time = remember(now) { DateFormat.format(if (DateFormat.is24HourFormat(context)) "H:mm" else "h:mm", now).toString() }
    val date = remember(now) { DateFormat.format("EEE d MMM", Date(now)).toString() }
    val stretch = with(density) { ClockStretch.toPx() }
    val compact = with(density) { ClockCompact.toPx() }
    /** Pixels of the clock scrolled away, counting only the stretch. */
    fun squeezed() = if (state.firstVisibleItemIndex == 0) state.firstVisibleItemScrollOffset.toFloat().coerceIn(0f, stretch) else stretch
    Box(
        Modifier.fillMaxWidth().height(ClockTop + ClockCompact + ClockStretch + ClockBottomGap)
            .graphicsLayer {
                translationY = squeezed()
                val gone = if (state.firstVisibleItemIndex == 0) state.firstVisibleItemScrollOffset - stretch else size.height
                alpha = 1f - (gone / (compact * 1.8f)).coerceIn(0f, 1f)
                compositingStrategy = androidx.compose.ui.graphics.CompositingStrategy.ModulateAlpha
            }
            .semantics(mergeDescendants = false) { contentDescription = "$time, $date" },
    ) {
        // Header sizes follow the screen, not the text size: iOS's clock doesn't grow with Dynamic Type either.
        GlassText(
            date, Modifier.align(Alignment.TopCenter).padding(top = 96.dp),
            style = GlassType.Title.copy(fontSize = with(density) { 27.dp.toSp() }, fontWeight = FontWeight.SemiBold, shadow = com.shivam.glasslauncher.ui.glass.screenTextShadow(Color.White)),
            color = Color.White.copy(alpha = 0.95f), maxLines = 1,
        )
        StretchClock(time, compact, height = { compact + stretch - squeezed() }, Modifier.fillMaxWidth().padding(top = ClockTop).height(ClockCompact + ClockStretch))
        // iOS's little handle under the status icons: Control Centre is this way.
        Box(
            Modifier.align(Alignment.TopEnd).padding(top = 38.dp, end = 14.dp).size(width = 92.dp, height = 40.dp)
                .clip(GlassShape.Capsule).clickable(onClick = onSwitch).semantics { contentDescription = "Open system quick settings" },
            contentAlignment = Alignment.Center,
        ) { Box(Modifier.size(width = 68.dp, height = 3.dp).background(Color.White.copy(alpha = 0.5f), GlassShape.Capsule)) }
    }
}

@Composable
private fun QuickButtons(host: PanelHost, modifier: Modifier) {
    val context = host.context
    val camera = remember { context.getSystemService(android.hardware.camera2.CameraManager::class.java) }
    val torchId = remember {
        try {
            camera?.cameraIdList?.firstOrNull { id ->
                camera.getCameraCharacteristics(id).get(android.hardware.camera2.CameraCharacteristics.FLASH_INFO_AVAILABLE) == true
            }
        } catch (_: Exception) { null }
    }
    var torchOn by remember { mutableStateOf(false) }
    androidx.compose.runtime.DisposableEffect(camera) {
        val cb = object : android.hardware.camera2.CameraManager.TorchCallback() {
            override fun onTorchModeChanged(cameraId: String, enabled: Boolean) { if (cameraId == torchId) torchOn = enabled }
        }
        camera?.registerTorchCallback(cb, null)
        onDispose { camera?.unregisterTorchCallback(cb) }
    }
    // iOS lock-screen corners: torch on the left, camera on the right.
    Row(modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
        GlassIconButton(
            OverlayIcons.FlashlightFill,
            onClick = { torchId?.let { try { camera?.setTorchMode(it, !torchOn) } catch (_: Exception) { } } },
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

/**
 * Optional lock-screen stacks show app names and counts only when the native list is off.
 * Message text, media and actions remain private; the system keyguard still owns authentication.
 */
@Composable
fun LockScreenNotifications(host: PanelHost, maxHeight: androidx.compose.ui.unit.Dp, onEmpty: (Boolean) -> Unit = {}) {
    val all by NotificationHub.entries.collectAsState()
    // Read once per lock: the window is rebuilt every time the phone locks.
    val privacy = remember {
        val context = host.context
        LockPrivacy(
            deviceSecure = context.getSystemService(android.app.KeyguardManager::class.java)?.isDeviceSecure != false,
            allowPrivate = Settings.Secure.getInt(context.contentResolver, "lock_screen_allow_private_notifications", 1) != 0,
            lockedPackages = GlassApp.from(context).settings.state.value?.locked.orEmpty().mapTo(HashSet()) { it.substringBefore('/') },
        )
    }
    val entries = remember(all, privacy) { lockScreenEntries(all, privacy) }
    var expanded by remember { mutableStateOf(emptySet<String>()) }
    val stacks = remember(entries, expanded) { NotificationGrouping.stacks(entries, expanded) }
    // The window wraps its content: emptied to zero height it never draws again and the cleared
    // cards stay frozen on screen until the next lock. The owner hides the window instead.
    val empty = stacks.isEmpty()
    LaunchedEffect(empty) { onEmpty(empty) }
    if (empty) return
    LazyColumn(
        Modifier.fillMaxWidth().heightIn(max = maxHeight),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        item("privacy") {
            GlassSurface(Modifier.fillMaxWidth(), shape = GlassShape.Capsule, role = null) {
                Row(Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                    GlassText("${stacks.sumOf { it.count }} notifications", Modifier.weight(1f), style = GlassType.Subhead)
                    if (entries.any { it.text == LOCK_REDACTED_TEXT }) GlassText("Unlock to view", style = GlassType.Caption, secondary = true)
                    // One tap clears the lot, as on iOS; a swipe clears one card or app stack.
                    val clear = entries.filter { !it.isMedia && it.canDismiss }.map { it.key }
                    if (clear.isNotEmpty()) {
                        Spacer(Modifier.width(10.dp))
                        GlassIconButton(GlassIcons.Close, onClick = { NotificationHub.dismissAll(clear) }, size = 30.dp, contentDescription = "Clear all notifications")
                    }
                }
            }
        }
        stacks.forEach { stack ->
            if (stack.expanded) {
                item("collapse:" + stack.id) {
                    GlassButton("Show less · ${stack.appLabel}", onClick = { expanded = expanded - stack.id })
                }
                items(stack.items, key = { "lock:" + it.key }) { e ->
                    // Expanded cards open their notification after unlock; "Show less" collapses.
                    SwipeToDismiss(onDismiss = { NotificationHub.dismissAll(listOf(e.key)) }, enabled = e.canDismiss) {
                        NotificationCard(e, host, showActions = false, onClick = { UnlockAndOpenActivity.start(host.context, e.key) }, kind = SurfaceKind.Panel)
                    }
                }
            } else {
                item("lock-stack:" + stack.id) {
                    SwipeToDismiss(onDismiss = { NotificationHub.dismissAll(NotificationGrouping.dismissKeys(stack, entries)) }, enabled = stack.clearableKeys.isNotEmpty()) {
                        CollapsedStack(stack, host, onExpand = { expanded = expanded + stack.id }, kind = SurfaceKind.Panel, locked = true)
                    }
                }
            }
        }
    }
}

/** Horizontal swipe that throws the card off screen, then calls [onDismiss]. */
@Composable
private fun SwipeToDismiss(onDismiss: () -> Unit, enabled: Boolean, content: @Composable () -> Unit) {
    val dismiss by rememberUpdatedState(onDismiss)
    val context = androidx.compose.ui.platform.LocalContext.current
    val reducedMotion = remember(context) { com.shivam.glasslauncher.widgets.reducedMotion(context) }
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
                detectHorizontalDragGestures(
                    onDragEnd = {
                        scope.launch {
                            if (abs(offset.value) > width * 0.35f) {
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
                    scope.launch { offset.snapTo(offset.value + dx) }
                }
            },
    ) { content() }
}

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
private fun NotificationCard(e: NotifEntry, host: PanelHost, showActions: Boolean, onClick: () -> Unit, badge: String? = null, kind: SurfaceKind? = null) {
    val context = host.context
    var replyIndex by remember(e.key) { mutableStateOf<Int?>(null) }
    var reply by remember(e.key) { mutableStateOf("") }
    var actionsOpen by remember(e.key) { mutableStateOf(false) }
    val focus = remember { FocusRequester() }
    val canAct = showActions && e.actions.isNotEmpty()
    val artwork = rememberArtwork(e)
    val line = GlassType.Callout.copy(fontSize = 16.sp, lineHeight = 24.sp, letterSpacing = 0.022.em, lineHeightStyle = EvenLines)
    NotifSurface(Modifier.fillMaxWidth(), onClick = onClick, onLongClick = if (canAct) ({ actionsOpen = !actionsOpen }) else null, kind = kind) {
        Row(Modifier.fillMaxWidth().heightIn(min = 92.dp).padding(start = 16.dp, end = 20.dp, top = 13.dp, bottom = 13.dp), verticalAlignment = Alignment.CenterVertically) {
            Box {
                if (e.artwork == NotifArtwork.Avatar && artwork != null) {
                    Image(artwork, null, Modifier.size(IconSize).clip(GlassShape.Circle))
                    OverlayAppIcon(e.packageName, 21.dp, Modifier.align(Alignment.BottomEnd).offset(x = 4.dp, y = 3.dp))
                } else OverlayAppIcon(e.packageName, IconSize)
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
                    GlassText(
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
                if (e.progressMax > 0 || e.progressIndeterminate) {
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
    }
}

private val IconSize = 48.dp

/** The entry's own picture, loaded off the main thread; the card is laid out without it until then. */
@Composable
private fun rememberArtwork(e: NotifEntry): androidx.compose.ui.graphics.ImageBitmap? {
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
private fun MediaCard(m: MediaInfo, host: PanelHost, kind: SurfaceKind? = null) {
    val open: () -> Unit = { if (MediaHub.openPlayer(host.context)) host.close() }
    NotifSurface(Modifier.fillMaxWidth(), onClick = open, kind = kind) {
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
            .pointerInput(onClick) { detectTapGestures { onClick() } }
            .semantics { contentDescription = label },
        contentAlignment = Alignment.Center,
    ) { GlassIcon(icon, size = size, tint = Color.White) }
}

/**
 * iOS-style entrance: each card rises and fades in a little after the one above it as the panel
 * opens ([progress] 0→1), so the list flows in instead of appearing at once.
 */
private fun Modifier.cascade(progress: Float, index: Int): Modifier = graphicsLayer {
    val delay = (index.coerceAtMost(6) * 0.08f)
    val t = ((progress - delay) / (1f - delay)).coerceIn(0f, 1f)
    val eased = 1f - (1f - t) * (1f - t) * (1f - t)
    alpha = eased
    compositingStrategy = androidx.compose.ui.graphics.CompositingStrategy.ModulateAlpha
    translationY = (1f - eased) * 28.dp.toPx()
}

/** Shared adaptive glass keeps text legible and follows the user's material settings. */
@Composable
private fun NotifSurface(modifier: Modifier, onClick: (() -> Unit)?, kind: SurfaceKind?, onLongClick: (() -> Unit)? = null, content: @Composable () -> Unit) {
    GlassSurface(
        modifier = modifier,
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
private fun androidx.compose.ui.graphics.drawscope.ContentDrawScope.drawBelowCard(bottom: Float, frontWidth: Float) {
    if (bottom <= 0f) { drawContent(); return }
    val corner = androidx.compose.ui.geometry.CornerRadius(CardRadius.toPx())
    val left = (size.width - frontWidth) / 2f
    val card = androidx.compose.ui.graphics.Path().apply {
        addRoundRect(androidx.compose.ui.geometry.RoundRect(left, -2f * size.height, left + frontWidth, bottom, corner))
    }
    clipPath(card, androidx.compose.ui.graphics.ClipOp.Difference) { this@drawBelowCard.drawContent() }
}

/** Where a list item is drawn: as laid out, or tucked into the pile at the bottom, [depth] cards deep. */
private class Tucked(val bottom: Float, val depth: Float) { val scale get() = (1f - 0.07f * depth).coerceAtLeast(0.7f) }

private fun tucked(item: androidx.compose.foundation.lazy.LazyListItemInfo, end: Int, step: Float): Tucked {
    val over = (item.offset + item.size - end).toFloat()
    if (over <= 0f || item.offset <= 0) return Tucked((item.offset + item.size).toFloat(), 0f)
    val depth = over / item.size.coerceAtLeast(1)
    return Tucked(end + step * depth, depth)
}

/**
 * iOS scrolling: cards slide up under the clock and fade; at the bottom the next cards tuck behind the last
 * full one, each a narrower sliver, and come out of the pile as you scroll. Positions are read while drawing
 * only; the behind/in-front order changes only when a card enters the pile.
 */
private fun Modifier.scrollStack(state: androidx.compose.foundation.lazy.LazyListState, key: Any): Modifier = composed {
    val step = with(androidx.compose.ui.platform.LocalDensity.current) { 9.dp.toPx() }
    fun end(info: androidx.compose.foundation.lazy.LazyListLayoutInfo) = info.viewportEndOffset - info.afterContentPadding
    val inPile by remember(state, key) {
        androidx.compose.runtime.derivedStateOf {
            val info = state.layoutInfo
            info.visibleItemsInfo.firstOrNull { it.key == key }?.let { tucked(it, end(info), step).depth > 0f } == true
        }
    }
    zIndex(if (inPile) -1f else 0f).graphicsLayer {
        val info = state.layoutInfo
        val item = info.visibleItemsInfo.firstOrNull { it.key == key } ?: return@graphicsLayer
        if (item.offset < 0) {
            // Leaving at the top: slide under and fade, barely shrinking.
            val p = (-item.offset / item.size.toFloat().coerceAtLeast(1f)).coerceIn(0f, 1f)
            translationY = -item.offset * 0.35f
            val sc = 1f - 0.04f * p
            scaleX = sc; scaleY = sc
            alpha = 1f - p
            transformOrigin = TransformOrigin(0.5f, 0f)
        } else {
            val t = tucked(item, end(info), step)
            translationY = t.bottom - (item.offset + item.size)
            scaleX = t.scale; scaleY = t.scale
            alpha = (1f - 0.12f * t.depth).coerceAtLeast(0f)
            transformOrigin = TransformOrigin(0.5f, 1f)
        }
    }.drawWithContent {
        val info = state.layoutInfo
        val at = info.visibleItemsInfo.indexOfFirst { it.key == key }
        val item = info.visibleItemsInfo.getOrNull(at)
        val me = item?.let { tucked(it, end(info), step) }
        val front = info.visibleItemsInfo.getOrNull(at - 1)
        if (me == null || me.depth <= 0f || front == null) drawContent()
        else {
            val f = tucked(front, end(info), step)
            drawBelowCard(size.height - (me.bottom - f.bottom) / me.scale, size.width * f.scale / me.scale)
        }
    }
}
