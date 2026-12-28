package io.github.invisibleting.shorekeeper

import android.app.Activity
import android.app.KeyguardManager
import android.content.Context
import android.hardware.biometrics.BiometricManager
import android.hardware.biometrics.BiometricPrompt
import android.os.Build
import android.os.CancellationSignal
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp

/** Pide la huella, la cara o el PIN del teléfono para abrir la app. No guarda nada: responde Android. */
object AppLock {
    var on by mutableStateOf(Prefs.getString("bloqueo", "") == "1"); private set
    var locked by mutableStateOf(on); private set
    private var awayAt = 0L
    private var asking = false

    fun ready(ctx: Context) = (ctx.getSystemService(Context.KEYGUARD_SERVICE) as KeyguardManager).isDeviceSecure

    /** Al salir y volver: se pide otra vez si pasó más de un minuto. */
    fun left() { if (!asking) awayAt = android.os.SystemClock.elapsedRealtime() }
    fun back(act: Activity) {
        if (on && !ready(act)) { set(false) }      // el teléfono ya no tiene bloqueo: no se puede pedir
        if (on && awayAt > 0 && android.os.SystemClock.elapsedRealtime() - awayAt > 60_000) locked = true
        awayAt = 0L
    }
    private fun set(v: Boolean) { on = v; Prefs.setString("bloqueo", if (v) "1" else ""); if (!v) locked = false }

    /** Se activa o se quita solo después de comprobar que eres tú. */
    fun toggle(act: Activity) {
        if (!ready(act)) { toast(act, L("Primero pon un PIN, patrón o huella en los ajustes del teléfono", "First set a PIN, pattern or fingerprint in the phone settings")); return }
        val v = !on
        ask(act, if (v) L("Activar el bloqueo", "Turn on the lock") else L("Quitar el bloqueo", "Turn off the lock")) { set(v); shade(act) }
    }
    fun open(act: Activity) = ask(act, L("Abrir Shorekeeper", "Open Shorekeeper")) { locked = false }

    /** Con el bloqueo puesto, la vista de apps recientes no enseña lo que leías (Android 13 o posterior). */
    fun shade(act: Activity) { if (Build.VERSION.SDK_INT >= 33) act.setRecentsScreenshotEnabled(!on) }

    private fun ask(act: Activity, title: String, ok: () -> Unit) {
        if (asking) return
        asking = true
        try {
            val b = BiometricPrompt.Builder(act).setTitle(title)
            if (Build.VERSION.SDK_INT >= 30) b.setAllowedAuthenticators(BiometricManager.Authenticators.BIOMETRIC_WEAK or BiometricManager.Authenticators.DEVICE_CREDENTIAL)
            else @Suppress("DEPRECATION") b.setDeviceCredentialAllowed(true)
            b.build().authenticate(CancellationSignal(), act.mainExecutor, object : BiometricPrompt.AuthenticationCallback() {
                override fun onAuthenticationSucceeded(r: BiometricPrompt.AuthenticationResult?) { asking = false; ok() }
                override fun onAuthenticationError(code: Int, msg: CharSequence?) { asking = false }
            })
        } catch (e: Exception) { asking = false; ErrorLog.record("Bloqueo", e); toast(act, L("No se pudo pedir la huella: ", "Couldn't ask for your fingerprint: ") + e.message) }
    }
}

@Composable
fun LockScreen() {
    val act = LocalView.current.context as? Activity
    // Se pregunta solo al aparecer; si lo cancelas, queda el botón.
    LaunchedEffect(Unit) { kotlinx.coroutines.delay(300); act?.let { AppLock.open(it) } }
    Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background), contentAlignment = Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(14.dp), modifier = Modifier.padding(32.dp)) {
            Image(painterResource(R.drawable.ic_launcher_art), null, Modifier.size(96.dp).clip(RoundedCornerShape(24.dp)))
            PageTitle("Shorekeeper")
            Text(L("Está bloqueada. Usa tu huella o el PIN del teléfono.", "It's locked. Use your fingerprint or the phone PIN."), textAlign = TextAlign.Center, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Button(onClick = { act?.let { AppLock.open(it) } }) { Text(L("Desbloquear", "Unlock")) }
        }
    }
}

@Composable
fun LockSettings() {
    val act = LocalView.current.context as? Activity
    val ctx = LocalContext.current
    SwitchRow(L("Bloqueo con huella", "Fingerprint lock"), AppLock.on, L("Pide tu huella, cara o PIN al abrir la app y al volver después de un minuto", "Asks for fingerprint, face or PIN when opening the app and when returning after a minute")) {
        if (act != null) AppLock.toggle(act) else toast(ctx, "?")
    }
}
