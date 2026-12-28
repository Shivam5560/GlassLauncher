package com.shivam.glasslauncher.overlay

import android.app.Activity
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.ui.unit.dp
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import android.provider.Settings
import com.shivam.glasslauncher.badges.BadgeStore
import com.shivam.glasslauncher.gestures.GlassGestureService
import com.shivam.glasslauncher.overlay.island.IslandKind
import com.shivam.glasslauncher.settings.ScreenScaffold
import com.shivam.glasslauncher.settings.SettingsNav
import com.shivam.glasslauncher.settings.SystemChecks
import com.shivam.glasslauncher.ui.glass.GlassButton
import com.shivam.glasslauncher.ui.glass.GlassColors
import com.shivam.glasslauncher.ui.glass.GlassIcons
import com.shivam.glasslauncher.ui.glass.GlassListGroup
import com.shivam.glasslauncher.ui.glass.GlassRow
import com.shivam.glasslauncher.ui.glass.GlassSliderRow
import com.shivam.glasslauncher.ui.glass.GlassSwitchRow
import com.shivam.glasslauncher.ui.glass.GlassToastState
import com.shivam.glasslauncher.ui.glass.GlassVariant
import kotlinx.coroutines.delay

/** Settings screens for Phase 3, reached from the single "Island & Centers" entry in Settings. */
object OverlayScreens {
    const val ROOT = "overlays"
    const val ISLAND = "overlays_island"
    const val PEOPLE = "overlays_people"
    const val CONTROL_CENTER = "overlays_cc"
    const val NOTIFICATION_CENTER = "overlays_nc"
    val ALL = setOf(ROOT, ISLAND, PEOPLE, CONTROL_CENTER, NOTIFICATION_CENTER)
}

@Composable
fun OverlaySettingsScreen(nav: SettingsNav, screen: String, resumeTick: Int, toast: GlassToastState) {
    val context = LocalContext.current
    LaunchedEffect(resumeTick) { OverlayRuntime.refresh() }
    when (screen) {
        OverlayScreens.ISLAND -> IslandSettingsScreen(nav, resumeTick, toast)
        OverlayScreens.PEOPLE -> PeopleScreen(nav)
        OverlayScreens.CONTROL_CENTER -> ControlCenterSettingsScreen(nav, resumeTick, toast)
        OverlayScreens.NOTIFICATION_CENTER -> NotificationCenterSettingsScreen(nav, resumeTick, toast)
        else -> OverlayRootScreen(nav, resumeTick, context)
    }
}

/** A row action that opens the first resolvable system screen. */
private fun opener(activity: Activity, intents: List<android.content.Intent>): () -> Unit = { SystemChecks.launchFirst(activity, intents) }

/** The settings-row subtitle for the main Settings screen. */
fun overlaySummary(context: android.content.Context): String {
    val s = OverlayPrefs.state(context).value
    val on = listOfNotNull(
        "Island".takeIf { s.island.enabled },
        "Control Center".takeIf { s.controlCenter },
        "Notification Center".takeIf { s.notificationCenter },
    )
    return if (on.isEmpty()) "Off" else on.joinToString(" · ")
}

