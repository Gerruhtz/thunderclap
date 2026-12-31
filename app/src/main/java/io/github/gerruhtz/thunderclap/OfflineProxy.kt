package io.github.gerruhtz.thunderclap

import android.content.Context
import android.content.pm.PackageManager
import android.net.Uri
import org.json.JSONException
import org.json.JSONObject

/** What RAOfflineProxy is doing. [waiting] achievements were earned offline and aren't uploaded yet. */
data class ProxyStatus(val running: Boolean, val waiting: Int) {
    val label: String
        get() = (if (running) "on" else "off") + if (waiting > 0) "  ·  $waiting to upload" else ""
}

/** Controls the RAOfflineProxy app, as its automation API describes. Slow, so keep it off the main thread. */
class OfflineProxy(private val context: Context) {
    val isInstalled: Boolean get() = context.packageManager.resolveContentProvider(AUTHORITY, 0) != null

    val mayControl: Boolean get() = context.checkSelfPermission(PERMISSION) == PackageManager.PERMISSION_GRANTED

    /** Null when the app is missing, or too old to answer. */
    fun status(): ProxyStatus? = call("status")?.first

    /** What went wrong, or null. */
    fun switch(on: Boolean): String? = when (val result = call(if (on) "start" else "stop")?.second) {
        "ok" -> null
        "no_emulator_enabled" -> "Choose an emulator in RAOfflineProxy first"
        "port_unavailable" -> "Another app is in RAOfflineProxy's way"
        "patch_failed" -> "RAOfflineProxy couldn't change an emulator's settings. Open it to fix that."
        "foreground_service_not_allowed" -> "Android didn't let RAOfflineProxy start. Set its battery usage to Unrestricted, or open it."
        else -> "RAOfflineProxy didn't answer".also { ProbeLog.add("RAOfflineProxy: $result") }
    }

    private fun call(method: String): Pair<ProxyStatus, String?>? = try {
        context.contentResolver.call(Uri.parse("content://$AUTHORITY"), method, null, null)?.let { answer ->
            val json = JSONObject(answer.getString("status").orEmpty())
            val waiting = json.optJSONObject("pendingAwards")?.optInt("count") ?: 0
            // It says "shouldBeRunning" right away, and "running" only a little later.
            ProxyStatus(json.optBoolean("shouldBeRunning"), waiting) to answer.getString("result")
        }
    } catch (e: IllegalArgumentException) {
        null
    } catch (e: SecurityException) {
        ProbeLog.add("RAOfflineProxy refused: ${e.message}")
        null
    } catch (e: JSONException) {
        null
    }

    companion object {
        const val PERMISSION = "com.raofflineproxy.permission.CONTROL_PROXY"
        private const val AUTHORITY = "com.raofflineproxy.config"
    }
}
