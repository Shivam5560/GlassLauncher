package com.shivam.glasslauncher.widgets

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.foundation.pager.PagerDefaults
import androidx.compose.foundation.pager.VerticalPager
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.awaitEachGesture
import com.shivam.glasslauncher.ui.home.ownsVerticalScroll
import kotlinx.coroutines.launch
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.shivam.glasslauncher.ui.glass.GlassShape
import com.shivam.glasslauncher.ui.glass.GlassSurface
import com.shivam.glasslauncher.ui.glass.GlassVariant
import com.shivam.glasslauncher.ui.glass.LocalGlassContentColor
import com.shivam.glasslauncher.ui.glass.ResumedLoop
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.transformLatest
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import java.util.Calendar
import com.shivam.glasslauncher.ui.glass.tapFor
import androidx.compose.ui.semantics.clearAndSetSemantics

/** True for ten minutes after headphones or a car were connected. */
@OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
private fun headphonesConnected(context: android.content.Context) = callbackFlow {
    val audio = context.getSystemService(android.media.AudioManager::class.java)
    val kinds = setOf(
        android.media.AudioDeviceInfo.TYPE_BLUETOOTH_A2DP, android.media.AudioDeviceInfo.TYPE_BLE_HEADSET, android.media.AudioDeviceInfo.TYPE_WIRED_HEADSET,
        android.media.AudioDeviceInfo.TYPE_WIRED_HEADPHONES, android.media.AudioDeviceInfo.TYPE_USB_HEADSET,
    )
    val callback = object : android.media.AudioDeviceCallback() {
        // Called once at the start with everything that is connected already: that is no news.
        private var first = true
        override fun onAudioDevicesAdded(added: Array<out android.media.AudioDeviceInfo>) {
            if (!first && added.any { it.isSink && it.type in kinds }) trySend(true)
            first = false
        }
        override fun onAudioDevicesRemoved(removed: Array<out android.media.AudioDeviceInfo>) {
            if (removed.any { it.isSink && it.type in kinds }) trySend(false)
        }
    }
    audio?.registerAudioDeviceCallback(callback, android.os.Handler(android.os.Looper.getMainLooper()))
    awaitClose { audio?.unregisterAudioDeviceCallback(callback) }
}.transformLatest { on -> emit(on); if (on) { delay(10 * 60_000L); emit(false) } }

/**
 * A swipeable vertical stack of widgets with page dots on the side. With rotation on, it turns to the widget that
 * matters now (see [StackRotation]) whenever that changes; a manual swipe is kept until then.
 */
/** True for widgets drawn inside a Smart Stack. */
val LocalInStack = androidx.compose.runtime.staticCompositionLocalOf { false }

