package com.azura.tvlauncher

import android.content.Context

/**
 * Remembers that this copy was in use while the app was sold for a price up front, so that a
 * later version can keep everything unlocked for the people who paid. Google Play has no way for
 * an app to ask "did this account buy me back when I cost money", so the app notes it itself.
 * The note stays on the device (see data_extraction_rules.xml) and is never sent anywhere.
 *
 * Every version that calls [mark] treats whoever runs it as a buyer. Such a version must
 * therefore never be the newest one in the store once the app can be had without paying:
 * the first version that stops calling [mark] has to be live before any change of price.
 */
object EarlyBuyer {
    private const val FILE = "license"
    private const val VERSION = "paid_version"
    private const val SINCE = "paid_since"

    /** Safe to call on every start: only the first call writes. */
    fun mark(context: Context) {
        val sp = context.getSharedPreferences(FILE, Context.MODE_PRIVATE)
        if (sp.contains(VERSION)) return
        val installed = runCatching { context.packageManager.getPackageInfo(context.packageName, 0).firstInstallTime }
            .getOrDefault(System.currentTimeMillis())
        sp.edit().putInt(VERSION, BuildConfig.VERSION_CODE).putLong(SINCE, installed).apply()
    }

    /** The version code that first marked this copy, or null if none did. */
    fun markedBy(context: Context): Int? =
        context.getSharedPreferences(FILE, Context.MODE_PRIVATE).let { if (it.contains(VERSION)) it.getInt(VERSION, 0) else null }
}
