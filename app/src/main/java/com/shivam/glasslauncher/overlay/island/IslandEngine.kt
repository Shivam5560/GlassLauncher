package com.shivam.glasslauncher.overlay.island

import android.content.Context
import android.os.SystemClock
import com.shivam.glasslauncher.overlay.OverlayPrefs
import com.shivam.glasslauncher.overlay.OverlaySettings
import com.shivam.glasslauncher.overlay.notifications.MediaHub
import com.shivam.glasslauncher.overlay.notifications.MediaInfo
import com.shivam.glasslauncher.overlay.notifications.NotifEntry
import com.shivam.glasslauncher.overlay.notifications.NotificationHub
import com.shivam.glasslauncher.overlay.notifications.lockPrivacy
import com.shivam.glasslauncher.overlay.notifications.lockScreenEntries
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/** Everything the island window renders. */
data class IslandUi(
    val slots: IslandSlots = IslandSlots.EMPTY,
    val cameraInUse: Boolean = false,
    val micInUse: Boolean = false,
    val battery: BatteryInfo = BatteryInfo(0, false, null, false),
    val media: MediaInfo? = null,
)

/**
 * Builds the island's activity list from notifications ([IslandClassifier]), the media session,
 * charging and ringer changes, then lets [IslandArbiter] pick the main and split slots. One
 * process-wide instance, shared by whichever window host (accessibility or display overlay) is up.
 */
class IslandEngine private constructor(context: Context) {

    private val ctx = context.applicationContext
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    val signals = IslandSignals(ctx)

    private val _ui = MutableStateFlow(IslandUi())
    val ui: StateFlow<IslandUi> = _ui.asStateFlow()

    /** Ids swiped away this session; kept only while their activity exists. */
    private var dismissed: Set<String> = emptySet()
    private var peeks: List<CardUp> = emptyList()
    /** A call missed while the phone was locked: its card comes once it is unlocked. */
    private var missed: NotifEntry? = null
    /** The activity the user brought forward with a swipe or a tap on the drop; a new one takes the front again. */
    private var front: String? = null
    private var known: Set<String> = emptySet()
    private var live: List<IslandActivity> = emptyList()
    /** The code just copied, and until when the island says so. */
    private var copied: Pair<String, Long>? = null
    private var earbuds: Pair<IslandActivity, Long>? = null
    /** Bluetooth devices connected, with their level; null until the first look round is over. */
    private var devices: Map<String, Int>? = null
    /** A demo activity shown from settings so the user can see and calibrate the island. */
    private var demoUntil = 0L

    /** Next elapsedRealtime at which something on the island expires or needs a refresh; MAX = nothing timed. */
    private val deadline = MutableStateFlow(Long.MAX_VALUE)

    private var users = 0
    private var jobs: List<Job> = emptyList()

