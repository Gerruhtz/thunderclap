package io.github.gerruhtz.thunderclap

import android.annotation.SuppressLint
import android.os.Bundle
import android.view.InputDevice
import android.view.KeyEvent
import android.view.MotionEvent
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

/** Home on the main screen. */
class MainActivity : ProbeActivity("Main")

/** Home on any other screen, if the firmware lets us have it. */
class SecondaryHomeActivity : ProbeActivity("Secondary")

/** Records everything that shows which screen has focus and controller input. */
abstract class ProbeActivity(private val role: String) : ComponentActivity() {
    // Window focus is per display on the Thor, so both screens can have it at once.
    // Only the top resumed activity receives the controls.
    private var hasControls by mutableStateOf(false)
    private var inputCount by mutableIntStateOf(0)
    private var lastInput by mutableStateOf("none yet")

    private fun log(event: String) = ProbeLog.add("[$role, display ${display?.displayId}] $event")

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        log("created")
        setContent {
            BackHandler { } // Home has nowhere to go back to.
            ProbeScreen(
                role = role,
                displayId = display?.displayId ?: 0,
                hasControls = hasControls,
                inputCount = inputCount,
                lastInput = lastInput,
                onLaunch = { app, displayId -> launchOn(app, displayId) },
            )
        }
    }

    override fun onResume() {
        super.onResume()
        log("resumed")
    }

    override fun onPause() {
        log("paused")
        super.onPause()
    }

    override fun onStop() {
        log("stopped")
        super.onStop()
    }

    override fun onTopResumedActivityChanged(isTopResumedActivity: Boolean) {
        super.onTopResumedActivityChanged(isTopResumedActivity)
        hasControls = isTopResumedActivity
        log("top resumed = $isTopResumedActivity")
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        log("window focus = $hasFocus")
    }

    // Lint flags the androidx superclass method, but this is a public platform override.
    @SuppressLint("RestrictedApi")
    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        if (event.action == KeyEvent.ACTION_DOWN && event.repeatCount == 0) {
            val key = KeyEvent.keyCodeToString(event.keyCode)
            recordInput(key)
            log("$key from ${event.device?.name ?: "unknown device"}")
        }
        return super.dispatchKeyEvent(event)
    }

    override fun dispatchGenericMotionEvent(event: MotionEvent): Boolean {
        if (event.isFromSource(InputDevice.SOURCE_JOYSTICK)) {
            recordInput("stick %.2f, %.2f".format(event.x, event.y))
        }
        return super.dispatchGenericMotionEvent(event)
    }

    private fun recordInput(description: String) {
        inputCount++
        lastInput = description
    }
}
