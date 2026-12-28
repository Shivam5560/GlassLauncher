package com.shivam.glasslauncher.overlay

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.MutablePreferences
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.shivam.glasslauncher.overlay.controlcenter.CcModule
import com.shivam.glasslauncher.overlay.controlcenter.ControlCenterLayout
import com.shivam.glasslauncher.overlay.island.IslandKind
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/** Phase 3 keeps its own preferences file so it never touches the launcher's settings store. */
internal val Context.overlayStore: DataStore<Preferences> by preferencesDataStore(name = "overlays")

data class IslandSettings(
    val enabled: Boolean = true,
    val peekSeconds: Int = 8,
    /** Activity kinds the user switched off. */
    val disabledKinds: Set<IslandKind> = emptySet(),
    val privacyDots: Boolean = true,
    /** Black pill around the camera even when nothing is running. */
    val showIdlePill: Boolean = true,
    /** Manual calibration on top of the DisplayCutout position, in dp. */
    val offsetX: Float = 0f,
    val offsetY: Float = 0f,
    /** Size multiplier for the pill. */
    val scale: Float = 1f,
    /** The system's own pop-ups are off while Glass shows them. */
    val onePopUp: Boolean = true,
    /** Names whose cards stay longer, as the phone's contacts write them. */
    val importantPeople: Set<String> = emptySet(),
    /** Packages whose messages never pop up. */
    val quietApps: Set<String> = emptySet(),
) {
    fun isOn(kind: IslandKind) = kind !in disabledKinds
}

enum class ClockShape(val title: String) { Classic("Classic"), Rounded("Round"), Square("Square"), Outline("Outline") }
enum class ClockColor(val title: String) { Glass("Glass"), White("White"), Wallpaper("Wallpaper"), Sand("Sand") }

/** How the lock screen's numerals are drawn; [weight] is the thickness of their strokes in dp. */
data class ClockLook(val shape: ClockShape = ClockShape.Classic, val weight: Float = 20f, val color: ClockColor = ClockColor.Glass)

data class OverlaySettings(
    val loaded: Boolean = true,
    val lockScreenCards: Boolean = false,
    val clock: ClockLook = ClockLook(),
    /** The clock widgets' own style; null: the same as [clock]. */
    val homeClock: ClockLook? = null,
    /** Battery, weather and the next event above the fingerprint sensor. */
    val lockWidgets: Boolean = true,
    /** The lock screen's clock stands small in the corner instead of long in the middle. */
    val compactClock: Boolean = false,
    /** The bedside clock over a locked phone that charges on its side. */
    val standBy: Boolean = true,
    val island: IslandSettings = IslandSettings(),
    val controlCenter: Boolean = true,
    val notificationCenter: Boolean = true,
    val ccLayout: List<CcModule> = ControlCenterLayout.DEFAULT,
    /** Width of each top-corner swipe zone as a fraction of the screen width. */
    val cornerWidth: Float = 0.3f,
    /** Height of the top-corner swipe zones in dp. */
    val cornerHeight: Float = 28f,
    /** WRITE_SETTINGS is prompted for once (from the brightness slider); afterwards only System check asks. */
    val writeSettingsAsked: Boolean = false,
)

object OverlayPrefs {

    private object K {
        val peekSeconds = intPreferencesKey("island_peek_seconds")
        val lockCards = booleanPreferencesKey("lock_cards")
        val lockWidgets = booleanPreferencesKey("lock_widgets")
        val standBy = booleanPreferencesKey("stand_by")
        val compactClock = booleanPreferencesKey("clock_compact")
        val clockShape = stringPreferencesKey("clock_shape")
        val clockWeight = floatPreferencesKey("clock_weight")
        val clockColor = stringPreferencesKey("clock_color")
        val homeClockShape = stringPreferencesKey("home_clock_shape")
        val homeClockWeight = floatPreferencesKey("home_clock_weight")
        val homeClockColor = stringPreferencesKey("home_clock_color")
        val islandOn = booleanPreferencesKey("island_on")
        val islandOff = stringSetPreferencesKey("island_disabled_kinds")
        val dots = booleanPreferencesKey("island_dots")
        val idle = booleanPreferencesKey("island_idle")
        val dx = floatPreferencesKey("island_dx")
        val dy = floatPreferencesKey("island_dy")
        val scale = floatPreferencesKey("island_scale")
        val onePopUp = booleanPreferencesKey("island_one_pop_up")
        val people = stringSetPreferencesKey("island_people")
        val quiet = stringSetPreferencesKey("island_quiet_apps")
        val cc = booleanPreferencesKey("cc_on")
        val nc = booleanPreferencesKey("nc_on")
        val layout = stringPreferencesKey("cc_layout")
        val cornerW = floatPreferencesKey("corner_w")
        val cornerH = floatPreferencesKey("corner_h")
        val asked = booleanPreferencesKey("write_settings_asked")
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    @Volatile private var flow: StateFlow<OverlaySettings>? = null
    private lateinit var appContext: Context