    fun acquire() {
        users++
        if (users > 1) return
        signals.start()
        signals.refreshBattery()
        val settings = OverlayPrefs.state(ctx)
        jobs = listOf(
            scope.launch { NotificationHub.entries.collect { recompute() } },
            scope.launch { MediaHub.state.collect { recompute() } },
            scope.launch { pictureInPicture.collect { recompute() } },
            scope.launch { inFront.collect { recompute() } },
            scope.launch { settings.collect { recompute() } },
            scope.launch { signals.batteryInfo.collect { recompute() } },
            scope.launch { signals.pluggedAt.collect { recompute() } },
            scope.launch { signals.ringer.collect { recompute() } },
            scope.launch { signals.cameraInUse.collect { recompute() } },
            scope.launch { signals.micInUse.collect { recompute() } },
            scope.launch {
                NotificationHub.posted.collect { e ->
                    val s = settings.value.island
                    if (!s.enabled || !s.isOn(IslandKind.Peek) || e.packageName in s.quietApps || !IslandClassifier.isPeekCandidate(e, ctx.packageName, s::isOn)) return@collect
                    if (signals.interactive.value && !signals.locked.value) popUp(e)
                    else if (Cards.isMissedCall(e)) missed = e
                }
            },
            scope.launch {
                combine(signals.interactive, signals.locked) { on, locked -> on && !locked }.distinctUntilChanged().collect { open ->
                    val call = missed?.takeIf { open } ?: return@collect
                    missed = null
                    if (NotificationHub.entries.value.any { it.key == call.key }) popUp(call)
                }
            },
            scope.launch {
                val since = SystemClock.elapsedRealtime()
                com.shivam.glasslauncher.widgets.BatteryRepository.bluetooth(ctx).collect { list ->
                    val before = devices
                    devices = list.associate { it.address to it.percent }
                    // What was connected before Glass started answers within the first seconds; that is no news.
                    if (before == null || SystemClock.elapsedRealtime() - since < 5_000) return@collect
                    val news = list.firstOrNull { d -> before[d.address].let { it == null || it > LOW_EARBUDS && d.percent <= LOW_EARBUDS } } ?: return@collect
                    val now = SystemClock.elapsedRealtime()
                    earbuds = IslandActivity("earbuds:$now", IslandKind.Earbuds, System.currentTimeMillis(), IslandContent.Earbuds(news.name, news.percent)) to now + EARBUDS_MS
                    recompute()
                }
            },
            // Ticker: wakes only at the next expiry (peek, ringer, charging, paused music, demo) instead
            // of every second; with nothing timed on the island it doesn't run at all.
            scope.launch { combine(settings, signals.interactive, signals.locked) { p, i, l -> Triple(p.island.enabled, i, l) }.distinctUntilChanged().collect { recompute() } },
            scope.launch {
                deadline.collectLatest { at ->
                    if (at == Long.MAX_VALUE) return@collectLatest
                    delay((at - SystemClock.elapsedRealtime() + 1).coerceAtLeast(1))
                    if (chargingVisible(SystemClock.elapsedRealtime())) signals.refreshBattery()
                    recompute()
                }
            },
        )
    }

    fun release() {
        users = (users - 1).coerceAtLeast(0)
        if (users > 0) return
        jobs.forEach { it.cancel() }
        jobs = emptyList()
        devices = null
        signals.stop()
    }

    private fun popUp(e: NotifEntry) {
        val s = OverlayPrefs.state(ctx).value.island
        val now = SystemClock.elapsedRealtime()
        // A missed call has two buttons to find: it gets the longest reading time.
        val seconds = if (Cards.isMissedCall(e)) 15 else s.peekSeconds.coerceIn(4, 15)
        peeks = Cards.add(peeks, e, now, System.currentTimeMillis(), seconds, Cards.isImportant(e, s.importantPeople))
        recompute()
    }

    /** The user has a card in hand ([id]), or has let go of it (null): meanwhile it stays, and nothing comes over it. */
    fun hold(id: String?) {
        peeks = Cards.release(peeks, SystemClock.elapsedRealtime()).let { if (id == null) it else Cards.hold(it, id) }
        recompute()
    }

    /** Torch, timer and recorder under the empty pill. */
    fun showQuick() {
        peeks = peeks + CardUp(IslandActivity("quick", IslandKind.Quick, System.currentTimeMillis(), IslandContent.Quick), SystemClock.elapsedRealtime() + QUICK_MS, "quick")
        recompute()
    }

    fun dismiss(id: String) {
        val key = live.firstOrNull { it.id == id }?.dismissKey ?: id
        dismissed = IslandReducer.reduce(IslandState(dismissed = dismissed), IslandEvent.Dismiss(key)).dismissed
        peeks = peeks.filterNot { it.activity.id == id }
        recompute()
    }

    /** Puts a running activity in the main place; the others follow round. */
    fun bringForward(id: String) {
        front = id
        recompute()
    }

