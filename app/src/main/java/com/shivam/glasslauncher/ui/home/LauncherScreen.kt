@file:OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)

package com.shivam.glasslauncher.ui.home

import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.layer.drawLayer
import android.app.Activity
import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.foundation.layout.statusBarsIgnoringVisibility
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat
import androidx.lifecycle.repeatOnLifecycle
import com.shivam.glasslauncher.data.AppItem
import com.shivam.glasslauncher.data.DropTarget
import com.shivam.glasslauncher.data.FolderItem
import com.shivam.glasslauncher.data.HomeLayout
import com.shivam.glasslauncher.data.LayoutOps
import com.shivam.glasslauncher.data.Slot
import com.shivam.glasslauncher.ui.LauncherViewModel
import com.shivam.glasslauncher.ui.glass.first
import com.shivam.glasslauncher.ui.glass.PremiumDim
import com.shivam.glasslauncher.ui.glass.premiumDim
import com.shivam.glasslauncher.ui.glass.SoftImage
import com.shivam.glasslauncher.ui.glass.SoftWallpaper
import com.shivam.glasslauncher.ui.glass.rememberBlurredCopy
import com.shivam.glasslauncher.ui.glass.Backdrop
import com.shivam.glasslauncher.ui.glass.GlassButton
import com.shivam.glasslauncher.ui.glass.GlassIconButton
import com.shivam.glasslauncher.ui.glass.GlassIcons
import com.shivam.glasslauncher.ui.glass.GlassShape
import com.shivam.glasslauncher.ui.glass.GlassSurface
import com.shivam.glasslauncher.ui.glass.GlassTheme
import com.shivam.glasslauncher.ui.glass.GlassToastHost
import com.shivam.glasslauncher.ui.glass.LocalBackdrop
import com.shivam.glasslauncher.ui.glass.SnapshotBackdropLayer
import com.shivam.glasslauncher.ui.glass.WallpaperBackdropLayer
import com.shivam.glasslauncher.ui.glass.recordBackdrop
import com.shivam.glasslauncher.ui.glass.rememberCrossWindowBlur
import com.shivam.glasslauncher.ui.glass.Still
import com.shivam.glasslauncher.ui.glass.rememberDeviceTilt
import com.shivam.glasslauncher.ui.glass.wallpaperStill
import com.shivam.glasslauncher.ui.glass.rememberGlassLight
import com.shivam.glasslauncher.ui.library.AppLibrary
import com.shivam.glasslauncher.ui.spotlight.SpotlightOverlay
import com.shivam.glasslauncher.today.TodayView
import com.shivam.glasslauncher.widgets.HomeWidgetsLayer
import com.shivam.glasslauncher.widgets.LocalWidgetEnv
import com.shivam.glasslauncher.widgets.PickerTarget
import com.shivam.glasslauncher.widgets.WidgetEnv
import com.shivam.glasslauncher.widgets.WidgetGlyphs
import com.shivam.glasslauncher.widgets.WidgetHostLifecycle
import com.shivam.glasslauncher.widgets.WidgetOverlays
import com.shivam.glasslauncher.widgets.WidgetUiState
import com.shivam.glasslauncher.widgets.reducedMotion
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChangedBy
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.roundToInt
import com.shivam.glasslauncher.ui.glass.GlassRuntimeTheme

/**
 * The launcher: wallpaper (drawn by the system behind the transparent window), the Today view
 * (leftmost page), paged 4x6 grid with widgets, App Library page, glass page-dot pill and dock,
 * plus overlays (folders, Spotlight, menus, widget picker and settings, page manager).
 *
 * Backdrop nesting (no glass ever refracts a layer containing itself):
 *  - glass inside pages (folder icons, drop targets, library) refracts: wallpaper copy
 *  - dock, page dots, edit toolbar refract: wallpaper copy + pages
 *  - overlays refract: wallpaper copy + whole home (pages + dock)
 */
