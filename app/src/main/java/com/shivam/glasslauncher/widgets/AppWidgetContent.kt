package com.shivam.glasslauncher.widgets

import androidx.compose.ui.graphics.toArgb
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.setValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.shivam.glasslauncher.ui.glass.GlassShape

/**
 * A third-party Android widget (AppWidgetHostView) wrapped in glass: a Regular glass frame with
 * the widget's own view clipped inside it. The widget is told its size in dp whenever it changes.
 */
@Composable
fun AppWidgetContent(inst: WidgetInstance, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val env = LocalWidgetEnv.current
    val host = remember { GlassWidgetHost.get(context) }
    val id = inst.appWidgetId
    val info = remember(id) { if (id >= 0) host.info(id) else null }
    if (info == null) {
        WidgetPrompt(
            icon = WidgetGlyphs.Widgets,
            text = "This widget is no longer available",
            action = "Remove",
            onAction = { env?.editWidget?.invoke(inst.id) },
            size = WidgetSize.SMALL,
            modifier = modifier,
        )
        return
    }
    val blend = ProviderGlass.enabled(inst)
    val backgroundOpacity = ProviderGlass.backgroundOpacity(inst)
    // Blended widgets fill the glass, leaving only its lit rim; others sit inside it as a card.
    val inset = if (blend) 1f else 4f
    // u.sage's Claude usage gets Glass's own Liquid Tank; its widget stays underneath, invisible,
    // so it keeps receiving updates. Unrecognised layouts fall back to u.sage's widget.
    val claude = info.provider.packageName == ClaudeUsage.PACKAGE
    val cached = ClaudeUsage.lastReading[id]
    var usage by androidx.compose.runtime.remember(id) { androidx.compose.runtime.mutableStateOf(cached?.first) }
    // The session countdown starts from when u.sage's text last changed, not from every redraw.
    var lastTexts by androidx.compose.runtime.remember(id) { androidx.compose.runtime.mutableStateOf<List<String>>(emptyList()) }
    var readAt by androidx.compose.runtime.remember(id) { androidx.compose.runtime.mutableLongStateOf(cached?.second ?: 0L) }
    val hostView = androidx.compose.runtime.remember(id) { arrayOfNulls<GlassAppWidgetHostView>(1) }
    androidx.compose.foundation.layout.Box(modifier) {
    WidgetFrame(Modifier.matchParentSize().alpha(if (usage != null) 0f else 1f), padding = inset.dp) {
        // A circular corner, which the GPU clips by itself: inset, it never reaches past the iOS corner of the glass around it.
        BoxWithConstraints(Modifier.fillMaxSize().clip(GlassShape(
            (com.shivam.glasslauncher.ui.glass.LocalGlassStyle.current.widgetCornerRadius - inset).coerceAtLeast(0f).dp, 2f,
        ))) {
            val onGlass = com.shivam.glasslauncher.ui.glass.LocalGlassContentColor.current.copy(alpha = 1f).toArgb()
            val w = maxWidth.value
            val h = maxHeight.value
            key(id) {
                AndroidView(
                    factory = { ctx -> host.createView(ctx, id, info) },
                    // Blend only compatible background paint; preserve full-opacity provider content.
                    modifier = Modifier.fillMaxSize().alpha(if (blend) 1f else com.shivam.glasslauncher.ui.glass.LocalGlassStyle.current.appWidgetOpacity),
                    update = { view ->
                        (view as? GlassAppWidgetHostView)?.setGlassBlend(blend, backgroundOpacity, onGlass)
                        (view as? GlassAppWidgetHostView)?.onName = { if (it != inst[WidgetKeys.APP_WIDGET_NAME]) WidgetRepository.get(context).setConfig(inst.id, WidgetKeys.APP_WIDGET_NAME, it) }
                        if (claude) (view as? GlassAppWidgetHostView)?.let { v ->
                            hostView[0] = v
                            v.onTexts = { texts ->
                                if (texts != lastTexts) {
                                    lastTexts = texts
                                    val next = ClaudeUsage.next(usage, texts)
                                    if (next != null && next != usage) {
                                        readAt = System.currentTimeMillis()
                                        ClaudeUsage.lastReading[id] = next to readAt
                                    }
                                    if (next == null) ClaudeUsage.lastReading.remove(id)
                                    usage = next
                                }
                            }
                        }
                        host.updateSize(view, w, h)
                    },
                )
            }
        }
    }
    usage?.let { u ->
        // Any tap only refreshes; it never opens u.sage.
        val refresh = if (env?.editMode == true) null else ({ hostView[0]?.clickRefresh(); Unit })
        ClaudeLiquidTank(u, Modifier.matchParentSize(), readAt = readAt, onRefresh = refresh, onClick = refresh)
    }
    }
}

/** Keeps the widget host listening for updates while the launcher is started. */
@Composable
fun WidgetHostLifecycle() {
    val context = LocalContext.current
    val owner = LocalLifecycleOwner.current
    DisposableEffect(owner) {
        val host = GlassWidgetHost.get(context)
        var listening = false
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_START -> if (!listening) { host.startListening(); listening = true }
                Lifecycle.Event.ON_STOP -> if (listening) { host.stopListening(); listening = false }
                else -> Unit
            }
        }
        owner.lifecycle.addObserver(observer)
        onDispose {
            owner.lifecycle.removeObserver(observer)
            if (listening) host.stopListening()
        }
    }
}