@Composable
fun SmartStackWidget(inst: WidgetInstance, size: WidgetSize, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val env = LocalWidgetEnv.current
    val repo = remember { WidgetRepository.get(context) }
    val state by repo.state.collectAsState()
    val children: List<WidgetInstance> = remember(inst, state) {
        val stored = inst.list(WidgetKeys.STACK_CHILDREN).mapNotNull { state?.instances?.get(it) }
        if (stored.isNotEmpty() || !inst.id.startsWith(PREVIEW_PREFIX)) stored
        else listOf(WidgetKind.CALENDAR, WidgetKind.WEATHER, WidgetKind.MUSIC).map { k ->
            WidgetInstance(PREVIEW_PREFIX + "stack-" + k.name, k, if (size in k.sizes) size else k.sizes.first())
        }
    }
    if (children.isEmpty()) {
        WidgetPrompt(WidgetGlyphs.Stack, "This stack is empty", "Edit", { env?.editWidget?.invoke(inst.id) }, size, modifier)
        return
    }
    val rotate = inst[WidgetKeys.STACK_ROTATE] != "0"
    val pager = rememberPagerState { children.size }
    var reason by remember(inst.id) { mutableStateOf<String?>(null) }
    val kinds = children.map { it.kind }
    val playing by remember { com.shivam.glasslauncher.overlay.notifications.MediaHub.state.map { it?.playing == true }.distinctUntilChanged() }.collectAsState(false)
    val headphones by remember { headphonesConnected(context) }.collectAsState(false)
    ResumedLoop(rotate, kinds, playing, headphones) {
        if (!rotate) return@ResumedLoop
        while (true) {
            val time = System.currentTimeMillis()
            val soon = if (WidgetKind.CALENDAR !in kinds) null
            else CalendarRepository.upcoming(context, days = 1).firstOrNull { !it.allDay && it.begin - time in -5 * 60_000L..30 * 60_000L }
            val battery = if (WidgetKind.BATTERY !in kinds) null else BatteryRepository.phone(context).first()
            val now = StackRotation.Now(
                Calendar.getInstance().get(Calendar.HOUR_OF_DAY), soon?.eventId, playing || headphones, battery?.let { it.percent <= 20 && !it.plugged } == true,
            )
            val choice = StackRotation.choose(kinds, now)
            if (choice != null && choice.first != reason) {
                reason = choice.first
                val target = choice.second
                if (target != pager.currentPage && !pager.isScrollInProgress) {
                    try {
                        pager.animateScrollToPage(target)
                    } finally {
                        // A cancelled animation (recomposed loop, new touch) must not leave two cards half-visible.
                        if (pager.currentPageOffsetFraction != 0f && !pager.isScrollInProgress) {
                            withContext(NonCancellable) { pager.scrollToPage(pager.currentPage) }
                        }
                    }
                }
            }
            delay(60_000L)
        }
    }

    val flipLeft = inst[WidgetKeys.STACK_FLIP_SIDE] == "left"
    val flipScope = androidx.compose.runtime.rememberCoroutineScope()
    Box(modifier.flipZone(flipLeft, children.size > 1, pager, flipScope)) {
        VerticalPager(
            state = pager,
            // Flipping is driven by the flip-side zone, so the rest of the widget can scroll its own content.
            userScrollEnabled = false,
            // Vertical swipes here flip the stack, not open Spotlight / the drawer.
            modifier = Modifier.fillMaxSize().then(if (children.size > 1) Modifier.ownsVerticalScroll() else Modifier),
            key = { children.getOrNull(it)?.id ?: it },
            beyondViewportPageCount = 1,
            flingBehavior = PagerDefaults.flingBehavior(state = pager, snapAnimationSpec = spring(dampingRatio = 0.9f, stiffness = Spring.StiffnessMediumLow)),
        ) { page ->
            val child = children.getOrNull(page)
            // Inside a stack a vertical swipe flips widgets, so children don't scroll themselves (as on iOS).
            if (child != null) androidx.compose.runtime.CompositionLocalProvider(LocalInStack provides true) {
                // A screen reader only finds the widget on top.
                WidgetContent(child, Modifier.fillMaxSize().then(if (page == pager.currentPage) Modifier else Modifier.clearAndSetSemantics { }), size = if (size in child.kind.sizes) size else child.kind.sizes.first())
            }
        }
        if (children.size > 1) {
            // Page dots on a Clear glass capsule at the trailing edge.
            val scope = androidx.compose.runtime.rememberCoroutineScope()
            fun go(y: Float, h: Int) {
                val i = (y / h.coerceAtLeast(1) * children.size).toInt().coerceIn(0, children.size - 1)
                if (i != pager.currentPage) scope.launch { pager.animateScrollToPage(i) }
            }
            // The dot bar is a control too: tap a dot or drag along the bar to move through the stack.
            GlassSurface(
                Modifier.align(Alignment.CenterEnd).padding(end = 4.dp)
                    .tapFor("Widget ${pager.currentPage + 1} of ${children.size}, next") { scope.launch { pager.animateScrollToPage((pager.currentPage + 1) % children.size) } }
                    .pointerInput(children.size) { detectTapGestures { go(it.y, this.size.height) } }
                    .pointerInput(children.size) { detectVerticalDragGestures { change, _ -> change.consume(); go(change.position.y, this.size.height) } },
                shape = GlassShape.Capsule,
                variant = GlassVariant.Clear,
                role = null,
            ) {
                Column(Modifier.padding(horizontal = 2.dp, vertical = 4.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    val c = LocalGlassContentColor.current
                    children.indices.forEach { i ->
                        val color = if (i == pager.currentPage) c else c.copy(alpha = 0.35f)
                        // 10 dp tall rows: big enough to hit with a finger.
                        Box(Modifier.padding(horizontal = 3.dp).size(width = 5.dp, height = 10.dp).drawBehind { drawCircle(color, radius = 2.5.dp.toPx()) })
                    }
                }
            }
        }
    }
}

/**
 * Vertical swipes that start on the flip side (about 40% of the width) turn the stack page by page and
 * follow the finger; everything else reaches the widget. Taps are never taken.
 */
private fun Modifier.flipZone(left: Boolean, enabled: Boolean, pager: androidx.compose.foundation.pager.PagerState, scope: kotlinx.coroutines.CoroutineScope): Modifier =
    if (!enabled) this else pointerInput(left) {
        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = false, pass = androidx.compose.ui.input.pointer.PointerEventPass.Initial)
            val zone = size.width * 0.4f
            val inZone = if (left) down.position.x < zone else down.position.x > size.width - zone
            if (!inZone) return@awaitEachGesture
            val slop = viewConfiguration.touchSlop
            val startPage = pager.currentPage
            val tracker = androidx.compose.ui.input.pointer.util.VelocityTracker()
            var dy = 0f
            var dragging = false
            while (true) {
                val ev = awaitPointerEvent(androidx.compose.ui.input.pointer.PointerEventPass.Initial)
                val ch = ev.changes.firstOrNull { it.id == down.id } ?: break
                if (!ch.pressed) break
                tracker.addPosition(ch.uptimeMillis, ch.position)
                val delta = ch.position.y - ch.previousPosition.y
                dy += delta
                if (!dragging && kotlin.math.abs(dy) > slop && kotlin.math.abs(dy) > kotlin.math.abs(ch.position.x - down.position.x)) dragging = true
                if (dragging) {
                    ch.consume()
                    pager.dispatchRawDelta(-delta)
                }
            }
            if (dragging) {
                val v = tracker.calculateVelocity().y
                // A flick turns one page from where the drag started; a slow drag snaps to the nearest page.
                val target = when {
                    v < -600f -> startPage + 1
                    v > 600f -> startPage - 1
                    else -> pager.currentPage
                }.coerceIn(0, pager.pageCount - 1)
                scope.launch { pager.animateScrollToPage(target) }
            }
        }
    }