@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class) // statusBarsIgnoringVisibility
@Composable
fun LauncherScreen(
    vm: LauncherViewModel,
    homePresses: Int,
    openSettings: (String?) -> Unit,
) {
    val settings = vm.settings.collectAsState().value ?: return
    val layout = vm.layout.collectAsState().value ?: return
    val appsByKey by vm.appsByKey.collectAsState()
    val visibleApps by vm.visibleApps.collectAsState()
    val badges by vm.badges.collectAsState()
    val groups by vm.libraryGroups.collectAsState()
    val snapshot by vm.wallpaper.collectAsState()
    val generation by vm.iconGeneration.collectAsState()
    val activity = androidx.activity.compose.LocalActivity.current ?: return
    val keyboard = androidx.compose.ui.platform.LocalSoftwareKeyboardController.current
    val focusManager = androidx.compose.ui.platform.LocalFocusManager.current
    val haptics = LocalHapticFeedback.current
    val density = LocalDensity.current
    val screenWidthPx = with(density) { androidx.compose.ui.platform.LocalConfiguration.current.screenWidthDp.dp.toPx() }
    val scope = rememberCoroutineScope()
    val ui = remember { LauncherUiState() }
    val widgetUi = remember(activity) { WidgetUiState(activity, scope, ui.toast) }
    val reduced = remember(GlassRuntimeTheme.still) { reducedMotion(activity) }
    // 0 = home at rest, 1 = pushed back behind an opening app (scaled down and blurred).
    val appDepth = remember { androidx.compose.animation.core.Animatable(0f) }
    var appLaunched by remember { androidx.compose.runtime.mutableStateOf(false) }
    // Widgets (icon group) launch apps through the same path as icons, lock check included.
    val launchHolder = remember { arrayOfNulls<(com.shivam.glasslauncher.data.AppEntry, android.graphics.Rect?) -> Unit>(1) }
    val widgetEnv = remember(ui.editMode, reduced) {
        WidgetEnv(
            openSpotlight = { ui.openSpotlight(it) },
            toast = { ui.toast.show(it) },
            toastAction = { text, label, action -> ui.toast.show(text, label, action) },
            openSettings = openSettings,
            editWidget = { widgetUi.editing = it },
            editMode = ui.editMode,
            reducedMotion = reduced,
            launchApp = { e, b -> launchHolder[0]?.invoke(e, b) },
        )
    }

    CalmAccessibilityEvents()
    val dragging = ui.drag.info != null
    val extraPage = dragging && layout.pages.last().any { it != null }
    val homePageCount = layout.pages.size + if (extraPage) 1 else 0
    // Ring: [Today] + home pages + [App Library]. Home page p is ring page p + TODAY_PAGES. With
    // infinite scroll the pager is a long run of copies of the ring, started in the middle.
    val ring = PagerRing(homePageCount + TODAY_PAGES + 1, settings.infiniteScroll)
    val ringState = rememberUpdatedState(ring)
    val pagerState = rememberPagerState(initialPage = ring.start + layout.defaultPage + TODAY_PAGES) { ringState.value.pagerCount }
    val layoutState = rememberUpdatedState(layout)
    val homeCountState = rememberUpdatedState(homePageCount)
    // Ring position (0 = Today) of the settled page, kept across ring size changes.
    val ringPage = ring.of(pagerState.currentPage)
    val lastRing = remember { androidx.compose.runtime.mutableIntStateOf(ringPage) }
    LaunchedEffect(ring) {
        // Pages were added or removed, or the loop toggled: stay on the same ring page.
        val target = ring.start + lastRing.intValue.coerceIn(0, ring.size - 1)
        if (ring.of(pagerState.currentPage) != lastRing.intValue || pagerState.currentPage >= ring.pagerCount) pagerState.scrollToPage(target)
    }
    LaunchedEffect(Unit) {
        // Keyed on the page only, so a ring resize doesn't overwrite the position before the effect above reads it.
        androidx.compose.runtime.snapshotFlow { pagerState.currentPage }.collect { lastRing.intValue = ringState.value.of(it) }
    }
    // A soft tick as a page lands, like a detent.
    LaunchedEffect(Unit) {
        androidx.compose.runtime.snapshotFlow {
            if (kotlin.math.abs(pagerState.currentPageOffsetFraction) < 0.02f) ringState.value.of(pagerState.currentPage) to pagerState.isScrollInProgress else null
        }.filterNotNull().distinctUntilChangedBy { it.first }.drop(1).collect { (_, byHand) -> if (byHand) haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove) }
    }
    // The page pill reads "Search" at rest and shows the dots while paging, for a second after.
    var pillDots by remember { androidx.compose.runtime.mutableStateOf(false) }
    LaunchedEffect(Unit) {
        androidx.compose.runtime.snapshotFlow { pagerState.isScrollInProgress }.collectLatest { moving ->
            if (moving) {
                // The first frame under the finger took twice its time (Turbo 5 trace 2026-12-28); the dots can come two later.
                repeat(2) { androidx.compose.runtime.withFrameNanos { } }
                pillDots = true
            } else { delay(1000); pillDots = false }
        }
    }
    suspend fun goTo(ringTarget: Int) = pagerState.animateScrollToPage(ringState.value.nearest(pagerState.currentPage, ringTarget))

    val glass = settings.glass
    val light = rememberGlassLight(glass.tiltLighting)
    val overlayOpen = ui.overlayOpen || widgetUi.open
    // The compositor's blur re-blurs the whole screen on every frame while an overlay is up (13-25 ms of GPU
    // on a Redmi Turbo 5). It is only for when the wallpaper can't be read; else our blurred copy fades in.
    val crossWindowBlur = rememberCrossWindowBlur(if (overlayOpen && snapshot.image == null) glass.sceneBlur else 0f)
    val overlayAnimState = animateFloatAsState(if (overlayOpen) 1f else 0f, spring(dampingRatio = 1f, stiffness = 300f), label = "overlay")
    val editShift = animateFloatAsState(if (ui.editMode) with(LocalDensity.current) { 36.dp.toPx() } else 0f, spring(dampingRatio = 1f, stiffness = 400f), label = "editShift")
    /** Wallpaper brightness as the pages show it. */
    val shown = { l: Float -> if (settings.homeBlur) SoftWallpaper.luminance(l) else l }
    // iOS keeps white text on all but nearly white wallpapers.
    val lightWallpaper = shown(snapshot.globalLuminance) > 0.85f

    val wallpaperLayer = rememberGraphicsLayer()
    val pagesLayer = rememberGraphicsLayer()
    val homeLayer = rememberGraphicsLayer()
    val hasWallpaper = glass.wallpaperBackdrop && snapshot.image != null
    val base = if (hasWallpaper) listOf(wallpaperLayer) else emptyList()
    val wallpaperOnly = remember(hasWallpaper, snapshot) { Backdrop(base, snapshot) }
    val homeBackdrop = remember(hasWallpaper, snapshot) { Backdrop(base + pagesLayer, snapshot) }
    // While an overlay is open the home under it is still, so overlays refract one snapshot of it,
    // kept until the close animation ends. Before the snapshot exists (a frame or two, overlay
    // still nearly transparent) they refract the wallpaper alone, never the live home layer.
    val frozenHomeLayer = rememberGraphicsLayer()
    var frozenHome by remember { androidx.compose.runtime.mutableStateOf<androidx.compose.ui.graphics.ImageBitmap?>(null) }
    // Observe threshold changes in composition, not every animation frame.
    val overlayGone by remember(overlayOpen) {
        androidx.compose.runtime.derivedStateOf { !overlayOpen && overlayAnimState.value < 0.01f }
    }
    // [crossWindowBlur] only says that the phone could blur the wallpaper: with a readable one Glass never asks it to.
    val ownBlur = !crossWindowBlur || snapshot.image != null
    val showBlurFallback by remember(ownBlur) {
        androidx.compose.runtime.derivedStateOf { ownBlur && overlayAnimState.value > 0.01f }
    }
    // Captured at a quarter size: it is only ever shown blurred, and reading a full-screen capture
    // back for the blurs blocked the render thread ~24 ms (twice) as Spotlight opened.
    val captureLayer = rememberGraphicsLayer()
    val captureDensity = LocalDensity.current
    val captureDirection = androidx.compose.ui.platform.LocalLayoutDirection.current
    LaunchedEffect(overlayOpen) {
        if (overlayOpen) frozenHome = runCatching {
            val full = homeLayer.size
            val small = androidx.compose.ui.unit.IntSize((full.width * FROZEN_SCALE).toInt().coerceAtLeast(1), (full.height * FROZEN_SCALE).toInt().coerceAtLeast(1))
            captureLayer.record(captureDensity, captureDirection, small) {
                scale(FROZEN_SCALE, FROZEN_SCALE, pivot = androidx.compose.ui.geometry.Offset.Zero) { drawLayer(homeLayer) }
            }
            captureLayer.toImageBitmap()
        }.getOrNull()
    }
    LaunchedEffect(overlayGone) { if (overlayGone) frozenHome = null }
    val frozen = frozenHome != null
    // Once the overlay has finished opening, the blurred home is one still texture: the live full-screen
    // blur would otherwise re-run on every drawer/Spotlight frame (~4 ms GPU on a Redmi Turbo 5).
    val frozenBlurred = rememberBlurredCopy(frozenHome, maxOf(OverlayHomeBlur.value, glass.sceneBlur), FROZEN_SCALE)
    val showFrozenBlur by remember(frozenBlurred, overlayOpen) {
        androidx.compose.runtime.derivedStateOf { frozenBlurred != null && overlayOpen && overlayAnimState.value > 0.97f && appDepth.value < 0.01f }
    }
    // Overlay panels refract blurred stills (blurred wallpaper + blurred home) and skip their own live blur.
    val panelWallLayer = rememberGraphicsLayer()
    val panelHomeLayer = rememberGraphicsLayer()
    // As soft as the screen behind them: a panel over blurred Home must not show it sharper than it is.
    val panelWall = rememberBlurredCopy(snapshot.image, glass.sceneBlur, soft = settings.homeBlur)
    val panelHome = frozenBlurred
    val stills = hasWallpaper && panelWall != null && panelHome != null
    // Glass on the pages refracts the blurred wallpaper still, not the live copy: every widget, folder
    // and App Library panel otherwise re-blurred the wallpaper on every frame of a swipe.
    // On a softly blurred Home it is the very picture the page shows, as on iOS: blurred less than the page, the
    // trees of a photo showed through the dock and widgets, but not around them.
    val pagesWallLayer = rememberGraphicsLayer()
    val pagesWall = rememberBlurredCopy(
        snapshot.image,
        if (settings.homeBlur) HomeBlur.value else glass.blurRadius,
        snapshot.image?.let { it.width.toFloat() / snapshot.screenWidth.coerceAtLeast(1) } ?: 1f,
        soft = settings.homeBlur,
    )
    // One balanced dim (see PremiumDim) behind every page; Today always has it, the other pages follow
    // the "darker pages" switch. It is baked into the wallpaper copy glass refracts, so widgets over it
    // are not brighter than the dimmed screen around them.
    val pageDimAlpha = remember(snapshot, settings.homeBlur) {
        // The soft blur already has iOS's brightness. Its picture hides the dim when the wallpaper moves with the
        // phone, so only the glass got darker: grey slabs on a bright page.
        if (settings.homeBlur) 0f else PremiumDim.alphaFor(snapshot.luminance(0f, 0f, snapshot.screenWidth.toFloat(), snapshot.screenHeight.toFloat()))
    }
    // Derived: swiping between home pages leaves it unchanged, so the wallpaper copies (and every
    // panel refracting them) aren't redrawn on each frame of the swipe.
    val dimState = remember(settings.darkerPages) {
        androidx.compose.runtime.derivedStateOf {
            if (settings.darkerPages) 1f
            else (TODAY_PAGES - (ringState.value.of(pagerState.currentPage) + pagerState.currentPageOffsetFraction)).coerceIn(0f, 1f)
        }
    }
    val dimFraction = { dimState.value }
    val moving = rememberMovingPicture(snapshot, blurred = settings.homeBlur)
    // A moving wallpaper leans by itself, and the shifted copy would lie on top of it.
    val parallaxOn = settings.wallpaperParallax && hasWallpaper && !reduced && moving == null
    val tilt = rememberDeviceTilt(parallaxOn)
    val parallax = if (parallaxOn) ({ tilt.value }) else null
    // The soft picture stands still, so the glass over it must show it standing still as well.
    val pagesParallax = if (settings.homeBlur) null else parallax
    val wallDim = { dimFraction() * pageDimAlpha }
    val pagesBackdrop = remember(wallpaperOnly, pagesWall, parallaxOn, wallDim) {
        if (hasWallpaper && pagesWall != null) Backdrop(listOf(pagesWallLayer), snapshot, preBlurred = true, still = wallpaperStill(pagesWall, wallDim, pagesParallax), soft = settings.homeBlur) else wallpaperOnly
    }
    val overlayBackdrop = remember(hasWallpaper, snapshot, frozen, stills, panelWall, panelHome) {
        if (stills) Backdrop(listOf(panelWallLayer, panelHomeLayer), snapshot, preBlurred = true, still = Still(panelWall!!, over = panelHome), soft = settings.homeBlur)
        else Backdrop(if (frozen) base + frozenHomeLayer else base, snapshot)
    }

    // Status bar icons follow the wallpaper brightness.
    LaunchedEffect(lightWallpaper) {
        WindowCompat.getInsetsController(activity.window, activity.window.decorView).apply {
            isAppearanceLightStatusBars = lightWallpaper
            isAppearanceLightNavigationBars = lightWallpaper
        }
    }

    // First run: walk through the HyperOS setup.
    LaunchedEffect(settings.onboardingDone) {
        if (!settings.onboardingDone) openSettings("setup")
    }

    // HOME also resets a partially completed app-launch depth animation, so a cancelled
    // launch or an interrupted drawer transition can never leave home stuck behind blur.
    suspend fun returnHome() {
        val hadOverlay = ui.overlayOpen || ui.editMode || widgetUi.open || widgetUi.arranging != null
        ui.closeAll()
        widgetUi.closeAll()
        widgetUi.arranging = null
        keyboard?.hide()
        focusManager.clearFocus(force = true)
        ui.drag.end()
        appLaunched = false
        appDepth.snapTo(0f)
        frozenHome = null
        if (!hadOverlay) goTo(layoutState.value.defaultPage + TODAY_PAGES)
    }
    val returnHomeAction = rememberUpdatedState<suspend () -> Unit> { returnHome() }
    LaunchedEffect(homePresses) {
        if (homePresses != 0) returnHomeAction.value()
    }
    // HyperOS may not send onNewIntent for GLOBAL_ACTION_HOME when Home is already in front.
    // The gesture service delivers that case directly; no replay is kept for a later resume.
    val lifecycle = androidx.lifecycle.compose.LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(lifecycle) {
        lifecycle.repeatOnLifecycle(androidx.lifecycle.Lifecycle.State.RESUMED) {
            HomeNavigation.requests.collect { returnHomeAction.value() }
        }
    }

    BackHandler(enabled = true) {
        if (!widgetUi.closeTop() && !ui.closeTop()) {
            scope.launch { goTo(layoutState.value.defaultPage + TODAY_PAGES) }
        }
    }

    // Once both stores are loaded: drop widget instances and Android widget ids nothing uses.
    val widgetStore by widgetUi.repo.state.collectAsState()
    LaunchedEffect(widgetStore != null) {
        if (widgetStore != null) widgetUi.repo.prune(layoutState.value.widgets.map { it.id }.toSet())
    }
    // Phase 5 default home (header, photo and calendar widgets), once the app grid exists.
    LaunchedEffect(widgetStore != null, layout.known.isNotEmpty()) {
        if (widgetStore != null && layoutState.value.known.isNotEmpty()) {
            delay(300)
            widgetUi.seedHomeIfNeeded(layoutState.value)
        }
    }

    // Ultra-immersive: hide the status bar (and the nav bar when Glass gestures replace it) on
    // home and in the drawer; a swipe from the edge reveals them transiently.
    val lifecycleTick = remember { androidx.compose.runtime.mutableIntStateOf(0) }
    androidx.lifecycle.compose.LifecycleEventEffect(androidx.lifecycle.Lifecycle.Event.ON_RESUME) {
        lifecycleTick.intValue++
        // Back from an app: the home springs forward out of depth and comes into focus.
        // HyperOS cross-fades our window in for ~150 ms after resume; hold the pushed-back pose
        // through the start of it so the motion is seen, then ease forward (measured on a Turbo 5).
        if (appDepth.value > 0f) scope.launch {
            appDepth.snapTo(1f)
            delay(70)
            appDepth.animateTo(0f, HomeReturn)
        }
    }
    androidx.lifecycle.compose.LifecycleEventEffect(androidx.lifecycle.Lifecycle.Event.ON_PAUSE) { appLaunched = false }
    // Home starts again about 30 ms after the lock screen begins to leave.
    androidx.lifecycle.compose.LifecycleEventEffect(androidx.lifecycle.Lifecycle.Event.ON_START) { scope.launch { HomeArrival.back(still = reduced) } }
    androidx.lifecycle.compose.LifecycleEventEffect(androidx.lifecycle.Lifecycle.Event.ON_STOP) { HomeArrival.left(activity) }
    LaunchedEffect(settings.immersive, lifecycleTick.intValue) {
        val gesturesOn = com.shivam.glasslauncher.gestures.GlassGestureService.isEnabled(activity)
        ImmersiveMode.apply(activity.window, settings.immersive, hideNavigation = gesturesOn)
    }

    // KLWP and other live wallpapers scroll with the pages through wallpaper offsets. With a
    // static wallpaper the offset stays centred so Glass's wallpaper copy lines up for refraction.
    LaunchedEffect(snapshot.isLive, homePageCount) {
        if (!snapshot.isLive) return@LaunchedEffect
        androidx.compose.runtime.snapshotFlow { ringState.value.of(pagerState.currentPage) + pagerState.currentPageOffsetFraction }.collect { pos ->
            WallpaperOffsets.scroll(activity, pos, homePageCount + TODAY_PAGES + 1)
        }
    }

    val ctx = HomeContext(
        apps = appsByKey,
        labels = layout.labels,
        badges = badges,
        showLabels = settings.showLabels,
        showBadges = settings.showBadges,
        editMode = ui.editMode,
        lightWallpaper = lightWallpaper,
        appearance = settings.appearance,
    )

    fun computeHover(at: Offset): DropTarget? {
        val info = ui.drag.info ?: return null
        val lay = layoutState.value
        val page = ringState.value.of(pagerState.currentPage) - TODAY_PAGES
        var best: DropTarget? = null
        var bestDist = Float.MAX_VALUE
        var bestRect: Rect? = null
        var bestItem: com.shivam.glasslauncher.data.HomeItem? = null
        for ((i, r) in ui.drag.dockCells) {
            val d = (r.center - at).getDistance()
            if (d < bestDist && d < r.width * 1.1f) {
                bestDist = d; best = DropTarget.DockCell(i, false); bestRect = r; bestItem = lay.dock.getOrNull(i)
            }
        }
        if (page in 0 until homeCountState.value) {
            for ((key, r) in ui.drag.pageCells) {
                if (key.first != page || r.width <= 0f) continue
                val d = (r.center - at).getDistance()
                if (d < bestDist && d < r.width * 1.2f) {
                    bestDist = d; best = DropTarget.Cell(page, key.second, false); bestRect = r
                    bestItem = lay.pages.getOrNull(page)?.getOrNull(key.second)
                }
            }
        }
        val rect = bestRect ?: return null
        val isSelf = when (val b = best) {
            is DropTarget.Cell -> info.from == Slot.Page(b.page, b.index)
            is DropTarget.DockCell -> info.from == Slot.Dock(b.index)
            null -> false
        }
        val canMerge = bestItem != null && !isSelf && info.item is AppItem && bestDist < rect.width * 0.36f && best != ui.drag.gap
        return when (val b = best) {
            is DropTarget.Cell -> b.copy(merge = canMerge)
            is DropTarget.DockCell -> b.copy(merge = canMerge)
            null -> null
        }
    }

    val callbacks = remember(vm, ui) {
        object : HomeCallbacks {
            /** Opens the gap, or lifts and lands the held icon. */
            var making: kotlinx.coroutines.Job? = null
            var lifting: kotlinx.coroutines.Job? = null

            override fun launch(entry: com.shivam.glasslauncher.data.AppEntry, bounds: android.graphics.Rect?) {
                if (vm.isLocked(entry)) {
                    ui.lockPrompt = LockPrompt(entry, bounds)
                } else {
                    if (!reduced) {
                        appLaunched = true
                        scope.launch {
                            appDepth.animateTo(1f, androidx.compose.animation.core.tween(240, easing = androidx.compose.animation.core.FastOutSlowInEasing))
                            // The launch failed or was blocked (we were never paused): come back.
                            delay(600)
                            if (appLaunched) { appLaunched = false; appDepth.animateTo(0f, HomeReturn) }
                        }
                    }
                    vm.launchNow(activity, entry, bounds)
                    ui.folder = null
                }
            }
            override fun openFolder(folder: FolderItem, bounds: Rect) { ui.folder = OpenFolder(folder.id, null, bounds) }
            override fun showMenu(target: MenuTarget) { ui.menu = target }
            override fun startDrag(info: DragInfo, at: Offset) {
                ui.menu = null
                making?.cancel()
                ui.drag.start(info, at)
                lifting?.cancel()
                lifting = scope.launch { androidx.compose.animation.core.animate(0f, 1f, animationSpec = androidx.compose.animation.core.spring(0.6f, 500f)) { v, _ -> ui.drag.lift = v } }
                // Dragged out of the App Library: show the last Home page to drop on, as on iOS.
                val page = ringState.value.of(pagerState.currentPage) - TODAY_PAGES
                if (info.from is Slot.Outside && page !in 0 until homeCountState.value) {
                    scope.launch { goTo(homeCountState.value - 1 + TODAY_PAGES) }
                }
            }
            override fun drag(at: Offset) {
                if (ui.drag.landing) return
                ui.drag.pointer = at
                val h = computeHover(at)
                if (h != ui.drag.hover) {
                    val merge = (h as? DropTarget.Cell)?.merge == true || (h as? DropTarget.DockCell)?.merge == true
                    if (merge) haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    ui.drag.hover = h
                    making?.cancel()
                    val drag = ui.drag.info
                    if (drag == null || h == null || merge) { ui.drag.way = emptyMap(); ui.drag.gap = null }
                    // Only once the finger rests: icons it just passes stay, and going straight to the middle of one makes a folder.
                    else making = scope.launch {
                        delay(if (ui.drag.gap == null) 170 else 90)
                        val way = LayoutOps.makeWay(layoutState.value, drag.from, h)
                        if (way.isNotEmpty()) haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        ui.drag.way = way
                        ui.drag.gap = h.takeIf { way.isNotEmpty() }
                    }
                }
            }
            override fun endDrag() {
                val info = ui.drag.info?.takeUnless { ui.drag.landing } ?: return
                making?.cancel()
                val target = ui.drag.hover
                if (target != null) vm.move(info.from, target)
                // It flies from the finger into its cell (or shrinks into the folder), and is drawn by the cell from then on.
                val merge = (target as? DropTarget.Cell)?.merge == true || (target as? DropTarget.DockCell)?.merge == true
                val cell = when (target) {
                    is DropTarget.Cell -> ui.drag.pageCells[target.page to target.index]
                    is DropTarget.DockCell -> ui.drag.dockCells[target.index]
                    null -> (info.from as? Slot.Page)?.takeIf { it.page == ringState.value.of(pagerState.currentPage) - TODAY_PAGES }?.let { ui.drag.pageCells[it.page to it.index] }
                        ?: (info.from as? Slot.Dock)?.let { ui.drag.dockCells[it.index] }
                }
                if (cell == null || reduced) { ui.drag.end(); return }
                ui.drag.hover = null
                ui.drag.landing = true
                lifting?.cancel()
                lifting = scope.launch {
                    val start = ui.drag.pointer
                    val lift = ui.drag.lift
                    val end = cell.topLeft + info.touchOffset + Offset((cell.width - info.iconSizePx) / 2f, (cell.height - info.iconSizePx) / 2f)
                    try {
                        androidx.compose.animation.core.animate(0f, 1f, animationSpec = androidx.compose.animation.core.spring(0.86f, 520f, 0.004f)) { v, _ ->
                            ui.drag.pointer = androidx.compose.ui.geometry.lerp(start, end, v)
                            ui.drag.lift = lift + ((if (merge) -5f else 0f) - lift) * v.coerceIn(0f, 1f)
                        }
                    } finally { if (ui.drag.info === info) ui.drag.end() }
                    ui.drag.way = emptyMap()
                }
            }
            override fun cancelDrag() { making?.cancel(); lifting?.cancel(); ui.drag.end(); ui.drag.way = emptyMap() }
            override fun remove(slot: Slot) { vm.removeFromHome(slot) }
            override fun lockScreen() {
                if (!vm.lockScreen()) {
                    ui.toast.show("Double-tap to lock needs Glass Gestures.", "Set up") { openSettings("check") }
                }
            }
        }
    }

    launchHolder[0] = { e, b -> callbacks.launch(e, b) }

    // Settings → Home gestures.
    fun needsGestures() = ui.toast.show("This gesture needs Glass Gestures.", "Set up") { openSettings("check") }
    fun runAction(b: GestureBinding, at: Offset) {
        val service = com.shivam.glasslauncher.gestures.GlassGestureService.instance
        when (b.action) {
            HomeAction.None -> Unit
            HomeAction.AppDrawer -> ui.drawer.open = true
            HomeAction.Spotlight -> ui.openSpotlight(originRect(at))
            HomeAction.NotificationCenter, HomeAction.ControlCenter -> {
                val kind = if (b.action == HomeAction.ControlCenter) com.shivam.glasslauncher.overlay.PanelKind.ControlCenter else com.shivam.glasslauncher.overlay.PanelKind.NotificationCenter
                if (!com.shivam.glasslauncher.overlay.OverlayRuntime.openPanel(kind)) needsGestures()
            }
            HomeAction.Notifications -> if (service?.globalAction(android.accessibilityservice.AccessibilityService.GLOBAL_ACTION_NOTIFICATIONS) != true) StatusBarPanels.expand(activity, quickSettings = false)
            HomeAction.QuickSettings -> if (service?.globalAction(android.accessibilityservice.AccessibilityService.GLOBAL_ACTION_QUICK_SETTINGS) != true) StatusBarPanels.expand(activity, quickSettings = true)
            HomeAction.Recents -> if (service?.globalAction(android.accessibilityservice.AccessibilityService.GLOBAL_ACTION_RECENTS) != true) needsGestures()
            HomeAction.LockScreen -> callbacks.lockScreen()
            HomeAction.EditHome -> ui.editMode = true
            HomeAction.Today -> scope.launch { goTo(0) }
            HomeAction.AppLibrary -> scope.launch { goTo(ringState.value.size - 1) }
            HomeAction.Settings -> openSettings(null)
            HomeAction.LaunchApp -> b.appKey?.let { appsByKey[it] }?.let { callbacks.launch(it, null) } ?: ui.toast.show("That app isn't installed any more")
        }
    }
    val gestureMap = settings.homeGestures
    val gestureMapState = rememberUpdatedState(gestureMap)
    val runActionState = rememberUpdatedState(::runAction)
    val doubleTap = remember { { runActionState.value(HomeGestureMap.of(gestureMapState.value, HomeGesture.DoubleTap), Offset.Zero) } }
    val doubleTapBound = HomeGestureMap.of(gestureMap, HomeGesture.DoubleTap).action != HomeAction.None

    val onString = settings.appearance.homeAnimation == com.shivam.glasslauncher.data.HomeAnimation.String && !reduced
    if (onString) LaunchedEffect(pagerState) {
        // Icons 47 dp apart may come 20 dp closer to each other.
        PageString.follow({ pagerState.isScrollInProgress }, { (pagerState.currentPage + pagerState.currentPageOffsetFraction) * pagerState.layoutInfo.pageSize }, with(density) { 20.dp.toPx() })
    }

    // While dragging, dwell near a screen edge to flip pages.
    LaunchedEffect(dragging) {
        var dwell = 0
        while (ui.drag.info != null) {
            delay(50)
            if (ui.drag.landing) continue
            val x = ui.drag.pointer.x
            val w = screenWidthPx
            val edge = with(density) { 28.dp.toPx() }
            val dir = when {
                x < edge -> -1
                x > w - edge -> 1
                else -> 0
            }
            dwell = if (dir != 0) dwell + 1 else 0
            if (dwell >= 10) {
                dwell = 0
                val cur = ringState.value.of(pagerState.currentPage)
                val target = (cur + dir).coerceIn(TODAY_PAGES, homeCountState.value - 1 + TODAY_PAGES)
                if (target != cur) {
                    goTo(target)
                    callbacks.drag(ui.drag.pointer)
                }
            }
        }
    }

    GlassTheme(style = glass, light = light, fallbackLuminance = snapshot.globalLuminance, backdrop = homeBackdrop) {
        CompositionLocalProvider(LocalIconRenderer provides vm.icons, LocalIconGeneration provides generation, LocalWidgetEnv provides widgetEnv) {
            WidgetHostLifecycle()
            // Not while something of Home's own covers the wallpaper: an overlay, the Today view or the App Library.
            if (moving != null) MovingWallpaper(moving, swiping = { pagerState.isScrollInProgress }) {
                val page = ringState.value.of(pagerState.currentPage)
                ui.overlayOpen || widgetUi.open || (page !in TODAY_PAGES until homeCountState.value + TODAY_PAGES && !pagerState.isScrollInProgress)
            }
            Box(Modifier.fillMaxSize().then(homeReveal(vm)).outsideDragTracker(ui.drag, callbacks)) {
                SnapshotBackdropLayer(frozenHome, frozenHomeLayer)
                SnapshotBackdropLayer(panelWall, panelWallLayer)
                SnapshotBackdropLayer(panelHome, panelHomeLayer)
                WallpaperBackdropLayer(snapshot, wallpaperLayer, hasWallpaper, parallax = parallax, dim = wallDim)
                if (pagesWall != null) WallpaperBackdropLayer(snapshot, pagesWallLayer, hasWallpaper, parallax = pagesParallax, dim = wallDim, still = pagesWall)

                // As on iOS the wallpaper blurs behind the App Library and Today view (HyperOS's window blur
                // skips the system wallpaper, so this is our own blurred copy, faded in with the swipe).
                val img = snapshot.image
                val sideBlurImg = panelWall // Same wallpaper/radius: reuse the prepared texture.
                if (img != null) {
                    val sideFraction = {
                        val pos = ringState.value.of(pagerState.currentPage) + pagerState.currentPageOffsetFraction
                        // Live page count: these lambdas sit in remembered derivedStateOf, which kept the count from
                        // when Home was first drawn, so a newly added page read as the App Library (no dock).
                        maxOf((pos - (homeCountState.value - 1 + TODAY_PAGES)).coerceIn(0f, 1f), (TODAY_PAGES - pos).coerceIn(0f, 1f))
                    }
                    val homeBlur = settings.homeBlur
                    val showSideBlur by remember { androidx.compose.runtime.derivedStateOf { sideFraction() > 0.01f } }
                    // "Blur wallpaper on Home": a softer blur under the home pages, full blur on the side pages.
                    if (homeBlur && pagesWall != null) SoftImage(pagesWall, Modifier.fillMaxSize())
                    if (showSideBlur && sideBlurImg != null) SoftImage(
                        sideBlurImg,
                        Modifier.fillMaxSize().graphicsLayer { alpha = first { sideFraction() }; compositingStrategy = androidx.compose.ui.graphics.CompositingStrategy.ModulateAlpha },
                    )
                }

                // Base layer under an overlay: the pre-blurred wallpaper, else solid tinted glass.
                if (showBlurFallback) {
                    if (sideBlurImg != null) {
                        Image(
                            sideBlurImg,
                            contentDescription = null,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.fillMaxSize().graphicsLayer { alpha = overlayAnimState.value; compositingStrategy = androidx.compose.ui.graphics.CompositingStrategy.ModulateAlpha },
                        )
                    } else {
                        GlassSurface(
                            Modifier.fillMaxSize().graphicsLayer { alpha = overlayAnimState.value; compositingStrategy = androidx.compose.ui.graphics.CompositingStrategy.ModulateAlpha },
                            shape = GlassShape.rounded(0.dp),
                            backdrop = null,
                            role = null,
                        )
                    }
                }

                // On screen the dim covers the system wallpaper and our blurred copies; with parallax the recorded
                // copy is drawn on screen already (dimmed), so no second layer.
                if (!parallaxOn) Box(Modifier.fillMaxSize().graphicsLayer { alpha = first { dimFraction() }; compositingStrategy = androidx.compose.ui.graphics.CompositingStrategy.ModulateAlpha }.premiumDim(pageDimAlpha))
                else if (showBlurFallback) Box(Modifier.fillMaxSize().graphicsLayer { alpha = first { dimFraction() } * overlayAnimState.value.coerceIn(0f, 1f); compositingStrategy = androidx.compose.ui.graphics.CompositingStrategy.ModulateAlpha }.premiumDim(pageDimAlpha))

                Box(
                    Modifier
                        .fillMaxSize()
                        // Read in the layer block, not in composition: animating it redraws, never recomposes.
                        .graphicsLayer {
                            alpha = if (first { showFrozenBlur }) 0f else 1f
                            val depth = appDepth.value
                            val r = (depth * 14f).dp.toPx()
                            renderEffect = if (r >= 0.5f) androidx.compose.ui.graphics.BlurEffect(r, r, androidx.compose.ui.graphics.TileMode.Clamp) else null
                            clip = r >= 0.5f
                            val sc = 1f - 0.1f * depth
                            scaleX = sc
                            scaleY = sc
                        }
                        .recordBackdrop(homeLayer).testTag("launcher-home"),
                ) {
                    // Status bar space is kept even while immersive hides it (as on iOS); the dock keeps its own bottom margin.
                    // Pages run full height under the dots and dock (home pages pad for them), so the App Library
                    // and Today view are not cut off by the faded-out dock's space.
                    var chromeHeight by remember { androidx.compose.runtime.mutableIntStateOf(0) }
                    val chromePad = with(LocalDensity.current) { chromeHeight.toDp() }
                    Box(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.statusBarsIgnoringVisibility)) {
                        Box(
                            Modifier
                                .fillMaxSize()
                                .recordBackdrop(pagesLayer)
                                .then(if (onString) PageString.touches() else Modifier)
                                .homeGestures(
                                    enabled = !dragging && !ui.editMode && ringPage in TODAY_PAGES until homePageCount + TODAY_PAGES,
                                    isBound = { g -> HomeGestureMap.of(gestureMapState.value, g).action != HomeAction.None },
                                    onGesture = { g, at -> runActionState.value(HomeGestureMap.of(gestureMapState.value, g), at) },
                                ),
                        ) {
                            HorizontalPager(
                                state = pagerState,
                                modifier = Modifier.fillMaxSize(),
                                beyondViewportPageCount = ring.beyondViewport,
                                userScrollEnabled = !dragging,
                                key = { ring.key(it, pagerState.currentPage) },
                            ) { pagerPage ->
                                // Asked once: what is composed under a page's key stays that page wherever it moves.
                                val real = remember { ring.isPage(pagerPage, androidx.compose.runtime.snapshots.Snapshot.withoutReadObservation { pagerState.currentPage }) }
                                if (!real) return@HorizontalPager
                                val pieces = rememberPagePieces(pagerState, pagerPage, ring.beyondViewport)
                                val begun by remember(pieces) { androidx.compose.runtime.derivedStateOf { pieces.intValue > 0 } }
                                if (!begun) return@HorizontalPager
                                val page = ring.of(pagerPage) - TODAY_PAGES
                                val homeAnim = if (reduced) com.shivam.glasslauncher.data.HomeAnimation.Slide else settings.appearance.homeAnimation
                                val isHome = page in 0 until homePageCount
                                Box(Modifier.fillMaxSize().padding(bottom = if (isHome) chromePad else 0.dp).graphicsLayer {
                                    if (isHome) {
                                        homePageTransition(homeAnim, pagerState.currentPage + pagerState.currentPageOffsetFraction - pagerPage)
                                        // Edit mode: the toolbar (Settings, pages, share, +, Done) sits above the first row, so the page slides down under it.
                                        translationY += editShift.value
                                    }
                                }) {
                                CompositionLocalProvider(LocalBackdrop provides pagesBackdrop, LocalPieces provides pieces) {
                                    if (page < 0) {
                                        // The dim keeps white text at AA for any wallpaper, so Today always uses light text.
                                        TodayView(widgetUi, ui.editMode, { ui.editMode = it }, lightWallpaper = false)
                                    } else if (page < homePageCount) {
                                        val pageWidgets = layout.widgetsOn(page)
                                        HomeGridPage(
                                            page = page,
                                            items = layout.pages.getOrNull(page) ?: HomeLayout.emptyPage(),
                                            ctx = ctx,
                                            drag = ui.drag,
                                            callbacks = callbacks,
                                            onDoubleTap = if (doubleTapBound) doubleTap else null,
                                            onLongPressEmpty = if (ui.editMode) null else ({
                                                haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                                                ui.editMode = true
                                            }),
                                            blocked = remember(layout, page) { layout.blockedCells(page) },
                                            widgetLayer = { cellW, cellH, insets -> HomeWidgetsLayer(page, pageWidgets, cellW, cellH, widgetUi, ui.editMode, insets, ctx.appearance.labelSize) },
                                        )
                                    } else {
                                        AppLibrary(
                                            groups = groups,
                                            allApps = visibleApps,
                                            label = { ctx.label(it) },
                                            lightWallpaper = lightWallpaper,
                                            onLaunch = { e, b -> callbacks.launch(e, b) },
                                            onOpenGroup = { g, r -> ui.folder = OpenFolder(null, g.id, r) },
                                            onMenu = { ui.menu = it },
                                            callbacks = callbacks,
                                        )
                                    }
                                }
                                }
                            }
                        }
                        // 0 on home pages, 1 on the App Library or the Today view: the dock and dots fade out.
                        val libraryState = remember {
                            androidx.compose.runtime.derivedStateOf {
                                val pos = ringState.value.of(pagerState.currentPage) + pagerState.currentPageOffsetFraction
                                // Live page count: a remembered count made a newly added page read as the App Library (no dock).
                                maxOf((pos - (homeCountState.value - 1 + TODAY_PAGES)).coerceIn(0f, 1f), (TODAY_PAGES - pos).coerceIn(0f, 1f))
                            }
                        }
                        val libraryFraction = { libraryState.value }
                        // Fully on the Library/Today: drop the chrome so it can't catch their touches (its height is kept).
                        val chromeGone by remember { androidx.compose.runtime.derivedStateOf { libraryFraction() > 0.99f } }
                        if (!chromeGone) Column(
                            Modifier.align(Alignment.BottomCenter).fillMaxWidth()
                                .onSizeChanged { chromeHeight = it.height },
                        ) {
                        Box(
                            Modifier.fillMaxWidth().padding(top = 4.dp, bottom = 14.dp).graphicsLayer { alpha = 1f - first { libraryFraction() }; arrive(0f, 1f) },
                            contentAlignment = Alignment.Center,
                        ) {
                            // Home pages end above the pill and dock, so both refract the wallpaper's still:
                            // refracting the live pages re-blurred the whole page on every frame of a swipe.
                            CompositionLocalProvider(LocalBackdrop provides pagesBackdrop) {
                                PageDots(
                                    homePages = homePageCount,
                                    current = ringPage - TODAY_PAGES,
                                    showDots = pillDots,
                                    onClick = { origin -> ui.openSpotlight(origin) },
                                )
                            }
                        }
                        CompositionLocalProvider(LocalBackdrop provides pagesBackdrop) { Dock(
                            items = layout.dock,
                            ctx = ctx,
                            drag = ui.drag,
                            callbacks = callbacks,
                            onBounds = { },
                            modifier = Modifier
                                .graphicsLayer {
                                    val f = first { libraryFraction() }
                                    alpha = 1f - f
                                    translationY = f * 140.dp.toPx()
                                    arrive(0f, 1f)
                                },
                        ) }
                        }
                    }
                }

                // The home blurs under an overlay by fading in one still, blurred copy of it: blurring the live
                // full-screen home on every frame made opening Spotlight and folders miss frames.
                if (frozenBlurred != null) Image(
                    frozenBlurred,
                    contentDescription = null,
                    contentScale = ContentScale.FillBounds,
                    modifier = Modifier.fillMaxSize().graphicsLayer { alpha = overlayAnimState.value.coerceIn(0f, 1f); compositingStrategy = androidx.compose.ui.graphics.CompositingStrategy.ModulateAlpha },
                )

                // Edit-mode toolbar ("jiggle mode"); the Today view has its own buttons.
                if (ui.editMode && ringPage >= TODAY_PAGES) {
                    Row(
                        Modifier.fillMaxWidth().windowInsetsPadding(WindowInsets.statusBarsIgnoringVisibility).padding(horizontal = 16.dp, vertical = 6.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            GlassButton("Settings", onClick = { openSettings(null) }, icon = GlassIcons.Gear)
                            GlassIconButton(GlassIcons.Palette, onClick = { ui.customise = true })
                            GlassIconButton(WidgetGlyphs.Pages, onClick = { widgetUi.pageManager = true })
                            // Share your home screen: rendered from our own layers, never a screenshot.
                            GlassIconButton(com.shivam.glasslauncher.ui.drawer.DrawerGlyphs.Share, onClick = {
                                ui.editMode = false
                                scope.launch {
                                    delay(450)
                                    if (!HomeShare.share(activity, homeLayer, snapshot)) ui.toast.show("Couldn't render the home screen")
                                }
                            })
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            GlassIconButton(GlassIcons.Plus, onClick = {
                                val home = (ringPage - TODAY_PAGES).coerceIn(0, layout.pages.size - 1)
                                widgetUi.picker = PickerTarget.Home(home)
                            })
                            GlassButton("Done", onClick = { ui.editMode = false }, prominent = true)
                        }
                    }
                }

                if (!reduced) ChargeWave()
                IconDepth.Follow(settings.appearance.iconDepth && !reduced) { pagerState.isScrollInProgress || ui.overlayOpen || ui.drag.info != null }

                CustomiseSheet(visible = ui.customise && ui.editMode, settings = settings, say = { ui.toast.show(it) }, onDismiss = { ui.customise = false })

                // Icon following the finger while dragging.
                ui.drag.info?.let { info ->
                    val size = with(density) { info.iconSizePx.toDp() }
                    val p = ui.drag.pointer - info.touchOffset
                    Box(
                        Modifier
                            .offset { IntOffset(p.x.roundToInt(), p.y.roundToInt()) }
                            .size(size)
                            .graphicsLayer { val s = 1f + 0.12f * ui.drag.lift; scaleX = s; scaleY = s; alpha = 1f - 0.04f * abs(ui.drag.lift) },
                    ) {
                        when (val item = info.item) {
                            is AppItem -> info.entry?.let { AppIconImage(it, size) }
                            is FolderItem -> FolderIcon(item, appsByKey, size)
                        }
                    }
                }

                CompositionLocalProvider(LocalBackdrop provides overlayBackdrop) {
                    com.shivam.glasslauncher.ui.drawer.AppDrawerOverlay(ui, vm, layout, settings, ctx, callbacks, openSettings, snapshot.globalLuminance)
                    FolderOverlay(ui, layout, groups, ctx, callbacks)
                    SpotlightOverlay(
                        ui = ui,
                        vm = vm,
                        label = { ctx.label(it) },
                        onLaunch = { e, b -> callbacks.launch(e, b) },
                    )
                    ContextMenuOverlay(ui, vm, layout, ctx, callbacks)
                    RenameOverlay(ui, vm)
                    LockPromptOverlay(ui, vm, ctx)
                    WidgetOverlays(widgetUi, ui, layout, homeLayer)
                    GlassToastHost(ui.toast)
                }
            }
        }
    }
}

