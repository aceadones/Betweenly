package com.nextlayer.betweenly

import android.content.Context
import android.content.pm.PackageManager
import android.hardware.biometrics.BiometricManager
import android.hardware.biometrics.BiometricPrompt
import android.os.Build
import android.os.CancellationSignal

/**
 * The phone's own fingerprint, through Android's built-in prompt (no extra library).
 * An app cannot enrol its own fingerprints: it can only ask the phone whether one of the fingerprints already
 * registered in the phone's Settings matches. So "who can unlock" is decided by the phone's fingerprint list.
 *
 * DATA-FLOW: none. The prompt is a system dialog; the app only learns "matched" or "did not".
 */
object AppLockBio {
    /** True when the phone has a fingerprint (or strong biometric) registered and ready. */
    fun available(context: Context): Boolean = try {
        when {
            Build.VERSION.SDK_INT >= 30 -> {
                val bm = context.getSystemService(BiometricManager::class.java)
                bm?.canAuthenticate(BiometricManager.Authenticators.BIOMETRIC_STRONG) == BiometricManager.BIOMETRIC_SUCCESS
            }
            Build.VERSION.SDK_INT >= 29 -> {
                val bm = context.getSystemService(BiometricManager::class.java)
                @Suppress("DEPRECATION")
                bm?.canAuthenticate() == BiometricManager.BIOMETRIC_SUCCESS
            }
            else -> context.packageManager.hasSystemFeature(PackageManager.FEATURE_FINGERPRINT)
        }
    } catch (_: Exception) {
        false
    }

    /** Shows the system prompt. [onMatch] runs on a match; [onGiveUp] when it is cancelled or errors out. */
    fun prompt(
        context: Context,
        title: String,
        negative: String,
        onMatch: () -> Unit,
        onGiveUp: () -> Unit,
    ) {
        try {
            val executor = context.mainExecutor
            val builder = BiometricPrompt.Builder(context)
                .setTitle(title)
                .setNegativeButton(negative, executor) { _, _ -> onGiveUp() }
            if (Build.VERSION.SDK_INT >= 29) builder.setConfirmationRequired(false)
            if (Build.VERSION.SDK_INT >= 30) builder.setAllowedAuthenticators(BiometricManager.Authenticators.BIOMETRIC_STRONG)
            builder.build().authenticate(
                CancellationSignal(),
                executor,
                object : BiometricPrompt.AuthenticationCallback() {
                    override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult?) {
                        onMatch()
                    }

                    override fun onAuthenticationError(errorCode: Int, errString: CharSequence?) {
                        onGiveUp()
                    }
                },
            )
        } catch (_: Exception) {
            onGiveUp()
        }
    }
}
