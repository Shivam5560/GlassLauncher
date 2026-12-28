package com.shivam.glasslauncher.widgets

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.util.AtomicFile
import android.util.Log
import android.view.MotionEvent
import android.view.ViewConfiguration
import android.webkit.RenderProcessGoneDetail
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.FrameLayout
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.shivam.glasslauncher.ui.glass.GlassShape
import com.shivam.glasslauncher.ui.glass.GlassText
import com.shivam.glasslauncher.ui.glass.GlassType
import com.shivam.glasslauncher.ui.glass.LocalGlassStyle
import com.shivam.glasslauncher.ui.home.ownsVerticalScroll
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import java.util.concurrent.TimeUnit
import kotlin.math.abs
import kotlin.math.hypot

/**
 * The files of "One AI idea a day": a public repository to which a scheduled Claude task adds one day each
 * night. `feed.json` names every file with its SHA-256; what is missing or different is downloaded to
 * `files/course/`, so the tile works offline. No account, key or cookie is involved.
 */
object CourseFeed {
    private const val TAG = "GlassCourse"
    private const val BASE = "https://raw.githubusercontent.com/Shivam5560/one-ai-idea-a-day/main/"
    private const val FEED = "feed.json"
    private const val WORK = "glass-course"
    private const val MAX_BYTES = 4_000_000
    private val STALE_MS = TimeUnit.MINUTES.toMillis(30)

    /** One folder deep at the most, and never starting with a dot: a path can't leave the course folder. */
    private val PATH = Regex("(?:[a-z]+/)?[a-z0-9][a-z0-9.-]*\\.(?:html|js|css|woff2)")
    private val HASH = Regex("[0-9a-f]{64}")

    private val lock = Mutex()
    private val _version = MutableStateFlow(0L)

    /** Changes when the files do; 0 until the first download is complete. */
    val version: StateFlow<Long> = _version

    private fun dir(context: Context) = File(context.filesDir, "course")

    fun file(context: Context, path: String): File? = if (PATH.matches(path)) File(dir(context), path).takeIf { it.isFile } else null

    internal fun parse(json: String): Map<String, String> {
        val o = JSONObject(json).getJSONObject("files")
        val files = o.keys().asSequence().associateWith { o.getString(it) }
        require("index.html" in files && files.all { (p, h) -> PATH.matches(p) && HASH.matches(h) }) { "Unexpected feed" }
        return files
    }

    /** The list of open days comes last: a download that stops half-way never opens a day that isn't there. */
    internal fun order(paths: Collection<String>): List<String> = paths.sortedBy { if (it == "course.js") 2 else if ('/' in it) 0 else 1 }

    /** Downloads what is new, unless that was done a short while ago. */
    suspend fun refresh(context: Context, force: Boolean = false): Boolean = lock.withLock {
        withContext(Dispatchers.IO) {
            val feed = File(dir(context), FEED)
            if (_version.value == 0L && feed.exists()) _version.value = feed.lastModified()
            if (!force && feed.exists() && System.currentTimeMillis() - feed.lastModified() in 0 until STALE_MS) return@withContext true
            try {
                val json = get(FEED)
                var changed = _version.value == 0L
                val files = parse(String(json))
                for (path in order(files.keys)) {
                    val f = File(dir(context), path)
                    if (f.isFile && sha(f.readBytes()) == files[path]) continue
                    val bytes = get(path)
                    if (sha(bytes) != files[path]) throw IOException("$path does not match the feed")
                    write(f, bytes)
                    changed = true
                }
                write(feed, json)
                if (changed) _version.value = feed.lastModified()
                true
            } catch (e: Exception) {
                Log.w(TAG, "Course not refreshed: ${e.message}")
                false
            }
        }
    }

    /** Four times a day, like the weather: a new day is on the phone long before its date. */
    fun schedule(context: Context) {
        val request = PeriodicWorkRequestBuilder<CourseWorker>(6, TimeUnit.HOURS)
            .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()).build()
        WorkManager.getInstance(context).enqueueUniquePeriodicWork(WORK, ExistingPeriodicWorkPolicy.KEEP, request)
    }

    fun cancel(context: Context) { WorkManager.getInstance(context).cancelUniqueWork(WORK) }

    private fun write(f: File, bytes: ByteArray) {
        f.parentFile?.mkdirs()
        val a = AtomicFile(f)
        val out = a.startWrite()
        try { out.write(bytes); a.finishWrite(out) } catch (e: IOException) { a.failWrite(out); throw e }
    }

    private fun sha(b: ByteArray) = MessageDigest.getInstance("SHA-256").digest(b).joinToString("") { "%02x".format(it) }

    private fun get(path: String): ByteArray {
        val conn = URL(BASE + path).openConnection() as HttpURLConnection
        conn.connectTimeout = 10_000
        conn.readTimeout = 15_000
        try {
            if (conn.responseCode != 200) throw IOException("HTTP ${conn.responseCode} for $path")
            return conn.inputStream.use { readUpTo(it, MAX_BYTES) ?: throw IOException("$path is too large") }
        } finally {
            conn.disconnect()
        }
    }
}

class CourseWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val state = WidgetRepository.get(applicationContext).state.filterNotNull().first()
        if (state.instances.values.none { it.kind == WidgetKind.COURSE }) { CourseFeed.cancel(applicationContext); return Result.success() }
        return if (CourseFeed.refresh(applicationContext, force = true)) Result.success() else Result.retry()
    }
}

/** A full page of animated cards on one AI topic, a new one each day. Swipe up and down; sideways turns Home's pages. */
@Composable
fun CourseWidget(inst: WidgetInstance, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val live = !inst.id.startsWith(PREVIEW_PREFIX)
    val version by CourseFeed.version.collectAsState()
    if (live) {
        LaunchedEffect(Unit) { CourseFeed.schedule(context) }
        com.shivam.glasslauncher.ui.glass.ResumedLoop(Unit) { while (true) { CourseFeed.refresh(context); kotlinx.coroutines.delay(30 * 60_000L) } }
    }
    // The cards fill the glass and leave only its lit rim, like a blended app widget.
    WidgetFrame(modifier, padding = 1.dp) {
        Box(Modifier.fillMaxSize().clip(GlassShape((LocalGlassStyle.current.widgetCornerRadius - 1f).coerceAtLeast(0f).dp, 2f))) {
            Column(Modifier.fillMaxSize().padding(20.dp), verticalArrangement = Arrangement.Center) {
                GlassText("One AI idea a day", style = GlassType.Title)
                Spacer(Modifier.height(6.dp))
                GlassText(
                    if (!live || version > 0L) "A new stack of cards every day. Swipe up for the next card." else "The cards arrive with the first internet connection.",
                    style = GlassType.Callout, secondary = true,
                )
            }
            if (live && version > 0L) CoursePage(version)
        }
    }
}

@Composable
private fun CoursePage(version: Long) {
    val context = LocalContext.current
    val host = remember { CourseHost(context) }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    // Straight from the lifecycle, not through composition: that stands still as soon as another app is in front.
    DisposableEffect(lifecycle) {
        val observer = LifecycleEventObserver { _, e ->
            if (e == Lifecycle.Event.ON_RESUME) host.resumed = true else if (e == Lifecycle.Event.ON_PAUSE) host.resumed = false
        }
        lifecycle.addObserver(observer)
        onDispose { lifecycle.removeObserver(observer); host.close() }
    }
    AndroidView(
        factory = { host },
        update = { it.version = version },
        modifier = Modifier.fillMaxSize().ownsVerticalScroll()
            .onGloballyPositioned { host.inView = it.size.width > 0 && it.boundsInWindow().width >= it.size.width * 0.95f },
    )
}

/** Holds the web view only while its page is in view: it sleeps as soon as the page leaves and is given back a minute later. */
private class CourseHost(context: Context) : FrameLayout(context) {
    private var web: WebView? = null
    private var loaded = 0L
    /** New files wait until the page comes into view again: cards never change under the reader's eyes. */
    var version = 0L
        set(v) { field = v; if (web == null) update() }
    var inView = false
        set(v) { if (field != v) { field = v; update() } }
    var resumed = false
        set(v) { if (field != v) { field = v; update() } }

    private val open = Runnable { wake() }
    private val shut = Runnable { close() }

    private fun update() {
        removeCallbacks(open)
        if (inView && resumed) {
            removeCallbacks(shut)
            // Once the swipe has landed: building a web view takes longer than a frame.
            if (web == null || loaded != version) postDelayed(open, 120) else web?.onResume()
        } else if (web != null) {
            web?.onPause()
            removeCallbacks(shut)
            postDelayed(shut, AWAY_MS)
        }
    }

    private fun wake() {
        if (web != null && loaded != version) close()
        if (web == null) {
            loaded = version
            web = try { courseWebView(context, onGone = ::close).also { addView(it, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT)) } }
            catch (e: Exception) { Log.w("GlassCourse", "No web view", e); null } // being updated by the Play Store
            web?.let(OpenWebViews::add)
        }
        web?.onResume()
    }

    fun close() {
        removeCallbacks(open)
        removeCallbacks(shut)
        web?.let { removeView(it); OpenWebViews.close(it) }
        web = null
    }

    private companion object { const val AWAY_MS = 60_000L }
}