/** Home coming back from an app (about 320 ms, decelerating). */
/**
 * Compose walks the whole screen for accessibility services ten times a second while anything moves, some 14% of the main
 * thread in a swipe. Glass's own gesture service switches that on without reading it: with no other service once a second is plenty.
 */
@OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)
@Composable
private fun CalmAccessibilityEvents() {
    val view = androidx.compose.ui.platform.LocalView.current
    androidx.lifecycle.compose.LifecycleResumeEffect(view) {
        val others = view.context.getSystemService(android.view.accessibility.AccessibilityManager::class.java)
            .getEnabledAccessibilityServiceList(android.accessibilityservice.AccessibilityServiceInfo.FEEDBACK_ALL_MASK)
            .any { it.resolveInfo?.serviceInfo?.packageName != view.context.packageName }
        (view as? androidx.compose.ui.node.RootForTest)?.setAccessibilityEventBatchIntervalMillis(if (others) 100L else 1_000L)
        onPauseOrDispose { }
    }
}

private val HomeReturn = androidx.compose.animation.core.tween<Float>(320, easing = androidx.compose.animation.core.CubicBezierEasing(0.2f, 0f, 0f, 1f))

/** Pages before the first home page in the pager (the Today view). */
private const val TODAY_PAGES = 1

private val AllPieces = androidx.compose.runtime.mutableIntStateOf(Int.MAX_VALUE)

