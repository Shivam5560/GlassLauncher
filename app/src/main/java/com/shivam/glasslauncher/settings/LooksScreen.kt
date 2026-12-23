package com.shivam.glasslauncher.settings

import android.provider.OpenableColumns
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.shivam.glasslauncher.GlassApp
import com.shivam.glasslauncher.polish.Look
import com.shivam.glasslauncher.ui.glass.Backdrop
import com.shivam.glasslauncher.ui.glass.GlassButton
import com.shivam.glasslauncher.ui.glass.GlassIcon
import com.shivam.glasslauncher.ui.glass.GlassIcons
import com.shivam.glasslauncher.ui.glass.GlassListGroup
import com.shivam.glasslauncher.ui.glass.GlassRow
import com.shivam.glasslauncher.ui.glass.GlassText
import com.shivam.glasslauncher.ui.glass.GlassTextField
import com.shivam.glasslauncher.ui.glass.GlassToastState
import com.shivam.glasslauncher.ui.glass.GlassType
import com.shivam.glasslauncher.ui.glass.GlassVariant
import com.shivam.glasslauncher.ui.glass.LocalBackdrop
import com.shivam.glasslauncher.ui.glass.LocalFallbackLuminance
import com.shivam.glasslauncher.ui.glass.WallpaperSource
import com.shivam.glasslauncher.ui.glass.recordBackdrop
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** One thing at a time: saving and putting on a look take a moment, and outlive the page. */
private class LookWork(private val app: GlassApp, private val say: (String) -> Unit) {
    var busy by mutableStateOf(false)
        private set

    fun run(done: String?, block: suspend () -> String?) {
        if (busy) return
        busy = true
        app.scope.launch {
            val result = runCatching { block() }
            busy = false
            (result.exceptionOrNull()?.let { "That didn't work: ${it.message}" } ?: result.getOrNull() ?: done)?.let(say)
        }
    }
}

/** The saved looks side by side, after a tile that keeps the current one. A tap puts one on; [onHold] is for touch and hold. */
@Composable
fun LookStrip(say: (String) -> Unit, chosen: Look? = null, onHold: ((Look) -> Unit)? = null) {
    val app = GlassApp.from(LocalContext.current)
    val looks = app.polish.looks
    LaunchedEffect(Unit) { looks.load() }
    val all by looks.all.collectAsState()
    val canUndo by looks.canUndo.collectAsState()
    val work = remember { LookWork(app, say) }
    val shot = rememberGraphicsLayer()
    var shooting by remember { mutableStateOf(false) }
    if (shooting) Box(Modifier.size(0.dp)) { LookShot(shot) }
    Row(
        Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 14.dp, vertical = 12.dp).alpha(if (work.busy) 0.5f else 1f),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        LookTile("Save this look", icon = GlassIcons.Plus, onClick = {
            work.run(null) {
                val name = generateSequence(1) { it + 1 }.map { "Look $it" }.first { n -> all.none { it.name == n } }
                shooting = true
                // Its icons take a moment to load. Gone from this page meanwhile, the look gets a simpler picture.
                delay(700)
                val picture = runCatching { shot.toImageBitmap().asAndroidBitmap() }.getOrNull()
                shooting = false
                if (looks.save(name, picture)) "Saved as $name" else "Saved as $name, without the wallpaper: Glass can't read it"
            }
        })
        if (canUndo) LookTile("Go back", icon = GlassIcons.ChevronLeft, onClick = { work.run("Back to how it was") { looks.undo() } })
        all.asReversed().forEach { look ->
            val picture by produceState<ImageBitmap?>(null, look) { value = withContext(Dispatchers.IO) { looks.thumbnail(look)?.asImageBitmap() } }
            LookTile(look.name, picture, chosen = look == chosen, onHold = onHold?.let { { it(look) } }, onClick = { work.run("${look.name} is on") { looks.apply(look) } })
        }
    }
}

