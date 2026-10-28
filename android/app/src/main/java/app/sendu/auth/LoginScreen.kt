package app.sendu.auth

import android.app.Activity
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.google.firebase.FirebaseException
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.FirebaseAuthInvalidCredentialsException
import com.google.firebase.FirebaseTooManyRequestsException
import com.google.firebase.auth.PhoneAuthCredential
import com.google.firebase.auth.PhoneAuthOptions
import com.google.firebase.auth.PhoneAuthProvider
import java.util.concurrent.TimeUnit

/** Phone number → SMS code. Only senders sign in; people opening a link never do. */
@Composable
fun LoginScreen(activity: Activity, onSignedIn: () -> Unit) {
    val auth = remember { FirebaseAuth.getInstance() }
    var phone by rememberSaveable { mutableStateOf("+") }
    var code by rememberSaveable { mutableStateOf("") }
    var verificationId by rememberSaveable { mutableStateOf<String?>(null) }
    var resendToken by remember { mutableStateOf<PhoneAuthProvider.ForceResendingToken?>(null) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }

    fun signIn(credential: PhoneAuthCredential) {
        busy = true
        auth.signInWithCredential(credential).addOnCompleteListener { task ->
            busy = false
            if (task.isSuccessful) onSignedIn()
            else error = if (task.exception is FirebaseAuthInvalidCredentialsException) "That code isn't right. Check it and try again."
            else "Couldn't sign in. Check your connection and try again."
        }
    }

    fun sendCode(resend: Boolean = false) {
        val number = phone.filter { it == '+' || it.isDigit() }
        if (!number.startsWith("+") || number.length < 8) {
            error = "Enter your number with the country code, like +91 98765 43210."
            return
        }
        busy = true
        error = null
        val callbacks = object : PhoneAuthProvider.OnVerificationStateChangedCallbacks() {
            override fun onVerificationCompleted(credential: PhoneAuthCredential) = signIn(credential) // SMS auto-read
            override fun onVerificationFailed(e: FirebaseException) {
                busy = false
                error = when (e) {
                    is FirebaseAuthInvalidCredentialsException -> "That phone number doesn't look right."
                    is FirebaseTooManyRequestsException -> "Too many attempts. Try again later."
                    else -> "Couldn't send the code. Check your connection and try again."
                }
            }
            override fun onCodeSent(id: String, token: PhoneAuthProvider.ForceResendingToken) {
                busy = false
                verificationId = id
                resendToken = token
            }
        }
        val options = PhoneAuthOptions.newBuilder(auth)
            .setPhoneNumber(number)
            .setTimeout(60L, TimeUnit.SECONDS)
            .setActivity(activity)
            .setCallbacks(callbacks)
            .apply { if (resend) resendToken?.let { setForceResendingToken(it) } }
            .build()
        PhoneAuthProvider.verifyPhoneNumber(options)
    }

    Scaffold { pad ->
        Column(Modifier.fillMaxSize().padding(pad).padding(24.dp)) {
            Spacer(Modifier.height(48.dp))
            Text("Sendu", fontSize = 32.sp, fontWeight = FontWeight.SemiBold)
            Text(
                "Share full-quality photo albums to WhatsApp. The people you share with don't need the app or an account.",
                color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 8.dp),
            )
            Spacer(Modifier.height(32.dp))
            val id = verificationId
            if (id == null) {
                Text("Your phone number", style = MaterialTheme.typography.titleMedium)
                OutlinedTextField(
                    value = phone, onValueChange = { phone = it.take(20) }, singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone),
                    supportingText = { Text("Include the country code. We send a one-time code by SMS; your number keeps your memories yours.") },
                    modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
                )
                Button(onClick = { sendCode() }, enabled = !busy, modifier = Modifier.fillMaxWidth().padding(top = 16.dp).height(52.dp)) {
                    Text(if (busy) "Sending…" else "Send code")
                }
            } else {
                Text("Enter the code sent to $phone", style = MaterialTheme.typography.titleMedium)
                OutlinedTextField(
                    value = code, onValueChange = { code = it.filter(Char::isDigit).take(6) }, singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                    modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
                )
                Button(
                    onClick = { signIn(PhoneAuthProvider.getCredential(id, code)) },
                    enabled = !busy && code.length == 6,
                    modifier = Modifier.fillMaxWidth().padding(top = 16.dp).height(52.dp),
                ) { Text(if (busy) "Checking…" else "Continue") }
                TextButton(onClick = { sendCode(resend = true) }, enabled = !busy) { Text("Send the code again") }
                TextButton(onClick = { verificationId = null; code = "" }) { Text("Use a different number") }
            }
            error?.let { Text(it, color = MaterialTheme.colorScheme.error, modifier = Modifier.padding(top = 12.dp)) }
        }
    }
}
