package com.shivam.glasslauncher.ui.home

import android.annotation.SuppressLint
import android.app.Activity
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Color
import android.graphics.ColorMatrixColorFilter
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.SurfaceTexture
import android.media.MediaPlayer
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.os.SystemClock
import android.provider.Settings
import android.util.Log
import android.view.Surface
import android.view.TextureView
import android.view.View
import android.view.ViewTreeObserver
import android.view.WindowManager
import android.webkit.ConsoleMessage
import android.webkit.RenderProcessGoneDetail
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.FrameLayout
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.shivam.glasslauncher.GlassApp
import com.shivam.glasslauncher.polish.Moving3d
import com.shivam.glasslauncher.polish.WallpaperEdit
import com.shivam.glasslauncher.polish.shownPart
import com.shivam.glasslauncher.polish.wallpaperOutputSize
import com.shivam.glasslauncher.ui.glass.WallpaperSource
import com.shivam.glasslauncher.ui.glass.rememberDeviceTilt
import com.shivam.glasslauncher.widgets.OpenWebViews
import com.shivam.glasslauncher.widgets.reducedMotion
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/*
 * The movement of a "Moving 3D" wallpaper. The system shows its still picture, as with any wallpaper; when Home opens, a
 * window of its own between that and Home plays the scene, which comes to rest on the very same picture, and goes away.
 * Not a view inside Home: each of its frames would have drawn all of Home's glass again.
 */

/** From Android 13 on. Below, or without WebGL, the still picture is all there is. */
internal fun movingSupported() = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU

internal data class MovingPicture(val scene: Moving3d, val edit: WallpaperEdit)

/** The moving wallpaper on the screen now; null if there is none, or if Home covers it with its blurred copy. */
@Composable
internal fun rememberMovingPicture(snapshot: WallpaperSource.Snapshot, blurred: Boolean): MovingPicture? {
    val app = GlassApp.from(LocalContext.current)
    val p = app.polish.settings.state.collectAsState().value
    val scene = remember(p?.wallpaperId) { if (movingSupported()) app.polish.wallpapers.moving(p?.wallpaperId) else null }
    // Another wallpaper may have been set outside Glass since.
    val ours by produceState(false, snapshot, scene, p?.wallpaperSystemId) {
        value = scene != null && withContext(Dispatchers.IO) { app.wallpaper.currentWallpaperId() == p?.wallpaperSystemId }
    }
    return remember(scene, p?.wallpaperEdit, ours, blurred) { if (scene != null && p != null && ours && !blurred) MovingPicture(scene, p.wallpaperEdit) else null }
}

@Composable
internal fun MovingWallpaper(picture: MovingPicture, covered: () -> Boolean) {
    val activity = androidx.activity.compose.LocalActivity.current ?: return
    val keep = GlassApp.from(activity).polish.settings.state.collectAsState().value?.wallpaperKeepMoving == true
    val view = LocalView.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val screen = LocalConfiguration.current.let { it.screenWidthDp to it.screenHeightDp }
    val host = remember(picture, screen) { MovingHost(activity, picture) }
    // Straight from the lifecycle, not through composition: that stands still as soon as another app is in front.
    DisposableEffect(host, lifecycle) {
        val observer = LifecycleEventObserver { _, e ->
            when (e) {
                Lifecycle.Event.ON_RESUME -> host.front = true
                Lifecycle.Event.ON_PAUSE -> host.front = false
                Lifecycle.Event.ON_STOP -> host.left()
                else -> Unit
            }
        }
        val focus = ViewTreeObserver.OnWindowFocusChangeListener { host.focused = it }
        host.focused = view.hasWindowFocus()
        lifecycle.addObserver(observer)
        view.viewTreeObserver.addOnWindowFocusChangeListener(focus)
        onDispose {
            lifecycle.removeObserver(observer)
            view.viewTreeObserver.removeOnWindowFocusChangeListener(focus)
            host.front = false
            host.close()
        }
    }
    LaunchedEffect(host, keep) { host.keep = keep }
    val under by rememberUpdatedState(covered)
    LaunchedEffect(host) { snapshotFlow { under() }.collect { host.covered = it } }
    // The sensor is only on while a live scene moves.
    val tilt = rememberDeviceTilt(host.leaning)
    LaunchedEffect(host) { snapshotFlow { tilt.value }.collect { host.lean(it.x, it.y) } }
}