@Composable
private fun OverlayRootScreen(nav: SettingsNav, resumeTick: Int, context: android.content.Context) {
    val s by OverlayPrefs.state(context).collectAsState()
    val host by OverlayRuntime.host.collectAsState()
    val gestures = remember(resumeTick) { GlassGestureService.isEnabled(context) }
    ScreenScaffold("Island & Centers", nav) {
        item {
            GlassListGroup(footer = "Everything here is drawn by Glass Gestures (an accessibility overlay). Without it the island can still use \"Display over other apps\", but the corner swipes and panels can't.") {
                GlassRow(
                    "Overlay host",
                    subtitle = host.title,
                    icon = OverlayIcons.Island,
                    iconTint = if (host == IslandHost.Accessibility) GlassColors.Green else if (host == IslandHost.DisplayOverlay) GlassColors.Orange else GlassColors.Red,
                    onClick = if (gestures) null else opener(context as Activity, SystemChecks.accessibilityIntents(context)),
                )
            }
        }
        item {
            GlassListGroup {
                GlassRow("Dynamic Island", subtitle = if (s.island.enabled) "On" else "Off", icon = OverlayIcons.Island, iconTint = Color(0xFF1C1C1E), onClick = { nav.push(OverlayScreens.ISLAND) })
                GlassRow("Control Center", subtitle = if (s.controlCenter) "Swipe down from the top-right corner" else "Off", icon = OverlayIcons.ControlCenter, iconTint = GlassColors.Accent, onClick = { nav.push(OverlayScreens.CONTROL_CENTER) })
                GlassRow("Notification Center", subtitle = if (s.notificationCenter) "Swipe down from the top, left of the camera or on it" else "Off", icon = GlassIcons.Bell, iconTint = GlassColors.Red, onClick = { nav.push(OverlayScreens.NOTIFICATION_CENTER) })
            }
        }
        item {
            GlassListGroup(title = "Limits", footer = "These come from Android and HyperOS; Glass can't change them.") {
                GlassRow("Status bar pull", subtitle = "HyperOS's own notifications still open on the lock screen, in games, fullscreen video and apps you excluded.")
                GlassRow("Radios", subtitle = "Wi-Fi, Bluetooth, mobile data and airplane mode can't be toggled by apps; Control Center opens the system panels.")
            }
        }
    }
}