/** How much of its page may be built by now: the page itself, then its widgets, rows or tiles one by one. */
internal val LocalPieces = androidx.compose.runtime.staticCompositionLocalOf<androidx.compose.runtime.IntState> { AllPieces }

/**
 * 0 while [pagerPage] is still off screen during a swipe. Building all widgets of a page at once cost a 45-60 ms frame per page turn (Redmi Turbo 5), which a quick second swipe
 * ran into. It is built once the pages rest, or as soon as its edge comes into view, a piece per frame. Pages past
 * [beyond] are only prefetched: the pager lays them out in the first frame of the next swipe, so they stay empty.
 */
@Composable
private fun rememberPagePieces(pager: androidx.compose.foundation.pager.PagerState, pagerPage: Int, beyond: Int): androidx.compose.runtime.IntState {
    val place by rememberUpdatedState(pagerPage)
    fun away() = abs(pager.currentPage + pager.currentPageOffsetFraction - place)
    val pieces = remember { androidx.compose.runtime.mutableIntStateOf(if (androidx.compose.runtime.snapshots.Snapshot.withoutReadObservation { away() < 1f }) Int.MAX_VALUE else 0) }
    LaunchedEffect(Unit) {
        if (pieces.intValue == 0) androidx.compose.runtime.snapshotFlow { (away() < 1f) to (pager.isScrollInProgress || away() > beyond + 0.5f) }.collectLatest { (near, wait) ->
            if (!near && wait) return@collectLatest
            if (!near) delay(150) // The pager also reads as stopped between the finger lifting and the glide.
            while (pieces.intValue < 16) {
                pieces.intValue++
                androidx.compose.runtime.withFrameNanos { }
            }
            pieces.intValue = Int.MAX_VALUE
        }
    }
    return pieces
}

