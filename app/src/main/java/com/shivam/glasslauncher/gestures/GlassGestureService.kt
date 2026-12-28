package com.shivam.glasslauncher.gestures

import android.accessibilityservice.AccessibilityService
import android.annotation.SuppressLint
import android.content.ComponentName
import android.content.Context
import android.graphics.PixelFormat
import android.graphics.Rect
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.provider.Settings
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.VelocityTracker
import android.view.View
import android.view.WindowManager
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityWindowInfo
import com.shivam.glasslauncher.data.GestureSettings
import com.shivam.glasslauncher.data.SettingsRepository
import com.shivam.glasslauncher.overlay.OverlayController
import com.shivam.glasslauncher.overlay.OverlayRuntime
import com.shivam.glasslauncher.ui.glass.GlassBubbleView
import com.shivam.glasslauncher.ui.glass.GlassPillView
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.abs

/**
 * "Glass Gestures": thin TYPE_ACCESSIBILITY_OVERLAY touch zones that turn swipes into global
 * actions, replacing HyperOS full-screen gestures (which are disabled while a third-party
 * launcher is the default home app):
 *  - swipe up from the bottom edge -> HOME
 *  - swipe up and hold ~300 ms -> RECENTS
 *  - swipe in from the left/right edge -> BACK (with a glass "stretch" bubble)
 * It also exposes [lockScreen] for the launcher's double-tap-to-lock. It never reads window
 * content (canRetrieveWindowContent=false).
 *
 * Phase 3: it also hosts the Dynamic Island, the top-corner swipes for Notification Center (left)
 * and Control Center (right) and both panels, all as accessibility overlays ([OverlayRuntime]).
 */