@Composable
private fun IslandSettingsScreen(nav: SettingsNav, resumeTick: Int, toast: GlassToastState) {
    val context = LocalContext.current
    val activity = context as Activity
    val saved by OverlayPrefs.state(context).collectAsState()
    val host by OverlayRuntime.host.collectAsState()
    var s by remember(saved.island) { mutableStateOf(saved.island) }
    fun update(next: IslandSettings) { s = next; OverlayPrefs.setIsland(context, next) }
    if (!saved.loaded) {
        ScreenScaffold("Dynamic Island", nav) { item { GlassListGroup { GlassRow("Loading saved settings…") } } }
        return
    }
    // Show the idle pill while this screen is open so it can be lined up with the camera.
    DisposableEffect(s.enabled) {
        OverlayRuntime.setCalibrating(s.enabled)
        onDispose { OverlayRuntime.setCalibrating(false) }
    }
    val canOverlay = remember(resumeTick) { Settings.canDrawOverlays(context) }
    ScreenScaffold("Dynamic Island", nav) {
        item {
            GlassListGroup(footer = "A black pill around the punch-hole camera that shows live activities. Tap to open the app, hold for the card. With several apps live, swipe sideways for the next one and up to hide one. HyperOS's own island stays off. Hidden in fullscreen video and in games.") {
                GlassSwitchRow("Enable Glass island", s.enabled, { update(s.copy(enabled = it)) })
                GlassRow(
                    "Drawn by",
                    subtitle = host.title,
                    icon = OverlayIcons.Island,
                    iconTint = if (host == IslandHost.Accessibility) GlassColors.Green else if (host == IslandHost.DisplayOverlay) GlassColors.Orange else GlassColors.Red,
                    onClick = if (host == IslandHost.Accessibility) null else opener(activity, SystemChecks.accessibilityIntents(context)),
                )
                if (host != IslandHost.Accessibility && !canOverlay) {
                    GlassRow(
                        "Allow display over other apps",
                        subtitle = "Fallback while Glass Gestures is off (drawn below the status bar)",
                        icon = GlassIcons.Plus,
                        onClick = opener(activity, OverlayChecks.overlayPermissionIntent(context)),
                    )
                }
                GlassSwitchRow("Show the pill when idle", s.showIdlePill, { update(s.copy(showIdlePill = it)) }, subtitle = "Covers the camera like iOS; needs a punch-hole camera")
                GlassSwitchRow("One pop-up, not two", s.onePopUp, { update(s.copy(onePopUp = it)) }, subtitle =
                    if (context.checkSelfPermission(android.Manifest.permission.WRITE_SECURE_SETTINGS) == android.content.pm.PackageManager.PERMISSION_GRANTED) "HyperOS's own pop-ups are off while the island shows them, and back in games, videos and on the lock screen"
                    else "Not working: Glass has lost a permission that only a computer can give. Until then, turn off floating notifications in the system settings, app by app")
                GlassSwitchRow("Camera & mic dots", s.privacyDots, { update(s.copy(privacyDots = it)) }, subtitle = "Best effort; HyperOS shows its own dots too")
            }
        }
        item {
            GlassListGroup(title = "Position & size", footer = "Lines the pill up with the camera.") {
                GlassSliderRow("Horizontal offset", s.offsetX, -60f..60f, { "${it.toInt()} dp" }) { update(s.copy(offsetX = it)) }
                GlassSliderRow("Vertical offset", s.offsetY, -30f..30f, { "${it.toInt()} dp" }) { update(s.copy(offsetY = it)) }
                GlassSliderRow("Size", s.scale, 0.7f..1.5f, { "%.2fx".format(it) }) { update(s.copy(scale = it)) }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
                    GlassButton("Preview", onClick = {
                        if (s.enabled) OverlayRuntime.preview(context) else toast.show("Turn on the island to preview it")
                        if (host == IslandHost.None) toast.show("Turn on Glass Gestures to see the island")
                    })
                    GlassButton("Reset", onClick = { update(s.copy(offsetX = 0f, offsetY = 0f, scale = 1f)) })
                }
            }
        }
        item {
            GlassListGroup(title = "Notification readability", footer = "The camera has its own reserved area. Expanded titles and messages sit underneath it; compact text stays beside the lens. Tap a message to open its app, pull it down for its buttons and to be reminded later.") {
                GlassSliderRow("Reading time", s.peekSeconds.toFloat(), 4f..15f, { "${it.toInt()} seconds" }) { update(s.copy(peekSeconds = it.toInt())) }
                GlassRow("Important people", subtitle = if (s.importantPeople.isEmpty()) "Their messages stay longer" else s.importantPeople.sorted().joinToString(), icon = GlassIcons.Person, onClick = { nav.push(OverlayScreens.PEOPLE) })
                GlassRow("Apps that never pop up", subtitle = if (s.quietApps.isEmpty()) "None" else if (s.quietApps.size == 1) "1 app" else "${s.quietApps.size} apps", icon = OverlayIcons.BellSlash, onClick = { nav.push("quiet") })
                GlassRow("Preview notification", icon = GlassIcons.Bell, onClick = {
                    if (s.enabled && s.isOn(IslandKind.Peek)) com.shivam.glasslauncher.overlay.island.IslandEngine.get(context).showNotificationDemo()
                    else toast.show("Turn on the island and Notification peek to preview")
                })
            }
        }
        item {
            GlassListGroup(title = "Activities", footer = "A card shows only what the app puts in its notification. One-time codes stay hidden while the phone is locked and leave after 5 minutes; Glass never saves them.") {
                IslandKind.entries.forEach { k ->
                    GlassSwitchRow(k.title, s.isOn(k), { on ->
                        update(s.copy(disabledKinds = if (on) s.disabledKinds - k else s.disabledKinds + k))
                    })
                }
            }
        }
    }
}

