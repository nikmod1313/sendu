package app.sendu.net

import com.google.firebase.auth.FirebaseAuth
import kotlinx.coroutines.tasks.await
import java.io.IOException

/** IOException so OkHttp and the upload worker treat it as a recoverable failure, never a crash. */
class NotSignedInException : IOException("not signed in")

/** Firebase ID token for the signed-in phone number; the server verifies it with firebase-admin. */
class FirebaseAuthTokens : AuthTokens {
    override suspend fun bearer(): String {
        val user = FirebaseAuth.getInstance().currentUser ?: throw NotSignedInException()
        return user.getIdToken(false).await().token ?: throw NotSignedInException() // refreshes itself when expired
    }
}
