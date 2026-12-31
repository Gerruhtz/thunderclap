package io.github.gerruhtz.thunderclap

import android.util.Log
import androidx.compose.runtime.mutableStateListOf
import java.time.LocalTime
import java.time.temporal.ChronoUnit

/** Events from every screen, newest first. Main thread only. */
object ProbeLog {
    private const val MAX_LINES = 200

    val lines = mutableStateListOf<String>()

    fun add(message: String) {
        Log.i("Thunderclap", message)
        lines.add(0, "${LocalTime.now().truncatedTo(ChronoUnit.MILLIS)}  $message")
        if (lines.size > MAX_LINES) lines.removeAt(lines.lastIndex)
    }
}
