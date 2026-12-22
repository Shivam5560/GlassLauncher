package com.shivam.glasslauncher.polish

import com.shivam.glasslauncher.backup.BackupCodec
import com.shivam.glasslauncher.backup.BackupData
import com.shivam.glasslauncher.backup.BackupFormatException
import com.shivam.glasslauncher.backup.PrefEntry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class LooksTest {
    @Test fun aLookOnlyHoldsWhatBelongsToIt() {
        val kept = LookKeys.only("settings", listOf(
            PrefEntry("glass_blur", 6f), PrefEntry("icon_pack", "a.b"), PrefEntry("show_labels", true),
            PrefEntry("hidden_apps", setOf("com.bank/.Main")), PrefEntry("onboarding_done", false), PrefEntry("glass_style_version", 5),
            // From someone else's file: the wrong kind, or a size that would break the home screen.
            PrefEntry("show_labels", "yes"), PrefEntry("ap_icon_scale", 900f), PrefEntry("ap_label_size", Float.NaN),
        ))
        assertEquals(listOf("glass_blur", "icon_pack", "show_labels"), kept.map { it.name })
        assertEquals(emptyList<PrefEntry>(), LookKeys.only("widget_prefs", kept))
    }

    @Test fun aLookIsNoBackupAndABackupNoLook() {
        val data = BackupData(1, "", mapOf("icons" to "{}"), mapOf("polish" to listOf(PrefEntry("font_id", "inter"))), emptyMap())
        val look = BackupCodec.encode(data, BackupCodec.LOOK)
        assertEquals(data, BackupCodec.decode(look, BackupCodec.LOOK))
        assertThrows(BackupFormatException::class.java) { BackupCodec.decode(look) }
        assertThrows(BackupFormatException::class.java) { BackupCodec.decode(BackupCodec.encode(data), BackupCodec.LOOK) }
    }

    @Test fun namesAreSafeInFileNames() {
        assertEquals("5-Night sky", Look.of("  Night/../ sky ", 5).id)
        assertEquals("Look", Look.of("../..", 5).name)
    }
}
