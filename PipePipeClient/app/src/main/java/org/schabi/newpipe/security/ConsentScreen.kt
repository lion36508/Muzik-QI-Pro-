package org.schabi.newpipe.security

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp

const val TERMS_AND_PRIVACY_TEXT = """
Terms of Service & Privacy Policy — Muzik QI Pro

1. What this app is
Muzik QI Pro is a media utility tool. It helps you browse, play and, where a service
allows it, save media for your own personal use. The app does not provide, host or
sell any media content.

2. Your responsibility
You are solely responsible for respecting copyright and the laws of your country.
Only download or save content that you own, that is in the public domain, or that
you otherwise have the right to save. Do not use this app to infringe anyone's
copyright or to break any service's terms or any law.

3. Remote configuration, anti-abuse and temporary download logs
For anti-abuse, security and service-integrity purposes, the app checks a remote
configuration from the developer's server (for example: whether the app or the
download engine is paused, blocked domains, and required updates). The response is
cryptographically signed so it cannot be tampered with.

When you start a download, the app temporarily logs the downloaded media link and
its domain, together with an anonymous device ID generated on your device, the
platform/domain and the app version. These logs are automatically and permanently
deleted after 24 hours. They are used only to detect abuse and protect the service.

While the app is open, it also sends an anonymous "presence" heartbeat (the same
hashed anonymous device ID and the app version, about once a minute) so the
developer can see how many people are using the app right now. Presence records
are automatically deleted after 24 hours and contain no personal identity.

If the app crashes or shows a serious error, it automatically sends an anonymous
crash report (the technical error log, app version, Android version and device
model, with the same hashed anonymous device ID) to the developer's server so
the problem can be fixed. Crash reports are automatically and permanently
deleted after 24 hours and contain no personal identity.

4. What is NOT collected
No personal identity is collected: no name, no email, no phone number, no contacts
and no local files. There are no user accounts or logins in this app. The anonymous
device ID is a random value created on your device and is not linked to your identity.

5. Developer controls
The developer reserves the right to pause the download engine, block specific
domains, require an app update, or pause the service remotely, for example for
security, legal or abuse-prevention reasons. Local playback of media already on
your device is not affected by a download pause.

6. Third-party services
Search, playback and downloads talk to third-party services (such as YouTube or
Bilibili) and their media hosts. Those services process your requests under their
own terms and privacy policies, which the developer does not control.

7. No warranty
The app is provided "as is", without warranty of any kind. The developer is not
responsible for content you choose to access or save with it.

By ticking the checkbox and tapping "Accept & Continue" you agree to these Terms
of Service & Privacy Policy, including the temporary 24-hour auto-deleting
download logs described above. You can re-read this text anytime in
Settings → Terms & Privacy Policy.
"""

/**
 * Mandatory first-launch gate. Shown before the main app and before any download.
 * The checkbox starts unchecked and "Accept & Continue" stays disabled until ticked.
 */
@Composable
fun ConsentScreen(onAccepted: () -> Unit) {
    val context = LocalContext.current
    var agreed by remember { mutableStateOf(false) }
    Column(
        modifier = Modifier.fillMaxSize().padding(horizontal = 20.dp, vertical = 24.dp)
    ) {
        Text(
            "Terms of Service & Privacy Policy",
            style = MaterialTheme.typography.headlineSmall,
            fontWeight = FontWeight.Bold
        )
        Spacer(Modifier.height(12.dp))
        Text(
            TERMS_AND_PRIVACY_TEXT.trim(),
            style = MaterialTheme.typography.bodyMedium,
            modifier = Modifier.weight(1f).verticalScroll(rememberScrollState())
        )
        Spacer(Modifier.height(12.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Checkbox(checked = agreed, onCheckedChange = { agreed = it })
            Text(
                "I have read and agree to the Terms of Service & Privacy Policy " +
                    "(including temporary 24-hour auto-deleting download logs).",
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.weight(1f)
            )
        }
        Spacer(Modifier.height(8.dp))
        Button(
            onClick = {
                SecurityPrefs.acceptConsent(context)
                onAccepted()
            },
            enabled = agreed,
            modifier = Modifier.fillMaxWidth()
        ) {
            Text("Accept & Continue")
        }
    }
}

/** Read-only viewer reused from Settings so users can re-read the terms anytime. */
@Composable
fun TermsPrivacyViewer(onBack: () -> Unit, modifier: Modifier = Modifier) {
    Column(
        modifier = modifier.fillMaxSize().padding(horizontal = 20.dp, vertical = 24.dp)
    ) {
        Text(
            "Terms & Privacy Policy",
            style = MaterialTheme.typography.headlineSmall,
            fontWeight = FontWeight.Bold
        )
        Spacer(Modifier.height(12.dp))
        Text(
            TERMS_AND_PRIVACY_TEXT.trim(),
            style = MaterialTheme.typography.bodyMedium,
            modifier = Modifier.weight(1f).verticalScroll(rememberScrollState())
        )
        Spacer(Modifier.height(8.dp))
        TextButton(onClick = onBack, modifier = Modifier.fillMaxWidth()) {
            Text("Back")
        }
    }
}