/** Whose messages stay longer, picked from the phone's contacts. */
@Composable
private fun PeopleScreen(nav: SettingsNav) {
    val context = LocalContext.current
    val saved by OverlayPrefs.state(context).collectAsState()
    val chosen = saved.island.importantPeople
    var query by remember { mutableStateOf("") }
    val names by androidx.compose.runtime.produceState(emptyList<String>()) {
        value = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { Contacts.all(context).map { it.first.trim() }.filter { it.isNotEmpty() }.distinct() }
    }
    // Those chosen first, as they were when the screen opened: a row must not jump away under the finger.
    val first = remember { chosen }
    val list = remember(names, query) { (first.sorted() + names.filter { it !in first }).filter { it.contains(query.trim(), ignoreCase = true) } }
    ScreenScaffold("Important people", nav) {
        item {
            GlassListGroup(footer = "Their messages and missed calls stay on screen for half a minute, as long as the app shows the name you have saved. " +
                if (names.isEmpty()) "Glass needs to see your contacts for this list." else "The names stay on this phone.") {
                androidx.compose.foundation.layout.Box(Modifier.padding(10.dp)) {
                    com.shivam.glasslauncher.ui.glass.GlassTextField(query, { query = it }, placeholder = "Search contacts", variant = GlassVariant.Clear)
                }
            }
        }
        items(list.chunked(12).size) { i ->
            GlassListGroup {
                list.chunked(12)[i].forEach { name ->
                    GlassSwitchRow(name, name in chosen, { on ->
                        val island = OverlayPrefs.state(context).value.island
                        OverlayPrefs.setIsland(context, island.copy(importantPeople = if (on) island.importantPeople + name else island.importantPeople - name))
                    })
                }
            }
        }
    }
}

@Composable
private fun ControlCenterSettingsScreen(nav: SettingsNav, resumeTick: Int, toast: GlassToastState) {
    val context = LocalContext.current
    val activity = context as Activity
    val s by OverlayPrefs.state(context).collectAsState()
    val gestures = remember(resumeTick) { GlassGestureService.isEnabled(context) }
    val canWrite = remember(resumeTick) { Settings.System.canWrite(context) }
    val dnd = remember(resumeTick) {
        context.getSystemService(android.app.NotificationManager::class.java)?.isNotificationPolicyAccessGranted == true
    }
    var cornerW by remember { mutableStateOf(s.cornerWidth) }
    var cornerH by remember { mutableStateOf(s.cornerHeight) }
    LaunchedEffect(cornerW, cornerH) {
        delay(200)
        val cur = OverlayPrefs.state(context).value
        if (cur.cornerWidth != cornerW || cur.cornerHeight != cornerH) OverlayPrefs.setCorners(context, cornerW, cornerH)
    }
    ScreenScaffold("Control Center", nav) {
        item {
            GlassListGroup(footer = "Swipe down from the top-right corner. In Control Center, tap the pencil to rearrange: drag to reorder, tap a control to resize, remove or add controls. Long-press anywhere for the full HyperOS quick settings.") {
                GlassSwitchRow("Control Center", s.controlCenter, { OverlayPrefs.setControlCenter(context, it) })
                if (!gestures) {
                    GlassRow("Needs Glass Gestures", subtitle = "Turn it on to use the corner swipes", icon = GlassIcons.Hand, iconTint = GlassColors.Red, onClick = opener(activity, SystemChecks.accessibilityIntents(context)))
                }
                GlassRow("Open Control Center now", icon = OverlayIcons.ControlCenter, onClick = {
                    if (!OverlayRuntime.openPanel(PanelKind.ControlCenter)) toast.show("Turn on Glass Gestures first")
                })
            }
        }
        item {
            GlassListGroup(title = "Permissions") {
                GlassRow(
                    "Modify system settings",
                    subtitle = if (canWrite) "Allowed: brightness, rotation lock, screen timeout" else "Needed for brightness, rotation lock and screen timeout",
                    icon = OverlayIcons.Sun,
                    iconTint = if (canWrite) GlassColors.Green else GlassColors.Orange,
                    onClick = if (canWrite) null else opener(activity, OverlayChecks.writeSettingsIntent(context)),
                )
                GlassRow(
                    "Do Not Disturb access",
                    subtitle = if (dnd) "Allowed" else "Optional: without it Glass asks through notification access",
                    icon = OverlayIcons.Moon,
                    iconTint = if (dnd) GlassColors.Green else Color(0xFF5E5CE6),
                    onClick = if (dnd) null else opener(activity, OverlayChecks.dndAccessIntent()),
                )
                GlassRow("Wi-Fi, Bluetooth, data, airplane", subtitle = "Open system panels: Android blocks direct toggles", icon = OverlayIcons.Wifi)
            }
        }
        item {
            GlassListGroup(title = "Corner swipe zones", footer = "For the right corner. Notifications always have the whole left half of the status bar. The zones pause in games, fullscreen video and apps excluded from gestures.") {
                GlassSliderRow("Corner width", cornerW, 0.15f..0.45f, { "${(it * 100).toInt()}% of screen" }) { cornerW = it }
                GlassSliderRow("Corner height", cornerH, 16f..56f, { "${it.toInt()} dp" }) { cornerH = it }
            }
        }
        item {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Center) {
                GlassButton("Reset Control Center layout", onClick = {
                    OverlayPrefs.setLayout(context, com.shivam.glasslauncher.overlay.controlcenter.ControlCenterLayout.DEFAULT)
                    toast.show("Layout reset")
                }, variant = GlassVariant.Regular)
            }
        }
    }
}

