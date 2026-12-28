package com.shivam.glasslauncher.overlay.island

import android.content.Context
import android.content.Intent
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.provider.Settings
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.WindowManager
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import com.shivam.glasslauncher.overlay.ComposeOverlayWindow
import com.shivam.glasslauncher.overlay.IslandSettings
import com.shivam.glasslauncher.overlay.OverlayTheme
import com.shivam.glasslauncher.overlay.notifications.MediaHub
import com.shivam.glasslauncher.overlay.notifications.NotificationHub
import kotlin.math.max
import kotlin.math.min

/** Where the camera is, in screen pixels (from DisplayCutout), or null without a cutout. */
data class CutoutInfo(val centerX: Float, val centerY: Float, val width: Float, val height: Float, val safeBottom: Float = centerY + height / 2f)

/**
 * Owns the island's overlay window: sizes it to the current shape (so touches elsewhere pass
 * through), positions it from the DisplayCutout plus the manual calibration, and turns taps,
 * long-presses and swipes into expand / open source app / dismiss-for-this-session.
 */
class IslandWindow(
    private val context: Context,
    private val windowType: Int,
    private val engine: IslandEngine,
) : IslandCallbacks {

    private val main = Handler(Looper.getMainLooper())
    private val density = context.resources.displayMetrics.density

    private var frame by mutableStateOf(
        IslandFrame(IslandPresentation.Hidden, IslandUi(), Rect.Zero, null, 0f),
    )
    private var origin by mutableStateOf(Offset.Zero)
    /** Screen x of the camera; the window is symmetric around it. */
    private var centerX by mutableStateOf(0)

    private val window = ComposeOverlayWindow(
        context,
        ComposeOverlayWindow.params(
            windowType, 1, 1,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
                WindowManager.LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            "GlassIsland",
        ).apply { gravity = Gravity.TOP or Gravity.START; softInputMode = WindowManager.LayoutParams.SOFT_INPUT_ADJUST_NOTHING },
        // Only an answer being written has the keys.
        onBack = { onStage(CardStage.Open) },
    ) {
        // The True Tone veil fills the whole window, including the transparent margin, so over a dark app
        // it reads as a square around the pill. The island draws its own black pill and needs no veil.
        OverlayTheme { IslandSurface(frame, centerX, origin.y, this) }
    }

    init {
        // Tapping anywhere outside an expanded island closes it, as on iOS.
        window.root.onOutsideTouch = { onTapOutside() }
    }

    private var ui = IslandUi()
    private var settings = IslandSettings(enabled = false)
    private var cutout: CutoutInfo? = null
    private var screenW = 0
    private var hiddenReason: String? = null
    private var calibrating = false
    private var expandedId: String? = null
    /** The split activity the user tapped: shown in the main slot until it collapses. */
    private var promotedId: String? = null
    private var collapsedIds: Set<String> = emptySet()
    private var expandedAt = 0L
    private var windowRect = Rect.Zero
    private val autoCollapse = Runnable {
        val p = slots().primary
        if (p != null && p.kind != IslandKind.IncomingCall && p.kind != IslandKind.Peek && SystemClock.elapsedRealtime() - expandedAt >= AUTO_COLLAPSE_MS - 50) {
            collapse()
        }
    }

    fun show() {
        window.show()
        // With the pill's own window, not at the first activity: made later, HyperOS once refused it and the pill took no touches.
        updateHitWindow(Rect(0f, 0f, 1f, 1f), 0f)
        updateHitWindow(null, 0f)
        render()
    }

    fun destroy() {
        main.removeCallbacks(autoCollapse)
        hit?.let { try { wm.removeViewImmediate(it) } catch (_: Exception) { } }
        hit = null
        window.destroy()
    }

    fun update(ui: IslandUi) {
        this.ui = ui
        val live = setOfNotNull(ui.slots.primary?.id, ui.slots.secondary?.id, ui.slots.third?.id)
        if (promotedId !in live) promotedId = null
        if (expandedId !in live) expandedId = null
        collapsedIds = collapsedIds.filterTo(HashSet()) { it in live }
        render()
    }

    /** The arbiter's slots, swapped while the user has the split activity open. */
    private fun slots(): IslandSlots {
        val s = ui.slots
        // Message previews would show their text to anyone holding the locked phone.
        if (locked && s.primary?.kind == IslandKind.Peek) return IslandSlots(s.secondary, null)
        return if (promotedId != null && s.secondary?.id == promotedId) IslandSlots(s.secondary, s.primary) else s
    }

    /** The open message or code below the pill. */
    private fun card(): IslandActivity? = slots().primary?.takeIf { it.kind.underPill && presentation() == IslandPresentation.Expanded }

    /** What the pill itself shows: with a card below it, everything but that card. */
    private fun pillSlots(): IslandSlots = slots().let { if (card() == null) it else IslandSlots(it.secondary, it.third) }

    /** How far the card [stageId] is open; it outlives a call that covers the card. */
    private var stage = CardStage.Short
    private var stageId: String? = null

    private fun stageOf(a: IslandActivity) = when {
        a.id == stageId -> stage
        // A missed call is about its two buttons.
        (a.content as? IslandContent.Peek)?.missed == true -> CardStage.Open
        else -> CardStage.Short
    }

    private var locked = false

    /** Locked: the pill and live activities (music, calls, timers) stay as on iOS; message previews hide. */
    fun setLocked(value: Boolean) { if (value != locked) { locked = value; render() } }

    fun setSettings(s: IslandSettings) { settings = s; render() }
    fun setScreen(widthPx: Int, cutout: CutoutInfo?) {
        // Rotation moves the camera: start a fresh window centred on it (the grow-only union would stay lopsided).
        if (widthPx != screenW || cutout != this.cutout) windowRect = Rect.Zero
        screenW = widthPx; this.cutout = cutout; render()
    }
    /** Non-null hides the island (lock screen, fullscreen video or games, an open panel). */
    fun setHidden(reason: String?) { hiddenReason = reason; render() }
    fun setCalibrating(on: Boolean) { calibrating = on; render() }
    /** Keeps the island (and its touch target) above a panel opened after it, as on iOS. */
    fun raise() {
        window.raise()
        hit?.let { v -> try { wm.removeViewImmediate(v); wm.addView(v, v.layoutParams) } catch (e: Exception) { android.util.Log.w("GlassOverlay", "island touch raise failed", e) } }
    }

    private fun presentation(): IslandPresentation {
        if (hiddenReason != null) return IslandPresentation.Hidden
        if (!settings.enabled) return IslandPresentation.Hidden
        val p = slots().primary
        if (p == null) return atRest()
        // A code has nothing to open on a locked phone, nor once it is copied.
        if (p.kind == IslandKind.Code && (locked || (p.content as? IslandContent.Code)?.copied == true)) return IslandPresentation.Compact
        if (p.id == expandedId) return IslandPresentation.Expanded
        if (p.kind.autoExpand && p.id !in collapsedIds) return IslandPresentation.Expanded
        return IslandPresentation.Compact
    }

    private fun atRest() = if ((settings.showIdlePill && cutout != null) || calibrating) IslandPresentation.Idle else IslandPresentation.Hidden

    private fun dp(v: Float) = v * density

    private fun render() {
        if (screenW <= 0) return
        val under = card()
        val slots = pillSlots()
        val pres = if (under == null) presentation() else if (slots.primary != null) IslandPresentation.Compact else atRest()
        val s = settings
        val c = cutout
        val h = max((c?.height ?: 0f) + dp(12f), dp(34f)) * s.scale.coerceIn(0.6f, 1.8f)
        val cx = (c?.centerX ?: (screenW / 2f)) + dp(s.offsetX)
        val cy = (c?.centerY ?: dp(18f)) + dp(s.offsetY)
        val idleW = h * 3.1f
        val primary = slots.primary
        val desiredCompactW = when (primary?.kind) {
            // Music keeps the idle pill's size: art and waves fit either side of the camera.
            null, IslandKind.Music -> idleW
            // Narrow enough to leave HyperOS's status bar icons (speed, VoLTE) uncovered.
            IslandKind.Navigation, IslandKind.Peek -> h * 5.0f
            // HyperOS plays its own charging pill (SystemUI's DynamicIslandWindow, ~6.2h wide) on every
            // plug-in whatever support_dynamic_island says; ours sits above it and must cover it whole.
            IslandKind.Charging -> h * 6.5f
            IslandKind.Ringer -> h * 4.2f
            IslandKind.Code -> h * 5.4f
            else -> h * 4.6f
        }
        val margin = dp(10f)
        val compactW = min(desiredCompactW, screenW - 2 * margin)
        val pill = when (pres) {
            IslandPresentation.Expanded -> {
                val w = min(screenW - 2 * margin, dp(427f))
                val textTop = IslandGeometry.textTop(c?.let { (it.centerY + it.height / 2f) / density }, (cy - h / 2f) / density)
                val eh = primary?.let { dp(IslandGeometry.openHeight(it.content, textTop, context.resources.configuration.fontScale, buttonRow(it))) } ?: h
                val left = (cx - w / 2f).coerceIn(margin, screenW - margin - w)
                Rect(left, cy - h / 2f, left + w, cy - h / 2f + eh)
            }
            IslandPresentation.Compact -> {
                val left = (cx - compactW / 2f).coerceIn(margin, screenW - margin - compactW)
                val grow = if (primary?.kind == IslandKind.Charging) dp(3f) else 0f
                Rect(left, cy - h / 2f - grow, left + compactW, cy + h / 2f + grow)
            }
            else -> Rect(cx - idleW / 2f, cy - h / 2f, cx + idleW / 2f, cy + h / 2f)
        }
        val bubble = if (pres == IslandPresentation.Compact && slots.secondary != null && pill.right + dp(6f) + h <= screenW - margin) {
            val l = pill.right + dp(6f)
            Rect(l, pill.top, l + h, pill.bottom)
        } else null

        val fontScale = context.resources.configuration.fontScale
        val card = under?.let {
            val w = min(screenW - 2 * margin, dp(427f))
            val left = (cx - w / 2f).coerceIn(margin, screenW - margin - w)
            // Below the camera too, when the user has moved the pill up or made it small.
            val top = max(cy + h / 2f, c?.let { hole -> hole.centerY + hole.height / 2f } ?: 0f) + dp(IslandGeometry.GAP)
            Rect(left, top, left + w, top + dp(IslandGeometry.cardHeight(it.content, fontScale, stageOf(it))))
        }

        val visible = pres != IslandPresentation.Hidden || card != null
        // The window is the only clip boundary: a pill whose spring overshoots past it is cut into a
        // straight edge. The margin must exceed the spring's overshoot (about 4% of the travel).
        val pad = dp(24f)
        val content = (if (bubble != null) Rect(pill.left, pill.top, bubble.right, pill.bottom) else pill).let { if (card != null) union(it, card) else it }
        // Always centred on the camera: the pill is drawn from the window's centre, so when the window
        // shrinks after a spring the pill doesn't jump for a frame (HyperOS showed a doubled pill).
        val cxi = cx.toInt()
        centerX = cxi
        val half = kotlin.math.ceil(max(cxi - content.left, content.right - cxi) + pad)
        val target = Rect(cxi - half, (content.top - pad).coerceAtLeast(0f), cxi + half, content.bottom + pad)

        // The window only ever grows: shrinking it after a spring showed one doubled frame on HyperOS
        // (the pill seemed to "go back" twice). Touches outside the pill go to a small hit window instead.
        if (windowRect == Rect.Zero) applyWindow(target, allowShrink = true)
        else if (!windowRect.containsRect(target)) applyWindow(union(windowRect, target), allowShrink = true)

        // Only an open island or card takes touches in the big window; the compact pill uses the hit window.
        val touchable = pres == IslandPresentation.Expanded || card != null
        // With a card open the big window has the pill as well: a touch on the hit window would count as one outside the card.
        // The empty pill only takes a hold.
        val hold = pres == IslandPresentation.Idle && !locked && !calibrating && s.isOn(IslandKind.Quick)
        updateHitWindow(if ((pres == IslandPresentation.Compact || hold) && card == null) (if (bubble != null) Rect(pill.left, pill.top, bubble.right, pill.bottom) else pill) else null, pill.right)
        val p = window.params
        val writing = under != null && stageOf(under) == CardStage.Write
        val off = (if (touchable) 0 else WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE) or (if (writing) 0 else WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE)
        val newFlags = p.flags and (WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE).inv() or off
        if (newFlags != p.flags) {
            p.flags = newFlags
            window.update()
        }
        window.setVisible(visible || frame.presentation != IslandPresentation.Hidden || frame.card != null)
        val camera = c?.let { Rect(it.centerX - it.width / 2f, it.centerY - it.height / 2f, it.centerX + it.width / 2f, it.centerY + it.height / 2f) }
        frame = IslandFrame(pres, ui.copy(slots = slots), pill, bubble, h, camera, card?.let { it to under }, under?.let(::stageOf) ?: CardStage.Short)
        if (!visible) main.postDelayed({ if (presentation() == IslandPresentation.Hidden) window.setVisible(false) }, 400)

        main.removeCallbacks(autoCollapse)
        if (touchable) main.postDelayed(autoCollapse, AUTO_COLLAPSE_MS)
    }

    private fun Rect.containsRect(o: Rect) = o.left >= left && o.top >= top && o.right <= right && o.bottom <= bottom
    private fun union(a: Rect, b: Rect) = Rect(min(a.left, b.left), min(a.top, b.top), max(a.right, b.right), max(a.bottom, b.bottom))

    private val wm = context.getSystemService(android.view.WindowManager::class.java)
    private var hit: android.view.View? = null
    private var hitSplitX = 0f

    /** Invisible touch target over the compact pill (and its bubble); null removes it. */
    @android.annotation.SuppressLint("ClickableViewAccessibility")
    private fun updateHitWindow(r: Rect?, pillRight: Float) {
        if (r == null) {
            hit?.visibility = android.view.View.GONE
            return
        }
        hitSplitX = pillRight
        val v = hit ?: android.view.View(context).also { view ->
            val far = 56f * density
            var downX = 0f
            var downY = 0f
            var pulled = false
            val detector = android.view.GestureDetector(context, object : android.view.GestureDetector.SimpleOnGestureListener() {
                override fun onDown(e: android.view.MotionEvent) = true
                override fun onSingleTapUp(e: android.view.MotionEvent): Boolean { onTap(secondary = e.rawX > hitSplitX); return true }
                override fun onLongPress(e: android.view.MotionEvent) { onLongPress(secondary = e.rawX > hitSplitX) }
            })
            view.setOnTouchListener { _, e ->
                if (e.actionMasked == android.view.MotionEvent.ACTION_DOWN) { downX = e.rawX; downY = e.rawY; pulled = false }
                // Under the pill is the status bar, and a pull there opens the notifications, as beside it.
                if (!pulled && e.actionMasked == android.view.MotionEvent.ACTION_MOVE && e.rawY - downY > 22f * density && e.rawY - downY > kotlin.math.abs(e.rawX - downX)) {
                    pulled = true
                    val cancel = android.view.MotionEvent.obtain(e).apply { action = android.view.MotionEvent.ACTION_CANCEL }
                    detector.onTouchEvent(cancel)
                    cancel.recycle()
                    com.shivam.glasslauncher.overlay.OverlayRuntime.openPanel(com.shivam.glasslauncher.overlay.PanelKind.NotificationCenter)
                }
                if (pulled) return@setOnTouchListener true
                if (e.actionMasked == android.view.MotionEvent.ACTION_UP &&
                    (kotlin.math.abs(e.rawX - downX) > far || kotlin.math.abs(downY - e.rawY) > far * 0.6f)) {
                    val dx = e.rawX - downX
                    onSwipe(if (downY - e.rawY > kotlin.math.abs(dx)) 0 else if (dx > 0) 1 else -1)
                    return@setOnTouchListener true
                }
                detector.onTouchEvent(e)
            }
            val lp = WindowManager.LayoutParams(1, 1, windowType,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                    WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
                android.graphics.PixelFormat.TRANSPARENT,
            ).apply {
                gravity = Gravity.TOP or Gravity.START
                fitInsetsTypes = 0
                layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
                title = "GlassIslandHit"
            }
            try { wm.addView(view, lp) } catch (e: Exception) { android.util.Log.w("GlassOverlay", "island touch window failed", e); return }
            hit = view
        }
        v.visibility = android.view.View.VISIBLE
        val lp = v.layoutParams as WindowManager.LayoutParams
        val x = r.left.toInt(); val y = r.top.toInt(); val w = r.width.toInt().coerceAtLeast(1); val h = r.height.toInt().coerceAtLeast(1)
        if (lp.x != x || lp.y != y || lp.width != w || lp.height != h) {
            lp.x = x; lp.y = y; lp.width = w; lp.height = h
            try { wm.updateViewLayout(v, lp) } catch (e: Exception) { android.util.Log.w("GlassOverlay", "island touch layout failed", e) }
        }
    }

    private fun applyWindow(r: Rect, allowShrink: Boolean) {
        if (!allowShrink && windowRect.containsRect(r)) return
        windowRect = r
        val p = window.params
        p.x = r.left.toInt()
        p.y = r.top.toInt()
        p.width = r.width.toInt().coerceAtLeast(1)
        p.height = r.height.toInt().coerceAtLeast(1)
        origin = Offset(p.x.toFloat(), p.y.toFloat())
        window.update()
    }

    /** Buttons whose words Glass doesn't know (another language) stay words, in a row of their own. */
    private fun buttonRow(a: IslandActivity): Boolean {
        val actions = NotificationHub.entries.value.firstOrNull { it.key == a.notificationKey }?.actions.orEmpty()
        return actions.isNotEmpty() && roundButtons(actions).isEmpty()
    }

    private fun collapse() {
        val p = slots().primary ?: return
        if (p.kind == IslandKind.Quick) return engine.dismiss(p.id)
        if (p.id == stageId) { stageId = null; engine.hold(null) }
        expandedId = null
        promotedId = null
        collapsedIds = collapsedIds + p.id
        render()
    }

    private fun haptic() {
        window.root.performHapticFeedback(HapticFeedbackConstants.CONTEXT_CLICK)
    }

    // --- gestures ---

    override fun onCardTap() {
        val a = card() ?: return
        // Beside a button or the field, a tap is a miss, not a wish to leave.
        if (a.kind == IslandKind.Quick || stageOf(a) !in setOf(CardStage.Short, CardStage.Open)) return
        haptic()
        if (a.kind == IslandKind.Peek) openPeek(a) else openSource(a)
    }

    override fun onPull() { if (card()?.let(::stageOf) == CardStage.Short) onStage(CardStage.Open) }

    override fun onStage(stage: CardStage) {
        val a = card()?.takeIf { it.kind == IslandKind.Peek } ?: return
        haptic()
        stageId = a.id
        this.stage = stage
        engine.hold(a.id)
        render()
    }

    private fun entry(a: IslandActivity) = NotificationHub.entries.value.firstOrNull { it.key == a.notificationKey }

    override fun onButton(button: CardButton) {
        val a = card() ?: return
        when (button.act) {
            CardAct.Reply -> return onStage(CardStage.Write)
            CardAct.Open -> return onCardTap()
            CardAct.Run -> a.notificationKey?.let { NotificationHub.runAction(context, it, button.index) }
            CardAct.Clear -> a.notificationKey?.let(NotificationHub::dismiss)
            CardAct.CallBack, CardAct.Message -> reach(a, call = button.act == CardAct.CallBack)
        }
        haptic()
        engine.dismiss(a.id)
    }

    /** Calls or writes to who called. With several numbers under the name the dialler asks before it calls. */
    private fun reach(a: IslandActivity, call: Boolean) {
        val who = (a.content as? IslandContent.Peek)?.title ?: return
        kotlin.concurrent.thread {
            val numbers = com.shivam.glasslauncher.overlay.Contacts.numbers(who, com.shivam.glasslauncher.overlay.Contacts.all(context))
            main.post {
                val number = numbers.firstOrNull()?.let(android.net.Uri::encode)
                val allowed = context.checkSelfPermission(android.Manifest.permission.CALL_PHONE) == android.content.pm.PackageManager.PERMISSION_GRANTED
                val intent = when {
                    number == null -> null
                    !call -> Intent(Intent.ACTION_SENDTO, android.net.Uri.parse("smsto:$number"))
                    else -> Intent(if (allowed && numbers.size == 1) Intent.ACTION_CALL else Intent.ACTION_DIAL, android.net.Uri.parse("tel:$number"))
                }
                if (intent == null || !start(intent)) a.notificationKey?.let { NotificationHub.open(context, it) }
            }
        }
    }

    override fun onReply(text: String): Boolean {
        val a = card() ?: return false
        val field = entry(a)?.actions?.firstOrNull { it.hasRemoteInput } ?: return false
        if (!NotificationHub.reply(context, a.notificationKey.orEmpty(), field.index, text)) return false
        val count = (a.content as? IslandContent.Peek)?.count
        onStage(CardStage.Sent)
        main.postDelayed({
            // An answer to the answer may be here already.
            val now = card()?.takeIf { it.id == a.id }?.content as? IslandContent.Peek
            if (now != null && now.count != count) { stageId = null; engine.hold(null); render() } else engine.dismiss(a.id)
        }, SENT_MS)
        return true
    }

    override fun onRemind(ms: Long) {
        val a = card() ?: return
        haptic()
        if (a.notificationKey?.let { NotificationHub.remindLater(it, ms) } != true) android.widget.Toast.makeText(context, "This one can't come back later", android.widget.Toast.LENGTH_SHORT).show()
        engine.dismiss(a.id)
    }

    private fun openPeek(a: IslandActivity) {
        a.notificationKey?.let { NotificationHub.open(context, it) }
        engine.dismiss(a.id)
    }

    override fun onTap(secondary: Boolean) {
        val s = pillSlots()
        val a = (if (secondary) s.secondary else s.primary) ?: return
        haptic()
        if (a.kind == IslandKind.Peek) return openPeek(a)
        // The drop trades places with the pill, unless a short alert has the pill.
        if (secondary && s.primary?.kind?.transient == false) {
            promotedId = null
            engine.bringForward(a.id)
            return
        }
        if (a.kind.tapOpens(expanded = !secondary && pillOpen())) openSource(a) else expand(a, secondary)
    }

    private fun pillOpen() = card() == null && presentation() == IslandPresentation.Expanded

    override fun onLongPress(secondary: Boolean) {
        val s = pillSlots()
        if (s.primary == null && card() == null && !locked) { haptic(); return engine.showQuick() }
        val a = (if (secondary) s.secondary else s.primary) ?: return
        if (!secondary && pillOpen()) return
        haptic()
        expand(a, secondary)
    }

    private fun expand(a: IslandActivity, secondary: Boolean) {
        // A card below the pill makes room for the one that opens.
        val under = card()
        if (under?.kind == IslandKind.Peek) engine.dismiss(under.id)
        if (under != null) engine.bringForward(a.id)
        // The split bubble's activity moves into the main pill.
        else if (secondary) promotedId = a.id
        expandedId = a.id
        collapsedIds = collapsedIds - a.id
        expandedAt = SystemClock.elapsedRealtime()
        render()
    }

    override fun onTapOutside() {
        // The keyboard is outside too: while it is up, only Back or a swipe leaves the answer.
        val typing = card()?.let(::stageOf) == CardStage.Write && window.root.rootWindowInsets?.isVisible(android.view.WindowInsets.Type.ime()) == true
        if (presentation() == IslandPresentation.Expanded && !typing) collapse()
    }

    override fun onSwipe(sideways: Int) {
        val s = slots()
        val a = s.primary ?: return
        // iOS 27: swiping an expanded activity collapses it; on the compact pill it dismisses.
        if (presentation() == IslandPresentation.Expanded) {
            haptic()
            if (card()?.let(::stageOf) == CardStage.Write) onStage(CardStage.Open) else collapse()
            return
        }
        // As on iOS: sideways goes round the live activities, up puts one away. With one, sideways does nothing.
        val other = if (sideways == 0) null else if (sideways < 0) ui.slots.next else ui.slots.previous
        if (other == null && !IslandArbiter.putsAway(a, sideways)) return
        haptic()
        if (other != null) engine.bringForward(other) else engine.dismiss(a.id)
    }

    private fun openSource(a: IslandActivity) {
        val ok = when {
            a.kind == IslandKind.Music -> MediaHub.openPlayer(context)
            a.notificationKey != null -> NotificationHub.open(context, a.notificationKey)
            a.kind == IslandKind.Charging -> start(Intent(Intent.ACTION_POWER_USAGE_SUMMARY))
            a.kind == IslandKind.Earbuds -> start(Intent(Settings.ACTION_BLUETOOTH_SETTINGS))
            a.kind == IslandKind.Ringer -> start(Intent(Settings.ACTION_SOUND_SETTINGS))
            else -> false
        }
        if (!ok) a.sourcePackage?.let { NotificationHub.launchApp(context, it) }
        collapse()
    }

    private fun start(intent: Intent): Boolean = try {
        context.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        true
    } catch (e: Exception) { false }

    companion object {
        private const val AUTO_COLLAPSE_MS = 6000L
        private const val SENT_MS = 2000L
    }
}
