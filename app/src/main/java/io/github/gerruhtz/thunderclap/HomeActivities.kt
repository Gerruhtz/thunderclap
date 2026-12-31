package io.github.gerruhtz.thunderclap

import android.annotation.SuppressLint
import android.app.ActivityOptions
import android.content.Intent
import android.graphics.Color.TRANSPARENT
import android.hardware.display.DisplayManager
import android.net.Uri
import android.os.Bundle
import android.os.PowerManager
import android.provider.DocumentsContract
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
import androidx.compose.ui.platform.LocalFocusManager
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** Home on the main screen. */
class MainActivity : HomeActivity("Main") {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val here = display?.displayId ?: TOP_DISPLAY
        if (here != TOP_DISPLAY) switchToSecondaryHome(here) else if (savedInstanceState == null) restoreBottomScreen()
    }

    /** An update closes both screens, and Android then opens another launcher on the bottom one. */
    private fun restoreBottomScreen() {
        if (!Home.hadBottomScreen) return
        lifecycleScope.launch {
            // Android may still be opening that other launcher.
            delay(RESTORE_DELAY_MS)
            val bottom = bottomDisplayId() ?: return@launch
            if (Home.bottomScreens > 0) return@launch
            ProbeLog.add("Taking the bottom screen back")
            openSecondaryHome(bottom)
        }
    }

    private fun openSecondaryHome(displayId: Int) {
        val home = Intent(this, SecondaryHomeActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            .putExtra(EXTRA_NOT_HOME_BUTTON, true)
        startActivity(home, ActivityOptions.makeBasic().setLaunchDisplayId(displayId).toBundle())
    }

    /**
     * Another launcher can open us on the bottom screen. Without this, tools that
     * remember the home of each screen would keep returning to the wrong one.
     */
    private fun switchToSecondaryHome(displayId: Int) {
        openSecondaryHome(displayId)
        finish()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        Home.onHomePressed()
    }

    override fun onResume() {
        super.onResume()
        if (!isFinishing) Home.onTopShown()
    }

    override fun onPause() {
        if (!isFinishing) Home.topShowing = false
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
     * The Home button only reaches one screen, often this one while a game runs on
     * top. Home should leave the game, so we pass it on to the main screen.
     *
     * Android also starts us to fill an empty screen, always with a category.
     * Wayfinder, which handles the button for many Thor users, starts us without one.
     */
    private fun followHomeButton(intent: Intent) {
        val fromButton = intent.categories.isNullOrEmpty() || intent.getBooleanExtra(EXTRA_FROM_HOME_KEY, false)
        if (!fromButton || intent.getBooleanExtra(EXTRA_NOT_HOME_BUTTON, false)) return
        if (Home.topShowing) {
            Home.onHomePressed()
            return
        }
        ProbeLog.add("Home button on the bottom screen, so going home on top too")
        val home = Intent(this, MainActivity::class.java).setAction(Intent.ACTION_MAIN)
            .addCategory(Intent.CATEGORY_HOME)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        startActivity(home, ActivityOptions.makeBasic().setLaunchDisplayId(TOP_DISPLAY).toBundle())
    }

    override fun onStart() {
        super.onStart()
        Home.bottomScreens++
        Home.hadBottomScreen = true
    }

    override fun onStop() {
        Home.bottomScreens--
        // Not when the device only goes to sleep.
        if (getSystemService(PowerManager::class.java).isInteractive) Home.hadBottomScreen = false
        super.onStop()
    }
}

private const val RESTORE_DELAY_MS = 1500L

const val TOP_DISPLAY = Display.DEFAULT_DISPLAY

/** Added by Android when its own Home button handling starts a home screen. */
private const val EXTRA_FROM_HOME_KEY = "android.intent.extra.FROM_HOME_KEY"
private const val EXTRA_NOT_HOME_BUTTON = "io.github.gerruhtz.thunderclap.NOT_HOME_BUTTON"

/** A home screen. Also records focus and input for the hardware test. */
abstract class HomeActivity(private val role: String) : ComponentActivity() {
    // Window focus is per display on the Thor, so both screens can have it at once.
    // Only the top resumed activity receives the controls.
    private var hasControls by mutableStateOf(false)
    private var inputCount by mutableIntStateOf(0)
    private var lastInput by mutableStateOf("none yet")

    private val folderPicker = registerForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri != null) Home.addRoot(uri) else Home.onNoFolder()
    }

    private val proxyRequest = registerForActivityResult(ActivityResultContracts.RequestPermission()) { Home.onProxyAnswer(it) }

    fun askToControlProxy() = proxyRequest.launch(OfflineProxy.PERMISSION)

    /** Opens at [current], if given. */
    fun pickFolder(current: Uri? = null) = folderPicker.launch(
        current?.let { DocumentsContract.buildDocumentUriUsingTree(it, DocumentsContract.getTreeDocumentId(it)) },
    )

    fun bottomDisplayId(): Int? = getSystemService(DisplayManager::class.java).displays
        .firstOrNull { it.displayId != TOP_DISPLAY }?.displayId

    private fun log(event: String) = ProbeLog.add("[$role, display ${display?.displayId}] $event")

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        Home.start(applicationContext)
        log("created")
        setContent {
            BackHandler { Home.back() }
            // We track the selection ourselves. With nothing to focus, Android also
            // stops swallowing the first D-pad press after a touch.
            // Read outside the effect, as Compose doesn't run it again for reads inside.
            val needsFocus = Home.debug || Home.typing
            SideEffect {
                (window.decorView as ViewGroup).descendantFocusability =
                    if (needsFocus) ViewGroup.FOCUS_AFTER_DESCENDANTS else ViewGroup.FOCUS_BLOCK_DESCENDANTS
            }
            val focus = LocalFocusManager.current
            LaunchedEffect(needsFocus) {
                // Otherwise whatever gets focus after typing keeps looking pressed.
                if (!needsFocus) focus.clearFocus(force = true)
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
        if (!Home.debug && !Home.typing && Home.onKey(this, event)) return true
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
