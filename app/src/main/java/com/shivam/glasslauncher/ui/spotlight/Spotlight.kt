@file:OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)

package com.shivam.glasslauncher.ui.spotlight

import androidx.compose.ui.platform.LocalDensity
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.focus.focusRequester
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import com.shivam.glasslauncher.overlay.OverlayIcons
import com.shivam.glasslauncher.search.Command
import com.shivam.glasslauncher.search.SearchEngine
import com.shivam.glasslauncher.ui.glass.glassPressable
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.statusBarsIgnoringVisibility
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.imeAnimationTarget
import android.Manifest
import android.app.Activity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import com.shivam.glasslauncher.ui.glass.screenTextShadow
import com.shivam.glasslauncher.ui.glass.LocalScreenContentColor
import com.shivam.glasslauncher.ui.glass.LocalGlassContentColor
import com.shivam.glasslauncher.ui.glass.DividedColumn
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.foundation.layout.requiredSize
import com.shivam.glasslauncher.data.AppEntry
import com.shivam.glasslauncher.search.ContactResult
import com.shivam.glasslauncher.search.FileResult
import com.shivam.glasslauncher.search.FileSearch
import com.shivam.glasslauncher.search.ShortcutResult
import com.shivam.glasslauncher.widgets.CalendarEvent
import com.shivam.glasslauncher.search.SpotlightResults
import com.shivam.glasslauncher.ui.LauncherViewModel
import com.shivam.glasslauncher.ui.glass.GlassColors
import com.shivam.glasslauncher.ui.glass.GlassIconButton
import com.shivam.glasslauncher.ui.glass.GlassIcons
import com.shivam.glasslauncher.ui.glass.GlassMorph
import com.shivam.glasslauncher.ui.glass.GlassRow
import com.shivam.glasslauncher.ui.glass.PremiumDim
import com.shivam.glasslauncher.ui.glass.premiumDim
import com.shivam.glasslauncher.ui.glass.GlassShape
import com.shivam.glasslauncher.ui.glass.GlassText
import com.shivam.glasslauncher.ui.glass.GlassTextField
import com.shivam.glasslauncher.ui.glass.GlassType
import com.shivam.glasslauncher.ui.home.AppIconImage
import com.shivam.glasslauncher.ui.home.LauncherUiState
import com.shivam.glasslauncher.ui.home.rememberLast
import com.shivam.glasslauncher.data.Slot
import com.shivam.glasslauncher.ui.home.HomeCallbacks
import com.shivam.glasslauncher.ui.home.MenuTarget
import com.shivam.glasslauncher.ui.home.dragInGestures
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import kotlinx.coroutines.delay

private var askedContacts = false

/**
 * Spotlight: a full-screen glass sheet that grows out of where it was summoned (swipe-down
 * point or the search pill). The search field is focused and the keyboard raised immediately.
 */
