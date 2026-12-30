package dev.macremote.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.macremote.MacSession
import dev.macremote.SecretStore

@Composable
fun ConnectScreen(
    session: MacSession, store: SecretStore,
    onConnectSaved: () -> Unit,
    onConnectNew: (address: String, user: String, password: String, remember: Boolean) -> Unit,
) {
    var editing by remember { mutableStateOf(!store.hasPassword) }
    // The saved password can disappear, e.g. when the phone's screen lock is removed.
    LaunchedEffect(session.error) { if (!store.hasPassword) editing = true }
    val busy = session.phase == MacSession.Phase.Connecting

    Column(
        Modifier.fillMaxSize().safeDrawingPadding().verticalScroll(rememberScrollState()).padding(24.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterVertically),
    ) {
        Text("Mac Remote", style = MaterialTheme.typography.headlineMedium)
        session.error?.let { Text(it, color = MaterialTheme.colorScheme.error) }

        if (busy) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                CircularProgressIndicator(); Text("Connecting to ${store.address}…")
            }
            OutlinedButton(session::disconnect) { Text("Cancel") }
        } else if (!editing) {
            Text("${store.user} on ${store.address}", color = MaterialTheme.colorScheme.onSurfaceVariant)
            Button(onConnectSaved, Modifier.fillMaxWidth().height(96.dp)) { Text("Connect", fontSize = 24.sp) }
            TextButton({ editing = true }) { Text("Change Mac or password") }
        } else {
            var address by remember { mutableStateOf(store.address) }
            var user by remember { mutableStateOf(store.user) }
            var password by remember { mutableStateOf("") }
            var remember by remember { mutableStateOf(true) }
            val plain = KeyboardOptions(capitalization = KeyboardCapitalization.None, autoCorrectEnabled = false)
            OutlinedTextField(address, { address = it }, Modifier.fillMaxWidth(), label = { Text("Mac address") },
                supportingText = { Text("Tailscale name or IP, or the Mac's home Wi-Fi IP") }, singleLine = true,
                keyboardOptions = plain.copy(keyboardType = KeyboardType.Uri))
            OutlinedTextField(user, { user = it }, Modifier.fillMaxWidth(), label = { Text("Mac user name") }, singleLine = true, keyboardOptions = plain)
            OutlinedTextField(password, { password = it }, Modifier.fillMaxWidth(), label = { Text("Mac password") }, singleLine = true,
                visualTransformation = PasswordVisualTransformation(), keyboardOptions = plain.copy(keyboardType = KeyboardType.Password))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Switch(remember, { remember = it }); Spacer(Modifier.width(12.dp)); Text("Save, locked with my fingerprint")
            }
            Button({ onConnectNew(address.trim(), user.trim(), password, remember) }, Modifier.fillMaxWidth().height(56.dp),
                enabled = address.isNotBlank() && user.isNotBlank() && password.isNotEmpty()) { Text("Connect") }
            if (store.hasPassword) TextButton({ editing = false }) { Text("Back") }
        }
    }
}
