package io.github.gerruhtz.thunderclap

import android.content.Context
import android.provider.Settings

/** AYN's setting for which screen the physical controls go to. */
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

/** Tries to change the setting, and logs whether Android allowed it. */
fun writeFocusLock(context: Context, lock: FocusLock) {
    val result = try {
        if (Settings.System.putInt(context.contentResolver, KEY, lock.value)) "accepted" else "ignored"
    } catch (e: SecurityException) {
        "refused: ${e.message}"
    } catch (e: IllegalArgumentException) {
        "refused: ${e.message}"
    }
    ProbeLog.add("Focus lock ${lock.value} $result, canWrite=${Settings.System.canWrite(context)}")
}