@Composable
fun SpotlightOverlay(
    ui: LauncherUiState,
    vm: LauncherViewModel,
    label: (AppEntry) -> String,
    callbacks: HomeCallbacks,
) {
    val visible = ui.spotlightOpen
    val origin = rememberLast(ui.spotlight)
    val query by vm.query.collectAsState()
    val results by vm.results.collectAsState()
    val wallpaper by vm.wallpaper.collectAsState()
    val spotlightDim = remember(wallpaper) {
        PremiumDim.alphaFor(wallpaper.luminance(0f, 0f, wallpaper.screenWidth.toFloat(), wallpaper.screenHeight.toFloat()))
    }
    val suggestions by vm.suggestions.collectAsState()
    val recent by vm.recentSearches.collectAsState()
    val assistant by vm.assistant.collectAsState()
    val focus = remember { FocusRequester() }
    val keyboard = LocalSoftwareKeyboardController.current
    val activity = androidx.activity.compose.LocalActivity.current ?: return
    val progress = remember { mutableFloatStateOf(0f) }
    // Only the crossing recomposes; reading the progress here rebuilt all of Spotlight on every frame.
    val shown by remember { androidx.compose.runtime.derivedStateOf { progress.floatValue > 0.01f } }

    val permissionLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        vm.onContactsPermissionChanged()
    }

    fun close() {
        keyboard?.hide()
        ui.spotlightOpen = false
    }

    /** A result was chosen: close, then act. Only Google searches go into Recent (see [webSearch]). */
    fun pick(action: () -> Unit) {
        close()
        action()
    }

    /** A Google search: the only thing Recent remembers. */
    fun webSearch() {
        vm.recordSearch(query)
        pick { vm.actions.webSearch(activity, query) }
    }

    fun ask(a: SearchEngine.Assistant) {
        val question = query
        pick { if (!vm.actions.startIntent(activity, a.intent(question))) ui.toast.show("${a.name} isn't available") }
    }

    fun run(c: Command) = pick {
        val done = vm.actions.run(activity, c)
        if (!done) ui.toast.show("Your phone can't do that")
        else if (c !is Command.Call) ui.toast.show(CommandText.done(activity, c))
    }

    LaunchedEffect(visible) {
        if (visible) {
            vm.query.value = ""
            vm.onSpotlightOpened()
            // the field only exists once GlassMorph has composed it, so retry until focus sticks
            var focused = false
            repeat(20) {
                if (!focused) {
                    try { focus.requestFocus(); focused = true } catch (_: Exception) { delay(40) }
                }
            }
            keyboard?.show()
            if (activity.checkSelfPermission(Manifest.permission.READ_CONTACTS) != android.content.pm.PackageManager.PERMISSION_GRANTED &&
                !askedContacts
            ) {
                askedContacts = true
                permissionLauncher.launch(arrayOf(Manifest.permission.READ_CONTACTS, Manifest.permission.CALL_PHONE))
            }
        }
    }
    if (visible) BackHandler { close() }
    // Dragging an app onto Home closes Spotlight at once; Home's root finishes the drag.
    val draggingOut = ui.drag.info?.from is Slot.Outside
    LaunchedEffect(draggingOut) { if (draggingOut && ui.spotlightOpen) close() }

    Box(Modifier.fillMaxSize()) {
        // Balanced dim (PremiumDim) so the results read over the blurred home and the wallpaper stays visible.
        if (visible || shown) Box(
            Modifier.fillMaxSize().graphicsLayer { alpha = progress.floatValue.coerceIn(0f, 1f); compositingStrategy = androidx.compose.ui.graphics.CompositingStrategy.ModulateAlpha }.premiumDim(spotlightDim)
                .pointerInput(Unit) { detectTapGestures { close() } },
        )
        GlassMorph(
            visible = visible,
            origin = origin,
            // The keyboard's final height, applied once: following it frame by frame re-measured the
            // whole sheet (~20 ms) and resized its glass layers on every frame of the slide-in.
            modifier = Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.statusBarsIgnoringVisibility).windowInsetsPadding(WindowInsets.imeAnimationTarget).windowInsetsPadding(WindowInsets.navigationBars),
            contentAlignment = Alignment.TopCenter,
            onProgress = { progress.floatValue = it },
        ) {
            // As on iOS: results from the top, one floating field right above the keyboard (or at the bottom
            // of the screen without it). A tap on empty space goes back to Home.
            val typing = WindowInsets.imeAnimationTarget.getBottom(LocalDensity.current) > 0
            val fieldGap = if (typing) 10.dp else 24.dp // Without the keyboard, clear of the gesture pill like the dock.
            Box(Modifier.fillMaxSize().pointerInput(Unit) { detectTapGestures { close() } }) {
                SpotlightResultsList(
                    modifier = Modifier.fillMaxSize(),
                    bottomSpace = FieldHeight + fieldGap + 12.dp,
                    assistant = assistant,
                    onAsk = { ask(it) },
                    onCommand = { run(it) },
                    query = query,
                    results = results,
                    suggestions = suggestions,
                    recent = recent,
                    label = label,
                    onLaunch = { e, b -> pick { callbacks.launch(e, b) } },
                    callbacks = callbacks,
                    onShortcut = { r, b ->
                        pick { if (!vm.actions.startShortcut(r.info.`package`, r.info.id, r.info.userHandle, b)) ui.toast.show("This shortcut isn't available") }
                    },
                    loadShortcutIcon = { r -> vm.icons.renderShortcut(vm.actions.shortcutIcon(r.info), 96) },
                    loadActionIcon = { r -> vm.icons.renderAction(r.info, vm.actions.shortcutIcon(r.info), 192) },
                    onCall = { c -> c.number?.let { pick { vm.actions.call(activity, it) } } },
                    onWhatsApp = { c -> c.number?.let { pick { vm.actions.whatsApp(activity, it) } } },
                    onSetting = { s -> pick { if (!vm.actions.startIntent(activity, s.intent())) ui.toast.show("Not available on this phone") } },
                    onEvent = { e -> pick { com.shivam.glasslauncher.widgets.CalendarRepository.openEvent(activity, e) } },
                    onFile = { f ->
                        pick {
                            // No viewer for the exact type: let any app that opens files try.
                            if (!vm.actions.startIntent(activity, FileSearch.openIntent(f)) &&
                                !vm.actions.startIntent(activity, FileSearch.openIntent(f, anyType = true))
                            ) ui.toast.show("No app can open this file")
                        }
                    },
                    onWeb = { webSearch() },
                    onPlayStore = { pick { vm.actions.playStoreSearch(activity, query) } },
                    onRecent = { vm.query.value = it },
                    onForgetRecent = { vm.forgetSearch(it) },
                    onAllowContacts = {
                        permissionLauncher.launch(arrayOf(Manifest.permission.READ_CONTACTS, Manifest.permission.CALL_PHONE))
                    },
                    onAllowFiles = { close(); vm.actions.startIntent(activity, FileSearch.accessIntent(activity)) },
                )
                SpotlightSearchField(
                    modifier = Modifier.align(Alignment.BottomCenter).padding(start = 10.dp, end = 10.dp, bottom = fieldGap),
                    // Only once the results belong to this text; until then it could finish into the wrong app.
                    completion = results.apps.firstOrNull()?.takeIf { results.query == query && !SearchEngine.isQuestion(query) }
                        ?.let { SearchEngine.completion(query, label(it)) },
                    query = query,
                    onQuery = { vm.query.value = it },
                    focus = focus,
                    onGo = {
                        // As on iOS 27, Return asks a question instead of opening whatever app came close.
                        val top = results.apps.firstOrNull()
                        val command = results.command?.takeIf { results.query == query.trim() }
                        val asked = assistant?.takeIf { SearchEngine.isQuestion(query) }
                        if (command != null) run(command)
                        else if (asked != null) ask(asked)
                        else if (top != null) pick { callbacks.launch(top, null) }
                        else if (query.isNotBlank()) webSearch()
                    },
                    onVoice = {
                        close()
                        try {
                            activity.startActivity(android.content.Intent(android.speech.RecognizerIntent.ACTION_WEB_SEARCH).addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK))
                        } catch (_: Exception) { ui.toast.show("Voice search isn't available") }
                    },
                )
            }
        }
    }
}