/**
 * Maps pager pages to ring pages (0 = Today, then home pages, last = App Library). Without
 * [infinite] they are the same; with it the pager holds [LOOPS] copies of the ring.
 */
@androidx.compose.runtime.Immutable
internal data class PagerRing(val size: Int, val infinite: Boolean) {
    val pagerCount = if (infinite) size * LOOPS else size
    val start = if (infinite) size * (LOOPS / 2) else 0
    /** Pages kept composed on each side: all there are. */
    val beyondViewport = if (infinite) size / 2 else size
    /**
     * In a loop the page that drops out on one side is the one that comes in on the other. Under one key it moves
     * there; it used to be thrown away and built again on every swipe, app widgets and all (up to 28 ms in a frame).
     * The [size] places around [current] hold the pages, any further one a stand-in.
     */
    fun key(pager: Int, current: Int): Int = if (!infinite) pager else if (isPage(pager, current)) of(pager) else size + pager
    fun isPage(pager: Int, current: Int) = !infinite || pager - current in -((size - 1) / 2)..size / 2
    fun of(pager: Int) = if (infinite) Math.floorMod(pager - start, size) else pager
    /** The pager page showing [ringTarget] closest to [from]. */
    fun nearest(from: Int, ringTarget: Int): Int {
        if (!infinite) return ringTarget
        var d = Math.floorMod(ringTarget - of(from), size)
        if (d > size / 2) d -= size
        return (from + d).coerceIn(0, pagerCount - 1)
    }
    companion object { const val LOOPS = 2000 }
}

