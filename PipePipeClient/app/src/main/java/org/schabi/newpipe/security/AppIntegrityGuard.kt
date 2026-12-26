package org.schabi.newpipe.security

import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.util.Log
import org.schabi.newpipe.BuildConfig
import java.security.MessageDigest

/**
 * APK anti-modding guard.
 *
 * Release builds only (skipped in DEBUG so development testing works). Computes the
 * runtime signing-certificate SHA-256 via PackageManager and compares it with the
 * expected release fingerprint from BuildConfig. While EXPECTED_CERT_SHA256 is still
 * the empty placeholder the check is skipped (with a log) instead of locking out
 * legitimate builds; it must be filled with the production keystore fingerprint in
 * the same release that first ships production signing.
 */
object AppIntegrityGuard {
    private const val TAG = "MuzikSecurity"

    /** True = app may run. False = modified/unofficial APK, show the block screen. */
    fun isOfficialBuild(context: Context): Boolean {
        if (BuildConfig.DEBUG) return true
        val expected = normalize(BuildConfig.EXPECTED_CERT_SHA256)
        if (expected.isBlank()) {
            Log.w(TAG, "EXPECTED_CERT_SHA256 not configured; integrity check skipped")
            return true
        }
        val actual = signingCertSha256(context) ?: run {
            Log.w(TAG, "Could not read signing certificate; integrity check skipped")
            return true
        }
        return normalize(actual) == expected
    }

    fun signingCertSha256(context: Context): String? = runCatching {
        val certBytes: ByteArray = if (Build.VERSION.SDK_INT >= 28) {
            val info = context.packageManager.getPackageInfo(
                context.packageName, PackageManager.GET_SIGNING_CERTIFICATES
            )
            val signers = info.signingInfo?.apkContentsSigners
            if (signers.isNullOrEmpty()) return null
            signers[0].toByteArray()
        } else {
            @Suppress("DEPRECATION")
            val info = context.packageManager.getPackageInfo(
                context.packageName, PackageManager.GET_SIGNATURES
            )
            @Suppress("DEPRECATION")
            val signatures = info.signatures
            if (signatures.isNullOrEmpty()) return null
            signatures[0].toByteArray()
        }
        MessageDigest.getInstance("SHA-256").digest(certBytes)
            .joinToString("") { "%02x".format(it) }
    }.getOrNull()

    private fun normalize(fingerprint: String): String =
        fingerprint.replace(":", "").replace(" ", "").trim().lowercase()
}