// Measured on an iPhone with iOS 27 and scaled to this screen's width (1 pt is about 1.24 dp here).
private val FieldHeight = 54.dp
private val PlatterShape = GlassShape.rounded(33.dp)
private val IconSize = 78.dp
private val DiscSize = 74.dp

/** The flat, slightly lighter panel iOS puts suggestions and the Top Hit on. */
@Composable
private fun Platter(content: @Composable androidx.compose.foundation.layout.ColumnScope.() -> Unit) = Column(
    Modifier.fillMaxWidth().padding(horizontal = 16.dp).background(LocalScreenContentColor.current.copy(alpha = 0.11f), PlatterShape), content = content,
)

/** A result's name. */
private val RowTitle get() = GlassType.Headline.copy(fontSize = 17.5.sp, letterSpacing = 0.02.em)

/** A sentence-case heading with an optional action beside it. */
@Composable
private fun Heading(title: String, action: String? = null, onAction: () -> Unit = {}) {
    val ink = LocalScreenContentColor.current
    val style = GlassType.IconLabel.copy(fontSize = 15.5.sp, shadow = screenTextShadow(ink))
    Row(Modifier.fillMaxWidth().padding(start = 18.dp, end = 10.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        GlassText(title, Modifier.weight(1f).padding(vertical = 6.dp).semantics { heading() }, style = style, color = ink.copy(alpha = 0.65f), maxLines = 1)
        if (action != null) GlassText(
            action, Modifier.glassPressable(onAction, shape = GlassShape.Capsule).padding(horizontal = 8.dp, vertical = 6.dp),
            style = style, color = ink.copy(alpha = 0.65f), maxLines = 1,
        )
    }
}

/** Results straight on the blurred home: a heading, a hairline and plain rows, as on iOS. */
@Composable
private fun Section(title: String, footer: String? = null, content: @Composable () -> Unit) = Column {
    val ink = LocalScreenContentColor.current
    Heading(title)
    Box(Modifier.fillMaxWidth().padding(horizontal = 18.dp).height(1.dp).background(ink.copy(alpha = 0.22f)))
    DividedColumn(ink.copy(alpha = 0.1f), inset = 18.dp, content = content)
    if (footer != null) GlassText(footer, Modifier.padding(horizontal = 18.dp), style = GlassType.Footnote.copy(shadow = screenTextShadow(ink)), color = ink.copy(alpha = 0.65f))
}

@Composable
private fun SpotlightResultsList(
    modifier: Modifier,
    query: String,
    results: SpotlightResults,
    suggestions: List<AppEntry>,
    recent: List<String>,
    label: (AppEntry) -> String,
    onLaunch: (AppEntry, android.graphics.Rect?) -> Unit,
    callbacks: HomeCallbacks,
    onShortcut: (ShortcutResult, android.graphics.Rect?) -> Unit,
    loadShortcutIcon: (ShortcutResult) -> androidx.compose.ui.graphics.ImageBitmap?,
    loadActionIcon: (ShortcutResult) -> com.shivam.glasslauncher.icons.IconRenderer.ActionIcon?,
    onCall: (ContactResult) -> Unit,
    onWhatsApp: (ContactResult) -> Unit,
    onSetting: (com.shivam.glasslauncher.search.SettingsShortcut) -> Unit,
    onEvent: (CalendarEvent) -> Unit,
    onFile: (FileResult) -> Unit,
    onWeb: () -> Unit,
    onPlayStore: () -> Unit,
    onRecent: (String) -> Unit,
    onForgetRecent: (String) -> Unit,
    onAllowContacts: () -> Unit,
    onAllowFiles: () -> Unit,
    bottomSpace: androidx.compose.ui.unit.Dp,
    assistant: SearchEngine.Assistant?,
    onAsk: (SearchEngine.Assistant) -> Unit,
    onCommand: (Command) -> Unit,
) {
    var allSuggestions by remember { androidx.compose.runtime.mutableStateOf(false) }
    // The query the results were computed for; stale rows never pair with a newer query's text.
    val shown = results.query
    // Dragging the list puts the keyboard away so every recent search is reachable, as on iOS.
    val listState = androidx.compose.foundation.lazy.rememberLazyListState()
    val keyboard = LocalSoftwareKeyboardController.current
    // New results start at the best match, not wherever the previous ones were scrolled to.
    // requestScrollToItem, not scrollToItem: that counts as scrolling and would put the keyboard away.
    LaunchedEffect(shown) { listState.requestScrollToItem(0) }
    LaunchedEffect(listState.isScrollInProgress) { if (listState.isScrollInProgress) keyboard?.hide() }
    // Rows sit on the blurred home, not on glass, so they take the colour that reads there.
    androidx.compose.runtime.CompositionLocalProvider(LocalGlassContentColor provides LocalScreenContentColor.current) { LazyColumn(
        modifier.fillMaxWidth(),
        state = listState,
        verticalArrangement = Arrangement.spacedBy(20.dp),
        contentPadding = PaddingValues(start = 4.dp, top = 10.dp, end = 4.dp, bottom = bottomSpace),
    ) {
        if (suggestions.isNotEmpty() && query.isBlank()) {
            item("suggestions") {
                Column {
                    Heading("Suggestions", if (suggestions.size <= 4) null else if (allSuggestions) "Show Less" else "Show More") { allSuggestions = !allSuggestions }
                    Platter { AppIconGrid(if (allSuggestions) suggestions else suggestions.take(4), label, onLaunch, callbacks) }
                }
            }
        }
        if (recent.isNotEmpty() && query.isBlank()) {
            item("recent") {
                Section(title = "Recently Searched") {
                    recent.forEach { q ->
                        GlassRow(q, icon = GlassIcons.Clock, iconTint = Color(0xFF8E8E93), onClick = { onRecent(q) }, showChevron = false) {
                            GlassIconButton(GlassIcons.Close, onClick = { onForgetRecent(q) }, size = 32.dp, contentDescription = "Remove “$q” from recent searches")
                        }
                    }
                }
            }
        }
        if (query.isBlank()) return@LazyColumn
        val asking = SearchEngine.isQuestion(shown)
        results.command?.let { c -> item("command") { Platter { CommandRow(c, onCommand) } } }
        if (asking && assistant != null) item("ask") { Section("Ask") { AskRow(assistant, shown, onAsk) } }
        results.calculation?.let { value ->
            item("calc") {
                Platter {
                    Column(Modifier.padding(18.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            com.shivam.glasslauncher.ui.glass.GlassIcon(GlassIcons.Calculator, size = 18.dp)
                            Spacer(Modifier.width(8.dp))
                            GlassText(results.calculationExpression ?: "", style = GlassType.Callout, secondary = true, maxLines = 2)
                        }
                        Spacer(Modifier.height(4.dp))
                        GlassText("= $value", style = GlassType.LargeTitle, maxLines = 2)
                    }
                }
            }
        }
        results.conversion?.let { c ->
            item("convert") {
                Platter {
                    Column(Modifier.padding(18.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            com.shivam.glasslauncher.ui.glass.GlassIcon(GlassIcons.Ruler, size = 18.dp)
                            Spacer(Modifier.width(8.dp))
                            GlassText("${c.from.name} → ${c.to.name}", style = GlassType.Callout, secondary = true)
                        }
                        Spacer(Modifier.height(4.dp))
                        GlassText(c.text, style = GlassType.Title, maxLines = 2)
                    }
                }
            }
        }
        results.apps.firstOrNull()?.let { top ->
            item("top") {
                Column {
                    Heading("Top Hit")
                    Platter { TopHit(top, label(top), results.topShortcuts, loadActionIcon, onLaunch, callbacks, onShortcut) }
                }
            }
        }
        if (results.apps.size > 1) {
            item("apps") {
                Column {
                    Heading("Apps")
                    Platter { AppIconGrid(results.apps.drop(1).take(8), label, onLaunch, callbacks) }
                }
            }
        }
        val shortcuts = results.shortcuts - results.topShortcuts.toSet()
        if (shortcuts.isNotEmpty()) {
            item("shortcuts") {
                Section(title = "Shortcuts") {
                    shortcuts.forEach { r -> ShortcutResultRow(r, label(r.app), loadShortcutIcon, onShortcut) }
                }
            }
        }
        if (results.contacts.isNotEmpty()) {
            item("contacts") {
                Section(title = "Contacts") {
                    results.contacts.forEach { c ->
                        GlassRow(
                            title = c.name,
                            subtitle = c.number,
                            icon = GlassIcons.Person,
                            iconTint = Color(0xFF8E8E93),
                            showChevron = false,
                        ) {
                            if (c.number != null) {
                                GlassIconButton(GlassIcons.Phone, onClick = { onCall(c) }, size = 38.dp, tint = GlassColors.Green)
                                if (results.whatsAppInstalled) {
                                    Spacer(Modifier.width(8.dp))
                                    GlassIconButton(GlassIcons.Chat, onClick = { onWhatsApp(c) }, size = 38.dp, tint = Color(0xFF25D366))
                                }
                            }
                        }
                    }
                }
            }
        }
        if (results.needsContactsPermission) {
            item("contactsPerm") {
                Section("Contacts", footer = "Contacts stay on your phone; Glass only reads them to show matches here.") {
                    GlassRow("Search your contacts too", icon = GlassIcons.Person, onClick = onAllowContacts)
                }
            }
        }
        if (results.settings.isNotEmpty()) {
            item("settings") {
                Section(title = "Settings") {
                    results.settings.forEach { s ->
                        GlassRow(s.title, icon = GlassIcons.Gear, iconTint = Color(0xFF8E8E93), onClick = { onSetting(s) })
                    }
                }
            }
        }
        if (results.events.isNotEmpty()) {
            item("events") {
                val context = LocalContext.current
                Section(title = "Calendar") {
                    results.events.forEach { e ->
                        GlassRow(
                            e.title,
                            subtitle = listOfNotNull(eventWhen(context, e), e.location).joinToString(" · "),
                            icon = GlassIcons.Calendar,
                            iconTint = Color(e.color or 0xFF000000.toInt()),
                            onClick = { onEvent(e) },
                        )
                    }
                }
            }
        }
        if (results.files.isNotEmpty()) {
            item("files") {
                val context = LocalContext.current
                Section(title = "Files") {
                    results.files.forEach { f ->
                        GlassRow(
                            f.name,
                            subtitle = fileDetails(context, f),
                            icon = fileIcon(f.mime),
                            iconTint = Color(0xFF0A84FF),
                            onClick = { onFile(f) },
                        )
                    }
                }
            }
        }
        if (results.needsFilesPermission) {
            item("filesPerm") {
                Section("Files", footer = "Turn on All files access for Glass. Files are searched on your phone; nothing leaves it.") {
                    GlassRow("Search your files too", icon = GlassIcons.Doc, onClick = onAllowFiles)
                }
            }
        }
        if (shown.isNotBlank()) {
            item("web") {
                Section(title = "Search the Web") {
                    if (!asking && assistant != null) AskRow(assistant, shown, onAsk)
                    GlassRow("Search Google for “$shown”", icon = GlassIcons.Globe, onClick = onWeb)
                    GlassRow("Search Play Store for “$shown”", icon = GlassIcons.Bag, iconTint = GlassColors.Green, onClick = onPlayStore)
                }
            }
        }
    } }
}

@Composable
private fun ShortcutResultRow(
    r: ShortcutResult,
    appLabel: String,
    loadIcon: (ShortcutResult) -> androidx.compose.ui.graphics.ImageBitmap?,
    onShortcut: (ShortcutResult, android.graphics.Rect?) -> Unit,
) {
    val icon by androidx.compose.runtime.produceState<androidx.compose.ui.graphics.ImageBitmap?>(null, r.info.id, r.info.`package`) {
        value = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { loadIcon(r) }
    }
    val coords = remember { arrayOfNulls<LayoutCoordinates>(1) }
    Box(
        Modifier.fillMaxWidth().onGloballyPositioned { coords[0] = it }
            .clickable { onShortcut(r, coords[0]?.boundsInWindow()?.toAndroid()) },
    ) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 11.dp), verticalAlignment = Alignment.CenterVertically) {
            val bmp = icon
            if (bmp != null) androidx.compose.foundation.Image(bmp, null, Modifier.size(34.dp))
            else AppIconImage(r.app, 34.dp, name = null)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                GlassText(r.label, style = RowTitle, maxLines = 1)
                GlassText(appLabel, style = GlassType.Footnote, secondary = true, maxLines = 1)
            }
        }
    }
}

