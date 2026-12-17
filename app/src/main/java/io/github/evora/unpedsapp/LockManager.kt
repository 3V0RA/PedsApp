package io.github.evora.unpedsapp

import android.content.Context
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricManager.Authenticators.BIOMETRIC_WEAK
import androidx.biometric.BiometricManager.Authenticators.DEVICE_CREDENTIAL
import androidx.biometric.BiometricPrompt
import androidx.core.content.ContextCompat
import androidx.fragment.app.FragmentActivity
import androidx.preference.PreferenceManager

/** Blocco dell'app con impronta, volto o PIN del telefono. */
object LockManager {
    private const val AUTHENTICATORS = BIOMETRIC_WEAK or DEVICE_CREDENTIAL

    /** All'avvio l'app è bloccata. */
    @Volatile var locked = true

    /** Evita il blocco quando l'app apre una sua schermata (selettore file, impostazioni). */
    @Volatile var suppressNext = false

    @Volatile var authInProgress = false

    fun deviceSecure(context: Context): Boolean =
        BiometricManager.from(context).canAuthenticate(AUTHENTICATORS) ==
            BiometricManager.BIOMETRIC_SUCCESS

    fun isEnabled(context: Context): Boolean =
        PreferenceManager.getDefaultSharedPreferences(context).getBoolean(Prefs.LOCK, true) &&
            deviceSecure(context)

    fun shouldShowLock(context: Context): Boolean = locked && isEnabled(context)

    fun createPrompt(activity: FragmentActivity, onUnlocked: () -> Unit): BiometricPrompt =
        BiometricPrompt(
            activity,
            ContextCompat.getMainExecutor(activity),
            object : BiometricPrompt.AuthenticationCallback() {
                override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                    authInProgress = false
                    locked = false
                    onUnlocked()
                }

                override fun onAuthenticationError(errorCode: Int, errString: CharSequence) {
                    authInProgress = false
                }
            }
        )

    fun authenticate(activity: FragmentActivity, prompt: BiometricPrompt) {
        if (authInProgress) return
        authInProgress = true
        val info = BiometricPrompt.PromptInfo.Builder()
            .setTitle(activity.getString(R.string.unlock_prompt_title))
            .setSubtitle(activity.getString(R.string.unlock_prompt_subtitle))
            .setAllowedAuthenticators(AUTHENTICATORS)
            .build()
        runCatching { prompt.authenticate(info) }.onFailure { authInProgress = false }
    }
}
