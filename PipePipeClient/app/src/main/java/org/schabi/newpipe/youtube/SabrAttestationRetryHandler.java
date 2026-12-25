package org.schabi.newpipe.youtube;

import androidx.annotation.NonNull;

import org.schabi.newpipe.extractor.services.youtube.sabr.YoutubeSabrSession;
import org.schabi.newpipe.extractor.services.youtube.sabr.exception.SabrAttestationException;

/**
 * Browser-free SABR policy.
 *
 * This application does not generate browser-backed YouTube PoTokens. An attestation challenge
 * therefore fails clearly instead of attempting to construct or invoke a hidden browser runtime.
 * The ordinary direct-stream YouTube client remains the supported path.
 */
public final class SabrAttestationRetryHandler {
    public SabrAttestationRetryHandler(@NonNull final String videoId,
                                       final byte[] initialPoToken) {
        // The constructor is retained for the existing SABR coordinator contract. No DOM minter
        // or JavaScript bridge is initialized in browser-free mode.
    }

    public synchronized void prepareRetry(
            @NonNull final YoutubeSabrSession session,
            @NonNull final SabrAttestationException rejectedTokenError)
            throws SabrAttestationException {
        throw new SabrAttestationException(
                "SABR attestation recovery is unavailable in browser-free mode",
                rejectedTokenError);
    }

    public synchronized void onMediaReceived() {
        // Nothing to reset: browser-backed token retries are disabled.
    }
}