/** What the picture behind Home does. */
internal enum class Motion {
    /** Nothing: the wallpaper itself is on the screen. */
    Off,
    /** Stands still where it is, until what covers Home is gone. */
    Hold,
    Run,
}

/**
 * [allowed]: animations are on and the battery saver is off. [opened]: the movement that belongs to coming Home is over;
 * only [keep] goes on after it, and that also stops under a panel that has the [focused] window (notifications, controls).
 */
internal fun motionOf(allowed: Boolean, front: Boolean, covered: Boolean, focused: Boolean, opened: Boolean, keep: Boolean): Motion = when {
    !allowed || (opened && !keep) -> Motion.Off
    !front || covered || (opened && !focused) -> Motion.Hold
    else -> Motion.Run
}

/** How the scene is played: drawn by three.js in a web view, or a video of it. */
internal enum class Way { Live, Video, Off }

/**
 * To compare the two on a phone: `adb shell settings put global glass_wall3d live|video|off` (`settings delete global
 * glass_wall3d`: as before). Read each time Home comes to the front. Without clips a scene is always live.
 */
internal fun wayOf(setting: String?, clips: Boolean): Way = when {
    setting == "off" -> Way.Off
    setting == "video" && clips -> Way.Video
    else -> Way.Live
}

/** Owns the window behind Home and what plays in it. Main thread only. */
private class MovingHost(private val activity: Activity, private val picture: MovingPicture) {
    var front = false
        set(v) {
            if (field == v) return
            field = v
            if (v) {
                if (away) came()
                ContextCompat.registerReceiver(activity, saver, IntentFilter(PowerManager.ACTION_POWER_SAVE_MODE_CHANGED), ContextCompat.RECEIVER_NOT_EXPORTED)
            } else activity.unregisterReceiver(saver)
            update()
        }
    var focused = false
        set(v) { if (field != v) { field = v; update() } }
    var covered = false
        set(v) { if (field != v) { field = v; update() } }
    var keep = false
        set(v) { if (field != v) { field = v; update() } }
    /** A live scene moves and wants to know how the phone is held. */
    var leaning by mutableStateOf(false)
        private set

    private val main = Handler(Looper.getMainLooper())
    private val power = activity.getSystemService(PowerManager::class.java)
    private val saver = object : BroadcastReceiver() { override fun onReceive(context: Context, intent: Intent) = update() }

    private var way = Way.Live
    /** Home has been off the screen: what comes next is an arrival. */
    private var away = true
    private var cameAt = 0L
    private var opened = false
    /** Its process or its graphics were taken away: no new try before the next arrival. */
    private var lost = false

    private var root: FrameLayout? = null
    private var player: MovingPlayer? = null
    private var ready = false
    /** Counts the players: a word from one that is closed already is not for the next. */
    private var turn = 0
    private var shown = false
    private var leaningSince = 0L

    private val make = Runnable { create() }
    private val shut = Runnable { close() }

    private fun came() {
        away = false; opened = false; lost = false
        cameAt = SystemClock.uptimeMillis()
        val now = wayOf(Settings.Global.getString(activity.contentResolver, "glass_wall3d"), picture.scene.clips)
        if (now != way) close()
        way = now
    }

    /** Home is off the screen. The next arrival begins with the still, and with the scene's first frame soon after. */
    fun left() {
        away = true
        hide(0)
        main.removeCallbacks(shut)
        main.postDelayed(shut, AWAY_MS)
    }

    fun lean(x: Float, y: Float) {
        // The filter behind these numbers takes a moment to find out how the phone is held.
        if (leaning && SystemClock.uptimeMillis() - leaningSince > 1_500) player?.lean(x, y)
    }

