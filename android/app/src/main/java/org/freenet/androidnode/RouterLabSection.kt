package org.freenet.androidnode

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import win.freecushion.meshnative.RouterLabSettings

@Composable
internal fun RouterLabSection(running: Boolean) {
    if (!BuildConfig.LIVE_MESH_CORE) return
    val context = LocalContext.current
    var enabled by remember { mutableStateOf(RouterLabSettings.enabled(context)) }
    var host by remember { mutableStateOf(RouterLabSettings.host(context)) }
    var pin by remember { mutableStateOf(RouterLabSettings.pin(context)) }
    var managed by remember { mutableStateOf(RouterLabSettings.managed(context)) }
    var ssid by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var message by remember { mutableStateOf("") }
    val publicKey = remember { RouterLabSettings.publicKey() }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("Router Node (private lab)", style = MaterialTheme.typography.titleMedium)
        Text("Local-only Wi-Fi upstream and Wi-Fi Direct downstream. No public guest admission or general internet sharing. Stop the node before changing settings.", style = MaterialTheme.typography.bodySmall)
        SettingsCheckbox(checked = enabled, label = "Enable router mode", onCheckedChange = { if (!running) enabled = it })
        if (enabled) {
            Text("This session's public control key (pin on the lab router):", style = MaterialTheme.typography.bodySmall)
            SelectionContainer { Text(publicKey, style = MaterialTheme.typography.bodySmall) }
            OutlinedTextField(value = host, onValueChange = { host = it.take(15) }, enabled = !running, singleLine = true, label = { Text("Upstream private IPv4") }, modifier = Modifier.fillMaxWidth())
            OutlinedTextField(value = pin, onValueChange = { pin = it.trim().take(64) }, enabled = !running, singleLine = true, label = { Text("Router's public control key") }, modifier = Modifier.fillMaxWidth())
            SettingsCheckbox(checked = managed, label = "Let app request local-only Wi-Fi", onCheckedChange = { if (!running) managed = it })
            if (managed) {
                Text("Android will ask to connect to the private AP. Credentials are held only for this app process; no internet test or system-wide binding.", style = MaterialTheme.typography.bodySmall)
                OutlinedTextField(value = ssid, onValueChange = { ssid = it.take(32) }, enabled = !running, singleLine = true, label = { Text("Lab Wi-Fi name") }, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(value = password, onValueChange = { password = it.take(63) }, enabled = !running, singleLine = true, label = { Text("Lab Wi-Fi passphrase") }, visualTransformation = PasswordVisualTransformation(), modifier = Modifier.fillMaxWidth())
            }
        }
        Button(enabled = !running && (!enabled || (RouterLabSettings.valid(host, pin) && (!managed || RouterLabSettings.validAssociation(ssid,password)))), onClick = {
            message = if (RouterLabSettings.save(context, enabled, host, pin) && RouterLabSettings.saveAssociation(context, enabled && managed, ssid,password)) "Saved for next node start." else "Invalid private lab settings."
        }, modifier = Modifier.fillMaxWidth()) { Text("Save router settings") }
        if (message.isNotEmpty()) Text(message, style = MaterialTheme.typography.bodySmall)
    }
}
