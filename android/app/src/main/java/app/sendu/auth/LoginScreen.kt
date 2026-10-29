package app.sendu.auth

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.ui.Alignment
import app.sendu.ui.design.Engraving
import app.sendu.ui.design.InkButton
import app.sendu.ui.design.InkField
import app.sendu.ui.design.Label
import app.sendu.ui.design.MarginLink
import app.sendu.ui.design.Palette
import app.sendu.ui.design.PaperBackground
import app.sendu.ui.design.Type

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

    PaperBackground {
        Column(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing).padding(horizontal = 24.dp)) {
            // Cover plate: the title, with the messenger pigeons standing over it
            Box(Modifier.fillMaxWidth().height(300.dp)) {
                Text("SENDU", style = Type.Hero.copy(fontSize = 120.sp, lineHeight = 112.sp), color = Palette.Ink, modifier = Modifier.padding(top = 24.dp))
                Engraving(
                    app.sendu.R.drawable.eng_pigeons,
                    Modifier.align(Alignment.BottomEnd).size(width = 260.dp, height = 205.dp).offset(x = 30.dp),
                )
                Text(
                    "moments, sent whole",
                    style = Type.Script, color = Palette.SlateDeep,
                    modifier = Modifier.align(Alignment.BottomStart).padding(bottom = 18.dp),
                )
            }
            Text(
                "Share full-quality albums on WhatsApp. The people you share with need no app and no account.",
                style = Type.Body, color = Palette.InkSoft, modifier = Modifier.padding(top = 8.dp),
            )
            Spacer(Modifier.height(30.dp))
            val id = verificationId
            if (id == null) {
                Label("Your phone number")
                InkField(
                    phone, { phone = it.take(20) }, "+91 98765 43210", Modifier.fillMaxWidth(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone),
                )
                Text(
                    "Include the country code. We text a one-time code; your number keeps your memories yours.",
                    style = Type.BodySmall, color = Palette.InkSoft, modifier = Modifier.padding(top = 8.dp),
                )
                InkButton(if (busy) "Sending…" else "Send code", { sendCode() }, Modifier.fillMaxWidth().padding(top = 22.dp), enabled = !busy)
            } else {
                Label("The code sent to $phone")
                InkField(
                    code, { code = it.filter(Char::isDigit).take(6) }, "000000", Modifier.fillMaxWidth(),
                    style = Type.Title, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                )
                InkButton(
                    if (busy) "Checking…" else "Continue", { signIn(PhoneAuthProvider.getCredential(id, code)) },
                    Modifier.fillMaxWidth().padding(top = 22.dp), enabled = !busy && code.length == 6,
                )
                Row(horizontalArrangement = Arrangement.spacedBy(22.dp)) {
                    MarginLink("send it again", { if (!busy) sendCode(resend = true) })
                    MarginLink("use another number", { verificationId = null; code = "" })
                }
            }
            error?.let { Text(it, style = Type.BodySmall, color = Palette.Vermilion, modifier = Modifier.padding(top = 12.dp)) }
        }
    }
}
