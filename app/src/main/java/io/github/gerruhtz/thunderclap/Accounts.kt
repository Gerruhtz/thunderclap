package io.github.gerruhtz.thunderclap

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp

enum class Account { RomM, SteamGridDB, RetroAchievements }

/** Where the user connects an account. The only place with a keyboard. */
@Composable
fun AccountScreen(account: Account) {
    GlassScene(backdrop = { Box(Modifier.fillMaxSize().background(palette.background)) { Lights(Lightning) } }) {
        Column(
            modifier = Modifier
                .align(Alignment.Center)
                .safeDrawingPadding()
                .imePadding()
                .widthIn(max = 520.dp)
                .glass(PanelShape)
                .verticalScroll(rememberScrollState())
                .padding(24.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Text("Connect ${account.name}", color = palette.text, style = MaterialTheme.typography.headlineSmall)
            when (account) {
                Account.RomM -> RommForm()
                Account.SteamGridDB -> SteamGridDbForm()
                Account.RetroAchievements -> RetroAchievementsForm()
            }
            Home.message?.let { Text(it, color = palette.accentText) }
        }
    }
}

@Composable
private fun RommForm() {
    val pairing = Home.pairing
    if (pairing != null) {
        Text("On your phone or computer, open", color = palette.text)
        Text(pairing.page, color = palette.text, style = MaterialTheme.typography.titleMedium)
        Text("and approve this code:", color = palette.text)
        Text(pairing.userCode, color = palette.accentText, style = MaterialTheme.typography.displayMedium)
        TextButton(onClick = { Home.back() }) { Text("Cancel") }
        return
    }
    var address by remember { mutableStateOf("") }
    OutlinedTextField(
        value = address,
        onValueChange = { address = it },
        modifier = Modifier.fillMaxWidth(),
        label = { Text("Server address") },
        placeholder = { Text("http://romm.local:8080") },
        singleLine = true,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, imeAction = ImeAction.Go),
        keyboardActions = KeyboardActions(onGo = { if (address.isNotBlank()) Home.connectRomm(address) }),
    )
    Buttons(enabled = address.isNotBlank()) { Home.connectRomm(address) }
}

@Composable
private fun SteamGridDbForm() {
    var key by remember { mutableStateOf("") }
    Text("Log in on this page and create a free API key:", color = palette.text)
    Text("steamgriddb.com/profile/preferences", color = palette.text, style = MaterialTheme.typography.titleMedium)
    OutlinedTextField(
        value = key,
        onValueChange = { key = it },
        modifier = Modifier.fillMaxWidth(),
        label = { Text("API key") },
        singleLine = true,
        visualTransformation = PasswordVisualTransformation(),
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, imeAction = ImeAction.Go),
        keyboardActions = KeyboardActions(onGo = { if (key.isNotBlank()) Home.connectSteamGridDb(key.trim()) }),
    )
    Buttons(enabled = key.isNotBlank()) { Home.connectSteamGridDb(key.trim()) }
}

@Composable
private fun RetroAchievementsForm() {
    var user by remember { mutableStateOf("") }
    var key by remember { mutableStateOf("") }
    Text("Your web API key is under Authentication on this page:", color = palette.text)
    Text("retroachievements.org/settings", color = palette.text, style = MaterialTheme.typography.titleMedium)
    OutlinedTextField(
        value = user,
        onValueChange = { user = it },
        modifier = Modifier.fillMaxWidth(),
        label = { Text("Username") },
        singleLine = true,
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Next),
    )
    OutlinedTextField(
        value = key,
        onValueChange = { key = it },
        modifier = Modifier.fillMaxWidth(),
        label = { Text("Web API key") },
        singleLine = true,
        visualTransformation = PasswordVisualTransformation(),
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, imeAction = ImeAction.Go),
        keyboardActions = KeyboardActions(
            onGo = { if (user.isNotBlank() && key.isNotBlank()) Home.connectRetroAchievements(user.trim(), key.trim()) },
        ),
    )
    Buttons(enabled = user.isNotBlank() && key.isNotBlank()) { Home.connectRetroAchievements(user.trim(), key.trim()) }
}

@Composable
private fun Buttons(enabled: Boolean, onConnect: () -> Unit) {
    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Button(onClick = onConnect, enabled = enabled) { Text("Connect") }
        TextButton(onClick = { Home.back() }) { Text("Cancel") }
    }
}