    /** Copies a one-time code. Marked as sensitive, so Android's own clipboard card shows dots; the message itself stays. */
    fun copyCode(a: IslandActivity) {
        val code = (a.content as? IslandContent.Code)?.code?.ifEmpty { null } ?: return
        val clip = android.content.ClipData.newPlainText("Code", code)
        clip.description.extras = android.os.PersistableBundle().apply { putBoolean("android.content.extra.IS_SENSITIVE", true) }
        try { ctx.getSystemService(android.content.ClipboardManager::class.java)?.setPrimaryClip(clip) ?: return } catch (_: RuntimeException) { return }
        copied = a.id to SystemClock.elapsedRealtime() + COPIED_MS
        recompute()
        scope.launch { delay(COPIED_MS); if (copied?.first == a.id) copied = null; dismiss(a.id) }
    }

    fun showDemo() {
        demoUntil = SystemClock.elapsedRealtime() + 5000
        recompute()
    }

    fun showNotificationDemo() {
        val now = SystemClock.elapsedRealtime()
        peeks = peeks.filterNot { it.chat == "demo" } + CardUp(IslandActivity("demo-notification", IslandKind.Peek, System.currentTimeMillis(),
            IslandContent.Peek("Glass Launcher", "A little more space for what matters", "Your notification stays below the camera, with a clear title and room to read."),
            sourcePackage = ctx.packageName), now + 10_000L, "demo")
        recompute()
    }

    /** App whose picture-in-picture window is on screen; only the accessibility service can see it. */
    val pictureInPicture = MutableStateFlow<String?>(null)

    /** The app the user looks at; only the accessibility service can see it. */
    val inFront = MutableStateFlow<String?>(null)
    /** Key of the call whose full screen Glass has opened. */
    var openedCall: String? = null

    private fun chargingVisible(now: Long): Boolean {
        val plugged = signals.pluggedAt.value
        return plugged > 0 && now - plugged < CHARGING_MS && signals.batteryInfo.value.charging
    }

    private fun recompute() {
        val now = SystemClock.elapsedRealtime()
        val settings: OverlaySettings = OverlayPrefs.state(ctx).value
        val island = settings.island
        if (!island.enabled || !signals.interactive.value) {
            peeks = emptyList()
            deadline.value = Long.MAX_VALUE
            _ui.value = IslandUi(battery = signals.batteryInfo.value)
            return
        }
        // Locked: live activities (music, calls, timers) stay; message previews never show.
        if (signals.locked.value) peeks = emptyList()
        val list = ArrayList<IslandActivity>()

        val entries = NotificationHub.entries.value
        val locked = signals.locked.value
        // Locked, another app's live update shows what Android would show of it there.
        val safe by lazy(LazyThreadSafetyMode.NONE) { lockScreenEntries(entries, lockPrivacy(ctx)).associateBy { it.key } }
        val wall = System.currentTimeMillis()
        var codeEnds: Long? = null
        entries.forEach { e: NotifEntry ->
            var a = IslandClassifier.classify(e) ?: return@forEach
            if (island.onePopUp && com.shivam.glasslauncher.overlay.PopUps.onItsOwnScreen(a.kind, a.sourcePackage, inFront.value, e.key == openedCall, locked)) return@forEach
            if (a.kind == IslandKind.Code) {
                val left = e.postTime + CODE_MS - wall
                if (left !in 1..CODE_MS) return@forEach
                codeEnds = minOf(codeEnds ?: Long.MAX_VALUE, now + left)
                if (copied?.first == a.id) a = a.copy(content = (a.content as IslandContent.Code).copy(copied = true))
            }
            if (locked && a.kind == IslandKind.Live) a = safe[e.key]?.let(IslandClassifier::classify) ?: return@forEach
            list.add(if (locked) a.withoutSecrets() else a)
        }
        earbuds?.let { (a, until) -> if (until > now) list.add(a) else earbuds = null }

        val media = MediaHub.state.value
        if (media != null && showsMedia(media.packageName, media.playing, media.lastPlayingAt, now, pictureInPicture.value)) {
            list.add(
                IslandActivity(
                    id = "music:${media.packageName}",
                    kind = IslandKind.Music,
                    since = media.lastPlayingAt,
                    content = IslandContent.Music(media.title, media.artist, media.playing),
                    sourcePackage = media.packageName,
                ),
            )
        }

        val battery = signals.batteryInfo.value
        if (chargingVisible(now)) {
            list.add(IslandActivity("charging:${signals.pluggedAt.value}", IslandKind.Charging, signals.pluggedAt.value, IslandContent.Charging(battery.level, battery.watts)))
        }
        signals.ringer.value?.let { (mode, at) ->
            // It would cover an answer being written.
            if (now - at < RINGER_MS && peeks.none { it.held }) list.add(IslandActivity("ringer:$at", IslandKind.Ringer, at, IslandContent.Ringer(mode)))
        }
        peeks = peeks.filter { it.until >= now }
        Cards.shown(peeks).forEach { list.add(it.activity) }
        if (demoUntil > now) {
            list.add(IslandActivity("demo", IslandKind.Charging, now, IslandContent.Charging(battery.level, battery.watts)))
        }

        deadline.value = nextDeadline(
            now = now,
            peekExpiries = peeks.map { it.until },
            ringerAt = signals.ringer.value?.second,
            chargingVisible = chargingVisible(now),
            pluggedAt = signals.pluggedAt.value,
            pausedMusicAt = media?.takeIf { !it.playing && it.lastPlayingAt > 0 }?.lastPlayingAt,
            demoUntil = demoUntil,
            others = listOfNotNull(codeEnds, earbuds?.second),
        )

        val running = list.filterNot { it.kind.transient }.mapTo(HashSet()) { it.id }
        if (running.any { it !in known }) front = null
        known = running
        val state = IslandReducer.reduce(IslandState(dismissed = dismissed), IslandEvent.Sync(list))
        dismissed = state.dismissed
        live = list
        val slots = if (island.enabled) {
            IslandArbiter.resolve(state.activities, enabled = { island.isOn(it) || it == IslandKind.Charging && demoUntil > now }, dismissed = dismissed, front = front)
        } else IslandSlots.EMPTY
        _ui.value = IslandUi(
            slots = slots,
            cameraInUse = island.privacyDots && signals.cameraInUse.value,
            micInUse = island.privacyDots && signals.micInUse.value,
            battery = battery,
            media = media,
        )
    }

