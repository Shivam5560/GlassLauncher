package com.shivam.glasslauncher.overlay.notifications

import android.app.ActivityOptions
import android.app.Notification
import android.app.PendingIntent
import android.app.RemoteInput
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import android.util.Log
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.concurrent.ConcurrentHashMap

/**
 * Live view of the active notifications for the Notification Center and the island, fed by the
 * launcher's NotificationListenerService (BadgeListenerService). Also performs the actions the
 * listener is allowed to: dismiss, open, run action buttons and inline replies via RemoteInput.
 */
object NotificationHub {

    private const val TAG = "GlassNotifications"

    private val _entries = MutableStateFlow<List<NotifEntry>>(emptyList())
    val entries: StateFlow<List<NotifEntry>> = _entries.asStateFlow()

    private val _connected = MutableStateFlow(false)
    /** True while notification access is granted and the listener is bound. */
    val connected: StateFlow<Boolean> = _connected.asStateFlow()

    private val _posted = MutableSharedFlow<NotifEntry>(extraBufferCapacity = 16)
    /** Notifications that just arrived (not updates of an existing key), for the island peek. */
    val posted: SharedFlow<NotifEntry> = _posted.asSharedFlow()

    private val _interruptionFilter = MutableStateFlow(NotificationListenerService.INTERRUPTION_FILTER_UNKNOWN)
    val interruptionFilter: StateFlow<Int> = _interruptionFilter.asStateFlow()

    @Volatile private var listener: NotificationListenerService? = null
    private val raw = ConcurrentHashMap<String, StatusBarNotification>()
    private val labels = ConcurrentHashMap<String, String>()

    /** What each running order said so far, by [liveId]. Only in memory: a restart of Glass begins a new list. */
    private val updates = ConcurrentHashMap<String, List<LiveUpdate>>()

    fun updates(e: NotifEntry): List<LiveUpdate> = updates[e.liveId].orEmpty()

    /** Codes and PINs never get into the list. */
    private fun note(e: NotifEntry) {
        val b = (if (e.isMedia || e.isGroupSummary) null else liveBlock(withoutCodes(e))) ?: return
        updates[e.liveId] = LiveLog.add(updates(e), b, e.postTime)
        if (updates.size > 40) updates.minByOrNull { it.value.lastOrNull()?.at ?: 0L }?.let { updates.remove(it.key) }
    }

    // --- fed by BadgeListenerService ---

    fun onConnected(service: NotificationListenerService) {
        listener = service
        loadHidden(service)
        _connected.value = true
        _interruptionFilter.value = try { service.currentInterruptionFilter } catch (e: Exception) { NotificationListenerService.INTERRUPTION_FILTER_UNKNOWN }
        refreshAll(service)
    }

    fun onDisconnected(service: NotificationListenerService) {
        if (listener !== service) return
        listener = null
        _connected.value = false
        raw.clear()
        _entries.value = emptyList()
    }

    fun onPosted(service: NotificationListenerService, sbn: StatusBarNotification, ranking: NotificationListenerService.RankingMap?) {
        val isNew = !raw.containsKey(sbn.key)
        val before = _entries.value.firstOrNull { it.key == sbn.key }
        raw[sbn.key] = sbn
        val entry = parse(service, sbn, ranking).also(::note)
        val shown = !isHidden(entry)
        _entries.value = _entries.value.filterNot { it.key == sbn.key } + listOfNotNull(entry.takeIf { shown })
        val once = sbn.notification.flags and Notification.FLAG_ONLY_ALERT_ONCE != 0
        if (shown && (isNew || com.shivam.glasslauncher.overlay.PopUps.alerts(before, entry, once))) _posted.tryEmit(entry)
    }

    fun onRemoved(sbn: StatusBarNotification) {
        raw.remove(sbn.key)
        _entries.value = _entries.value.filterNot { it.key == sbn.key }
    }

    /** Channel/privacy changes can arrive without a new notification being posted. */
    fun onRankingUpdated(service: NotificationListenerService, ranking: NotificationListenerService.RankingMap) {
        if (listener !== service) return
        _entries.value = raw.values.toList().map { parse(service, it, ranking) }.filterNot(::isHidden)
    }

