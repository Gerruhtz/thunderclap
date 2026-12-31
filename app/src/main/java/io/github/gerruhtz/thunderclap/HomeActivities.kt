package io.github.gerruhtz.thunderclap

import android.annotation.SuppressLint
import android.app.ActivityOptions
import android.content.Intent
import android.graphics.Color.TRANSPARENT
import android.hardware.display.DisplayManager
import android.os.Bundle
import android.os.PowerManager
import android.view.Display
import android.view.InputDevice
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.ViewGroup
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

/** Home on the main screen. */
class MainActivity : HomeActivity("Main") {
    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        Home.onHomePressed()
    }

    override fun onResume() {
        super.onResume()
        Home.topShowing = true
    }

    override fun onPause() {
        Home.topShowing = false
        super.onPause()
    }
}

/** Home on any other screen, if the firmware lets us have it. */
class SecondaryHomeActivity : HomeActivity("Secondary") {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (savedInstanceState == null) followHomeButton(intent)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        followHomeButton(intent)
    }

    /**
     * The Thor's Home button only acts on the screen that was touched last, and
     * for this one it opens us without a category. Home should mean both screens.
     */
    private fun followHomeButton(intent: Intent) {
        if (!intent.categories.isNullOrEmpty() || Home.topShowing) return
        log("Home button, so going home on top as well")
        val home = Intent(this, MainActivity::class.java)
            .setAction(Intent.ACTION_MAIN)
            .addCategory(Intent.CATEGORY_HOME)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        startActivity(home, ActivityOptions.makeBasic().setLaunchDisplayId(TOP_DISPLAY).toBundle())
    }

    override fun onStart() {
        super.onStart()
        Home.bottomScreens++
    }

    override fun onStop() {
        Home.bottomScreens--
        Home.bottomSlept = !getSystemService(PowerManager::class.java).isInteractive
        super.onStop()
    }
}

const val TOP_DISPLAY = Display.DEFAULT_DISPLAY

/** A home screen. Also records focus and input for the hardware test. */
abstract class HomeActivity(private val role: String) : ComponentActivity() {
    // Window focus is per display on the Thor, so both screens can have it at once.
    // Only the top resumed activity receives the controls.
    private var hasControls by mutableStateOf(false)
    private var inputCount by mutableIntStateOf(0)
    private var lastInput by mutableStateOf("none yet")

    private val folderPicker = registerForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri != null) Home.addRoot(uri)
    }

    fun pickFolder() = folderPicker.launch(null)

    fun bottomDisplayId(): Int? = getSystemService(DisplayManager::class.java).displays
        .firstOrNull { it.displayId != TOP_DISPLAY }?.displayId

    protected fun log(event: String) = ProbeLog.add("[$role, display ${display?.displayId}] $event")

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        Home.start(applicationContext)
        log("created")
        setContent {
            BackHandler { Home.back() }
            // We track the selection ourselves. With nothing to focus, Android also
            // stops swallowing the first D-pad press after a touch.
            SideEffect {
                (window.decorView as ViewGroup).descendantFocusability =
                    if (Home.debug || Home.account != null) ViewGroup.FOCUS_AFTER_DESCENDANTS else ViewGroup.FOCUS_BLOCK_DESCENDANTS
            }
            val light = Home.theme == Theme.Light
            LaunchedEffect(light) {
                val bars = if (light) SystemBarStyle.light(TRANSPARENT, TRANSPARENT) else SystemBarStyle.dark(TRANSPARENT)
                enableEdgeToEdge(bars, bars)
            }
            ThunderclapTheme(Home.theme) {
                when {
                    Home.debug -> ProbeScreen(
                        role = role,
                        displayId = display?.displayId ?: 0,
                        hasControls = hasControls,
                        inputCount = inputCount,
                        lastInput = lastInput,
                        onLaunch = { app, displayId -> launchOn(app, displayId) },
                    )
                    (this is MainActivity) != Home.browsingOnBottom ->
                        Home.account?.let { AccountScreen(it) } ?: BrowseScreen(this)
                    this is MainActivity -> PreviewScreen(this)
                    else -> CompanionScreen(this)
                }
            }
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
        if (!Home.debug && Home.account == null && Home.onKey(this, event)) return true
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
