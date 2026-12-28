package com.shivam.glasslauncher.overlay

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.provider.ContactsContract.CommonDataKinds.Phone

/** The phone's own address book; empty without the contacts permission. */
internal object Contacts {
    /** Name and number of everybody with a number, by name. Slow: call off the main thread. */
    fun all(context: Context): List<Pair<String, String>> {
        if (context.checkSelfPermission(Manifest.permission.READ_CONTACTS) != PackageManager.PERMISSION_GRANTED) return emptyList()
        return try {
            context.contentResolver.query(Phone.CONTENT_URI, arrayOf(Phone.DISPLAY_NAME_PRIMARY, Phone.NUMBER), null, null, "${Phone.DISPLAY_NAME_PRIMARY} COLLATE NOCASE")?.use { c ->
                buildList { while (c.moveToNext()) add((c.getString(0) ?: continue) to (c.getString(1) ?: continue)) }
            }.orEmpty()
        } catch (e: RuntimeException) { emptyList() }
    }

    /** The numbers [who] may have called from, each once; [who] can be a number itself. */
    fun numbers(who: String, book: List<Pair<String, String>>): List<String> {
        if (who.none { it.isLetter() } && who.count { it.isDigit() } >= 3) return listOf(who)
        return book.filter { it.first.trim().equals(who.trim(), ignoreCase = true) }.map { it.second }
            // "+91 90000 00000" and "090000 00000" are one number.
            .distinctBy { n -> n.filter { it.isDigit() }.takeLast(10) }
    }
}