/** The AI cards and the moving wallpaper share one process, which newer web views keep (some 190 MB) after destroy(): the last one ends it. */
internal object OpenWebViews {
    private val open = mutableSetOf<WebView>()
    fun add(web: WebView) { open += web }
    fun close(web: WebView) {
        open -= web
        if (open.isEmpty()) web.webViewRenderProcess?.terminate()
        web.destroy()
    }
}

/** An address that can't exist on the internet; every request to it is answered from the course folder. */
private const val COURSE_HOST = "course.invalid"

/** Shows the course and nothing else: only downloaded files, no network, no files of the phone, no way into Glass. */
@SuppressLint("SetJavaScriptEnabled")
private fun courseWebView(context: Context, onGone: () -> Unit): WebView = object : WebView(context) {
    private val slop = ViewConfiguration.get(context).scaledTouchSlop
    private var x = 0f
    private var y = 0f
    private var decided = false

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(e: MotionEvent): Boolean {
        if (e.actionMasked == MotionEvent.ACTION_DOWN) { x = e.x; y = e.y; decided = false }
        if (e.actionMasked == MotionEvent.ACTION_MOVE && !decided && hypot(e.x - x, e.y - y) > slop) {
            decided = true
            // The same line between a flat and a steep swipe as on the rest of Home; a steep one stays with the cards.
            if (abs(e.y - y) >= abs(e.x - x) * 0.6f) parent?.requestDisallowInterceptTouchEvent(true)
        }
        return super.onTouchEvent(e)
    }
}.apply {
    setBackgroundColor(Color.TRANSPARENT)
    alpha = 0f
    isVerticalScrollBarEnabled = false
    isHorizontalScrollBarEnabled = false
    overScrollMode = WebView.OVER_SCROLL_NEVER
    // A long press belongs to the widget menu.
    isHapticFeedbackEnabled = false
    setOnLongClickListener { true }
    settings.apply {
        javaScriptEnabled = true
        domStorageEnabled = true // the card you stopped at
        allowFileAccess = false
        allowContentAccess = false
        blockNetworkLoads = true
        safeBrowsingEnabled = false
        setGeolocationEnabled(false)
        // ponytail: the cards are drawings with large type, laid out for this size; larger system text would push words out of them.
        textZoom = 100
    }
    webViewClient = object : WebViewClient() {
        // Fades in with today's cards drawn: before that, the page shows its unfinished parts for a moment.
        override fun onPageFinished(view: WebView, url: String) {
            view.postVisualStateCallback(0, object : WebView.VisualStateCallback() {
                override fun onComplete(requestId: Long) { view.animate().alpha(1f).setDuration(200) }
            })
        }

        override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest): WebResourceResponse {
            val url = request.url
            val f = if (url.host == COURSE_HOST) CourseFeed.file(context, url.path.orEmpty().removePrefix("/")) else null
            f ?: return WebResourceResponse("text/plain", "utf-8", 404, "Not found", emptyMap(), "".byteInputStream())
            val type = when (f.extension) { "html" -> "text/html"; "js" -> "text/javascript"; "css" -> "text/css"; else -> "font/woff2" }
            val headers = mapOf("Content-Security-Policy" to "default-src 'self' 'unsafe-inline' data: blob:", "Cache-Control" to "no-store")
            return WebResourceResponse(type, if (type == "font/woff2") null else "utf-8", 200, "OK", headers, f.inputStream())
        }

        override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
            if (request.url.host == COURSE_HOST) return false
            if (request.url.scheme == "https" && request.hasGesture()) {
                try { context.startActivity(Intent(Intent.ACTION_VIEW, request.url).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) } catch (e: Exception) { Log.w("GlassCourse", "No app for the link") }
            }
            return true
        }

        // Without this, Android closes Home together with the web view's own process when memory is short.
        override fun onRenderProcessGone(view: WebView, detail: RenderProcessGoneDetail): Boolean { onGone(); return true }
    }
    loadUrl("https://$COURSE_HOST/index.html?tile")
}

/** All of [input], or null if it is longer than [max] bytes. (InputStream.readNBytes needs Android 13.) */
internal fun readUpTo(input: java.io.InputStream, max: Int): ByteArray? {
    val out = java.io.ByteArrayOutputStream()
    val buffer = ByteArray(8192)
    while (true) {
        val n = input.read(buffer)
        if (n < 0) return out.toByteArray()
        if (out.size() + n > max) return null
        out.write(buffer, 0, n)
    }
}