    /** Settings → Preview: a made-up ride that arrives within half a minute. */
    fun previewTrip(context: Context) {
        val key = "glass-trip-preview"
        val rides = listOf("com.rapido.passenger", "com.ubercab", "in.swiggy.android", "com.application.zomato")
        val pkg = rides.firstOrNull { label(context, it) != it } ?: context.packageName
        _entries.value = _entries.value.filterNot { it.key == key }
        updates.remove(key)
        kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.Dispatchers.Main.immediate).launch {
            for (left in 4 downTo 0) {
                val e = NotifEntry(
                    key, pkg, label(context, pkg), if (left > 0) "Captain is on the way" else "Captain has arrived",
                    if (left > 0) "$left min away · White hatchback" else "Meet at your pickup point", System.currentTimeMillis(), isOngoing = true, isClearable = false,
                )
                note(e)
                if (left < 4 && _entries.value.none { it.key == key }) return@launch
                _entries.value = _entries.value.filterNot { it.key == key } + e
                kotlinx.coroutines.delay(7_000)
            }
            _entries.value = _entries.value.filterNot { it.key == key }
        }
    }

    /** For the `performance` build's SampleReceiver; nothing in the shipped app calls it, so R8 drops it. */
    fun sample(e: NotifEntry?) {
        if (e == null) updates.clear() else note(e)
        _entries.value = _entries.value.filterNot { it.key.startsWith("sample") && (e == null || it.key == e.key) } + listOfNotNull(e)
        e?.let(_posted::tryEmit)
    }

    fun onInterruptionFilterChanged(filter: Int) { _interruptionFilter.value = filter }

    private fun refreshAll(service: NotificationListenerService) {
        val active = try { service.activeNotifications } catch (e: Exception) { null } ?: return
        val ranking = try { service.currentRanking } catch (e: Exception) { null }
        raw.clear()
        active.forEach { raw[it.key] = it }
        // Forget hides for notifications that are gone, so the saved list can't grow forever.
        val live = _hidden.value.filterKeys { raw.containsKey(it) }
        if (live.size != _hidden.value.size) setHidden(live)
        _entries.value = active.map { parse(service, it, ranking).also(::note) }.filterNot(::isHidden)
    }

    private val systemApps = ConcurrentHashMap<String, Boolean>()

    private fun isSystemApp(context: Context, pkg: String): Boolean = systemApps.getOrPut(pkg) {
        try {
            context.packageManager.getApplicationInfo(pkg, 0).flags and android.content.pm.ApplicationInfo.FLAG_SYSTEM != 0
        } catch (e: Exception) { pkg == "android" }
    }

    fun label(context: Context, pkg: String): String = labels.getOrPut(pkg) {
        try {
            val pm = context.packageManager
            @Suppress("DEPRECATION")
            pm.getApplicationLabel(pm.getApplicationInfo(pkg, 0)).toString()
        } catch (e: Exception) { pkg }
    }

    private fun parse(context: Context, sbn: StatusBarNotification, rankingMap: NotificationListenerService.RankingMap?): NotifEntry {
        val n = sbn.notification
        val x = n.extras ?: Bundle.EMPTY
        val template = x.getString(Notification.EXTRA_TEMPLATE)?.substringAfterLast('$')?.substringAfterLast('.')
        val message = lastMessage(x)
        val text = x.getCharSequence(Notification.EXTRA_BIG_TEXT)?.toString()?.takeIf { it.isNotBlank() }
            ?: x.getCharSequence(Notification.EXTRA_TEXT)?.toString()
            ?: message?.second
            ?: ""
        val name = (x.getCharSequence(Notification.EXTRA_TITLE_BIG) ?: x.getCharSequence(Notification.EXTRA_TITLE))?.toString().orEmpty()
        // iOS puts the sender first and the chat under it; Android's title runs them together ("Family: Mum").
        val chat = if (template == "MessagingStyle") chatName(x.getCharSequence(Notification.EXTRA_CONVERSATION_TITLE)?.toString().orEmpty()) else ""
        val title = message?.first?.takeIf { template == "MessagingStyle" && it.isNotBlank() } ?: name
        val photo = n.getLargeIcon() != null
        val personal = template == "MessagingStyle" || n.category in PERSONAL
        val ranking = rankingMap?.let { map ->
            val value = NotificationListenerService.Ranking()
            try { value.takeIf { map.getRanking(sbn.key, it) } } catch (_: RuntimeException) { null }
        }
        val importance = ranking?.importance ?: 3
        val visibilityOverride = try { ranking?.lockscreenVisibilityOverride } catch (_: RuntimeException) { null }
        val channelVisibility = try { ranking?.channel?.lockscreenVisibility } catch (_: RuntimeException) { null }
        // ProgressStyle (Android 16): the track is made of pieces, and its stops are points on it. compileSdk 35 has no names for these.
        val pieces = lengths(x, "android.progressSegments", "length")
        val progressMax = x.getInt(Notification.EXTRA_PROGRESS_MAX, 0).takeIf { it > 0 } ?: pieces.sum()
        val points = lengths(x, "android.progressPoints", "position").ifEmpty { if (pieces.size > 1) pieces.runningReduce(Int::plus).dropLast(1) else emptyList() }
        return NotifEntry(
            key = sbn.key,
            packageName = sbn.packageName,
            appLabel = label(context, sbn.packageName),
            title = title,
            subtitle = chat.takeIf { it != title }.orEmpty(),
            conversation = if (template == "MessagingStyle") n.shortcutId ?: chat.ifBlank { title } else null,
            artwork = when {
                photo && personal -> NotifArtwork.Avatar
                photo || picture(x) != null -> NotifArtwork.Thumbnail
                else -> NotifArtwork.None
            },
            text = text,
            postTime = sbn.postTime,
            subText = x.getCharSequence(Notification.EXTRA_SUB_TEXT)?.toString().orEmpty(),
            critical = x.getCharSequence("android.shortCriticalText")?.toString().orEmpty(),
            groupKey = sbn.groupKey,
            isGroupSummary = n.flags and Notification.FLAG_GROUP_SUMMARY != 0,
            isOngoing = sbn.isOngoing,
            isClearable = sbn.isClearable,
            isService = n.flags and Notification.FLAG_FOREGROUND_SERVICE != 0,
            category = n.category,
            progress = x.getInt(Notification.EXTRA_PROGRESS, 0),
            progressMax = progressMax,
            progressIndeterminate = x.getBoolean(Notification.EXTRA_PROGRESS_INDETERMINATE, false),
            usesChronometer = x.getBoolean(Notification.EXTRA_SHOW_CHRONOMETER, false),
            chronometerCountDown = x.getBoolean(Notification.EXTRA_CHRONOMETER_COUNT_DOWN, false),
            whenTime = n.`when`,
            template = template,
            callType = x.getInt(Notification.EXTRA_CALL_TYPE, 0),
            hasFullScreenIntent = n.fullScreenIntent != null,
            isMedia = x.containsKey(Notification.EXTRA_MEDIA_SESSION) || template == "MediaStyle" || template == "DecoratedMediaCustomViewStyle",
            importance = importance,
            channelId = n.channelId,
            visibility = effectiveLockScreenVisibility(n.visibility, visibilityOverride, channelVisibility),
            isSystem = isSystemApp(context, sbn.packageName),
            publicTitle = n.publicVersion?.extras?.getCharSequence(Notification.EXTRA_TITLE)?.toString().orEmpty(),
            publicText = n.publicVersion?.extras?.getCharSequence(Notification.EXTRA_TEXT)?.toString().orEmpty(),
            actions = n.actions.orEmpty().mapIndexed { i, a ->
                NotifAction(i, a.title?.toString().orEmpty(), a.remoteInputs?.any { it.allowFreeFormInput } == true, a.semanticAction)
            }.filter { it.title.isNotBlank() },
            isLiveUpdate = x.getBoolean("android.requestPromotedOngoing", false) || n.flags and FLAG_PROMOTED_ONGOING != 0 || template == "ProgressStyle",
            steps = if (progressMax > 0) points.map { (it.toFloat() / progressMax).coerceIn(0f, 1f) } else emptyList(),
            accent = n.color,
            fromMe = template == "MessagingStyle" && message != null && message.first == null,
        )
    }

    /** Notification.FLAG_PROMOTED_ONGOING, Android 16. */
    private const val FLAG_PROMOTED_ONGOING = 0x00040000

    @Suppress("DEPRECATION")
    private fun lengths(x: Bundle, list: String, field: String): List<Int> = try {
        x.getParcelableArrayList<Bundle>(list).orEmpty().map { it.getInt(field, 0) }
    } catch (_: RuntimeException) { emptyList() }

    /** Sender (null for your own reply) and text of the newest message. */
    @Suppress("DEPRECATION")
    private fun lastMessage(x: Bundle): Pair<String?, String?>? {
        val msgs = x.getParcelableArray(Notification.EXTRA_MESSAGES) ?: return null
        val last = msgs.lastOrNull() as? Bundle ?: return null
        val sender = last.getParcelable<android.app.Person>("sender_person")?.name ?: last.getCharSequence("sender")
        return sender?.toString() to last.getCharSequence("text")?.toString()
    }

    /** Categories whose large icon is a person's photo rather than a product or promo picture. */
    private val PERSONAL = setOf(Notification.CATEGORY_MESSAGE, Notification.CATEGORY_EMAIL, Notification.CATEGORY_CALL, Notification.CATEGORY_MISSED_CALL, Notification.CATEGORY_SOCIAL)

    /** The big picture of a promo or screenshot: a Bitmap or an Icon. */
    @Suppress("DEPRECATION")
    private fun picture(x: Bundle): Any? = x.get(Notification.EXTRA_PICTURE) ?: x.get("android.pictureIcon")

    /** [NotifEntry.artwork], cropped square to [size] px. Loads and scales: call off the main thread. */
    fun artwork(context: Context, e: NotifEntry, size: Int): android.graphics.Bitmap? = try {
        val n = raw[e.key]?.notification
        val picture = n?.extras?.takeIf { e.artwork == NotifArtwork.Thumbnail }?.let(::picture)
        val source = picture ?: n?.getLargeIcon()
        val d = when (source) {
            is android.graphics.Bitmap -> android.graphics.drawable.BitmapDrawable(context.resources, source)
            is android.graphics.drawable.Icon -> source.loadDrawable(context)
            else -> null
        }
        d?.let {
            val w = it.intrinsicWidth.coerceAtLeast(1); val h = it.intrinsicHeight.coerceAtLeast(1)
            val s = size / minOf(w, h).toFloat()
            android.graphics.Bitmap.createBitmap(size, size, android.graphics.Bitmap.Config.ARGB_8888).also { out ->
                it.setBounds(((size - w * s) / 2).toInt(), ((size - h * s) / 2).toInt(), ((size + w * s) / 2).toInt(), ((size + h * s) / 2).toInt())
                it.draw(android.graphics.Canvas(out))
            }
        }?.takeUnless { e.artwork == NotifArtwork.Thumbnail && picture == null && isLogo(context, e.packageName, it) }
    } catch (e: Exception) { null }

    /** Many apps send their own logo as the "large icon"; next to the app icon that is just the same picture twice. */
    private fun isLogo(context: Context, pkg: String, art: android.graphics.Bitmap): Boolean {
        val icon = android.graphics.Bitmap.createBitmap(art.width, art.height, android.graphics.Bitmap.Config.ARGB_8888)
        context.packageManager.getApplicationIcon(pkg).apply { setBounds(0, 0, icon.width, icon.height); draw(android.graphics.Canvas(icon)) }
        /** The middle of the picture as 6 x 6 colours: corners and exact size don't matter. */
        fun colours(b: android.graphics.Bitmap) = IntArray(36).also {
            android.graphics.Bitmap.createScaledBitmap(android.graphics.Bitmap.createScaledBitmap(b, 32, 32, true), 8, 8, true).getPixels(it, 0, 6, 1, 1, 6, 6)
        }
        val a = colours(art); val b = colours(icon)
        val off = a.indices.sumOf { i -> listOf(0, 8, 16).sumOf { kotlin.math.abs((a[i] shr it and 0xFF) - (b[i] shr it and 0xFF)) } }
        return off / (36 * 3) < 45
    }

    /** When Notification Centre was last closed: what came later is new and sits above its heading, as on iOS. */
    var seenAt by androidx.compose.runtime.mutableLongStateOf(System.currentTimeMillis())

    // --- actions ---

    fun notification(key: String): StatusBarNotification? = raw[key]

    fun dismiss(key: String) = dismissAll(listOf(key))

    /** Drops cancelled cards at once: waiting for onRemoved left an empty gap in the list for ~0.5 s. */
    private fun dropNow(keys: Collection<String>) {
        keys.forEach { raw.remove(it) }
        _entries.value = _entries.value.filterNot { it.key in keys }
    }

    /**
     * Ongoing notifications the user cleared (key -> postTime then). Android won't cancel them, so
     * Glass hides them until the app posts them again. Applied here, at the source, so every surface
     * (Notification Centre, lock-screen cards) agrees, and saved so a Glass restart doesn't bring them back.
     */
    private val _hidden = MutableStateFlow<Map<String, Long>>(emptyMap())
    private var hiddenPrefs: android.content.SharedPreferences? = null

    private fun isHidden(e: NotifEntry) = (_hidden.value[e.key] ?: -1L) >= e.postTime

    private fun loadHidden(context: Context) {
        val prefs = context.getSharedPreferences("notif_hidden", Context.MODE_PRIVATE).also { hiddenPrefs = it }
        _hidden.value = prefs.all.mapNotNull { (k, v) -> (v as? Long)?.let { k to it } }.toMap()
    }

    private fun setHidden(map: Map<String, Long>) {
        _hidden.value = map
        hiddenPrefs?.edit()?.let { ed ->
            ed.clear()
            map.forEach { (k, t) -> ed.putLong(k, t) }
            ed.apply()
        }
    }

    /** Takes a notification away; Android posts it again after [ms], also over a restart of the phone. */
    fun remindLater(key: String, ms: Long): Boolean {
        val l = listener?.takeIf { raw.containsKey(key) } ?: return false
        return try { l.snoozeNotification(key, ms); dropNow(listOf(key)); true } catch (e: Exception) { Log.w(TAG, "snooze failed", e); false }
    }

    fun dismissAll(keys: List<String>) {
        if (keys.isEmpty()) return
        val (clearable, sticky) = keys.partition { raw[it]?.isClearable != false }
        if (clearable.isNotEmpty()) {
            try {
                val l = listener
                if (l != null) {
                    l.cancelNotifications(clearable.toTypedArray())
                    dropNow(clearable.toHashSet())
                }
            } catch (e: Exception) { Log.w(TAG, "clear failed", e) }
        }
        if (sticky.isNotEmpty()) {
            // Android cancels some of these for a listener ("no clear") and ignores the rest ("ongoing"): those are hidden.
            try { listener?.cancelNotifications(sticky.toTypedArray()) } catch (e: Exception) { Log.w(TAG, "clear failed", e) }
            setHidden(_hidden.value + sticky.associateWith { raw[it]?.postTime ?: Long.MAX_VALUE })
            _entries.value = _entries.value.filterNot { it.key in sticky }
        }
    }

    /** Asks the system for a Do Not Disturb filter through the listener (fallback without DND access). */
    fun requestInterruptionFilter(filter: Int): Boolean {
        val l = listener ?: return false
        return try { l.requestInterruptionFilter(filter); true } catch (e: Exception) { false }
    }

    /**
     * Options that let a PendingIntent we send start its activity: on Android 14+ the sender must
     * opt in, and our overlay is what the user is interacting with.
     */
    private fun sendOptions(): Bundle? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.UPSIDE_DOWN_CAKE) return null
        return ActivityOptions.makeBasic()
            .setPendingIntentBackgroundActivityStartMode(ActivityOptions.MODE_BACKGROUND_ACTIVITY_START_ALLOWED)
            .toBundle()
    }

    /** Opens a notification's full-screen intent (the dialer's incoming-call screen). */
    fun openFullScreen(context: Context, key: String): Boolean =
        raw[key]?.notification?.fullScreenIntent?.let { send(context, it) } ?: false

    fun send(context: Context, pi: PendingIntent, fill: Intent? = null): Boolean = try {
        pi.send(context, 0, fill, null, null, null, sendOptions())
        true
    } catch (e: Exception) {
        Log.w(TAG, "PendingIntent failed", e)
        false
    }

    /** Opens the notification like a tap in the shade (falls back to launching the app). */
    fun open(context: Context, key: String): Boolean {
        val sbn = raw[key]
        val pi = sbn?.notification?.contentIntent
        val ok = if (pi != null) send(context, pi) else sbn?.let { launchApp(context, it.packageName) } ?: false
        // After sending: the running service is what lets Glass open an app from the panel.
        if (ok && sbn != null) com.shivam.glasslauncher.gestures.GlassGestureService.pauseIfPaymentApp(context, sbn.packageName)
        if (ok && sbn != null && sbn.notification.flags and Notification.FLAG_AUTO_CANCEL != 0) dismiss(key)
        return ok
    }

    fun launchApp(context: Context, pkg: String): Boolean {
        val intent = context.packageManager.getLaunchIntentForPackage(pkg) ?: return false
        return try {
            context.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            true
        } catch (e: Exception) { false }
    }

    fun runAction(context: Context, key: String, index: Int): Boolean {
        val action = raw[key]?.notification?.actions?.getOrNull(index) ?: return false
        val pi = action.actionIntent ?: return false
        return send(context, pi)
    }

    /** Inline reply: fills every free-form RemoteInput of the action with [text] and fires it. */
    fun reply(context: Context, key: String, index: Int, text: String): Boolean {
        val action = raw[key]?.notification?.actions?.getOrNull(index) ?: return false
        val inputs = action.remoteInputs?.takeIf { it.isNotEmpty() } ?: return false
        val pi = action.actionIntent ?: return false
        val results = Bundle()
        inputs.forEach { results.putCharSequence(it.resultKey, text) }
        val fill = Intent().addFlags(Intent.FLAG_RECEIVER_FOREGROUND)
        RemoteInput.addResultsToIntent(inputs, fill, results)
        RemoteInput.setResultsSource(fill, RemoteInput.SOURCE_FREE_FORM_INPUT)
        return send(context, pi, fill)
    }
}