    private fun update() {
        val allowed = way != Way.Off && !broken && !lost && power?.isPowerSaveMode != true && !reducedMotion(activity)
        when (motionOf(allowed, front, covered, focused, opened, keep)) {
            Motion.Run -> run()
            Motion.Hold -> hold()
            Motion.Off -> { hold(); hide(300) }
        }
    }

    private fun run() {
        main.removeCallbacks(shut)
        val p = player
        if (p == null) {
            // Building a web view takes longer than a frame: not while Home is still arriving.
            main.removeCallbacks(make)
            main.postDelayed(make, if (way == Way.Live) 600 else 50)
        } else if (ready) {
            if (!shown) {
                shown = true
                root?.visibility = View.VISIBLE
                p.view.animate().cancel()
                p.view.alpha = FAINT
                val late = SystemClock.uptimeMillis() - cameAt > LATE_MS
                p.show(if (opened) null else late, keep) { if (shown && player === p) p.view.animate().alpha(1f).setDuration(250) }
            } else p.run(keep)
            if (way == Way.Live && !leaning) { leaningSince = SystemClock.uptimeMillis(); leaning = true }
        }
    }

    private fun hold() {
        main.removeCallbacks(make)
        leaning = false
        player?.halt()
    }

    /** Back to the wallpaper itself, which looks the same if the scene is at rest. */
    private fun hide(ms: Long) {
        val p = player ?: return
        val gone = { root?.visibility = View.GONE; p.sleep() }
        if (!shown || ms == 0L) { p.view.animate().cancel(); p.view.alpha = FAINT; gone() }
        else p.view.animate().alpha(0f).setDuration(ms).withEndAction(gone)
        shown = false
    }

    private fun create() {
        val events = object : MovingPlayer.Events {
            private val mine = turn
            override fun ready() { if (mine == turn) { ready = true; update() } }
            override fun rest() { if (mine == turn) { opened = true; update() } }
            override fun failed(forGood: Boolean) { if (forGood) broken = true else lost = true; if (mine == turn) close() }
        }
        val screen = activity.windowManager.maximumWindowMetrics.bounds
        val (w, h) = activity.resources.displayMetrics.let { wallpaperOutputSize(it.widthPixels, it.heightPixels) }
        val part = shownPart(picture.edit, FULL_W, FULL_H, w, h, screen.width(), screen.height())
        try {
            val p = if (way == Way.Live) WebPlayer(activity, picture.scene, part, screen.width() / 2, screen.height() / 2, events) else ClipPlayer(activity, picture.scene, part, events)
            player = p
            p.view.alpha = FAINT
            if (picture.edit.dim != 0f || picture.edit.warmth != 0f) p.view.setLayerType(View.LAYER_TYPE_HARDWARE, Paint().apply { colorFilter = ColorMatrixColorFilter(picture.edit.colorMatrix()) })
            root = FrameLayout(activity).also {
                it.importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
                it.addView(p.view, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT))
                activity.windowManager.addView(it, behindHome(activity))
            }
        } catch (e: Exception) { // The web view is being updated, or Home's window is on its way out.
            Log.w(TAG, "No moving wallpaper", e)
            lost = true
            close()
        }
    }

    fun close() {
        main.removeCallbacks(make)
        main.removeCallbacks(shut)
        turn++
        leaning = false; ready = false; shown = false
        val p = player
        player = null
        p?.view?.animate()?.cancel()
        root?.let { it.removeAllViews(); if (it.isAttachedToWindow) activity.windowManager.removeViewImmediate(it) }
        root = null
        p?.close()
    }

    private companion object {
        /** This phone can't draw it, or the page has an error: not tried again until Glass starts anew. */
        var broken = false
        /** Drawn, so that it gets its frames, but not to be seen. */
        const val FAINT = 0.01f
        /** The same as for the AI cards: a web view's process holds some 190 MB. */
        const val AWAY_MS = 60_000L
        /** Later than this the entrance is left out: the finished picture has been there for a while. */
        const val LATE_MS = 900L
        const val FULL_W = 1440
        const val FULL_H = 3200
    }
}

