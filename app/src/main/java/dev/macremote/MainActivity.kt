package dev.macremote

import android.hardware.biometrics.BiometricManager.Authenticators
import android.hardware.biometrics.BiometricPrompt
import android.os.Bundle
import android.os.CancellationSignal
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.darkColorScheme
import androidx.compose.ui.graphics.Color
import dev.macremote.ui.ConnectScreen
import dev.macremote.ui.SessionScreen
import javax.crypto.Cipher

class MainActivity : ComponentActivity() {
    private val session: MacSession by viewModels()
    private val store by lazy { SecretStore(this) }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val bars = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT)
        enableEdgeToEdge(bars, bars)
        setContent {
            MaterialTheme(darkColorScheme(primary = Color(0xFF8AB4FF), background = Color(0xFF101216), surface = Color(0xFF101216))) {
                Surface {
                    if (session.phase == MacSession.Phase.Connected) {
                        BackHandler { session.disconnect() }
                        SessionScreen(session, store, onUnlock = ::unlockMac)
                    } else {
                        ConnectScreen(session, store, onConnectSaved = ::connectSaved, onConnectNew = ::connectNew)
                    }
                }
            }
        }
    }

    private fun connectSaved() = withPassword("Connect to your Mac") { session.connect(store.address, store.user, it) }

    private fun unlockMac() = withPassword("Type your Mac password", "It goes into the selected field on the Mac") { session.typePassword(it) }

    private fun withPassword(title: String, subtitle: String? = null, use: (String) -> Unit) {
        val cipher = store.decryptCipher()
        if (cipher == null) { session.error = "No saved password. Enter it on the connect screen."; return }
        authenticate(title, subtitle, cipher) { use(store.read(it)) }
    }

    private fun connectNew(address: String, user: String, password: String, remember: Boolean) {
        store.address = address; store.user = user
        if (!remember) { store.forgetPassword(); session.connect(address, user, password); return }
        val cipher = try { store.encryptCipher() } catch (e: Exception) {
            session.error = "To save the password, first set a screen lock on this phone."
            return
        }
        authenticate("Save your Mac password", null, cipher) {
            store.save(it, password)
            session.connect(address, user, password)
        }
    }

    private fun authenticate(title: String, subtitle: String?, cipher: Cipher, onSuccess: (Cipher) -> Unit) {
        val prompt = BiometricPrompt.Builder(this).setTitle(title)
            .apply { if (subtitle != null) setSubtitle(subtitle) }
            .setAllowedAuthenticators(Authenticators.BIOMETRIC_STRONG or Authenticators.DEVICE_CREDENTIAL)
            .build()
        prompt.authenticate(BiometricPrompt.CryptoObject(cipher), CancellationSignal(), mainExecutor,
            object : BiometricPrompt.AuthenticationCallback() {
                override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                    val unlocked = result.cryptoObject?.cipher ?: return
                    try { onSuccess(unlocked) } catch (e: java.security.GeneralSecurityException) {
                        store.forgetPassword()
                        session.error = "Couldn't read the saved password. Please enter it again."
                    }
                }
                override fun onAuthenticationError(code: Int, message: CharSequence) {
                    if (code != BiometricPrompt.BIOMETRIC_ERROR_USER_CANCELED && code != BiometricPrompt.BIOMETRIC_ERROR_CANCELED)
                        session.error = message.toString()
                }
            })
    }
}
