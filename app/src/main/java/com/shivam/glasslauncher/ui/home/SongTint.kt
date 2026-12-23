package com.shivam.glasslauncher.ui.home

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import com.shivam.glasslauncher.overlay.island.waveColors
import com.shivam.glasslauncher.overlay.notifications.MediaHub
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext

/** Switched off in Settings > Home screen; see LauncherScreen. */
internal val LocalSongTint = androidx.compose.runtime.staticCompositionLocalOf { true }

/**
 * A breath of the cover's two main colours on the glass while a song plays. It comes and goes slowly, and only
 * lies on the glass: how clear that is doesn't change.
 */
@Composable
fun BoxScope.SongTint() {
    if (!LocalSongTint.current) return
    val colors by produceState<List<Color>?>(null) {
        MediaHub.state.map { m -> m?.takeIf { it.playing }?.art }.distinctUntilChanged { a, b -> a === b }.collectLatest { art ->
            // Between two songs there is a moment without one.
            if (art == null) delay(1_500)
            value = if (art == null) null else withContext(Dispatchers.Default) { runCatching { waveColors(art) }.getOrNull() }?.takeIf { it[0] != Color.White }
        }
    }
    var last by remember { mutableStateOf<List<Color>?>(null) }
    colors?.let { if (it != last) last = it }
    val amount = animateFloatAsState(if (colors != null) 1f else 0f, tween(1_200), label = "songTint")
    val shown = last ?: return
    val a = androidx.compose.animation.animateColorAsState(shown[0], tween(900), label = "songA")
    val b = androidx.compose.animation.animateColorAsState(shown[1], tween(900), label = "songB")
    Canvas(Modifier.matchParentSize()) {
        val k = amount.value
        if (k <= 0f) return@Canvas
        drawRect(Brush.linearGradient(listOf(a.value.copy(alpha = 0.26f * k), b.value.copy(alpha = 0.15f * k)), Offset(0f, size.height), Offset(size.width, 0f)))
    }
}