/** The numerals, and what can be changed about them. */
@Composable
private fun ClockStyle(saved: ClockLook, save: (ClockLook) -> Unit) {
    var look by remember(saved) { mutableStateOf(saved) }
    fun set(next: ClockLook) { look = next; save(next) }
    androidx.compose.foundation.layout.Box(Modifier.fillMaxWidth().padding(vertical = 18.dp)) {
        val height = with(androidx.compose.ui.platform.LocalDensity.current) { 116.dp.toPx() }
        com.shivam.glasslauncher.overlay.notifications.StretchClock("9:41", height, look, { height }, Modifier.fillMaxWidth().height(116.dp))
    }
    androidx.compose.foundation.layout.Box(Modifier.padding(horizontal = 12.dp)) {
        com.shivam.glasslauncher.ui.glass.GlassSegmented(ClockShape.entries.map { it.title }, look.shape.ordinal, { set(look.copy(shape = ClockShape.entries[it])) })
    }
    GlassSliderRow("Thickness", look.weight, 6f..30f, { "${it.toInt()}" }) { set(look.copy(weight = it)) }
    androidx.compose.foundation.layout.Box(Modifier.padding(start = 12.dp, end = 12.dp, bottom = 12.dp)) {
        com.shivam.glasslauncher.ui.glass.GlassSegmented(ClockColor.entries.map { it.title }, look.color.ordinal, { set(look.copy(color = ClockColor.entries[it])) })
    }
}

