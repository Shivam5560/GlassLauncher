package com.shivam.glasslauncher.widgets

import android.os.SystemClock
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import com.shivam.glasslauncher.ui.glass.glassPressable
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import com.shivam.glasslauncher.ui.glass.GlassIcon
import com.shivam.glasslauncher.ui.glass.GlassShape
import com.shivam.glasslauncher.ui.glass.GlassSlider
import com.shivam.glasslauncher.ui.glass.GlassText
import com.shivam.glasslauncher.ui.glass.GlassType
import com.shivam.glasslauncher.ui.glass.LocalGlassContentColor
import com.shivam.glasslauncher.ui.glass.ResumedLoop
import kotlinx.coroutines.delay

/**
 * Now playing from the active media session: album art (when the player exposes it), title,
 * artist, a progress bar that seeks when the session supports it, and transport controls.
 * Without notification access it shows a glass prompt that deep-links to grant it.
 */
@Composable
fun MusicWidget(size: WidgetSize, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val repo = remember { MediaRepository.get(context) }
    DisposableEffect(repo) {
        repo.start()
        onDispose { repo.stop() }
    }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { repo.retry() }
    val state by repo.state.collectAsState()

    when (val s = state) {
        MusicState.NoAccess -> WidgetPrompt(
            icon = WidgetGlyphs.Note,
            text = if (size == WidgetSize.SMALL) "Needs notification access" else "Music controls need notification access.",
            action = "Allow",
            onAction = { openNotificationAccess(context) },
            size = size,
            modifier = modifier,
        )
        MusicState.Idle -> WidgetFrame(modifier) {
            Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
                ArtTile(null, if (size == WidgetSize.LARGE) 96.dp else 52.dp)
                Spacer(Modifier.height(12.dp))
                GlassText("Not Playing", style = GlassType.Headline, maxLines = 1)
                if (size != WidgetSize.SMALL) GlassText("Start music in any app", style = GlassType.Footnote, secondary = true, maxLines = 1)
            }
        }
        is MusicState.Playing -> PlayingContent(s.now, size, repo, modifier)
    }
}

@Composable
private fun PlayingContent(np: NowPlaying, size: WidgetSize, repo: MediaRepository, modifier: Modifier) {
    var now by remember { mutableLongStateOf(SystemClock.elapsedRealtime()) }
    ResumedLoop(np.playing, np.positionUpdatedAt) {
        while (np.playing) {
            now = SystemClock.elapsedRealtime()
            delay(1000)
        }
        now = SystemClock.elapsedRealtime()
    }
    val position = np.positionNow(now)
    val open = { repo.openPlayer(); Unit }

    when (size) {
        // Laid out like the small YouTube Music widget on an iPhone 15 (iOS 27), on Glass's own uncoloured glass.
        WidgetSize.SMALL, WidgetSize.BAR -> WidgetFrame(modifier, onClick = open, padding = 18.5.dp) {
            BoxWithConstraints(Modifier.fillMaxSize()) {
                val art = minOf(maxWidth * 0.49f, maxHeight * 0.52f)
                Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.SpaceBetween) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        ArtTile(np.art, art, round = 0.13f)
                        PlayBadge(np.playing) { repo.playPause() }
                    }
                    Column {
                        GlassText(np.title, style = GlassType.Headline.copy(fontSize = 16.sp), maxLines = 1)
                        np.artist?.let {
                            GlassText(it, Modifier.padding(top = 4.dp), style = GlassType.Callout.copy(fontSize = 15.5.sp, lineHeight = 25.sp),
                                color = LocalGlassContentColor.current.copy(alpha = 0.71f), maxLines = 2)
                        }
                    }
                }
            }
        }
        WidgetSize.MEDIUM -> WidgetFrame(modifier, onClick = open) {
            Row(Modifier.fillMaxSize(), verticalAlignment = Alignment.CenterVertically) {
                BoxWithConstraints(Modifier.fillMaxHeight().aspectRatio(1f)) { ArtTile(np.art, maxHeight) }
                Spacer(Modifier.width(14.dp))
                Column(Modifier.weight(1f).fillMaxHeight(), verticalArrangement = Arrangement.SpaceBetween) {
                    Column {
                        GlassText(np.title, style = GlassType.Headline, maxLines = 1)
                        np.artist?.let { GlassText(it, style = GlassType.Footnote, secondary = true, maxLines = 1) }
                    }
                    Seekbar(np, position, repo)
                    Controls(np, repo, 36.dp)
                }
            }
        }
        WidgetSize.LARGE, WidgetSize.FULL -> WidgetFrame(modifier, onClick = open, padding = 18.dp) {
            Column(Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally) {
                BoxWithConstraints(Modifier.weight(1f).aspectRatio(1f, matchHeightConstraintsFirst = true)) { ArtTile(np.art, maxHeight) }
                Spacer(Modifier.height(12.dp))
                GlassText(np.title, style = GlassType.Title, maxLines = 1)
                np.artist?.let { GlassText(it, style = GlassType.Callout, secondary = true, maxLines = 1) }
                Spacer(Modifier.height(6.dp))
                Seekbar(np, position, repo)
                Row(Modifier.fillMaxWidth()) {
                    GlassText(formatTime(position), style = GlassType.Caption, secondary = true)
                    Spacer(Modifier.weight(1f))
                    if (np.durationMs > 0) GlassText("-" + formatTime(np.durationMs - position), style = GlassType.Caption, secondary = true)
                }
                Spacer(Modifier.height(6.dp))
                Controls(np, repo, 48.dp)
            }
        }
    }
}