/** Between the wallpaper and Home. Home's own window is see-through, so it needs no hole. */
private fun behindHome(activity: Activity) = WindowManager.LayoutParams(
    WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.MATCH_PARENT,
    WindowManager.LayoutParams.TYPE_APPLICATION_MEDIA,
    WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
        WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED,
    PixelFormat.TRANSLUCENT,
).apply {
    token = activity.window.decorView.windowToken
    title = "Glass moving wallpaper"
    layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
    fitInsetsTypes = 0
}

private const val TAG = "GlassMoving"

private abstract class MovingPlayer {
    interface Events {
        fun ready()
        /** The opening is over, the still picture is on the screen. */
        fun rest()
        fun failed(forGood: Boolean)
    }

    abstract val view: View
    /** Starts with the opening ([late]: without its entrance; null: from the still) and calls [then] once there is a frame to see. */
    abstract fun show(late: Boolean?, keep: Boolean, then: () -> Unit)
    abstract fun run(keep: Boolean)
    /** Not a frame and not a timer until the next [run]. */
    abstract fun halt()
    open fun sleep() = Unit
    open fun lean(x: Float, y: Float) = Unit
    abstract fun close()
}

/** An address that can't exist on the internet; every request to it is answered from the app's own files. */
private const val HOST = "moving.invalid"
private val FILE = Regex("/[a-z0-9.]+\\.(html|js|json)")

/** The three.js scene itself. The page gets the app's own files and nothing else: no network, no files of the phone, no way into Glass. */
@SuppressLint("SetJavaScriptEnabled")
private class WebPlayer(context: Context, scene: Moving3d, part: FloatArray, w: Int, h: Int, private val events: Events) : MovingPlayer() {
    private val web = WebView(context)
    override val view: View get() = web

    init {
        OpenWebViews.add(web)
        web.setBackgroundColor(Color.TRANSPARENT)
        web.settings.apply {
            javaScriptEnabled = true
            allowFileAccess = false
            allowContentAccess = false
            blockNetworkLoads = true
            safeBrowsingEnabled = false
            setGeolocationEnabled(false)
        }
        // The page's few words come over the console: that needs no bridge.
        web.webChromeClient = object : WebChromeClient() {
            override fun onConsoleMessage(m: ConsoleMessage): Boolean {
                val said = m.message()
                when {
                    said == "glass3d ready" -> events.ready()
                    said == "glass3d rest" -> events.rest()
                    said == "glass3d lost" -> events.failed(forGood = false)
                    m.messageLevel() == ConsoleMessage.MessageLevel.ERROR -> { Log.w(TAG, said); events.failed(forGood = true) }
                }
                return true
            }
        }
        web.webViewClient = object : WebViewClient() {
            override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest): WebResourceResponse {
                val path = request.url.path.orEmpty()
                val file = if (request.url.host == HOST && FILE.matches(path)) try { context.assets.open(Moving3d.DIR + path) } catch (_: java.io.IOException) { null } else null
                file ?: return WebResourceResponse("text/plain", "utf-8", 404, "Not found", emptyMap(), "".byteInputStream())
                val type = when (path.substringAfterLast('.')) { "html" -> "text/html"; "js" -> "text/javascript"; else -> "application/json" }
                return WebResourceResponse(type, "utf-8", 200, "OK", mapOf("Content-Security-Policy" to "default-src 'self' 'unsafe-inline' data: blob:", "Cache-Control" to "no-store"), file)
            }

            override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest) = true

            // Without this, Android closes Home together with the web view's own process when memory is short.
            override fun onRenderProcessGone(view: WebView, detail: RenderProcessGoneDetail): Boolean { events.failed(forGood = detail.didCrash()); return true }
        }
        web.loadUrl("https://$HOST/index.html#scene=${scene.scene}&tint=${scene.tint}&crop=${part.joinToString(",")}&size=$w,$h")
    }

    override fun show(late: Boolean?, keep: Boolean, then: () -> Unit) {
        web.onResume()
        web.evaluateJavascript((if (late == null) "" else "arrive($late);") + "run($keep)") {
            web.postVisualStateCallback(0, object : WebView.VisualStateCallback() { override fun onComplete(requestId: Long) = then() })
        }
    }

    override fun run(keep: Boolean) = web.evaluateJavascript("run($keep)", null)
    override fun halt() = web.evaluateJavascript("halt()", null)
    override fun sleep() = web.onPause()
    override fun lean(x: Float, y: Float) = web.evaluateJavascript("lean($x,$y)", null)
    override fun close() = OpenWebViews.close(web)
}

