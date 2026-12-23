package com.shivam.glasslauncher.overlay

import android.accessibilityservice.AccessibilityService
import android.annotation.SuppressLint
import android.content.ComponentCallbacks
import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.res.Configuration
import android.graphics.PixelFormat
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import android.view.WindowInsets
import android.view.WindowManager
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.AndroidUiDispatcher
import com.shivam.glasslauncher.overlay.controlcenter.ControlCenterPanel
import com.shivam.glasslauncher.overlay.controlcenter.SystemControls
import com.shivam.glasslauncher.overlay.island.CutoutInfo
import com.shivam.glasslauncher.overlay.island.IslandEngine
import com.shivam.glasslauncher.overlay.island.IslandKind
import com.shivam.glasslauncher.overlay.island.IslandWindow
import com.shivam.glasslauncher.overlay.notifications.centreDim
import com.shivam.glasslauncher.overlay.notifications.LockClockStretch
import com.shivam.glasslauncher.overlay.notifications.LockListBottom
import com.shivam.glasslauncher.overlay.notifications.LockListTop
import com.shivam.glasslauncher.overlay.notifications.LockReveal
import com.shivam.glasslauncher.overlay.notifications.LockSink
import com.shivam.glasslauncher.overlay.notifications.LockSleepMs
import com.shivam.glasslauncher.overlay.notifications.LockScreenClock
import com.shivam.glasslauncher.overlay.notifications.LockScreenNotifications
import com.shivam.glasslauncher.overlay.notifications.LockWidgetsBottom
import com.shivam.glasslauncher.ui.glass.OverlayWallpaperBackdrop
import com.shivam.glasslauncher.ui.glass.Contrast
import com.shivam.glasslauncher.overlay.notifications.NotificationCenterPanel
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlin.math.abs

enum class PanelKind { ControlCenter, NotificationCenter }

/**
 * Phase 3 overlays for one window host:
 *  - with [accessibility] (Glass Gestures): TYPE_ACCESSIBILITY_OVERLAY island, the top-corner swipe
 *    zones and the Control Center / Notification Center panels;
 *  - without it (display-over-apps fallback, hosted by the notification listener): the island only,
 *    as TYPE_APPLICATION_OVERLAY, which sits below the status bar.
 * The island hides in landscape, while the status bar is hidden (fullscreen
 * video) and while a game is in front.
 */
