package app.sendu.net

import android.content.Context
import kotlinx.coroutines.runBlocking
import okhttp3.Interceptor
import okhttp3.Response
import java.util.UUID

/** Supplies the sender's bearer token. Firebase phone auth replaces [DevAuthTokens] in release builds. */
interface AuthTokens {
    suspend fun bearer(): String
}

/** Development only: a stable random id per install, accepted by the server's AUTH_MODE=dev. */
class DevAuthTokens(context: Context) : AuthTokens {
    private val prefs = context.getSharedPreferences("auth", Context.MODE_PRIVATE)

    override suspend fun bearer(): String {
        val uid = prefs.getString("dev_uid", null) ?: ("android-" + UUID.randomUUID().toString().take(8)).also {
            prefs.edit().putString("dev_uid", it).apply()
        }
        return "dev:$uid"
    }
}

class AuthInterceptor(private val tokens: AuthTokens) : Interceptor {
    override fun intercept(chain: Interceptor.Chain): Response {
        val token = runBlocking { tokens.bearer() }
        return chain.proceed(chain.request().newBuilder().header("Authorization", "Bearer $token").build())
    }
}