    /** Process-wide settings state; starts with defaults until DataStore has loaded. */
    fun state(context: Context): StateFlow<OverlaySettings> {
        flow?.let { return it }
        synchronized(this) {
            flow?.let { return it }
            appContext = context.applicationContext
            val d = OverlaySettings()
            val f = appContext.overlayStore.data.map { p ->
                OverlaySettings(
                    lockScreenCards = p[K.lockCards] ?: d.lockScreenCards,
                    lockWidgets = p[K.lockWidgets] ?: d.lockWidgets,
                    standBy = p[K.standBy] ?: d.standBy,
                    compactClock = p[K.compactClock] ?: d.compactClock,
                    clock = clockLook(p[K.clockShape], p[K.clockWeight], p[K.clockColor]),
                    homeClock = p[K.homeClockShape]?.let { clockLook(it, p[K.homeClockWeight], p[K.homeClockColor]) },
                    island = IslandSettings(
                        enabled = p[K.islandOn] ?: d.island.enabled,
                        peekSeconds = (p[K.peekSeconds] ?: 8).coerceIn(4, 15),
                        disabledKinds = p[K.islandOff]?.mapNotNull { n -> IslandKind.entries.firstOrNull { it.name == n } }?.toSet() ?: emptySet(),
                        privacyDots = p[K.dots] ?: d.island.privacyDots,
                        showIdlePill = p[K.idle] ?: d.island.showIdlePill,
                        offsetX = p[K.dx] ?: d.island.offsetX,
                        offsetY = p[K.dy] ?: d.island.offsetY,
                        scale = p[K.scale] ?: d.island.scale,
                        onePopUp = p[K.onePopUp] ?: d.island.onePopUp,
                        importantPeople = p[K.people].orEmpty(),
                        quietApps = p[K.quiet].orEmpty(),
                    ),
                    controlCenter = p[K.cc] ?: d.controlCenter,
                    notificationCenter = p[K.nc] ?: d.notificationCenter,
                    ccLayout = ControlCenterLayout.parse(p[K.layout]),
                    cornerWidth = p[K.cornerW] ?: d.cornerWidth,
                    cornerHeight = p[K.cornerH] ?: d.cornerHeight,
                    writeSettingsAsked = p[K.asked] ?: false,
                )
            }.stateIn(scope, SharingStarted.Eagerly, d.copy(loaded = false, island = d.island.copy(enabled = false), controlCenter = false, notificationCenter = false))
            flow = f
            return f
        }
    }

    private fun clockLook(shape: String?, weight: Float?, color: String?) = ClockLook().let { d ->
        ClockLook(
            ClockShape.entries.firstOrNull { it.name == shape } ?: d.shape,
            (weight ?: d.weight).coerceIn(6f, 30f),
            ClockColor.entries.firstOrNull { it.name == color } ?: d.color,
        )
    }

    private fun edit(context: Context, block: (MutablePreferences) -> Unit) {
        val c = context.applicationContext
        scope.launch { c.overlayStore.edit { block(it) } }
    }

    fun setIsland(context: Context, s: IslandSettings) = edit(context) {
        it[K.islandOn] = s.enabled
        it[K.peekSeconds] = s.peekSeconds.coerceIn(4, 15)
        it[K.islandOff] = s.disabledKinds.mapTo(HashSet()) { k -> k.name }
        it[K.dots] = s.privacyDots
        it[K.idle] = s.showIdlePill
        it[K.dx] = s.offsetX
        it[K.dy] = s.offsetY
        it[K.scale] = s.scale
        it[K.onePopUp] = s.onePopUp
        it[K.people] = s.importantPeople
        it[K.quiet] = s.quietApps
    }

    fun setLockWidgets(context: Context, on: Boolean) = edit(context) { it[K.lockWidgets] = on }
    fun setCompactClock(context: Context, on: Boolean) = edit(context) { it[K.compactClock] = on }
    fun setStandBy(context: Context, on: Boolean) = edit(context) { it[K.standBy] = on }
    fun setClock(context: Context, look: ClockLook) = edit(context) {
        it[K.clockShape] = look.shape.name
        it[K.clockWeight] = look.weight
        it[K.clockColor] = look.color.name
    }
    fun setHomeClock(context: Context, look: ClockLook?) = edit(context) {
        if (look == null) { it.remove(K.homeClockShape); it.remove(K.homeClockWeight); it.remove(K.homeClockColor); return@edit }
        it[K.homeClockShape] = look.shape.name
        it[K.homeClockWeight] = look.weight
        it[K.homeClockColor] = look.color.name
    }
    fun setLockScreenCards(context: Context, on: Boolean) = edit(context) { it[K.lockCards] = on }

    fun setControlCenter(context: Context, on: Boolean) = edit(context) { it[K.cc] = on }
    fun setNotificationCenter(context: Context, on: Boolean) = edit(context) { it[K.nc] = on }
    fun setLayout(context: Context, modules: List<CcModule>) = edit(context) { it[K.layout] = ControlCenterLayout.serialize(modules) }
    fun setCorners(context: Context, width: Float, height: Float) = edit(context) {
        it[K.cornerW] = width
        it[K.cornerH] = height
    }
    fun setWriteSettingsAsked(context: Context) = edit(context) { it[K.asked] = true }
}
