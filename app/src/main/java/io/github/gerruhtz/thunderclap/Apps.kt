package io.github.gerruhtz.thunderclap

import android.app.Activity
import android.app.ActivityOptions
import android.content.ActivityNotFoundException
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import androidx.compose.ui.graphics.ImageBitmap

data class AppEntry(val label: String, val component: ComponentName, val icon: ImageBitmap)

private const val ICON_SIZE = 144

fun loadApps(context: Context): List<AppEntry> {
    val intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
    val pm = context.packageManager
    return pm.queryIntentActivities(intent, PackageManager.ResolveInfoFlags.of(0))
        .map {
            AppEntry(
                label = it.loadLabel(pm).toString(),
                component = ComponentName(it.activityInfo.packageName, it.activityInfo.name),
                icon = it.loadIcon(pm).toImage(ICON_SIZE),
            )
        }
        .filter { it.component.packageName != context.packageName }
        .sortedBy { it.label.lowercase() }
}

fun Activity.launchOn(app: AppEntry, displayId: Int) {
    val intent = Intent(Intent.ACTION_MAIN)
        .addCategory(Intent.CATEGORY_LAUNCHER)
        .setComponent(app.component)
        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    val options = ActivityOptions.makeBasic().setLaunchDisplayId(displayId)
    try {
        startActivity(intent, options.toBundle())
        ProbeLog.add("Requested ${app.label} on display $displayId")
    } catch (e: SecurityException) {
        ProbeLog.add("Refused ${app.label} on display $displayId: ${e.message}")
    } catch (e: ActivityNotFoundException) {
        ProbeLog.add("Could not find ${app.label}: ${e.message}")
    }
}