private fun fileIcon(mime: String?) = when {
    mime == null -> GlassIcons.Doc
    mime.startsWith("image/") -> GlassIcons.Image
    mime.startsWith("video/") -> GlassIcons.Play
    mime.startsWith("audio/") -> GlassIcons.Music
    else -> GlassIcons.Doc
}

/** "Download · 2.4 MB · 12 Oct" */
private fun fileDetails(context: android.content.Context, f: FileResult): String = listOf(
    f.folder.trimEnd('/').ifEmpty { "Internal storage" },
    android.text.format.Formatter.formatShortFileSize(context, f.size),
    android.text.format.DateUtils.formatDateTime(context, f.modified, android.text.format.DateUtils.FORMAT_SHOW_DATE or android.text.format.DateUtils.FORMAT_ABBREV_MONTH),
).joinToString(" · ")

/** "Sat, 2 Nov, 10:00–11:00", or just the day(s) for all-day events. */
private fun eventWhen(context: android.content.Context, e: CalendarEvent): String {
    val base = android.text.format.DateUtils.FORMAT_SHOW_DATE or android.text.format.DateUtils.FORMAT_SHOW_WEEKDAY or
        android.text.format.DateUtils.FORMAT_ABBREV_ALL
    return if (e.allDay) {
        // All-day ends are exclusive midnights: show the last day the event covers.
        android.text.format.DateUtils.formatDateRange(context, e.begin, maxOf(e.begin, e.end - 1), base)
    } else {
        android.text.format.DateUtils.formatDateRange(context, e.begin, e.end, base or android.text.format.DateUtils.FORMAT_SHOW_TIME)
    }
}

