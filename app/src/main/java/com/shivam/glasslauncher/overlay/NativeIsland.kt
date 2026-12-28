package com.shivam.glasslauncher.overlay

import android.content.Context
import android.database.ContentObserver
import android.os.Handler
import android.os.Looper
import android.provider.Settings

/**
 * HyperOS's own island (`support_dynamic_island`) stays off, whatever Glass's island is set to and also while a payment
 * app pauses the overlays: it is watched by the app, not by an overlay host. HyperOS switches it back on when the phone
 * starts. Needs WRITE_SECURE_SETTINGS; phones without the setting are left alone.
 */
object NativeIsland {
    private const val KEY = "support_dynamic_island"

    fun keepOff(context: Context) {
        val cr = context.applicationContext.contentResolver
        fun off() {
            try { if (Settings.Global.getInt(cr, KEY, 0) != 0) Settings.Global.putInt(cr, KEY, 0) } catch (_: RuntimeException) { }
        }
        cr.registerContentObserver(Settings.Global.getUriFor(KEY), false, object : ContentObserver(Handler(Looper.getMainLooper())) {
            override fun onChange(selfChange: Boolean) = off()
        })
        off()
    }
}