/** Videos of the scene: the opening, and an endless one that begins and ends where the opening does. */
private class ClipPlayer(private val context: Context, private val scene: Moving3d, private val part: FloatArray, private val events: Events) : MovingPlayer() {
    override val view = FrameLayout(context)
    private val opening = Clip("open") { atRest = true; events.rest() }
    private var endless: Clip? = null
    private var atRest = false

    init { view.post { events.ready() } }

    override fun show(late: Boolean?, keep: Boolean, then: () -> Unit) {
        if (late != null) {
            atRest = false
            endless?.let { it.halt(); it.view.alpha = 0f }
            opening.rewind()
            opening.onFrame = then
        } else then()
        run(keep)
    }

    override fun run(keep: Boolean) {
        // Made in good time: it takes over in the frame in which the opening ends.
        if (keep && endless == null) endless = Clip("loop", loops = true) { }.also { it.view.alpha = 0f }
        if (!atRest) opening.run() else if (keep) endless?.let { e ->
            if (e.view.alpha < 1f) { e.view.alpha = HIDDEN; e.onFrame = { e.view.alpha = 1f } }
            e.run()
        }
    }

    override fun halt() { opening.halt(); endless?.halt() }
    override fun close() { opening.close(); endless?.close() }

    private inner class Clip(name: String, loops: Boolean = false, private val onEnd: () -> Unit) : TextureView.SurfaceTextureListener {
        val view = TextureView(context)
        /** Called once, with the next frame. */
        var onFrame: (() -> Unit)? = null
        private val media = MediaPlayer()
        private var prepared = false
        private var surface: Surface? = null
        private var running = false

        init {
            view.isOpaque = true
            view.surfaceTextureListener = this
            this@ClipPlayer.view.addView(view, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT))
            context.assets.openFd("${Moving3d.DIR}/${scene.id}_$name.mp4").use { media.setDataSource(it) }
            media.isLooping = loops
            media.setOnPreparedListener { prepared = true; go() }
            media.setOnCompletionListener { running = false; onEnd() }
            media.setOnErrorListener { _, what, extra -> Log.w(TAG, "Clip $name: $what $extra"); events.failed(forGood = false); true }
            media.prepareAsync()
        }

        fun run() { running = true; go() }
        fun halt() { running = false; if (prepared && media.isPlaying) media.pause() }
        fun rewind() { if (prepared) media.seekTo(0, MediaPlayer.SEEK_CLOSEST_SYNC) }
        fun close() { prepared = false; view.surfaceTextureListener = null; media.release(); surface?.release() }
        private fun go() { if (running && prepared && surface != null && !media.isPlaying) media.start() }

        override fun onSurfaceTextureAvailable(texture: SurfaceTexture, width: Int, height: Int) {
            surface = Surface(texture)
            media.setSurface(surface)
            onSurfaceTextureSizeChanged(texture, width, height)
            go()
        }

        /** The clip shows the whole picture; Home may show a part of it. */
        override fun onSurfaceTextureSizeChanged(texture: SurfaceTexture, width: Int, height: Int) = view.setTransform(Matrix().apply {
            setTranslate(-part[0] * width, -part[1] * height)
            postScale(1f / part[2], 1f / part[3])
        })

        override fun onSurfaceTextureUpdated(texture: SurfaceTexture) { if (running) onFrame?.let { onFrame = null; it() } }

        override fun onSurfaceTextureDestroyed(texture: SurfaceTexture): Boolean {
            if (prepared) media.setSurface(null)
            surface?.release()
            surface = null
            return true
        }
    }

    private companion object { const val HIDDEN = 0.01f }
}
