package io.github.gerruhtz.thunderclap

import android.app.ActivityOptions
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.hardware.display.DisplayManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private const val RESTORE_DELAY_MS = 1500L

fun bottomDisplayId(context: Context): Int? = context.getSystemService(DisplayManager::class.java).displays
    .firstOrNull { it.displayId != TOP_DISPLAY }?.displayId

fun openSecondaryHome(context: Context, displayId: Int) {
    val home = Intent(context, SecondaryHomeActivity::class.java)
        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        .putExtra(EXTRA_NOT_HOME_BUTTON, true)
    context.startActivity(home, ActivityOptions.makeBasic().setLaunchDisplayId(displayId).toBundle())
}

/** Opens our home on the bottom screen again, unless it is there already. */
suspend fun takeBottomScreenBack(context: Context) {
    // Android may still be opening what it wants there.
    delay(RESTORE_DELAY_MS)
    val bottom = bottomDisplayId(context) ?: return
    if (Home.bottomScreens > 0) return
    ProbeLog.add("Taking the bottom screen back")
    openSecondaryHome(context, bottom)
}

/**
 * The Thor can close our bottom home while it sleeps, and then shows the last app there
 * after waking. Only acts when our home was what the user left there.
 */
class SleepWatcher(private val scope: CoroutineScope) : BroadcastReceiver() {
    private var wasShowing = false
    private var restoring: Job? = null

    fun register(context: Context) {
        val filter = IntentFilter(Intent.ACTION_SCREEN_OFF).apply { addAction(Intent.ACTION_SCREEN_ON) }
        context.registerReceiver(this, filter, Context.RECEIVER_NOT_EXPORTED)
    }

    override fun onReceive(context: Context, intent: Intent) {
        restoring?.cancel()
        if (intent.action == Intent.ACTION_SCREEN_OFF) {
            wasShowing = Home.hadBottomScreen
            ProbeLog.add("Going to sleep, with our home on the bottom screen: $wasShowing")
        } else if (wasShowing) {
            wasShowing = false
            restoring = scope.launch { takeBottomScreenBack(context) }
        }
    }
}