@Composable
private fun NotificationCenterSettingsScreen(nav: SettingsNav, resumeTick: Int, toast: GlassToastState) {
    val context = LocalContext.current
    val activity = context as Activity
    val s by OverlayPrefs.state(context).collectAsState()
    val gestures = remember(resumeTick) { GlassGestureService.isEnabled(context) }
    val listener = remember(resumeTick) { BadgeStore.isAccessGranted(context) }
    ScreenScaffold("Notification Center", nav) {
        item {
            GlassListGroup(footer = "Swipe down from the top, left of the camera or on the pill; right of it is HyperOS's control centre. Notifications are grouped per app into stacks: tap a stack to expand it, swipe a card to dismiss, use action buttons and reply inline. The current music is pinned at the top.") {
                GlassSwitchRow("Notification Center", s.notificationCenter, { OverlayPrefs.setNotificationCenter(context, it) })
                GlassRow(
                    "Notification access",
                    subtitle = if (listener) "On" else "Off — needed to show notifications",
                    icon = GlassIcons.Bell,
                    iconTint = if (listener) GlassColors.Green else GlassColors.Red,
                    onClick = if (listener) null else opener(activity, SystemChecks.notificationIntents(context)),
                )
                if (!gestures) {
                    GlassRow("Needs Glass Gestures", subtitle = "Turn it on to use the corner swipes", icon = GlassIcons.Hand, iconTint = GlassColors.Red, onClick = opener(activity, SystemChecks.accessibilityIntents(context)))
                }
                GlassRow("Open Notification Center now", icon = GlassIcons.Bell, onClick = {
                    if (!OverlayRuntime.openPanel(PanelKind.NotificationCenter)) toast.show("Turn on Glass Gestures first")
                })
            }
        }
        item {
            GlassListGroup(title = "Lock screen", footer = "Off by default. Glass's clock takes the place of HyperOS's and gets shorter as cards need room, while both screens share one wallpaper. Previews follow Android: with no screen lock everything shows; with a lock, \"Show sensitive content\" in system settings decides, and apps can still hide or shorten theirs. Replies and buttons always wait for unlock.") {
                GlassSwitchRow("Private glass cards", s.lockScreenCards, { OverlayPrefs.setLockScreenCards(context, it) }, subtitle = "Glass clock and notification cards on the lock screen")
                GlassSwitchRow("Lock screen widgets", s.lockWidgets, { OverlayPrefs.setLockWidgets(context, it) }, subtitle = "Battery, weather and your next event above the fingerprint sensor")
                GlassRow("Preview a live ride", subtitle = "Rides and orders on their way sit above everything else", icon = OverlayIcons.Navigate, onClick = {
                    com.shivam.glasslauncher.overlay.notifications.NotificationHub.previewTrip(context)
                    if (!OverlayRuntime.openPanel(PanelKind.NotificationCenter)) toast.show("Turn on Glass Gestures first")
                })
                GlassRow("System notification settings", icon = GlassIcons.Bell, onClick = opener(activity, listOf(android.content.Intent(Settings.ACTION_SETTINGS))))
            }
        }
        if (s.lockScreenCards) item {
            GlassListGroup(title = "Clock on the lock screen", footer = "Long stands in the middle and gets shorter when your cards need room. Compact stays small in the corner, so your photo has the whole screen.") {
                androidx.compose.foundation.layout.Box(Modifier.padding(12.dp)) {
                    com.shivam.glasslauncher.ui.glass.GlassSegmented(listOf("Long", "Compact"), if (s.compactClock) 1 else 0, { OverlayPrefs.setCompactClock(context, it == 1) })
                }
            }
        }
        item {
            GlassListGroup(title = "Clock", footer = "For Glass's lock screen and Notification Center, and for the clock on the Home Screen unless it has its own style.") {
                ClockStyle(s.clock) { OverlayPrefs.setClock(context, it) }
                GlassSwitchRow("Home clock looks the same", s.homeClock == null, { OverlayPrefs.setHomeClock(context, if (it) null else s.clock) })
                s.homeClock?.let { own -> ClockStyle(own) { OverlayPrefs.setHomeClock(context, it) } }
            }
        }
        item {
            GlassListGroup(title = "StandBy", footer = "Lock the phone and lay it on its side while it charges: a bedside clock, your day or your photos. Swipe to change it, tap to leave. In the dark it turns red.") {
                GlassSwitchRow("StandBy", s.standBy, { OverlayPrefs.setStandBy(context, it) })
                GlassRow("Preview StandBy", icon = OverlayIcons.Moon, onClick = {
                    if (!OverlayRuntime.previewStandBy()) toast.show("Switch Glass Gestures on first")
                })
            }
        }
        item {
            GlassListGroup(title = "Limits") {
                GlassRow("HyperOS pop-up banners", subtitle = "Managed by the system. Glass no longer disables them.")
                GlassRow("Restore system banners", subtitle = "If an earlier Glass build disabled pop-up notifications", onClick = {
                    val restored = try { Settings.Global.putInt(context.contentResolver, "heads_up_notifications_enabled", 1) } catch (_: SecurityException) { false }
                    if (restored) toast.show("System notification banners restored")
                    else {
                        toast.show("Enable floating notifications in system notification settings")
                        SystemChecks.launchFirst(activity, listOf(android.content.Intent(Settings.ACTION_SETTINGS)))
                    }
                })
                GlassRow("Status bar pull", subtitle = "HyperOS's own notifications still open in games, fullscreen video and apps you excluded.")
            }
        }
    }
}