/** What was typed, understood: the whole row does it, as does Return. */
@Composable
private fun CommandRow(c: Command, onRun: (Command) -> Unit) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val (icon, tint) = when (c) {
        is Command.Timer -> OverlayIcons.Timer to GlassColors.Orange
        is Command.Alarm -> GlassIcons.Clock to GlassColors.Orange
        is Command.Call -> GlassIcons.Phone to GlassColors.Green
        is Command.Torch -> OverlayIcons.FlashlightFill to Color(0xFF8E8E93)
    }
    GlassRow(CommandText.title(context, c), subtitle = CommandText.detail(c), icon = icon, iconTint = tint, onClick = { onRun(c) }, showChevron = false) {
        com.shivam.glasslauncher.ui.glass.GlassButton("Go", onClick = { onRun(c) }, prominent = true)
    }
}

private object CommandText {
    fun title(context: android.content.Context, c: Command) = when (c) {
        is Command.Timer -> "Timer for ${length(c.seconds)}"
        is Command.Alarm -> "Alarm at ${time(context, c)}"
        is Command.Call -> "Call ${c.who}"
        is Command.Torch -> if (c.on) "Turn on the torch" else "Turn off the torch"
    }

    fun detail(c: Command) = when (c) {
        is Command.Timer, is Command.Alarm -> "In your Clock app"
        is Command.Call -> c.number?.takeIf { it != c.who }
        is Command.Torch -> null
    }

