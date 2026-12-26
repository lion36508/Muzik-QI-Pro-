package org.schabi.newpipe.vpn

import android.app.Activity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import org.schabi.newpipe.R

/**
 * Settings → VPN (WireGuard). Bring-your-own-server only: QPlay runs no VPN
 * server and embeds no free/third-party server list (no VPN Gate). The
 * tunnel backend is not bundled yet, so turning VPN on ends in an honest
 * Failed state (see QPlayVpnManager) — import, consent, encrypted storage
 * and the Android permission flow below are fully working.
 */
@Composable
fun VpnSettingsPage(modifier: Modifier, onBack: () -> Unit) {
    val context = LocalContext.current
    val repository = remember(context) { VpnProfileRepository(context) }
    val vpnState by QPlayVpnManager.state.collectAsState()

    var profileSummary by remember {
        mutableStateOf(repository.loadProfile()?.redactedSummary())
    }
    var consentAccepted by remember { mutableStateOf(repository.consentAccepted) }
    var mode by remember { mutableStateOf(repository.mode) }
    var failClosed by remember { mutableStateOf(repository.failClosed) }
    var configText by remember { mutableStateOf("") }
    var message by remember { mutableStateOf<String?>(null) }

    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK) {
            QPlayVpnManager.start(context)
        } else {
            // Denied: stay in direct mode, no nagging. Ask again only when
            // the user taps the toggle themselves.
            repository.enabled = false
            message = "VPN permission not granted. QPlay keeps connecting directly."
        }
    }

    fun requestStart() {
        if (profileSummary == null) {
            message = "Import your WireGuard config first."
            return
        }
        if (!consentAccepted) {
            message = "Please read and accept the five points below first."
            return
        }
        val prepareIntent = QPlayVpnManager.prepareIntent(context)
        if (prepareIntent != null) {
            permissionLauncher.launch(prepareIntent)
        } else {
            QPlayVpnManager.start(context)
        }
    }

    BackHandler(enabled = true, onBack = onBack)
    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 18.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Image(
                painter = painterResource(R.drawable.qplay_logo),
                contentDescription = "QPlay logo",
                modifier = Modifier.size(52.dp).clip(RoundedCornerShape(14.dp))
            )
            Column {
                Text(
                    "VPN (WireGuard)",
                    style = MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    "Your own server, only QPlay's traffic.",
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        Card(
            shape = RoundedCornerShape(18.dp),
            colors = CardDefaults.cardColors(
                containerColor = MaterialTheme.colorScheme.surfaceVariant
            )
        ) {
            Column(
                modifier = Modifier.fillMaxWidth().padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Text("Status", fontWeight = FontWeight.SemiBold)
                Text(
                    when (val state = vpnState) {
                        QPlayVpnManager.VpnState.Off ->
                            "Off — QPlay connects directly."
                        QPlayVpnManager.VpnState.Preparing -> "Preparing…"
                        QPlayVpnManager.VpnState.Connecting -> "Connecting…"
                        is QPlayVpnManager.VpnState.Connected ->
                            "Connected to ${state.server}."
                        QPlayVpnManager.VpnState.Reconnecting -> "Reconnecting…"
                        is QPlayVpnManager.VpnState.Failed -> state.reason
                    },
                    color = if (vpnState is QPlayVpnManager.VpnState.Failed) {
                        MaterialTheme.colorScheme.error
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    }
                )
                Text(
                    "QPlay does not provide a free VPN server and does not embed " +
                        "third-party server lists. Bring your own WireGuard server " +
                        "(your VPS, home server, or a provider config you trust).",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        // ---- consent: the five points, plain language, no small print ----
        if (!consentAccepted) {
            Card(
                shape = RoundedCornerShape(18.dp),
                colors = CardDefaults.cardColors(
                    containerColor = MaterialTheme.colorScheme.surfaceVariant
                )
            ) {
                Column(
                    modifier = Modifier.fillMaxWidth().padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text("Before you turn VPN on", fontWeight = FontWeight.SemiBold)
                    Text("1. Only QPlay's traffic goes through the VPN server. The rest of your phone connects directly.")
                    Text("2. The server can see your IP address, which sites QPlay connects to, when, and how much data moves. It cannot see inside HTTPS content.")
                    Text("3. With your own config, the server is yours — you choose who runs it and in which country.")
                    Text("4. QPlay keeps no VPN logs. Your server operator's log policy is theirs; if it is your server, it is under your control.")
                    Text("5. Android allows one VPN at a time, so any other VPN will turn off. Speed may be a little lower.")
                    Button(
                        onClick = {
                            consentAccepted = true
                            repository.consentAccepted = true
                            message = null
                        },
                        modifier = Modifier.fillMaxWidth()
                    ) { Text("I understand, continue") }
                    OutlinedButton(onClick = onBack, modifier = Modifier.fillMaxWidth()) {
                        Text("Not now")
                    }
                }
            }
        }

        // ---- import ----
        Text("Your WireGuard config", fontWeight = FontWeight.SemiBold)
        if (profileSummary != null) {
            Text(
                "Saved (encrypted on this device): $profileSummary",
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        OutlinedTextField(
            value = configText,
            onValueChange = { configText = it },
            label = { Text("Paste .conf contents") },
            placeholder = { Text("[Interface]\nPrivateKey = …\nAddress = …") },
            modifier = Modifier.fillMaxWidth(),
            minLines = 5,
            maxLines = 10
        )
        Button(
            onClick = {
                ConfigParser.parse(configText)
                    .onSuccess { profile ->
                        repository.saveProfile(profile)
                        profileSummary = profile.redactedSummary()
                        configText = ""
                        message = "Config saved. The private key is encrypted with the " +
                            "Android Keystore and is never sent to QPlay."
                    }
                    .onFailure { failure ->
                        message = failure.message ?: "Could not parse that config."
                    }
            },
            enabled = configText.isNotBlank(),
            modifier = Modifier.fillMaxWidth()
        ) { Text(if (profileSummary == null) "Import config" else "Replace config") }
        if (profileSummary != null) {
            OutlinedButton(
                onClick = {
                    QPlayVpnManager.stop(context)
                    repository.clearProfile()
                    profileSummary = null
                    message = "Config deleted from this device."
                },
                modifier = Modifier.fillMaxWidth()
            ) { Text("Delete saved config") }
        }

        // ---- toggle + mode ----
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Column(Modifier.weight(1f)) {
                Text("VPN", fontWeight = FontWeight.SemiBold)
                Text(
                    "Android will ask for permission with its own dialog.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Switch(
                checked = vpnState is QPlayVpnManager.VpnState.Connected ||
                    vpnState is QPlayVpnManager.VpnState.Connecting,
                onCheckedChange = { turnOn ->
                    if (turnOn) requestStart() else QPlayVpnManager.stop(context)
                }
            )
        }

        Text("When should VPN run?", fontWeight = FontWeight.SemiBold)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf(
                VpnMode.MANUAL to "Manual",
                VpnMode.DOWNLOAD_ONLY to "Downloads only",
                VpnMode.ALWAYS to "Always"
            ).forEach { (value, label) ->
                FilterChip(
                    selected = mode == value,
                    onClick = {
                        mode = value
                        repository.mode = value
                    },
                    label = { Text(label) }
                )
            }
        }
        Text(
            "Default is off; once set up, \"Downloads only\" is the recommended mode. " +
                "Auto modes take effect when the tunnel backend is bundled.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )

        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Column(Modifier.weight(1f)) {
                Text("If VPN drops, stop traffic", fontWeight = FontWeight.SemiBold)
                Text(
                    "Recommended. Off means QPlay falls back to a direct connection.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Switch(
                checked = failClosed,
                onCheckedChange = {
                    failClosed = it
                    repository.failClosed = it
                }
            )
        }

        if (message != null) {
            Text(message.orEmpty(), color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}