    companion object {
        const val RINGER_MS = 2200L
        const val CHARGING_MS = 6000L
        const val PAUSED_MUSIC_MS = 60_000L
        /** How long a one-time code stays; most are worthless by then. */
        const val CODE_MS = 5 * 60_000L
        const val COPIED_MS = 1600L
        const val EARBUDS_MS = 5000L
        const val QUICK_MS = 8000L
        const val LOW_EARBUDS = 20

        /**
         * A video in a picture-in-picture window is on screen already; its moving bars on the island only took time from it
         * (up to 30 drawings a second, seen in a Netflix trace on a Turbo 5, 2026-12-28).
         */
        fun showsMedia(pkg: String, playing: Boolean, lastPlayingAt: Long, now: Long, pictureInPicture: String?): Boolean =
            pkg != pictureInPicture && (playing || (lastPlayingAt > 0 && now - lastPlayingAt < PAUSED_MUSIC_MS))

        /** Earliest future moment the island must recompute; charging refreshes its watts every second. */
        fun nextDeadline(now: Long, peekExpiries: List<Long>, ringerAt: Long?, chargingVisible: Boolean, pluggedAt: Long, pausedMusicAt: Long?, demoUntil: Long, others: List<Long> = emptyList()): Long =
            listOfNotNull(
                peekExpiries.minOrNull(),
                ringerAt?.plus(RINGER_MS),
                if (chargingVisible) minOf(now + 1000, pluggedAt + CHARGING_MS) else null,
                pausedMusicAt?.plus(PAUSED_MUSIC_MS),
                demoUntil,
            ).plus(others).filter { it > now }.minOrNull() ?: Long.MAX_VALUE

        @Volatile private var instance: IslandEngine? = null

        fun get(context: Context): IslandEngine = instance ?: synchronized(this) {
            instance ?: IslandEngine(context).also { instance = it }
        }
    }
}