@Composable
private fun ArtTile(art: android.graphics.Bitmap?, size: Dp, round: Float = 0.18f) {
    val shape = GlassShape.rounded(size * round)
    if (art != null) {
        val image = remember(art) { art.asImageBitmap() }
        Image(image, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.size(size).clip(shape))
    } else {
        // Album-art placeholder belongs to the widget material; no nested blur or red lens.
        val ink = LocalGlassContentColor.current
        Box(Modifier.size(size).clip(shape).background(ink.copy(alpha = 0.08f)), contentAlignment = Alignment.Center) {
            GlassIcon(WidgetGlyphs.Note, size = size * 0.42f, tint = ink.copy(alpha = 0.7f))
        }
    }
}

/** The white disc in the corner. It looks 28 dp wide, and takes touches 44 dp wide without moving the cover. */
@Composable
private fun PlayBadge(playing: Boolean, onClick: () -> Unit) {
    Box(
        Modifier.offset(x = 8.dp, y = (-8).dp).size(44.dp)
            .semantics { contentDescription = if (playing) "Pause" else "Play" }
            .glassPressable(onClick, shape = GlassShape.Circle),
        contentAlignment = Alignment.Center,
    ) {
        Canvas(Modifier.size(27.7.dp)) {
            val ink = Color(0xFF494949)
            val u = size.width / 72f // pixels on the iPhone
            drawCircle(Color.White)
            drawCircle(ink, radius = 19.5f * u, style = Stroke(4f * u))
            if (playing) for (x in listOf(28.5f, 38.5f)) drawRoundRect(ink, Offset(x * u, 27f * u), Size(5f * u, 18f * u), CornerRadius(1.5f * u))
            else drawPath(Path().apply { moveTo(30f * u, 26f * u); lineTo(46f * u, 36f * u); lineTo(30f * u, 46f * u); close() }, ink)
        }
    }
}

@Composable
private fun PlayPause(playing: Boolean, size: Dp, onClick: () -> Unit) {
    TransportButton(if (playing) WidgetGlyphs.Pause else WidgetGlyphs.Play,
        label = if (playing) "Pause" else "Play", size = size, prominent = true, onClick = onClick)
}

@Composable
private fun Controls(np: NowPlaying, repo: MediaRepository, size: Dp) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly, verticalAlignment = Alignment.CenterVertically) {
        TransportButton(WidgetGlyphs.Previous, "Previous track", size = size, enabled = np.canSkipPrevious) { repo.previous() }
        PlayPause(np.playing, size) { repo.playPause() }
        TransportButton(WidgetGlyphs.Next, "Next track", size = size, enabled = np.canSkipNext) { repo.next() }
    }
}

/** Transport controls sit on the shared glass rather than rendering three more lenses. */
@Composable
private fun TransportButton(
    icon: ImageVector,
    label: String,
    size: Dp,
    enabled: Boolean = true,
    prominent: Boolean = false,
    onClick: () -> Unit,
) {
    val ink = LocalGlassContentColor.current
    Box(
        Modifier.size(maxOf(size, 44.dp))
            .semantics { contentDescription = label }
            .glassPressable(onClick, shape = GlassShape.Circle, enabled = enabled)
            .then(if (prominent) Modifier.background(ink.copy(alpha = 0.10f)) else Modifier),
        contentAlignment = Alignment.Center,
    ) {
        GlassIcon(icon, size = size * 0.48f, tint = ink.copy(alpha = if (enabled) 1f else 0.3f))
    }
}

/** A glass slider that seeks when the session allows it, else a plain progress line. */
@Composable
private fun Seekbar(np: NowPlaying, position: Long, repo: MediaRepository) {
    if (np.durationMs <= 0) return
    if (!np.canSeek) {
        ProgressLine(np, position)
        return
    }
    var dragging by remember { mutableStateOf<Float?>(null) }
    val fraction = dragging ?: (position.toFloat() / np.durationMs).coerceIn(0f, 1f)
    GlassSlider(
        value = fraction,
        onValueChange = { dragging = it },
        onValueChangeFinished = {
            dragging?.let { repo.seekTo((it * np.durationMs).toLong()) }
            dragging = null
        },
    )
}

@Composable
private fun ProgressLine(np: NowPlaying, position: Long) {
    if (np.durationMs <= 0) return
    val f = (position.toFloat() / np.durationMs).coerceIn(0f, 1f)
    val c = LocalGlassContentColor.current
    Canvas(Modifier.fillMaxWidth().height(4.dp)) {
        val y = size.height / 2
        drawLine(c.copy(alpha = 0.25f), Offset(0f, y), Offset(size.width, y), strokeWidth = size.height, cap = StrokeCap.Round)
        drawLine(c, Offset(0f, y), Offset(size.width * f, y), strokeWidth = size.height, cap = StrokeCap.Round)
    }
}

private fun formatTime(ms: Long): String {
    val s = (ms / 1000).coerceAtLeast(0)
    return if (s >= 3600) "%d:%02d:%02d".format(s / 3600, (s / 60) % 60, s % 60) else "%d:%02d".format(s / 60, s % 60)
}