/** The Home Screen with its widgets in small, drawn [into] a layer and not on the screen. */
@Composable
private fun LookShot(into: GraphicsLayer) {
    val snap by GlassApp.from(LocalContext.current).wallpaper.snapshot.collectAsState()
    val wall = rememberGraphicsLayer()
    val origin = remember { mutableStateOf(Offset.Zero) }
    val light = snap.globalLuminance
    val backdrop = remember(light) { Backdrop(listOf(wall), WallpaperSource.Snapshot(null, 1f, 0, 0, null, 0, 0, light)) { origin.value } }
    val size = with(LocalDensity.current) { DpSize(270.toDp(), 585.toDp()) }
    Box(Modifier.requiredSize(size).onGloballyPositioned { origin.value = it.positionInWindow() }.recordBackdrop(into, drawToScreen = false)) {
        Canvas(Modifier.fillMaxSize().recordBackdrop(wall)) {
            snap.image?.let { drawImage(it, dstSize = IntSize(this.size.width.toInt(), this.size.height.toInt())) } ?: drawRect(Color(0xFF1C2333))
        }
        CompositionLocalProvider(LocalBackdrop provides backdrop, LocalFallbackLuminance provides light) { WallpaperHomePreview(light) }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun LookTile(name: String, picture: ImageBitmap? = null, icon: ImageVector? = null, chosen: Boolean = false, onHold: (() -> Unit)? = null, onClick: () -> Unit) {
    Column(
        Modifier.width(84.dp).combinedClickable(role = Role.Button, onLongClick = onHold, onClick = onClick, interactionSource = null, indication = null),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(
            Modifier.size(84.dp, 182.dp).clip(RoundedCornerShape(16.dp)).background(Color.White.copy(alpha = if (chosen) 0.9f else 0.14f)).padding(if (chosen) 2.dp else 0.dp),
            contentAlignment = Alignment.Center,
        ) {
            if (picture != null) Image(picture, null, Modifier.fillMaxSize().clip(RoundedCornerShape(if (chosen) 14.dp else 16.dp)), contentScale = ContentScale.Crop)
            else if (icon != null) GlassIcon(icon, size = 28.dp)
        }
        Spacer(Modifier.height(6.dp))
        GlassText(name, style = GlassType.Caption, maxLines = 1)
    }
}

@Composable
internal fun LooksScreen(nav: SettingsNav, toast: GlassToastState) {
    val context = LocalContext.current
    val app = GlassApp.from(context)
    val looks = app.polish.looks
    val all by looks.all.collectAsState()
    val work = remember { LookWork(app) { toast.show(it) } }
    var held by remember { mutableStateOf<Look?>(null) }
    val add = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        val name = context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { if (it.moveToFirst()) it.getString(0) else null }
        work.run("Look added") { looks.import(uri, name.orEmpty().substringBefore(".glasslook").substringBefore(".json")); null }
    }
    ScreenScaffold("Looks", nav) {
        item {
            GlassListGroup(footer = "A look is your icons, glass, clock, fonts, colours and wallpaper together. Tap one to put it on; your apps, pages and widgets stay where they are. Touch and hold one to rename, send or delete it. Also under Edit → Customise on the Home Screen.") {
                LookStrip({ toast.show(it) }, held) { held = if (held == it) null else it }
            }
        }
        val look = held?.takeIf { it in all }
        if (look != null) item("held") {
            var name by remember(look) { mutableStateOf(look.name) }
            GlassListGroup(title = look.name, footer = "The file holds your wallpaper and the icons you picked by hand. An icon pack isn't in it: your friend needs the same one, or keeps their icons.") {
                Row(Modifier.padding(10.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    GlassTextField(name, { name = it }, Modifier.weight(1f), placeholder = "Name", leadingIcon = null, variant = GlassVariant.Clear)
                    GlassButton("Rename", enabled = Look.clean(name) != look.name && !work.busy, onClick = { work.run("Renamed") { looks.rename(look, name); null } })
                }
                GlassRow("Send as a file", onClick = { work.run(null) { context.startActivity(looks.share(look)); null } })
                GlassRow("Delete", showChevron = false, onClick = { work.run("Deleted") { looks.delete(look); null } })
            }
        }
        item {
            GlassListGroup {
                GlassRow("Add a look from a file", icon = GlassIcons.Plus, onClick = { add.launch(arrayOf("application/json", "text/plain", "application/octet-stream")) })
            }
        }
    }
}
