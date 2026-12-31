package io.github.gerruhtz.thunderclap

import android.content.Context
import android.hardware.display.DisplayManager
import android.view.Display
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@Composable
fun ProbeScreen(
    role: String,
    displayId: Int,
    hasControls: Boolean,
    inputCount: Int,
    lastInput: String,
    onLaunch: (AppEntry, Int) -> Unit,
) {
    val context = LocalContext.current
    val displays = rememberDisplays()
    val apps by produceState(emptyList<AppEntry>()) {
        value = withContext(Dispatchers.IO) { loadApps(context) }
    }
    var focusLock by remember { mutableStateOf(readFocusLock(context)) }
    var target by remember { mutableIntStateOf(displayId) }

    MaterialTheme(colorScheme = darkColorScheme()) {
        Surface(Modifier.fillMaxSize()) {
            Column(
                modifier = Modifier.safeDrawingPadding().padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text("$role home on display $displayId", style = MaterialTheme.typography.titleLarge)
                Text("Controls: ${if (hasControls) "this screen" else "other screen"}   Inputs: $inputCount   Last: $lastInput")

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    displays.forEach { display ->
                        FilterChip(
                            selected = display.displayId == target,
                            onClick = { target = display.displayId },
                            label = { Text("Open on ${display.displayId}: ${display.name}") },
                        )
                    }
                }

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FocusLock.entries.forEach { lock ->
                        FilterChip(
                            selected = lock == focusLock,
                            onClick = {
                                writeFocusLock(context, lock)
                                focusLock = readFocusLock(context)
                            },
                            label = { Text(lock.label) },
                        )
                    }
                }

                Row(
                    modifier = Modifier.weight(1f),
                    horizontalArrangement = Arrangement.spacedBy(16.dp),
                ) {
                    LazyColumn(Modifier.weight(1f)) {
                        items(apps, key = { it.component.flattenToString() }) { app ->
                            Text(
                                text = app.label,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable { onLaunch(app, target) }
                                    .padding(12.dp),
                            )
                        }
                    }
                    LazyColumn(Modifier.weight(1f)) {
                        items(ProbeLog.lines) { line ->
                            Text(
                                text = line,
                                fontFamily = FontFamily.Monospace,
                                style = MaterialTheme.typography.bodySmall,
                            )
                        }
                    }
                }
            }
        }
    }
}

/** The connected displays, kept up to date as they come and go. */
@Composable
private fun rememberDisplays(): List<Display> {
    val context = LocalContext.current
    val manager = remember(context) {
        context.getSystemService(Context.DISPLAY_SERVICE) as DisplayManager
    }
    var displays by remember { mutableStateOf(manager.displays.toList()) }
    DisposableEffect(manager) {
        val listener = object : DisplayManager.DisplayListener {
            override fun onDisplayAdded(displayId: Int) = refresh()
            override fun onDisplayRemoved(displayId: Int) = refresh()
            override fun onDisplayChanged(displayId: Int) = Unit

            private fun refresh() {
                displays = manager.displays.toList()
                ProbeLog.add("Displays: " + displays.joinToString { "${it.displayId}=${it.name}" })
            }
        }
        manager.registerDisplayListener(listener, null)
        onDispose { manager.unregisterDisplayListener(listener) }
    }
    return displays
}