class OverlayController(
    private val service: Context,
    private val windowType: Int,
    private val accessibility: AccessibilityService?,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val wm = service.getSystemService(WindowManager::class.java)
    private val density = service.resources.displayMetrics.density
    private val engine = IslandEngine.get(service)
    private val settingsFlow = OverlayPrefs.state(service)
    private var island: IslandWindow? = null
    private var probe: View? = null
    private var leftCorner: View? = null
    private var rightCorner: View? = null

    private var screenInteractive = service.getSystemService(android.os.PowerManager::class.java)?.isInteractive == true
    private var locked = service.getSystemService(android.app.KeyguardManager::class.java)?.isKeyguardLocked == true
    private var statusBarHidden = false
    private var landscape = false
    private var gameInFront = false
    private var excludedInFront = false
    /** Glass home hides the status bar by choice (immersive), not for video: keep island and corners. */
    private var homeInFront = false
    private val fullscreen get() = statusBarHidden && !homeInFront
    private val gameCache = HashMap<String, Boolean>()

    private val configCallbacks = object : ComponentCallbacks {
        override fun onConfigurationChanged(newConfig: Configuration) {
            measureScreen()
            rebuildCorners()
        }
        @Deprecated("Deprecated in Java")
        override fun onLowMemory() = Unit
    }

    fun attach() {
        engine.acquire()
        island = IslandWindow(service, windowType, engine).also { it.show() }
        addProbe()
        measureScreen()
        service.registerComponentCallbacks(configCallbacks)
        scope.launch { engine.ui.collect { island?.update(it) } }
        scope.launch { settingsFlow.map { it.island }.distinctUntilChanged().collect { island?.setSettings(it); updateHidden() } }
        scope.launch { engine.signals.locked.collect { locked = it; updateHidden(); updateLockScreen(); rebuildCorners(); armStandBy() } }
        scope.launch { engine.signals.interactive.collect { screenInteractive = it; updateHidden(); updateLockScreen(); rebuildCorners(); armStandBy(); if (!it) warmPanel() } }
        if (accessibility != null) {
            standBy = StandByWindow(service, windowType)
            scope.launch { StandByWindow.showing.collect { updateHidden(); showLock() } }
            scope.launch {
                kotlinx.coroutines.flow.combine(
                    com.shivam.glasslauncher.widgets.BatteryRepository.phone(service).map { it.plugged }.distinctUntilChanged(),
                    settingsFlow.map { it.loaded && it.standBy }.distinctUntilChanged(),
                ) { plugged, on -> plugged && on }.collect { standByReady = it; armStandBy() }
            }
        }
        if (accessibility != null) {
            scope.launch {
                com.shivam.glasslauncher.overlay.notifications.NotificationHub.entries
                    .map { es ->
                        val kinds = es.mapNotNull { com.shivam.glasslauncher.overlay.island.IslandClassifier.classify(it)?.kind }
                        (IslandKind.IncomingCall in kinds) to (IslandKind.IncomingCall in kinds || IslandKind.OngoingCall in kinds)
                    }
                    .distinctUntilChanged()
                    .collect { (ringing, active) ->
                        // A pulled-down panel is an overlay above every app, so it would cover the
                        // dialer's answer/decline buttons: close it when a call starts ringing.
                        if (ringing) closePanel(immediate = true)
                        callActive = active
                        updateLockScreen()
                        armStandBy()
                    }
            }
            scope.launch {
                settingsFlow.map { listOf(it.loaded, it.controlCenter, it.notificationCenter, it.lockScreenCards, it.cornerWidth, it.cornerHeight) }
                    .distinctUntilChanged()
                    .collect { rebuildCorners(); updateLockScreen() }
            }
        }
        if (accessibility != null) {
            service.contentResolver.registerContentObserver(NativeIslandFlag.uri(), false, nativeIslandObserver)
            scope.launch {
                settingsFlow.map { it.loaded to (it.island.enabled && it.island.compatibility == IslandCompatibility.GLASS) }
                    .distinctUntilChanged()
                    .collect { (loaded, glassOnly) ->
                        suppressNative = loaded && glassOnly
                        if (!loaded) return@collect
                        if (glassOnly) NativeIslandFlag.suppress(service) else NativeIslandFlag.restore(service)
                    }
            }
        }
        OverlayRuntime.calibrating.let { flow -> scope.launch { flow.collect { island?.setCalibrating(it) } } }
        if (accessibility != null) {
            // Preserve the dialer's incoming-call experience while Glass home is in front.
            scope.launch {
                com.shivam.glasslauncher.overlay.notifications.NotificationHub.posted.collect { e ->
                    if (homeInFront && com.shivam.glasslauncher.overlay.island.IslandClassifier.classify(e)?.kind == IslandKind.IncomingCall) {
                        com.shivam.glasslauncher.overlay.notifications.NotificationHub.openFullScreen(service, e.key)
                    }
                }
            }
        }
    }

    private var standBy: StandByWindow? = null
    private var standByReady = false

    private fun armStandBy() {
        standBy?.arm(standByReady && locked && screenInteractive && !callActive)
        if (!screenInteractive || callActive) standBy?.close()
    }

    /** From Settings: shown at once, until it is tapped. */
    fun previewStandBy(): Boolean = standBy?.preview() != null

    private var suppressNative = false

    /** HyperOS switches its island back on at boot: switch it off again while GLASS mode wants one island. */
    private val nativeIslandObserver = object : android.database.ContentObserver(android.os.Handler(android.os.Looper.getMainLooper())) {
        override fun onChange(selfChange: Boolean) { if (suppressNative) NativeIslandFlag.suppress(service) }
    }

    fun detach() {
        try { service.contentResolver.unregisterContentObserver(nativeIslandObserver) } catch (_: Exception) { }
        closeLock()
        standBy?.arm(false)
        standBy?.close()
        closePanel(immediate = true)
        panelWindow?.destroy()
        panelWindow = null
        try { service.unregisterComponentCallbacks(configCallbacks) } catch (_: Exception) { }
        removeCorners()
        probe?.let { try { wm.removeViewImmediate(it) } catch (_: Exception) { } }
        probe = null
        island?.destroy()
        island = null
        engine.release()
        scope.cancel()
    }

    private fun dp(v: Float) = (v * density).toInt()

    // --- screen, cutout and visibility ---

    private fun measureScreen() {
        val metrics = wm.currentWindowMetrics
        val bounds = metrics.bounds
        landscape = bounds.width() > bounds.height()
        val cutout = metrics.windowInsets.displayCutout
        // The punch hole is the cutout rect touching the top edge, nearest the centre.
        val rect = cutout?.boundingRects
            ?.filter { it.top <= bounds.top + dp(4f) && it.height() > 0 }
            ?.minByOrNull { abs(it.centerX() - bounds.width() / 2) }
        // HyperOS declares the punch hole as a strip down to the status bar's bottom (80 x 156 px on
        // the Turbo 5); the hole is round, so its width is the real size.
        val info = rect?.let { CutoutInfo(it.exactCenterX(), it.exactCenterY(), it.width().toFloat(), minOf(it.width(), it.height()).toFloat(), it.bottom.toFloat()) }
        island?.setScreen(bounds.width(), info)
        updateHidden()
    }

    /** Status bar visibility from a 1-px, untouchable overlay's insets: hidden = fullscreen video. */
    @SuppressLint("ClickableViewAccessibility")
    private fun addProbe() {
        val v = View(service)
        v.setOnApplyWindowInsetsListener { _, insets ->
            // Accessibility overlays get stale insets on HyperOS; that host uses [onStatusBar].
            if (accessibility == null) setStatusBarHidden(!insets.isVisible(WindowInsets.Type.statusBars()))
            insets
        }
        val p = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT, 1, windowType,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSPARENT,
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            // Must overlap the status bar: insets only report a bar's visibility to windows it covers.
            fitInsetsTypes = 0
            layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
            title = "GlassInsetsProbe"
        }
        try {
            wm.addView(v, p)
            probe = v
        } catch (_: Exception) { }
    }

    /** Last corner touched and when, to tell a corner pull from a plain status bar pull. */
    private var cornerDown: Pair<PanelKind, Long>? = null

    /**
     * From the accessibility service when the system shade appears. In apps SystemUI steals
     * top-edge drags from our corner zones, so if a corner was just touched we swap its shade for our panel.
     */
    fun onSystemShade() {
        val (kind, at) = cornerDown ?: return
        cornerDown = null
        if (android.os.SystemClock.uptimeMillis() - at > 800) return
        // Our panel may already be up (the corner fired too): the shade under it would be left behind on close.
        accessibility?.performGlobalAction(AccessibilityService.GLOBAL_ACTION_DISMISS_NOTIFICATION_SHADE)
        if (panelKind == null) openPanel(kind)
    }

    /** From the accessibility service on window changes: HyperOS doesn't always send USER_PRESENT on a swipe unlock. */
    fun refreshLocked() = engine.signals.updateLocked()

    /** From the accessibility service: whether the status bar window is on screen. */
    fun onStatusBar(visible: Boolean) = setStatusBarHidden(!visible)

    private fun setStatusBarHidden(hidden: Boolean) {
        if (hidden == statusBarHidden) return
        statusBarHidden = hidden
        updateHidden()
        rebuildCorners()
    }

    private fun updateHidden() {
        val reason = when {
            !settingsFlow.value.loaded -> "loading"
            !screenInteractive -> "screen-off"
            StandByWindow.showing.value -> "standby"
            // The app behind the keyguard doesn't count, and HyperOS reports no status bar window while locked.
            excludedInFront && !locked -> "excluded"
            landscape -> "landscape"
            fullscreen && !locked -> "fullscreen"
            gameInFront && !locked -> "game"
            else -> null
        }
        island?.setLocked(locked)
        island?.setHidden(reason)
    }

    // --- lock screen notifications (accessibility host only) ---

    private var lockWindow: ComposeOverlayWindow? = null
    /** Glass's clock over HyperOS's (see LockScreenClock); null while the lock screen has another wallpaper. */
    private var lockClock: ComposeOverlayWindow? = null
    /** Scrolls the cards and, with them, shortens the clock in the other window. */
    private var lockReveal = LockReveal(1f, 0, enabled = false)
    private var lockFace = true
    private var lockTouchedUntil = 0L
    private var lockSleep: Job? = null
    private var lockFront = LockFront()
    private val lockTouch = kotlinx.coroutines.channels.Channel<Unit>(kotlinx.coroutines.channels.Channel.CONFLATED)

    private val lockHost = object : PanelHost {
        override val context: Context get() = service
        override fun close() = Unit
        override fun launch(intent: Intent?): Boolean = host.launch(intent)
        override fun openSystemQuickSettings() = Unit
        override fun switchPanel() = Unit
    }

    /**
     * Privacy-safe glass cards supplement the lock screen only when its native list is off.
     */
    private var wasLocked = false
    /** The lock cards have nothing to show (see LockScreenNotifications). */
    private var lockEmpty = false
    /** A call is ringing or live (same classification as the island's call activities). */
    private var callActive = false

    private fun updateLockScreen() {
        // A panel left open when the phone locks would sit behind the lock cards (two backgrounds).
        if (locked && !wasLocked) closePanel(immediate = true)
        // Unlocking is seeing: what was new moves under "Notification Centre", as on iOS.
        if (!locked && wasLocked) com.shivam.glasslauncher.overlay.notifications.NotificationHub.seenAt = System.currentTimeMillis()
        wasLocked = locked
        val prefs = settingsFlow.value
        // Never disable SystemUI's notifications. Only supplement a lock screen whose native list
        // is already off; otherwise leave its layout and privacy policy in control.
        val nativeList = try {
            android.provider.Settings.Secure.getInt(service.contentResolver, "lock_screen_show_notifications", 1) != 0
        } catch (_: Exception) { true }
        val show = com.shivam.glasslauncher.overlay.notifications.shouldShowLockCards(
            optedIn = prefs.lockScreenCards, nativeNotificationsShown = nativeList, locked = locked,
            ready = prefs.loaded && prefs.notificationCenter && accessibility != null,
            callActive = callActive,
        )
        if (show == (lockWindow != null)) {
            lockSleep?.cancel()
            // The screen itself takes this long to light up.
            if (screenInteractive) showLock(ms = 160, clockNow = true)
            // It also takes a moment to go dark; HyperOS's clock would show in it if Glass's left at once.
            else lockSleep = scope.launch {
                kotlinx.coroutines.delay(LockSleepMs + 50)
                if (show) lockReveal.rest()
                showLock()
            }
            return
        }
        if (!show) {
            closeLock()
            return
        }
        val bounds = wm.currentWindowMetrics.bounds
        val wallpaper = com.shivam.glasslauncher.GlassApp.from(service).wallpaper.snapshot
        // HyperOS's clock can only be covered with the picture that is really behind it.
        val sameWallpaper = try {
            android.app.WallpaperManager.getInstance(service).getWallpaperId(android.app.WallpaperManager.FLAG_LOCK) < 0
        } catch (_: Exception) { false }
        val clock = sameWallpaper && wallpaper.value.image != null && bounds.height() > bounds.width()
        // Without Glass's clock the cards go below HyperOS's, which grows to ~45% of the screen once its own list is off.
        val top = if (clock) dp(LockListTop.value) else (bounds.height() * 0.495f).toInt()
        val bottom = bounds.height() * (if (clock && prefs.lockWidgets) LockListBottom else 0.825f) - top
        lockReveal = LockReveal(bottom + dp(LockSink.value), if (clock) dp(LockClockStretch.value) else 0, enabled = clock)
        lockEmpty = false
        lockFace = true
        lockFront = LockFront()
        val base = WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
            WindowManager.LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH
        val touched = {
            lockTouchedUntil = android.os.SystemClock.uptimeMillis() + 1_500
            lockTouch.trySend(Unit)
            Unit
        }
        if (clock) lockClock = ComposeOverlayWindow(
            service,
            ComposeOverlayWindow.params(
                windowType, WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.MATCH_PARENT,
                base or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE, "GlassLockClock",
            ),
        ) {
            OverlayTheme {
                val snap by wallpaper.collectAsState()
                val awake by engine.signals.interactive.collectAsState()
                snap.image?.let { LockScreenClock(lockReveal, it, awake, shade = remember(snap) { Contrast.legibilityScrim(snap.brightest(LockListBottom, LockWidgetsBottom)) }) }
            }
        }.also { it.root.onOutsideTouch = touched; it.fade(false, now = true); it.show() }
        val params = ComposeOverlayWindow.params(
            windowType, WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.WRAP_CONTENT, base, "GlassLockNotifications",
        ).apply {
            gravity = Gravity.TOP
            y = top
        }
        val maxHeight = with(androidx.compose.ui.unit.Density(density)) { bottom.toDp() }
        val w = ComposeOverlayWindow(service, params) {
            OverlayTheme {
                val snap by wallpaper.collectAsState()
                val awake by engine.signals.interactive.collectAsState()
                val reveal = lockReveal
                val dim = { if (clock) centreDim(reveal.shown, if (reveal.list.firstVisibleItemIndex > 0) 1f else (reveal.list.firstVisibleItemScrollOffset / reveal.stretch.toFloat()).coerceAtMost(1f)) else 0f }
                OverlayWallpaperBackdrop(snap, dimAlpha = dim, evenDim = if (clock) centreDim(1f, 0f) else null) {
                    LockScreenNotifications(
                        lockHost, maxHeight, reveal, clock, awake,
                        onSleep = { accessibility?.performGlobalAction(android.accessibilityservice.AccessibilityService.GLOBAL_ACTION_LOCK_SCREEN) },
                    ) { empty ->
                        lockEmpty = empty
                        showLock()
                    }
                }
            }
        }
        w.root.onOutsideTouch = touched
        w.fade(false, now = true)
        if (!w.show()) { closeLock(); return }
        lockWindow = w
        // The Dynamic Island stays in front, as on iOS.
        island?.raise()
        showLock()
        // Unlock events are unreliable on HyperOS and a leftover window would eat home swipes: poll the keyguard
        // while the cards are up, closely after a touch beside them (it may be pulling down the control centre).
        lockJob = scope.launch {
            while (true) {
                engine.signals.interactive.first { it }
                if (!lockFace || android.os.SystemClock.uptimeMillis() < lockTouchedUntil) kotlinx.coroutines.delay(40)
                else kotlinx.coroutines.withTimeoutOrNull(150) { lockTouch.receive() }
                engine.signals.updateLocked()
                val seen = kotlinx.coroutines.withContext(Dispatchers.Default) { lockScreenSeen() }
                val now = android.os.SystemClock.uptimeMillis()
                val face = lockFront.next(seen.first, seen.second, now)
                if (face != lockFace) { lockFace = face; showLock(clockNow = face) }
            }
        }
    }

    private fun showLock(ms: Long = 60, clockNow: Boolean = false) {
        val face = lockFace && !StandByWindow.showing.value
        val on = screenInteractive && face
        // Off, the screen is black unless it has an always-on display; Glass's clock stays, as black, so that
        // HyperOS's isn't the first thing the screen shows when it lights up.
        val dark = !screenInteractive && face && android.provider.Settings.Secure.getInt(service.contentResolver, "doze_always_on", 0) == 0
        // HyperOS fades its own clock out under an opening panel: Glass keeps covering it for as long.
        lockClock?.fade(on || dark, now = !screenInteractive || clockNow, if (on) ms else 220)
        lockWindow?.fade(on && !lockEmpty, now = !screenInteractive, ms)
        updateClockTouch(on && lockEmpty)
    }

    /** Back was swiped: what covers the lock screen is closing. Glass's clock returns with it, before HyperOS's shows. */
    fun onBack() {
        if (lockWindow == null || lockFace) return
        lockFront.returning(android.os.SystemClock.uptimeMillis())
        lockFace = true
        // At once: HyperOS's clock would shine through a fade.
        showLock(clockNow = true)
    }

    private fun closeLock() {
        lockJob?.cancel()
        lockSleep?.cancel()
        lockWindow?.destroy()
        lockWindow = null
        lockClock?.destroy()
        lockClock = null
        updateClockTouch(false)
    }

    private var clockTouch: View? = null

    /**
     * Without cards nothing of Glass takes touches on the lock screen. A compact clock then needs a small window of its
     * own to be tapped; a swipe up that begins there unlocks, like anywhere else.
     */
    @SuppressLint("ClickableViewAccessibility")
    private fun updateClockTouch(on: Boolean) {
        clockTouch?.let { try { wm.removeViewImmediate(it) } catch (_: Exception) { } }
        clockTouch = null
        if (!on || lockClock == null || !settingsFlow.value.compactClock) return
        val r = com.shivam.glasslauncher.overlay.notifications.clockTouch(wm.currentWindowMetrics.bounds.width().toFloat(), density, lockReveal.large)
        val v = View(service)
        var down = 0f
        val taps = android.view.GestureDetector(service, object : android.view.GestureDetector.SimpleOnGestureListener() {
            override fun onDown(e: android.view.MotionEvent): Boolean { down = e.rawY; return true }
            override fun onSingleTapConfirmed(e: android.view.MotionEvent): Boolean {
                lockReveal.large = !lockReveal.large
                updateClockTouch(true)
                return true
            }
            override fun onDoubleTap(e: android.view.MotionEvent) = accessibility?.performGlobalAction(AccessibilityService.GLOBAL_ACTION_LOCK_SCREEN) == true
        })
        v.setOnTouchListener { _, e ->
            if (e.actionMasked == android.view.MotionEvent.ACTION_UP && down - e.rawY > dp(56f)) com.shivam.glasslauncher.overlay.notifications.UnlockAndOpenActivity.start(service, null)
            taps.onTouchEvent(e)
        }
        val p = WindowManager.LayoutParams(
            r.width.toInt(), r.height.toInt(), windowType,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSPARENT,
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = r.left.toInt()
            y = r.top.toInt()
            fitInsetsTypes = 0
            title = "GlassLockClockTouch"
        }
        try { wm.addView(v, p); clockTouch = v } catch (_: Exception) { }
    }

    /**
     * What SystemUI shows of its lock screen: its status bar and the row of buttons at the bottom (see [LockFront]).
     * They need no text, only view ids. Both are gone behind the PIN pad, the control centre and the shade.
     */
    private fun lockScreenSeen(): Pair<Boolean, Boolean> {
        val service = accessibility ?: return true to true
        return try {
            val roots = service.windows.filter { it.type != android.view.accessibility.AccessibilityWindowInfo.TYPE_ACCESSIBILITY_OVERLAY }.mapNotNull { it.root }
            fun shown(id: String) = roots.any { r -> r.findAccessibilityNodeInfosByViewId("com.android.systemui:id/$id")?.any { it.isVisibleToUser } == true }
            (shown("keyguard_header") && !shown("keyguard_bouncer_container")) to shown("keyguard_bottom_area")
        } catch (_: Exception) { true to true }
    }

    private var lockJob: Job? = null

    /** From the accessibility service whenever the foreground app changes. */
    fun onForegroundApp(pkg: String?, excluded: Boolean) {
        engine.signals.updateLocked()
        val game = pkg != null && gameCache.getOrPut(pkg) {
            try {
                @Suppress("DEPRECATION")
                val info = service.packageManager.getApplicationInfo(pkg, 0)
                info.category == ApplicationInfo.CATEGORY_GAME
            } catch (_: Exception) { false }
        }
        val home = pkg == service.packageName
        val changed = game != gameInFront || excluded != excludedInFront || home != homeInFront
        homeInFront = home
        gameInFront = game
        excludedInFront = excluded
        if (changed) {
            updateHidden()
            rebuildCorners()
        }
    }

    // --- top-corner swipe zones (accessibility host only) ---

    private fun removeCorners() {
        listOf(leftCorner, rightCorner).forEach { v -> v?.let { try { wm.removeViewImmediate(it) } catch (_: Exception) { } } }
        leftCorner = null
        rightCorner = null
    }

    private fun rebuildCorners() {
        val s = settingsFlow.value
        // Keep the corners out of fullscreen games and video and the user's excluded apps.
        val on = accessibility != null && s.loaded && screenInteractive && !locked && !fullscreen && !gameInFront && !excludedInFront
        val width = (wm.currentWindowMetrics.bounds.width() * s.cornerWidth.coerceIn(0.1f, 0.45f)).toInt()
        val height = dp(s.cornerHeight.coerceIn(12f, 60f))
        leftCorner = corner(leftCorner, on && s.notificationCenter, Gravity.TOP or Gravity.START, width, height, PanelKind.NotificationCenter)
        // Top-right pull = HyperOS's own control centre. Apps get it natively; Glass home hides the status
        // bar, so there a corner zone asks for it (openPanel(ControlCenter) → quick settings).
        rightCorner = corner(rightCorner, on && s.controlCenter && homeInFront, Gravity.TOP or Gravity.END, width, height, PanelKind.ControlCenter)
    }

    /** The corner as it has to be now. One that fits stays: a new window costs a frame, and this runs as apps open and close. */
    private fun corner(old: View?, on: Boolean, gravity: Int, w: Int, h: Int, kind: PanelKind): View? {
        val at = old?.layoutParams
        if (on && at != null && at.width == w && at.height == h) return old
        old?.let { try { wm.removeViewImmediate(it) } catch (_: Exception) { } }
        return if (on) addCorner(gravity, w, h, kind) else null
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun addCorner(gravity: Int, w: Int, h: Int, kind: PanelKind): View? {
        val v = View(service)
        var downX = 0f
        var downY = 0f
        var fired = false
        v.setOnTouchListener { view, e ->
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    downX = e.rawX; downY = e.rawY; fired = false
                    cornerDown = kind to android.os.SystemClock.uptimeMillis()
                }
                MotionEvent.ACTION_MOVE -> {
                    val dy = e.rawY - downY
                    if (!fired && dy > dp(22f) && dy > abs(e.rawX - downX)) {
                        fired = true
                        view.performHapticFeedback(HapticFeedbackConstants.GESTURE_START)
                        openPanel(kind)
                    }
                }
            }
            true
        }
        val p = WindowManager.LayoutParams(
            w, h, windowType,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            PixelFormat.TRANSLUCENT,
        ).apply {
            this.gravity = gravity
            fitInsetsTypes = 0
            layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
            title = "GlassCorner"
        }
        return try {
            wm.addView(v, p)
            v
        } catch (_: Exception) { null }
    }

    // --- panels ---

    private var panelKind by mutableStateOf<PanelKind?>(null)
    /** What the panel window composes; outlives [panelKind] so a hidden panel reopens without recomposing. */
    private var shownKind by mutableStateOf<PanelKind?>(null)
    private var panelProgress by mutableFloatStateOf(0f)
    private var panelWindow: ComposeOverlayWindow? = null
    private val progressAnim = Animatable(0f)
    private var panelJob: Job? = null
    private var controls: SystemControls? = null

    private val host = object : PanelHost {
        override val context: Context get() = service
        override fun close() = closePanel()
        override fun launch(intent: Intent?): Boolean {
            if (intent == null) return false
            return try {
                service.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                closePanel()
                true
            } catch (e: Exception) { false }
        }
        override fun openSystemQuickSettings() {
            closePanel(immediate = true)
            accessibility?.performGlobalAction(AccessibilityService.GLOBAL_ACTION_QUICK_SETTINGS)
        }
        override fun switchPanel() = openPanel(PanelKind.ControlCenter)
    }

    fun openPanel(kind: PanelKind) {
        if (accessibility == null || !settingsFlow.value.loaded) return
        if (service.getSystemService(android.app.KeyguardManager::class.java)?.isKeyguardLocked == true) {
            accessibility.performGlobalAction(AccessibilityService.GLOBAL_ACTION_NOTIFICATIONS)
            return
        }
        // Glass's Control Center is retired (it could hang): HyperOS's own control centre opens instead.
        if (kind == PanelKind.ControlCenter) {
            closePanel(immediate = true)
            // HyperOS ignores GLOBAL_ACTION_QUICK_SETTINGS; StatusBarManager (EXPAND_STATUS_BAR) works.
            val opened = try {
                val sb = service.getSystemService("statusbar")
                sb.javaClass.getMethod("expandSettingsPanel").invoke(sb)
                true
            } catch (e: Exception) { false }
            if (!opened) accessibility.performGlobalAction(AccessibilityService.GLOBAL_ACTION_QUICK_SETTINGS)
            return
        }
        val s = settingsFlow.value
        if (kind == PanelKind.ControlCenter && !s.controlCenter) return
        if (kind == PanelKind.NotificationCenter && !s.notificationCenter) return
        panelKind = kind
        shownKind = kind
        updateHidden()
        panelWindow?.let { w -> if (w.root.visibility != android.view.View.VISIBLE) setPanelShown(w, true) }
        if (panelWindow == null && !createPanel()) return
        animatePanel(1f)
    }

    /** Building the panel took a 110 ms frame at the first pull after a start; with the screen off nobody waits for it. */
    private fun warmPanel() {
        if (accessibility == null || panelWindow != null || !settingsFlow.value.notificationCenter) return
        shownKind = PanelKind.NotificationCenter
        if (createPanel()) panelWindow?.let { setPanelShown(it, false) }
    }

    private fun createPanel(): Boolean {
        val params = ComposeOverlayWindow.params(
            windowType,
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or WindowManager.LayoutParams.FLAG_BLUR_BEHIND,
            "GlassPanel",
        ).apply {
            @Suppress("DEPRECATION")
            softInputMode = WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE
            blurBehindRadius = 0
        }
        val c = controls ?: SystemControls(service).also { controls = it }
        val w = ComposeOverlayWindow(service, params, onBack = { closePanel() }) {
            OverlayTheme {
                when (shownKind) {
                    PanelKind.ControlCenter -> ControlCenterPanel(host, c, panelProgress)
                    PanelKind.NotificationCenter -> NotificationCenterPanel(host, panelProgress)
                    null -> Unit
                }
            }
        }
        if (!w.show()) return false
        panelWindow = w
        // Android may see the pull as a swipe for the status bar once this window is there. By default it then
        // passes the finger on to that bar, and HyperOS's shade opened over ours.
        w.root.windowInsetsController?.systemBarsBehavior = android.view.WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        // iOS keeps the Dynamic Island over Notification Centre.
        island?.raise()
        return true
    }

    fun closePanel(immediate: Boolean = false) {
        if (panelWindow == null || panelKind == null) return
        if (immediate) {
            panelJob?.cancel()
            hidePanel()
            return
        }
        animatePanel(0f)
    }

    /**
     * Closing hides the panel window instead of removing it: re-adding it and composing the panel
     * from scratch made the first frame of every pull 90–180 ms (a visible hitch). While hidden it
     * is GONE (no surface or buffers), untouchable and unfocusable, and its composition stays warm.
     */
    private fun setPanelShown(w: ComposeOverlayWindow, shown: Boolean) {
        val off = WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
        w.params.flags = if (shown) w.params.flags and off.inv() else w.params.flags or off
        w.update()
        w.setVisible(shown)
    }

    private fun hidePanel() {
        panelWindow?.let { setPanelShown(it, false) }
        panelKind = null
        panelProgress = 0f
        scope.launch(AndroidUiDispatcher.Main) { progressAnim.snapTo(0f) }
        updateHidden()
    }

    private fun animatePanel(target: Float) {
        panelJob?.cancel()
        val blurOk = wm.isCrossWindowBlurEnabled
        // Notification Center already blurs its wallpaper once; avoid blurring the covered app too.
        val hasOwnBackdrop = panelKind == PanelKind.NotificationCenter && com.shivam.glasslauncher.GlassApp.from(service).wallpaper.snapshot.value.image != null
        val maxBlur = if (hasOwnBackdrop) 0 else dp(36f)
        // AndroidUiDispatcher.Main carries the frame clock Compose animations need outside composition.
        // Blur is set once per open/close: updating the window every frame (an IPC to the window
        // manager) stalled HyperOS and left frozen, blurred panels on screen.
        panelWindow?.let { w ->
            if (blurOk && target > 0f && w.params.blurBehindRadius != maxBlur) {
                w.params.blurBehindRadius = maxBlur
                w.update()
            }
        }
        panelJob = scope.launch(AndroidUiDispatcher.Main) {
            if (target == 0f) panelWindow?.let { w ->
                if (blurOk) { w.params.blurBehindRadius = 0; w.update() }
            }
            // Never leave a panel behind if the frame clock stalls: close after 1.5 s regardless.
            kotlinx.coroutines.withTimeoutOrNull(1_500) {
                progressAnim.animateTo(target, spring(dampingRatio = if (target > 0f) 0.78f else 1f, stiffness = if (target > 0f) 320f else 600f)) {
                    panelProgress = value
                }
            }
            if (target == 0f) hidePanel()
        }
    }
}