    fun done(context: android.content.Context, c: Command) = when (c) {
        is Command.Timer -> "Timer started: ${length(c.seconds)}"
        is Command.Alarm -> "Alarm set for ${time(context, c)}"
        is Command.Call -> "Calling ${c.who}"
        is Command.Torch -> if (c.on) "Torch on" else "Torch off"
    }

    /** "1 hour, 20 minutes" in the phone's language. */
    private fun length(seconds: Int): String {
        val parts = listOf(seconds / 3600 to android.icu.util.MeasureUnit.HOUR, seconds / 60 % 60 to android.icu.util.MeasureUnit.MINUTE, seconds % 60 to android.icu.util.MeasureUnit.SECOND)
            .filter { it.first > 0 }.map { android.icu.util.Measure(it.first, it.second) }
        return android.icu.text.MeasureFormat.getInstance(java.util.Locale.getDefault(), android.icu.text.MeasureFormat.FormatWidth.WIDE).formatMeasures(*parts.toTypedArray())
    }

    private fun time(context: android.content.Context, c: Command.Alarm): String =
        android.text.format.DateFormat.getTimeFormat(context).format(java.util.GregorianCalendar(2000, 0, 1, c.hour, c.minute).time)
}

/** iOS 27 "Ask Siri", with the assistant app the user has. */
@Composable
private fun AskRow(assistant: SearchEngine.Assistant, query: String, onAsk: (SearchEngine.Assistant) -> Unit) =
    GlassRow("Ask ${assistant.name} “$query”", icon = GlassIcons.Sparkle, iconTint = Color(0xFFD97757), onClick = { onAsk(assistant) })