/** Home page transition (Settings → Appearance → Home animation); [o] is the page's offset from the centre. */
private fun androidx.compose.ui.graphics.GraphicsLayerScope.homePageTransition(anim: com.shivam.glasslauncher.data.HomeAnimation, o: Float) {
    val a = abs(o).coerceIn(0f, 1f)
    when (anim) {
        // Its columns move one by one, see PageString.
        com.shivam.glasslauncher.data.HomeAnimation.Slide, com.shivam.glasslauncher.data.HomeAnimation.String -> Unit
        com.shivam.glasslauncher.data.HomeAnimation.Fade -> {
            // Cancel the pager's slide so pages cross-fade in place, but only for the page being shown or
            // entered: fully faded pages stay off-screen, or they sit invisibly on top and steal every touch.
            if (a < 1f) translationX = o * size.width
            alpha = 1f - a
        }
        com.shivam.glasslauncher.data.HomeAnimation.Depth -> {
            val sc = 1f - 0.12f * a
            scaleX = sc
            scaleY = sc
            alpha = 1f - 0.5f * a
        }
        com.shivam.glasslauncher.data.HomeAnimation.Cube -> {
            cameraDistance = 14f * density
            transformOrigin = androidx.compose.ui.graphics.TransformOrigin(if (o > 0f) 1f else 0f, 0.5f)
            rotationY = -o.coerceIn(-1f, 1f) * 50f
        }
    }
}

