package com.shivam.glasslauncher.ui.library

import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.shivam.glasslauncher.data.AppEntry
import com.shivam.glasslauncher.search.FuzzyMatcher
import com.shivam.glasslauncher.ui.LibraryGroup
import com.shivam.glasslauncher.ui.glass.GlassButton
import com.shivam.glasslauncher.ui.glass.GlassIndexScrubber
import com.shivam.glasslauncher.ui.glass.GlassShape
import com.shivam.glasslauncher.ui.glass.GlassSurface
import com.shivam.glasslauncher.ui.glass.GlassText
import com.shivam.glasslauncher.ui.glass.GlassIcons
import com.shivam.glasslauncher.ui.glass.GlassTextField
import com.shivam.glasslauncher.ui.glass.GlassType
import com.shivam.glasslauncher.ui.glass.GlassVariant
import com.shivam.glasslauncher.ui.home.AppIconImage
import com.shivam.glasslauncher.ui.home.HomeCallbacks
import com.shivam.glasslauncher.ui.home.dragInGestures
import com.shivam.glasslauncher.ui.home.IconLabel
import com.shivam.glasslauncher.ui.home.MenuTarget
import com.shivam.glasslauncher.ui.glass.glassPressable
import kotlinx.coroutines.launch
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.Role

/**
 * App Library: the page after the last home page. Auto-categorised glass tiles, a glass search
 * field, and (while searching) an alphabetical list with a glass A–Z scrubber.
 */
@Composable
fun AppLibrary(
    groups: List<LibraryGroup>,
    allApps: List<AppEntry>,
    label: (AppEntry) -> String,
    lightWallpaper: Boolean,
    onLaunch: (AppEntry, android.graphics.Rect?) -> Unit,
    onOpenGroup: (LibraryGroup, Rect) -> Unit,
    onMenu: (MenuTarget) -> Unit,
    /** Drag an app out of a tile onto Home (long-press, then move), as on iOS. */
    callbacks: HomeCallbacks,
) {
    var query by remember { mutableStateOf("") }
    var listMode by remember { mutableStateOf(false) }
    val keyboard = LocalSoftwareKeyboardController.current

    Column(Modifier.fillMaxSize().statusBarsPadding().padding(horizontal = 28.dp)) {
        Spacer(Modifier.height(22.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.weight(1f), contentAlignment = Alignment.Center) {
                GlassTextField(
                    value = query,
                    onValueChange = { query = it },
                    modifier = Modifier.fillMaxWidth().onFocusChanged { if (it.isFocused) listMode = true },
                    placeholder = if (listMode) "App Library" else "",
                    leadingIcon = if (listMode) GlassIcons.Search else null,
                    height = 56.dp,
                )
                // At rest the name sits in the middle, as on iOS; it moves to the start once you search.
                if (!listMode) Row(verticalAlignment = Alignment.CenterVertically) {
                    val ink = com.shivam.glasslauncher.ui.glass.LocalScreenContentColor.current.copy(alpha = 0.95f)
                    com.shivam.glasslauncher.ui.glass.GlassIcon(GlassIcons.Search, size = 23.dp, tint = ink)
                    Spacer(Modifier.width(12.dp))
                    com.shivam.glasslauncher.ui.glass.GlassText("App Library", style = com.shivam.glasslauncher.ui.glass.GlassType.Title.copy(fontSize = 24.sp, fontWeight = androidx.compose.ui.text.font.FontWeight.Normal), color = ink)
                }
            }
            if (listMode) {
                Spacer(Modifier.width(8.dp))
                GlassButton("Cancel", onClick = { query = ""; listMode = false; keyboard?.hide() })
            }
        }
        Spacer(Modifier.height(if (listMode) 14.dp else 30.dp))
        if (listMode) {
            AlphabeticalList(allApps, query, label, onLaunch, onMenu)
        } else {
            val built = groups.take(com.shivam.glasslauncher.ui.home.LocalPieces.current.intValue - 1)
            LazyVerticalGrid(
                columns = GridCells.Fixed(2),
                modifier = Modifier.fillMaxSize(),
                horizontalArrangement = Arrangement.spacedBy(TileSpacing),
                verticalArrangement = Arrangement.spacedBy(18.dp),
                contentPadding = PaddingValues(bottom = 40.dp),
            ) {
                items(built, key = { it.id }) { group ->
                    LibraryTile(group, label, lightWallpaper, onLaunch, onOpenGroup, onMenu, callbacks)
                }
                item(span = { GridItemSpan(2) }) { Spacer(Modifier.height(24.dp)) }
            }
        }
    }
}

