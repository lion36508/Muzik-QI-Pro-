package org.schabi.newpipe.security

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner

/**
 * Wrapper around the main UI. Gate order:
 * integrity (release only) -> consent (first launch) -> remote config
 * (app paused screen / update dialog) -> main app.
 * Local playback inside the main app is never blocked by download controls.
 */
@Composable
fun SecurityGate(content: @Composable () -> Unit) {
    val context = LocalContext.current
    val official = remember(context) { AppIntegrityGuard.isOfficialBuild(context) }
    if (!official) {
        ServicePausedScreen(
            title = "Modified or unofficial APK detected",
            message = "Please download the official version of Muzik QI Pro."
        )
        return
    }

    var consentAccepted by remember(context) {
        mutableStateOf(SecurityPrefs.hasConsent(context))
    }
    if (!consentAccepted) {
        ConsentScreen(onAccepted = { consentAccepted = true })
        return
    }

    var config by remember(context) {
        mutableStateOf(SecurityControlManager.currentConfig(context))
    }
    LaunchedEffect(context) {
        // Cold start: always re-check when network is available; cache is the fallback.
        config = SecurityControlManager.refresh(context, force = true)
    }

    // Upload any crash report saved before a previous crash (consent accepted).
    LaunchedEffect(context) { CrashReporter.uploadPending(context) }

    // Anonymous live-user heartbeat: consent is already accepted at this point.
    // Runs only while the app is in the foreground (ON_START..ON_STOP).
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner, context) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_START -> PresenceReporter.start(context)
                Lifecycle.Event.ON_STOP -> PresenceReporter.stop()
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        if (lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) {
            PresenceReporter.start(context)
        }
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            PresenceReporter.stop()
        }
    }

    if (config.verified && !config.appEnabled) {
        ServicePausedScreen(
            title = "Service paused",
            message = config.notice.ifBlank {
                "Muzik QI Pro is temporarily paused by the developer. Please try again later."
            }
        )
        return
    }

    content()

    val belowMin = SecurityControlManager.isBelowMinVersion(context, config)
    val updateAvailable = SecurityControlManager.isUpdateAvailable(context, config)
    var updateDismissed by remember(config.latestVersion, config.minVersionCode) {
        mutableStateOf(false)
    }
    if ((belowMin || updateAvailable) && config.updateUrl.isNotBlank() && !updateDismissed) {
        AlertDialog(
            onDismissRequest = { if (!belowMin) updateDismissed = true },
            title = { Text("Update available") },
            text = {
                Text(
                    config.notice.ifBlank {
                        if (belowMin) {
                            "This version is no longer supported. Please update Muzik QI Pro to continue."
                        } else {
                            "A new version (${config.latestVersion}) of Muzik QI Pro is available."
                        }
                    } + "\n\n" + config.updateUrl
                )
            },
            confirmButton = {
                // Browser-free architecture: never open an external browser.
                // Copy the update link so the user can paste it anywhere.
                TextButton(onClick = {
                    runCatching {
                        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE)
                            as ClipboardManager
                        clipboard.setPrimaryClip(
                            ClipData.newPlainText("Muzik QI Pro update", config.updateUrl)
                        )
                    }
                    if (!belowMin) updateDismissed = true
                }) { Text("Copy update link") }
            },
            dismissButton = if (belowMin) {
                null
            } else {
                { TextButton(onClick = { updateDismissed = true }) { Text("Later") } }
            }
        )
    }
}