/** One of four across: an icon or an action's disc over its name. An [app] has its hold menu and can be dragged onto Home. */
@Composable
private fun androidx.compose.foundation.layout.RowScope.Cell(name: String, dim: Boolean, onClick: (android.graphics.Rect?) -> Unit, app: AppEntry? = null, callbacks: HomeCallbacks? = null, icon: @Composable (Modifier) -> Unit) {
    val coords = remember { arrayOfNulls<LayoutCoordinates>(1) }
    val cell = remember { arrayOfNulls<LayoutCoordinates>(1) }
    val haptics = LocalHapticFeedback.current
    val keyboard = LocalSoftwareKeyboardController.current
    val tap = { onClick(coords[0]?.boundsInWindow()?.toAndroid()) }
    val gestures = if (app == null || callbacks == null) Modifier.glassPressable(tap) else Modifier.onGloballyPositioned { cell[0] = it }.dragInGestures(
        entry = app,
        iconSizePx = with(LocalDensity.current) { IconSize.toPx() },
        callbacks = callbacks,
        coordinates = { cell[0] },
        onTap = tap,
        onLongPress = {
            coords[0]?.boundsInWindow()?.let {
                haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                keyboard?.hide() // The menu takes its place.
                callbacks.showMenu(MenuTarget(app, null, null, it))
            }
        },
        iconAt = { coords[0]?.let { cell[0]?.localPositionOf(it) } ?: Offset.Zero },
    )
    Column(
        Modifier.weight(1f).then(gestures).padding(vertical = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(Modifier.size(IconSize), contentAlignment = Alignment.Center) { icon(Modifier.onGloballyPositioned { coords[0] = it }) }
        Spacer(Modifier.height(7.dp))
        GlassText(name, Modifier.padding(horizontal = 4.dp), style = GlassType.IconLabel.copy(fontSize = 15.sp), secondary = dim, maxLines = 1)
    }
}

/** Apps four to a row, sized and labelled like the Home Screen. */
@Composable
private fun AppIconGrid(apps: List<AppEntry>, label: (AppEntry) -> String, onLaunch: (AppEntry, android.graphics.Rect?) -> Unit, callbacks: HomeCallbacks) {
    Column(Modifier.fillMaxWidth().animateContentSize(spring(dampingRatio = 0.9f, stiffness = 500f)).padding(horizontal = 6.dp, vertical = 8.dp)) {
        apps.chunked(4).forEach { row ->
            Row(Modifier.fillMaxWidth()) {
                row.forEach { e -> androidx.compose.runtime.key(e.key) { Cell(label(e), false, { onLaunch(e, it) }, e, callbacks) { m -> AppIconImage(e, IconSize, m, name = null) } } }
                repeat(4 - row.size) { Spacer(Modifier.weight(1f)) }
            }
        }
    }
}

/** The best match, ringed because the keyboard's Go key opens it, with its own actions beside it. */
@Composable
private fun TopHit(
    e: AppEntry,
    label: String,
    shortcuts: List<ShortcutResult>,
    loadIcon: (ShortcutResult) -> com.shivam.glasslauncher.icons.IconRenderer.ActionIcon?,
    onLaunch: (AppEntry, android.graphics.Rect?) -> Unit,
    callbacks: HomeCallbacks,
    onShortcut: (ShortcutResult, android.graphics.Rect?) -> Unit,
) {
    val ink = LocalScreenContentColor.current
    Row(Modifier.fillMaxWidth().padding(horizontal = 6.dp, vertical = 8.dp)) {
        Cell(label, false, { onLaunch(e, it) }, e, callbacks) { m ->
            Box(Modifier.requiredSize(IconSize + 8.dp).background(ink.copy(alpha = 0.4f), GlassShape.rounded((IconSize + 8.dp) * 0.25f)))
            AppIconImage(e, IconSize, m, name = null)
        }
        shortcuts.forEach { r ->
            androidx.compose.runtime.key(r.info.id) {
                val icon by androidx.compose.runtime.produceState<com.shivam.glasslauncher.icons.IconRenderer.ActionIcon?>(null, r.info.id, r.info.`package`) {
                    value = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { loadIcon(r) }
                }
                Cell(r.label, true, { onShortcut(r, it) }) { m ->
                    Box(m.size(DiscSize).background(ink.copy(alpha = 0.13f), GlassShape.Circle), contentAlignment = Alignment.Center) {
                        icon?.let {
                            androidx.compose.foundation.Image(
                                it.image, null, Modifier.fillMaxSize(),
                                colorFilter = if (it.symbol) androidx.compose.ui.graphics.ColorFilter.tint(ink) else null,
                            )
                        }
                    }
                }
            }
        }
        repeat(3 - shortcuts.size) { Spacer(Modifier.weight(1f)) }
    }
}

private fun Rect.toAndroid() = android.graphics.Rect(left.toInt(), top.toInt(), right.toInt(), bottom.toInt())

/** iOS's floating search field, with the mic or the clear button inside. Back, Home or a tap beside the results closes it. */
@Composable
private fun SpotlightSearchField(
    query: String,
    onQuery: (String) -> Unit,
    focus: FocusRequester,
    onGo: () -> Unit,
    onVoice: () -> Unit,
    completion: String?,
    modifier: Modifier = Modifier,
) {
    GlassTextField(query, onQuery, modifier.fillMaxWidth(), placeholder = "Search", focusRequester = focus, height = FieldHeight, textStyle = RowTitle.copy(fontWeight = FontWeight.Normal),
        completion = completion?.let { it to "Open" },
        trailing = {
            val ink = LocalGlassContentColor.current
            Box(
                Modifier.size(44.dp).glassPressable(onVoice, shape = GlassShape.Circle).semantics { contentDescription = "Voice search" },
                contentAlignment = Alignment.Center,
            ) { com.shivam.glasslauncher.ui.glass.GlassIcon(com.shivam.glasslauncher.overlay.OverlayIcons.Mic, size = 20.dp, tint = ink.copy(alpha = 0.7f)) }
        },
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Go), keyboardActions = KeyboardActions(onGo = { onGo() }))
}
