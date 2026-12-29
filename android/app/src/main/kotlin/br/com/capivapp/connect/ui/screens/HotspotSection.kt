package br.com.capivapp.connect.ui.screens

import android.widget.Toast
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import br.com.capivapp.connect.Elo
import br.com.capivapp.connect.R
import br.com.capivapp.connect.plugin.hotspot.HotspotNetwork
import br.com.capivapp.connect.plugin.hotspot.HotspotPlugin
import br.com.capivapp.connect.plugin.hotspot.HotspotSecurity
import br.com.capivapp.connect.ui.SectionTitle

private val securityLabels = mapOf(
    HotspotSecurity.WPA2 to R.string.hotspot_security_wpa2,
    HotspotSecurity.WPA3 to R.string.hotspot_security_wpa3,
    HotspotSecurity.OPEN to R.string.hotspot_security_open,
)

/**
 * O ponto de acesso deste celular, para o PC entrar nele quando ficar sem internet: nome, senha e
 * segurança como aparecem nas configurações do ponto de acesso (um app não consegue lê-los sozinho).
 */
@Composable
fun HotspotSection() {
    val plugin = Elo.plugins.get<HotspotPlugin>()
    val context = LocalContext.current
    val saved = plugin.settings.network.value
    var ssid by remember { mutableStateOf(saved.ssid) }
    var password by remember { mutableStateOf(saved.password) }
    var security by remember { mutableStateOf(saved.security) }
    var isMenuOpen by remember { mutableStateOf(false) }
    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        SectionTitle(stringResource(R.string.hotspot_settings_title))
        Text(stringResource(R.string.hotspot_settings_hint), style = MaterialTheme.typography.bodyMedium)
        OutlinedTextField(
            value = ssid,
            onValueChange = { ssid = it.take(MAX_SSID) },
            label = { Text(stringResource(R.string.hotspot_settings_name)) },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )
        OutlinedTextField(
            value = password,
            onValueChange = { password = it.take(MAX_PASSWORD) },
            label = { Text(stringResource(R.string.hotspot_settings_password)) },
            singleLine = true,
            enabled = security != HotspotSecurity.OPEN,
            visualTransformation = PasswordVisualTransformation(),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
            modifier = Modifier.fillMaxWidth(),
        )
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(stringResource(R.string.hotspot_settings_security), modifier = Modifier.weight(1f))
            TextButton(onClick = { isMenuOpen = true }) { Text(stringResource(securityLabels.getValue(security))) }
            DropdownMenu(expanded = isMenuOpen, onDismissRequest = { isMenuOpen = false }) {
                HotspotSecurity.entries.forEach { choice ->
                    DropdownMenuItem(
                        text = { Text(stringResource(securityLabels.getValue(choice))) },
                        onClick = {
                            isMenuOpen = false
                            security = choice
                        },
                    )
                }
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            TextButton(onClick = { context.startActivity(plugin.hotspotSettingsIntent()) }) {
                Text(stringResource(R.string.hotspot_settings_open))
            }
            TextButton(onClick = {
                plugin.settings.save(HotspotNetwork(ssid.trim(), password, security))
                Toast.makeText(context, R.string.hotspot_settings_saved, Toast.LENGTH_SHORT).show()
            }) {
                Text(stringResource(R.string.action_save))
            }
        }
    }
}

private const val MAX_SSID = 32
private const val MAX_PASSWORD = 63
