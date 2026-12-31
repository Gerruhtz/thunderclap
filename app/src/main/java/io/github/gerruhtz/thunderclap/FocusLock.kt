package io.github.gerruhtz.thunderclap

import android.content.Context
import android.provider.Settings

/**
 * AYN's setting for which screen the physical controls go to.
 *
 * Read-only: Android refuses to let a normal app change it, even with
 * WRITE_SETTINGS or WRITE_SECURE_SETTINGS.
 */
enum class FocusLock(val value: Int, val label: String) {
    FollowTouch(0, "Follow touch"),
    Top(1, "Always top"),
    Bottom(2, "Always bottom"),
}

private const val KEY = "screen_focus_lock"

fun readFocusLock(context: Context): FocusLock? = try {
    val value = Settings.System.getInt(context.contentResolver, KEY)
    FocusLock.entries.find { it.value == value }
} catch (e: Settings.SettingNotFoundException) {
    ProbeLog.add("Focus lock missing: ${e.message}")
    null
} catch (e: SecurityException) {
    ProbeLog.add("Focus lock unreadable: ${e.message}")
    null
}
