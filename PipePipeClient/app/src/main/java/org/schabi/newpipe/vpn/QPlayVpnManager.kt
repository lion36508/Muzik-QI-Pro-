package org.schabi.newpipe.vpn

import android.content.Context
import android.content.Intent
import android.net.VpnService
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Single source of truth for VPN state. The UI only observes [state];
 * [QPlayVpnService] reports tunnel events back here.
 *
 * HONEST STUB: this build does not bundle a WireGuard tunnel backend
 * (wireguard-android / GoBackend is not in app/build.gradle, and no free
 * or third-party server — e.g. VPN Gate — is embedded). Config import,
 * encrypted storage, consent and the Android permission flow are real;
 * starting the tunnel ends in [VpnState.Failed] with
 * [BACKEND_NOT_BUNDLED_MESSAGE] instead of a fake "Connected". Flip
 * [BACKEND_BUNDLED] only when the backend dependency, its licence and the
 * Play VPN declaration have all been checked.
 */
object QPlayVpnManager {

    const val BACKEND_BUNDLED = false

    const val BACKEND_NOT_BUNDLED_MESSAGE =
        "WireGuard backend is not bundled in this build yet, so the tunnel " +
            "cannot connect. Your config is saved encrypted on this device. " +
            "QPlay does not provide a free VPN server; this works with your " +
            "own WireGuard server once the backend is added."

    sealed interface VpnState {
        data object Off : VpnState
        data object Preparing : VpnState
        data object Connecting : VpnState
        data class Connected(val server: String, val sinceMs: Long) : VpnState
        data object Reconnecting : VpnState
        data class Failed(val reason: String) : VpnState
    }

    private val _state = MutableStateFlow<VpnState>(VpnState.Off)
    val state: StateFlow<VpnState> = _state.asStateFlow()

    val isConnected: Boolean get() = _state.value is VpnState.Connected

    /**
     * Android consent intent, or null when permission is already granted.
     * The caller (Compose) launches it with rememberLauncherForActivityResult
     * and calls [start] only on RESULT_OK. On denial the app simply stays in
     * direct mode — no repeated nagging (design doc section 2).
     */
    fun prepareIntent(context: Context): Intent? = VpnService.prepare(context)

    /**
     * Starts the tunnel service. Call only after consent + system permission.
     * Returns false (and sets [VpnState.Failed]) when no profile is imported.
     */
    fun start(context: Context): Boolean {
        val repository = VpnProfileRepository(context)
        if (!repository.hasProfile()) {
            _state.value = VpnState.Failed("Import a WireGuard config first.")
            return false
        }
        repository.enabled = true
        _state.value = VpnState.Connecting
        // Plain startService while the stub cannot go foreground yet.
        // TODO(backend): switch to startForegroundService and have the
        // service call startForeground() immediately in onStartCommand.
        context.startService(
            Intent(context, QPlayVpnService::class.java).setAction(QPlayVpnService.ACTION_START)
        )
        return true
    }

    fun stop(context: Context) {
        VpnProfileRepository(context).enabled = false
        context.startService(
            Intent(context, QPlayVpnService::class.java).setAction(QPlayVpnService.ACTION_STOP)
        )
        _state.value = VpnState.Off
    }

    // ---- callbacks from QPlayVpnService ----

    internal fun onTunnelConnected(server: String) {
        _state.value = VpnState.Connected(server, System.currentTimeMillis())
    }

    internal fun onTunnelReconnecting() {
        if (_state.value is VpnState.Connected) _state.value = VpnState.Reconnecting
    }

    internal fun onTunnelFailed(reason: String) {
        _state.value = VpnState.Failed(reason)
    }

    internal fun onTunnelStopped() {
        if (_state.value !is VpnState.Failed) _state.value = VpnState.Off
    }

    // ---- policy hooks for networking/download code (not yet wired in) ----

    /**
     * Fail-closed gate: when the user enabled VPN with fail-closed on and
     * the tunnel is not Connected, new downloads/requests should wait or
     * stop instead of leaking onto the direct connection.
     * TODO(backend): call this from the download/network request gate.
     */
    fun directTrafficAllowed(context: Context): Boolean {
        val repository = VpnProfileRepository(context)
        if (!repository.enabled || !repository.failClosed) return true
        return isConnected
    }

    /** Download-only mode: whether a starting download should raise the
     *  tunnel first. TODO(backend): wire into the download starter. */
    fun shouldAutoStartForDownload(context: Context): Boolean {
        val repository = VpnProfileRepository(context)
        return repository.enabled &&
            repository.mode == VpnMode.DOWNLOAD_ONLY &&
            repository.consentAccepted &&
            repository.hasProfile() &&
            !isConnected
    }
}
