package io.github.gerruhtz.thunderclap

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp

enum class Account { RomM, ScreenScraper }

/** Where the user connects an account. The only place with a keyboard. */
@Composable
fun AccountScreen(account: Account) {
    Box(
        modifier = Modifier.fillMaxSize().background(Color(0xFF0E1020)).safeDrawingPadding().imePadding(),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            modifier = Modifier.widthIn(max = 480.dp).verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Text("Connect ${account.name}", color = Color.White, style = MaterialTheme.typography.headlineSmall)
            when (account) {
                Account.RomM -> RommForm()
                Account.ScreenScraper -> ScreenScraperForm()
            }
            Home.message?.let { Text(it, color = Color(0xFFFFD54A)) }
        }
    }
}

@Composable
private fun RommForm() {
    val pairing = Home.pairing
    if (pairing != null) {
        Text("On your phone or computer, open", color = Color.White)
        Text(pairing.page, color = Color.White, style = MaterialTheme.typography.titleMedium)
        Text("and enter this code:", color = Color.White)
        Text(pairing.userCode, color = Color(0xFFFFD54A), style = MaterialTheme.typography.displayMedium)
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
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
    )
    Buttons(enabled = address.isNotBlank()) { Home.connectRomm(address) }
}

@Composable
private fun ScreenScraperForm() {
    var user by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    OutlinedTextField(
        value = user,
        onValueChange = { user = it },
        modifier = Modifier.fillMaxWidth(),
        label = { Text("Username") },
        singleLine = true,
    )
    OutlinedTextField(
        value = password,
        onValueChange = { password = it },
        modifier = Modifier.fillMaxWidth(),
        label = { Text("Password") },
        singleLine = true,
        visualTransformation = PasswordVisualTransformation(),
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
    )
    Buttons(enabled = user.isNotBlank() && password.isNotEmpty()) { Home.connectScreenScraper(user.trim(), password) }
}

@Composable
private fun Buttons(enabled: Boolean, onConnect: () -> Unit) {
    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Button(onClick = onConnect, enabled = enabled) { Text("Connect") }
        TextButton(onClick = { Home.back() }) { Text("Cancel") }
    }
}
