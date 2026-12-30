package io.github.arnavdugad.healthvault.security

import android.content.Context
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricManager.Authenticators.BIOMETRIC_STRONG
import androidx.biometric.BiometricPrompt
import androidx.core.content.ContextCompat
import androidx.fragment.app.FragmentActivity

object Biometric {
    fun available(c: Context) = BiometricManager.from(c).canAuthenticate(BIOMETRIC_STRONG) == BiometricManager.BIOMETRIC_SUCCESS
    fun ask(a: FragmentActivity, title: String, usePin: String, done: (Boolean) -> Unit) {
        BiometricPrompt(a, ContextCompat.getMainExecutor(a), object : BiometricPrompt.AuthenticationCallback() {
            override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) = done(true)
            override fun onAuthenticationError(errorCode: Int, errString: CharSequence) = done(false)
        }).authenticate(BiometricPrompt.PromptInfo.Builder().setTitle(title).setNegativeButtonText(usePin).setAllowedAuthenticators(BIOMETRIC_STRONG).setConfirmationRequired(false).build())
    }
}