/** Wallpaper blur under the home pages ("Blur wallpaper on Home"). */
// iOS 27: a sigma of about 6% of the screen's width, fitted from an iPhone 15 recording.
private val HomeBlur = 31.dp
/** Under an overlay: soft enough that a widget is a glow of its colours, not a box. */
private val OverlayHomeBlur = 44.dp
private const val FROZEN_SCALE = 0.25f

private var homeShown = false

/**
 * After a cold start (HyperOS ends Glass on every "Clear all") names, icons, colours and widget settings arrive
 * one after another. Home fades in once it is complete instead of assembling itself on the screen.
 */
@Composable
private fun homeReveal(vm: LauncherViewModel): Modifier {
    val alpha = remember { androidx.compose.animation.core.Animatable(if (homeShown) 1f else 0f) }
    LaunchedEffect(Unit) {
        if (homeShown) return@LaunchedEffect
        kotlinx.coroutines.withTimeoutOrNull(1500) {
            vm.appsByKey.first { it.isNotEmpty() }
            vm.wallpaper.first { it !== com.shivam.glasslauncher.ui.glass.WallpaperSource.Snapshot.EMPTY }
            repeat(3) { androidx.compose.runtime.withFrameNanos { } } // The icons on the page ask for their pictures.
            vm.icons.settled()
            repeat(2) { androidx.compose.runtime.withFrameNanos { } }
        }
        homeShown = true
        alpha.animateTo(1f, androidx.compose.animation.core.tween(160))
    }
    val done by remember { androidx.compose.runtime.derivedStateOf { alpha.value >= 1f } }
    return if (done) Modifier else Modifier.graphicsLayer { this.alpha = alpha.value }
}