/**
 * A category tile, as on iOS: clear glass with three large icons filling its quarters and, when
 * there are more apps, four small ones in the last quarter that open the full group.
 */
@Composable
private fun LibraryTile(
    group: LibraryGroup,
    label: (AppEntry) -> String,
    lightWallpaper: Boolean,
    onLaunch: (AppEntry, android.graphics.Rect?) -> Unit,
    onOpenGroup: (LibraryGroup, Rect) -> Unit,
    onMenu: (MenuTarget) -> Unit,
    callbacks: HomeCallbacks,
) {
    val tileCoords = remember { arrayOfNulls<LayoutCoordinates>(1) }
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        GlassSurface(
            modifier = Modifier.fillMaxWidth().aspectRatio(1f).onGloballyPositioned { tileCoords[0] = it },
            shape = GlassShape.rounded(34.dp),
            // Frosted, to match the blurred wallpaper behind the library (Clear looked too glassy).
            variant = GlassVariant.Regular,
            bare = true,
            role = null,
        ) {
            BoxWithConstraints(Modifier.fillMaxSize()) {
                // Home's icon size, with the same space around and between the icons, as on iOS.
                val icon = minOf((maxWidth - TileGap * 3) / 2, TileIconMax)
                Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.SpaceEvenly) {
                    for (r in 0 until 2) Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
                        for (c in 0 until 2) {
                            val i = r * 2 + c
                            Box(Modifier.size(icon), contentAlignment = Alignment.Center) {
                                if (i == 3 && group.apps.size > 4) {
                                    MiniGrid(group.apps.drop(3).take(4), icon) {
                                        tileCoords[0]?.boundsInWindow()?.let { onOpenGroup(group, it) }
                                    }
                                } else {
                                    group.apps.getOrNull(i)?.let { LibraryIcon(it, icon, onLaunch, onMenu, callbacks) }
                                }
                            }
                        }
                    }
                }
            }
        }
        Spacer(Modifier.height(6.dp))
        IconLabel(group.title, false, sizeSp = 16f)
    }
}

/** Four small icons in one quarter of a tile; tapping anywhere on it opens the group. */
@Composable
private fun MiniGrid(apps: List<AppEntry>, size: Dp, onClick: () -> Unit) {
    // Four small icons sit a little inside the space of a large one.
    val gap = size * 0.1f
    val small = size * 0.41f
    Column(
        Modifier.size(size).clickable(interactionSource = remember { MutableInteractionSource() }, indication = null, onClick = onClick)
            .clearAndSetSemantics { contentDescription = "More apps"; role = Role.Button; onClick { onClick(); true } }.padding(size * 0.04f),
        verticalArrangement = Arrangement.spacedBy(gap),
    ) {
        for (r in 0 until 2) Row(horizontalArrangement = Arrangement.spacedBy(gap)) {
            for (c in 0 until 2) {
                Box(Modifier.size(small)) { apps.getOrNull(r * 2 + c)?.let { AppIconImage(it, small) } }
            }
        }
    }
}

private val TileGap = 13.dp
private val TileSpacing = 24.dp
private val TileIconMax = 79.dp

