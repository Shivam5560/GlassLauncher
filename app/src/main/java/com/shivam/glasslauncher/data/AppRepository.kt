package com.shivam.glasslauncher.data

import android.content.Context
import android.content.pm.LauncherApps
import android.os.Handler
import android.os.Looper
import android.os.Process
import android.os.UserHandle
import android.os.UserManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.text.Collator

/**
 * Source of truth for installed launchable apps across all profiles. Re-queries
 * [LauncherApps] whenever a package is added, removed or changed.
 */
class AppRepository(private val context: Context, private val scope: CoroutineScope) {

    private val launcherApps = context.getSystemService(LauncherApps::class.java)
    private val userManager = context.getSystemService(UserManager::class.java)

    private val _apps = MutableStateFlow<List<AppEntry>>(emptyList())
    val apps: StateFlow<List<AppEntry>> = _apps.asStateFlow()

    /** Bumped when a package's resources change (update), so icon caches can be invalidated. */
    private val _packageChanges = MutableStateFlow(0L)
    val packageChanges: StateFlow<Long> = _packageChanges.asStateFlow()
    var lastChangedPackage: String? = null
        private set

    private val callback = object : LauncherApps.Callback() {
        override fun onPackageRemoved(packageName: String, user: UserHandle) = changed(packageName)
        override fun onPackageAdded(packageName: String, user: UserHandle) = changed(packageName)
        override fun onPackageChanged(packageName: String, user: UserHandle) = changed(packageName)
        override fun onPackagesAvailable(packageNames: Array<out String>, user: UserHandle, replacing: Boolean) = changed(null)
        override fun onPackagesUnavailable(packageNames: Array<out String>, user: UserHandle, replacing: Boolean) = changed(null)
        override fun onPackagesSuspended(packageNames: Array<out String>, user: UserHandle) = changed(null)
        override fun onPackagesUnsuspended(packageNames: Array<out String>, user: UserHandle) = changed(null)
    }

    fun start() {
        launcherApps.registerCallback(callback, Handler(Looper.getMainLooper()))
        refresh()
    }

    private fun changed(pkg: String?) {
        lastChangedPackage = pkg
        _packageChanges.value = _packageChanges.value + 1
        refresh()
    }

    fun refresh() {
        scope.launch(Dispatchers.Default) {
            _apps.value = load()
        }
    }

    /**
     * App names from last time, by install folder (new with every update) and language. Reading them from the
     * apps took over a second after a cold start, and Home had no icons until then.
     */
    private val labelFile = java.io.File(context.cacheDir, "labels")
    private var labels: Map<String, String>? = null

    private fun savedLabels(): Map<String, String> = try {
        labelFile.readLines().associate { it.substringBefore('\t') to it.substringAfter('\t') }
    } catch (_: Exception) { emptyMap() }

    @Synchronized
    private fun load(): List<AppEntry> {
        val known = labels ?: savedLabels()
        val names = HashMap<String, String>()
        val language = context.resources.configuration.locales[0].toLanguageTag()
        val me = Process.myUserHandle()
        val collator = Collator.getInstance()
        val list = ArrayList<AppEntry>()
        for (user in launcherApps.profiles) {
            val serial = userManager.getSerialNumberForUser(user)
            val isWork = user != me
            val activities = try {
                launcherApps.getActivityList(null, user)
            } catch (e: SecurityException) {
                emptyList()
            }
            for (info in activities) {
                if (info.componentName.packageName == context.packageName && info.componentName.className.endsWith("MainActivity")) continue
                if (info.componentName.packageName in BLOATWARE) continue
                val id = "$language|$serial|${info.componentName.className}|${info.applicationInfo.sourceDir}"
                val name = known[id] ?: info.label?.toString()?.replace(Regex("\\s+"), " ")?.trim().orEmpty().ifEmpty { info.componentName.packageName }
                names[id] = name
                list += AppEntry(
                    key = AppEntry.keyOf(info.componentName, if (isWork) serial else 0L),
                    label = name,
                    component = info.componentName,
                    user = user,
                    isWorkProfile = isWork,
                    category = AppCategory.of(info.applicationInfo),
                    info = info,
                    drawerCategory = DrawerCategorizer.categorize(
                        info.componentName.packageName,
                        info.applicationInfo.category,
                        info.applicationInfo.flags and android.content.pm.ApplicationInfo.FLAG_IS_GAME != 0,
                    ),
                )
            }
        }
        labels = names
        if (names != known) try {
            val tmp = java.io.File(labelFile.path + ".tmp")
            tmp.writeText(names.entries.joinToString("\n") { "${it.key}\t${it.value}" })
            tmp.renameTo(labelFile)
        } catch (_: Exception) { } // Only a head start: next time the names are read from the apps again.
        return list.sortedWith { a, b -> collator.compare(a.label, b.label) }
    }

    fun stop() {
        launcherApps.unregisterCallback(callback)
    }

    companion object {
        /**
         * Preinstalled OEM/carrier extras Glass never shows (home, drawer, App Library, search).
         * ponytail: fixed list for the owner's HyperOS phone; make it a setting if other devices need one.
         */
        val BLOATWARE = setOf(
            "com.mi.globalminusscreen",          // App vault
            "com.mi.global.shop",                // Xiaomi Store
            "com.miui.miservice",                // Services & feedback
            "com.xiaomi.glgm",                   // Games
            "com.miui.player",                   // Mi Music
            "com.android.stk",                   // SIM toolkit ("Airtel Services")
            "com.indus.appstore",                // Indus Appstore
            "com.android.thememanager",          // Themes
            "com.android.providers.downloads.ui",// Downloads
            "com.google.android.apps.subscriptions.red", // Google One
            "com.google.android.videos",         // Google TV
            "com.google.android.apps.safetyhub", // Personal Safety
            "com.google.android.apps.tachyon",   // Meet
        )
    }
}