class GlassGestureService : AccessibilityService() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private lateinit var wm: WindowManager
    @Volatile private var config = GestureSettings()

    /**
     * The touch zones, pill and bubbles live on their own thread. On the main thread their
     * window-manager calls (four on every keyboard show/hide, 5-18 ms each) froze home and
     * Spotlight frames while the keyboard slid in, and a busy home delayed every swipe.
     * Their views are only touched on this thread; state like [paused] stays on the main thread.
     */
    private val gestureThread = android.os.HandlerThread("GlassGestures", android.os.Process.THREAD_PRIORITY_DISPLAY).apply { start() }
    private val gesture = Handler(gestureThread.looper)
    private val main = Handler(Looper.getMainLooper())

    private var bottomZone: View? = null
    private var leftZone: View? = null
    private var rightZone: View? = null
    private var pill: GlassPillView? = null
    private var leftBubble: GlassBubbleView? = null
    private var rightBubble: GlassBubbleView? = null
    private var overlays: OverlayController? = null

    override fun onCreate() {
        super.onCreate()
        // Not in onServiceConnected: Android may call that twice, and the second registration outlived the service and
        // hid the Back and Home buttons of a payment pause as soon as they were shown (2026-12-28).
        contentResolver.registerContentObserver(Settings.Global.getUriFor("force_fsg_nav_bar"), false, navObserver)
    }

    override fun onServiceConnected() {
        super.onServiceConnected()
        instance = this
        GestureGuard.setWanted(this, true)
        wm = getSystemService(WindowManager::class.java)
        overlays = OverlayRuntime.attachAccessibility(this)
        // No window-state event arrives for the app already in front (e.g. Glass home after an update).
        scope.launch {
            val pkg = withContext(Dispatchers.IO) { runCatching { rootInActiveWindow?.packageName?.toString() }.getOrNull() }
            if (pkg != null && foregroundPackage == null) onForeground(pkg)
        }
        val repo = SettingsRepository(applicationContext, scope)
        scope.launch {
            repo.flow.map { it.gestures }.distinctUntilChanged().collect {
                config = it
                hideSystemNavButtons()
                rebuild()
            }
        }
    }

    /**
     * HyperOS falls back to the 3-button bar while a third-party home is default. Its full-screen
     * gesture flag brings back gesture mode (no buttons); our pill replaces the system gesture line.
     * Needs `adb shell pm grant <pkg> android.permission.WRITE_SECURE_SETTINGS` once; no-op without it.
     */
    /** HyperOS turns its gesture flag back off during boot (after we set it): set it again whenever it changes. */
    private val navObserver = object : android.database.ContentObserver(Handler(Looper.getMainLooper())) {
        override fun onChange(selfChange: Boolean) {
            if (Settings.Global.getInt(contentResolver, "force_fsg_nav_bar", 0) != 1) hideSystemNavButtons()
        }
    }

    private fun hideSystemNavButtons() {
        try {
            Settings.Global.putInt(contentResolver, "force_fsg_nav_bar", 1)
            Settings.Global.putInt(contentResolver, "hide_gesture_line", if (config.showPill) 1 else 0)
        } catch (_: SecurityException) { }
    }

    private var foregroundPackage: String? = null
    private var activeAppWindow = -1
    private var pipWindow = -1
    private var keyboardUp = false
    private var paused = false

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        event ?: return
        when (event.eventType) {
            AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED -> {
                val pkg = event.packageName?.toString() ?: return
                val cls = event.className?.toString() ?: return
                // Only real activities change the foreground app (not toasts, dialogs or the IME).
                val isActivity = try {
                    packageManager.getActivityInfo(ComponentName(pkg, cls), 0)
                    true
                } catch (e: Exception) { false }
                if (isActivity) onForeground(pkg)
            }
            AccessibilityEvent.TYPE_WINDOWS_CHANGED -> {
                if (event.windowChanges and APP_SWITCH_CHANGES != 0) watchFront()
                // The rest can wait: one pass per 100 ms however many windows move.
                if (!windowsQueued) {
                    windowsQueued = true
                    main.postDelayed(windowsPass, 100)
                }
            }
        }
    }

    /** The app in front changed. Payment apps switch the service off at once. */
    private fun onForeground(pkg: String) {
        if (pkg == foregroundPackage) return
        foregroundPackage = pkg
        if (pkg in config.pauseForApps && pauseForPaymentApp(this)) return
        overlays?.onForegroundApp(pkg, pkg in config.excludedApps)
        updatePause()
    }

    private var frontJob: Job? = null
    private var watchFrontUntil = 0L

    /**
     * A payment app opened from another app has to be seen before its own start-up code looks for
     * accessibility services, and its window-state event only comes after that. Usage events name it
     * as soon as Android resumes it, so they are read closely for a second after windows change.
     */
    private fun watchFront() {
        watchFrontUntil = SystemClock.uptimeMillis() + 1_000
        if (frontJob?.isActive == true || config.pauseForApps.isEmpty() || !GestureGuard.canSeeForeground(this)) return
        frontJob = scope.launch {
            while (SystemClock.uptimeMillis() < watchFrontUntil) {
                // Home says itself when it is in front, and is paused before the next app starts: no need to ask Android 25 times a second.
                if (atHome) onForeground(packageName)
                else withContext(Dispatchers.IO) { runCatching { GestureGuard.foregroundPackage(this@GlassGestureService, 5_000) }.getOrNull() }
                    ?.let(::onForeground)
                delay(40)
            }
        }
    }

    private var windowsQueued = false
    private val windowsPass = Runnable {
        windowsQueued = false
        if (instance === this) onWindowsSettled()
    }

    private fun onWindowsSettled() {
        val ws = try { windows } catch (e: Exception) { emptyList() }
        overlays?.refreshLocked()
        keyboardUp = ws.any { it.type == AccessibilityWindowInfo.TYPE_INPUT_METHOD }
        // HyperOS skips the window-state event when Recents' "clear all" drops back to home, so the
        // app in front is also read from the active app window (only when that window changes).
        val app = ws.firstOrNull { it.type == AccessibilityWindowInfo.TYPE_APPLICATION && it.isActive }
        if (app != null && app.id != activeAppWindow) {
            activeAppWindow = app.id
            // Off the main thread: the app itself answers this call, up to 5 s late while it is starting.
            scope.launch {
                val pkg = withContext(Dispatchers.IO) { runCatching { app.root?.packageName?.toString() }.getOrNull() }
                if (pkg != null && app.id == activeAppWindow) onForeground(pkg)
            }
        }
        val pip = ws.firstOrNull { it.isInPictureInPictureMode }
        if ((pip?.id ?: -1) != pipWindow) {
            pipWindow = pip?.id ?: -1
            if (pip == null) overlays?.onPictureInPicture(null) else scope.launch {
                val pkg = withContext(Dispatchers.IO) { runCatching { pip.root?.packageName?.toString() }.getOrNull() }
                if (pip.id == pipWindow) overlays?.onPictureInPicture(pkg)
            }
        }
        // The status bar is a short TYPE_SYSTEM window at the top (the shade is full height).
        val bounds = Rect()
        overlays?.onStatusBar(ws.any {
            it.type == AccessibilityWindowInfo.TYPE_SYSTEM &&
                bounds.also(it::getBoundsInScreen).top <= 0 && bounds.height() in 1..dp(80f).toInt()
        })
        val screenH = resources.displayMetrics.heightPixels
        if (ws.any { it.type == AccessibilityWindowInfo.TYPE_SYSTEM && bounds.also(it::getBoundsInScreen).top <= 0 && bounds.height() > screenH / 2 }) {
            overlays?.onSystemShade()
        }
        updatePause()
    }

    private var edgesPaused = false

    /**
     * Excluded apps lose the back-swipe edge zones (the home swipe stays so you can always leave);
     * while the keyboard is up the edges and pill hide and the home zone shrinks to a sliver below
     * the space bar, so home still works without stealing key taps.
     */
    private fun updatePause() {
        val c = config
        val keyboard = c.pauseWithKeyboard && keyboardUp
        val excluded = foregroundPackage != null && foregroundPackage in c.excludedApps
        val pauseEdges = keyboard || excluded
        if (keyboard != paused) {
            paused = keyboard
            // ponytail: fixed 10 dp sliver; read the IME window's bottom gap if a keyboard still loses taps.
            val height = dp(if (keyboard) minOf(c.bottomZoneHeight, 10f) else c.bottomZoneHeight).toInt()
            gesture.post {
                // Alpha, not visibility: hiding a window makes the system play a fade on it every time.
                pill?.alpha = if (keyboard || atHome) 0f else 1f
                bottomZone?.let { v ->
                    val p = v.layoutParams as? WindowManager.LayoutParams ?: return@let
                    p.height = height
                    try { wm.updateViewLayout(v, p) } catch (_: Exception) { }
                }
            }
        }
        if (pauseEdges != edgesPaused) {
            edgesPaused = pauseEdges
            // Touches pass through instead of the window hiding: no system show/hide fade on each keyboard.
            gesture.post {
                listOf(leftZone, rightZone).forEach { v ->
                    val p = v?.layoutParams as? WindowManager.LayoutParams ?: return@forEach
                    p.flags = if (pauseEdges) p.flags or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
                        else p.flags and WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE.inv()
                    try { wm.updateViewLayout(v, p) } catch (_: Exception) { }
                }
            }
        }
    }
    override fun onInterrupt() = Unit

    override fun onDestroy() {
        // A clean shutdown is the user switching it off (or our payment pause); a kill never gets here.
        GestureGuard.setWanted(this, false)
        contentResolver.unregisterContentObserver(navObserver)
        OverlayRuntime.detachAccessibility(this)
        overlays = null
        gesture.post { removeAll() }
        gestureThread.quitSafely()
        scope.cancel()
        if (instance === this) instance = null
        super.onDestroy()
    }

    fun lockScreen(): Boolean = performGlobalAction(GLOBAL_ACTION_LOCK_SCREEN)
    fun globalAction(action: Int): Boolean = performGlobalAction(action)

    private fun dp(v: Float) = v * resources.displayMetrics.density

    private fun overlayParams(w: Int, h: Int, gravity: Int, touchable: Boolean) = WindowManager.LayoutParams(
        w, h,
        WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
        WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
            WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
            WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS or
            (if (touchable) 0 else WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE),
        PixelFormat.TRANSLUCENT,
    ).apply {
        this.gravity = gravity
        fitInsetsTypes = 0
        layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
        title = "GlassGestures"
    }

    private fun safeAdd(v: View, p: WindowManager.LayoutParams) {
        try { wm.addView(v, p) } catch (e: Exception) { android.util.Log.w("GlassGestures", "addView failed", e) }
    }

    private fun removeAll() {
        listOf(bottomZone, leftZone, rightZone, pill, leftBubble, rightBubble).forEach { v ->
            // Immediate: a plain removeView finishes in a later message, which never runs once onDestroy has
            // quit this thread. Every payment pause then leaked six windows with their GPU buffers.
            if (v != null) try { wm.removeViewImmediate(v) } catch (_: Exception) { }
        }
        bottomZone = null; leftZone = null; rightZone = null; pill = null; leftBubble = null; rightBubble = null
    }

    private fun rebuild() {
        val c = config
        paused = false
        edgesPaused = false
        gesture.post { build(c) }
        updatePause()
    }

    /**
     * The home indicator fades in as Home goes and is gone at once as it comes. All windows share one render thread: a
     * fade there took turns with Home's first, heaviest frames, and this thread, which reads the swipes, waited up to 46 ms.
     */
    fun showAtHome() {
        gesture.post {
            val p = pill ?: return@post
            if (atHome) { p.animate().cancel(); p.translationY = 0f; p.alpha = 0f }
            else p.animate().alpha(if (paused) 0f else 1f).setDuration(200).start()
        }
    }

    /**
     * Android gives back the graphics memory of a screen that has gone (Home: about 60 MB) only when a window of ours
     * goes too, and then only what nothing has used for 30 s. The other windows always stay, so the empty bubble does it.
     */
    fun freeGraphics() { gesture.post { (leftBubble ?: rightBubble)?.blink() } }

    /** Gesture thread only. */
    private fun build(c: GestureSettings) {
        removeAll()
        val screenW = resources.displayMetrics.widthPixels
        val screenH = resources.displayMetrics.heightPixels
        val zoneH = dp(c.bottomZoneHeight).toInt()
        if (c.bottomEnabled) {
            val v = View(this)
            v.setOnTouchListener(BottomSwipe())
            safeAdd(v, overlayParams((screenW * c.bottomZoneWidth).toInt(), zoneH, Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL, true))
            bottomZone = v
        }
        if (c.showPill) {
            val p = GlassPillView(this)
            // View is larger than the capsule so its halo and stretch are not clipped.
            safeAdd(p, overlayParams(dp(140f).toInt(), dp(16f).toInt(), Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL, false).apply { y = dp(3f).toInt() })
            p.alpha = if (atHome || paused) 0f else 1f
            pill = p
        }
        val edgeW = dp(c.edgeZoneWidth).toInt()
        val edgeH = (screenH * c.edgeZoneHeight).toInt()
        val bubbleW = dp(64f).toInt()
        if (c.leftEnabled) {
            val bubble = GlassBubbleView(this, fromLeft = true)
            safeAdd(bubble, overlayParams(bubbleW, screenH, Gravity.START or Gravity.TOP, false))
            leftBubble = bubble
            val v = View(this)
            v.setOnTouchListener(EdgeSwipe(fromLeft = true, bubble))
            safeAdd(v, overlayParams(edgeW, edgeH, Gravity.START or Gravity.BOTTOM, true).apply { y = zoneH })
            leftZone = v
        }
        if (c.rightEnabled) {
            val bubble = GlassBubbleView(this, fromLeft = false)
            safeAdd(bubble, overlayParams(bubbleW, screenH, Gravity.END or Gravity.TOP, false))
            rightBubble = bubble
            val v = View(this)
            v.setOnTouchListener(EdgeSwipe(fromLeft = false, bubble))
            safeAdd(v, overlayParams(edgeW, edgeH, Gravity.END or Gravity.BOTTOM, true).apply { y = zoneH })
            rightZone = v
        }
    }

    private fun haptic(v: View) {
        if (config.haptics) v.performHapticFeedback(HapticFeedbackConstants.GESTURE_END)
    }

    /** Distance a swipe must travel, scaled by sensitivity (higher sensitivity = shorter swipe). */
    private fun threshold(baseDp: Float) = dp(baseDp) / config.sensitivity.coerceIn(0.4f, 2.5f)

    private inner class BottomSwipe : View.OnTouchListener {
        private val handler = gesture
        private var downY = 0f
        private var downX = 0f
        private var armed = false
        private var fired = false
        private var lastMoveTime = 0L
        private var lastY = 0f
        private var vt: VelocityTracker? = null
        private val holdCheck = object : Runnable {
            override fun run() {
                if (!armed || fired) return
                val still = SystemClock.uptimeMillis() - lastMoveTime >= config.holdForRecentsMs
                if (still) {
                    fired = true
                    bottomZone?.let { haptic(it) }
                    performGlobalAction(GLOBAL_ACTION_RECENTS)
                } else {
                    handler.postDelayed(this, 40)
                }
            }
        }

        @SuppressLint("ClickableViewAccessibility")
        override fun onTouch(v: View, e: MotionEvent): Boolean {
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    downX = e.rawX; downY = e.rawY; lastY = e.rawY
                    armed = false; fired = false
                    lastMoveTime = SystemClock.uptimeMillis()
                    vt?.recycle(); vt = VelocityTracker.obtain().also { it.addMovement(e) }
                    pill?.brighten = 1f
                }
                MotionEvent.ACTION_MOVE -> {
                    vt?.addMovement(e)
                    val dy = downY - e.rawY
                    // Real fingers wobble: only movement beyond 12 dp restarts the hold timer.
                    if (abs(e.rawY - lastY) > dp(12f)) {
                        lastMoveTime = SystemClock.uptimeMillis()
                        lastY = e.rawY
                    }
                    pill?.translationY = -(dy.coerceIn(0f, dp(40f)) * 0.5f)
                    pill?.stretch = (dy / threshold(48f)).coerceIn(0f, 1f)
                    if (!armed && dy > threshold(48f) && dy > abs(e.rawX - downX)) {
                        armed = true
                        handler.postDelayed(holdCheck, 40)
                    }
                }
                MotionEvent.ACTION_UP -> {
                    vt?.addMovement(e)
                    vt?.computeCurrentVelocity(1000)
                    val vy = -(vt?.yVelocity ?: 0f)
                    handler.removeCallbacks(holdCheck)
                    val dy = downY - e.rawY
                    val flung = vy > dp(900f) * config.sensitivity.coerceAtLeast(0.4f).let { 1f / it } && dy > dp(16f)
                    // iOS: a slow drag released mid-screen opens the app switcher; a quick flick goes home.
                    val slowLong = armed && !flung && vy < dp(700f) && dy > dp(120f)
                    if (!fired && slowLong) {
                        haptic(v)
                        performGlobalAction(GLOBAL_ACTION_RECENTS)
                    } else if (!fired && (armed || flung)) {
                        haptic(v)
                        main.post { overlays?.closePanel(immediate = true) }
                        if (!com.shivam.glasslauncher.ui.home.HomeNavigation.requestWhileResumed()) {
                            performGlobalAction(GLOBAL_ACTION_HOME)
                        }
                    }
                    reset()
                }
                MotionEvent.ACTION_CANCEL -> { handler.removeCallbacks(holdCheck); reset() }
            }
            return true
        }

        private fun reset() {
            armed = false
            vt?.recycle(); vt = null
            pill?.animate()?.translationY(0f)?.setDuration(220)?.setInterpolator(android.view.animation.OvershootInterpolator(1.6f))?.start()
            pill?.brighten = 0f
            pill?.stretch = 0f
        }
    }

    private inner class EdgeSwipe(private val fromLeft: Boolean, private val bubble: GlassBubbleView) : View.OnTouchListener {
        private var downX = 0f
        private var downY = 0f
        private var vibrated = false

        @SuppressLint("ClickableViewAccessibility")
        override fun onTouch(v: View, e: MotionEvent): Boolean {
            val dx = if (fromLeft) e.rawX - downX else downX - e.rawX
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    downX = e.rawX; downY = e.rawY; vibrated = false
                    bubble.centerY = e.rawY
                    bubble.progress = 0f
                }
                MotionEvent.ACTION_MOVE -> {
                    val p = dx / threshold(70f)
                    bubble.centerY = e.rawY
                    bubble.progress = p.coerceAtLeast(0f)
                    if (p >= 1f && !vibrated) { vibrated = true; haptic(v) }
                    if (p < 0.9f) vibrated = false
                }
                MotionEvent.ACTION_UP -> {
                    val horizontal = abs(dx) > abs(e.rawY - downY) * 0.8f
                    if (dx >= threshold(70f) && horizontal) {
                        main.post { overlays?.onBack() } // first: it has to cover what Back uncovers; these windows have their own thread
                        performGlobalAction(GLOBAL_ACTION_BACK)
                    }
                    bubble.progress = 0f
                }
                MotionEvent.ACTION_CANCEL -> bubble.progress = 0f
            }
            return true
        }
    }

    companion object {
        @Volatile var instance: GlassGestureService? = null
            private set

        /** Home is in front: iOS shows no home indicator there. */
        @Volatile var atHome = false
            set(v) { if (field != v) { field = v; instance?.showAtHome() } }

        private const val PAUSE_PREFS = "gesture_pause"
        private const val APP_SWITCH_CHANGES = AccessibilityEvent.WINDOWS_CHANGE_ADDED or AccessibilityEvent.WINDOWS_CHANGE_REMOVED or
            AccessibilityEvent.WINDOWS_CHANGE_ACTIVE or AccessibilityEvent.WINDOWS_CHANGE_FOCUSED

        /**
         * UPI and bank apps refuse to open while a screen-reading accessibility service is on, so the
         * service switches itself off for them and HyperOS's floating ball gives Back and Home meanwhile.
         * (Its own gestures stay dead while a third-party home is default.) Not its button bar: each time that
         * comes or goes, HyperOS changes its theme and rebuilds every open activity, so the shop that was
         * waiting for the payment lost its page (measured 2026-12-22, twice per payment).
         * [resumeAfterPaymentApp] (Glass home resuming) switches it on again. Needs WRITE_SECURE_SETTINGS.
         */
        fun pauseForPaymentApp(context: Context): Boolean {
            if (context.checkSelfPermission(android.Manifest.permission.WRITE_SECURE_SETTINGS) != android.content.pm.PackageManager.PERMISSION_GRANTED) return false
            val service = instance
            if (service != null) {
                pausedAt = SystemClock.uptimeMillis()
                // apply, not commit: no disk write may come before disableSelf, the app is already starting.
                context.getSharedPreferences(PAUSE_PREFS, Context.MODE_PRIVATE).edit().putBoolean("paused", true).apply()
                // Else navObserver sees the 0 below and hides the buttons again: no navigation at all.
                service.contentResolver.unregisterContentObserver(service.navObserver)
                service.disableSelf()
                if (floatingBall(context, show = true)) {
                    // The ball sits half hidden at the edge: unannounced, the pause looks like Glass has crashed.
                    android.widget.Toast.makeText(context, "Gestures paused for this app. Use the floating button for Back and Home.", android.widget.Toast.LENGTH_LONG).show()
                } else showButtonsUnlessWaiting(context)
            }
            pauseAdBlocking(context)
            if (service == null) return false
            GestureGuard.watchPaymentExit(context)
            return true
        }

        fun showSystemButtons(context: Context) {
            try { Settings.Global.putInt(context.contentResolver, "force_fsg_nav_bar", 0) } catch (_: RuntimeException) { }
        }

        /**
         * HyperOS 4 keeps its ball to itself, and its button bar has every open app built anew, on the way in and again on
         * the way out. A shop waiting for the payment lost its checkout that way: the order was placed but still in the cart
         * (Swiggy, 2026-12-27). So with an app waiting the buttons come only when asked for, from the notification.
         */
        private fun showButtonsUnlessWaiting(context: Context) {
            val app = com.shivam.glasslauncher.GlassApp.from(context)
            app.scope.launch {
                val payment = app.settings.state.value?.gestures?.pauseForApps.orEmpty()
                val canTell = app.getSystemService(android.app.NotificationManager::class.java).areNotificationsEnabled()
                val waiting = canTell && withContext(Dispatchers.IO) { GestureGuard.isAppWaiting(app, payment) }
                if (!GestureGuard.isPaused(app)) return@launch
                if (waiting) android.widget.Toast.makeText(app, "Gestures paused for this payment. For Back and Home, pull down and tap \"Glass Gestures is paused\".", android.widget.Toast.LENGTH_LONG).show()
                else showSystemButtons(app)
            }
        }

        /**
         * HyperOS's floating ball, shown without its setting changing. False if this phone has none.
         * A ball the user keeps on is left alone.
         */
        private fun floatingBall(context: Context, show: Boolean): Boolean = try {
            if (Settings.System.getInt(context.contentResolver, "touch_assistant_enabled", 0) == 1) true
            else {
                val ball = android.content.Intent("com.miui.touchassistant.SHOW_FLOATING_WINDOW")
                    .setClassName("com.miui.touchassistant", "com.miui.touchassistant.CoreService")
                // Its HIDE action leaves the ball on screen; stopping the service takes it away.
                if (show) context.startService(ball) != null else context.stopService(ball)
            }
        } catch (e: RuntimeException) {
            android.util.Log.w("GlassGestures", "floating ball", e)
            false
        }

        /** Call when Glass itself is about to open [packageName] (icon, shortcut, notification). */
        fun pauseIfPaymentApp(context: Context, packageName: String) {
            val apps = com.shivam.glasslauncher.GlassApp.from(context).settings.state.value?.gestures?.pauseForApps ?: return
            if (packageName in apps) pauseForPaymentApp(context)
        }

        @Volatile private var pausedAt = 0L

        /**
         * How long Home should wait before undoing a pause. The navigation change recreates Home while the
         * payment app opens over it, and that passes through onResume: resuming there switched the service
         * back on under the payment app.
         */
        fun resumeDelay(): Long = if (pausedAt == 0L) 0 else (pausedAt + 1_000 - SystemClock.uptimeMillis()).coerceAtLeast(0)

        /**
         * Private DNS ad blocking (e.g. AdGuard) breaks some of these apps at launch: while one is open
         * Private DNS drops to Automatic, and the user's provider comes back with the gestures.
         */
        private fun pauseAdBlocking(context: Context) {
            val prefs = context.getSharedPreferences(PAUSE_PREFS, Context.MODE_PRIVATE)
            val cr = context.contentResolver
            try {
                if (prefs.contains("dns_mode") || Settings.Global.getString(cr, "private_dns_mode") != "hostname") return
                prefs.edit().putString("dns_mode", "hostname").putString("dns_host", Settings.Global.getString(cr, "private_dns_specifier")).commit()
                Settings.Global.putString(cr, "private_dns_mode", "opportunistic")
            } catch (_: RuntimeException) { }
        }

        private fun resumeAdBlocking(context: Context) {
            val prefs = context.getSharedPreferences(PAUSE_PREFS, Context.MODE_PRIVATE)
            val mode = prefs.getString("dns_mode", null) ?: return
            try {
                val cr = context.contentResolver
                prefs.getString("dns_host", null)?.let { Settings.Global.putString(cr, "private_dns_specifier", it) }
                Settings.Global.putString(cr, "private_dns_mode", mode)
                prefs.edit().remove("dns_mode").remove("dns_host").apply()
            } catch (_: RuntimeException) { }
        }

        fun resumeAfterPaymentApp(context: Context) {
            resumeAdBlocking(context)
            val prefs = context.getSharedPreferences(PAUSE_PREFS, Context.MODE_PRIVATE)
            if (!prefs.getBoolean("paused", false)) return
            try {
                val cr = context.contentResolver
                val me = ComponentName(context, GlassGestureService::class.java).flattenToString()
                val current = Settings.Secure.getString(cr, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES).orEmpty()
                if (!isEnabled(context)) {
                    Settings.Secure.putString(cr, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES, listOf(current, me).filter { it.isNotBlank() }.joinToString(":"))
                    Settings.Secure.putInt(cr, Settings.Secure.ACCESSIBILITY_ENABLED, 1)
                }
                prefs.edit().putBoolean("paused", false).apply()
                floatingBall(context, show = false)
            } catch (_: RuntimeException) { }
        }

        fun isEnabled(context: Context): Boolean {
            val flat = Settings.Secure.getString(context.contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES) ?: return false
            val me = ComponentName(context, GlassGestureService::class.java)
            return flat.split(':').any { ComponentName.unflattenFromString(it) == me }
        }
    }
}