@Composable
private fun LibraryIcon(entry: AppEntry, size: Dp, onLaunch: (AppEntry, android.graphics.Rect?) -> Unit, onMenu: (MenuTarget) -> Unit, callbacks: HomeCallbacks) {
    val coords = remember { arrayOfNulls<LayoutCoordinates>(1) }
    val haptics = LocalHapticFeedback.current
    val sizePx = with(androidx.compose.ui.platform.LocalDensity.current) { size.toPx() }
    // Just the icon, as on iOS (no glass behind it: the tile is the glass).
    Box(
        Modifier
            .size(size)
            .onGloballyPositioned { coords[0] = it }
            .dragInGestures(
                entry = entry,
                iconSizePx = sizePx,
                callbacks = callbacks,
                coordinates = { coords[0] },
                onTap = {
                    val b = coords[0]?.boundsInWindow()
                    onLaunch(entry, b?.let { android.graphics.Rect(it.left.toInt(), it.top.toInt(), it.right.toInt(), it.bottom.toInt()) })
                },
                onLongPress = {
                    haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                    coords[0]?.boundsInWindow()?.let { onMenu(MenuTarget(entry, null, null, it)) }
                },
            ),
    ) {
        AppIconImage(entry, size)
    }
}

@Composable
private fun AlphabeticalList(
    apps: List<AppEntry>,
    query: String,
    label: (AppEntry) -> String,
    onLaunch: (AppEntry, android.graphics.Rect?) -> Unit,
    onMenu: (MenuTarget) -> Unit,
) {
    val filtered = remember(apps, query) {
        if (query.isBlank()) apps else apps
            .map { it to FuzzyMatcher.score(query, it.searchTarget) }
            .filter { it.second > 0 }
            .sortedByDescending { it.second }
            .map { it.first }
    }
    fun letterOf(e: AppEntry): String {
        val c = label(e).firstOrNull()?.uppercaseChar() ?: '#'
        return if (c.isLetter()) c.toString() else "#"
    }
    val sections = remember(filtered, query) {
        if (query.isNotBlank()) listOf("" to filtered) else filtered.groupBy { letterOf(it) }.toSortedMap().toList()
    }
    val ink = com.shivam.glasslauncher.ui.glass.LocalScreenContentColor.current
    val listState = rememberLazyListState()
    val scope = rememberCoroutineScope()
    val letterIndex = remember(sections) {
        var i = 0
        sections.associate { (l, list) -> l to i.also { i += 1 + list.size } }
    }
    Row(Modifier.fillMaxSize()) {
        LazyColumn(Modifier.weight(1f).fillMaxHeight(), state = listState, contentPadding = PaddingValues(bottom = 300.dp)) {
            sections.forEach { (letter, list) ->
                item(key = "h$letter") {
                    if (letter.isNotEmpty()) {
                        GlassText(letter, Modifier.padding(top = 14.dp, bottom = 6.dp), style = GlassType.Headline.copy(fontSize = 18.sp), color = ink.copy(alpha = 0.65f))
                    }
                }
                items(list, key = { it.key }) { e ->
                    val coords = remember { arrayOfNulls<LayoutCoordinates>(1) }
                    // Straight on the blurred wallpaper with a hairline above, as on iOS.
                    Row(
                        Modifier.fillMaxWidth()
                            .drawBehind { drawLine(ink.copy(alpha = 0.2f), Offset.Zero, Offset(size.width, 0f), 1.dp.toPx()) }
                            .glassPressable(
                                onClick = {
                                    val b = coords[0]?.boundsInWindow()
                                    onLaunch(e, b?.let { android.graphics.Rect(it.left.toInt(), it.top.toInt(), it.right.toInt(), it.bottom.toInt()) })
                                },
                                onLongClick = { coords[0]?.boundsInWindow()?.let { onMenu(MenuTarget(e, null, null, it)) } },
                            )
                            .padding(vertical = 9.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        AppIconImage(e, 52.dp, Modifier.onGloballyPositioned { coords[0] = it }, name = null)
                        Spacer(Modifier.width(16.dp))
                        GlassText(label(e), style = GlassType.Headline.copy(fontSize = 18.sp), color = ink, maxLines = 1)
                    }
                }
            }
        }
        if (query.isBlank() && sections.size > 1) {
            Spacer(Modifier.width(6.dp))
            GlassIndexScrubber(
                letters = sections.map { it.first },
                onLetter = { l -> letterIndex[l]?.let { idx -> scope.launch { listState.scrollToItem(idx) } } },
                modifier = Modifier.imePadding().padding(vertical = 14.dp).fillMaxHeight(),
            )
        }
    }
}
