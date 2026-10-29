package app.sendu.settings

import android.content.Context
import app.sendu.BuildConfig
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.Interceptor

/**
 * Where Sendu's server lives. Built in at compile time, but can be changed in Settings, so a test
 * tunnel's new address doesn't need a new APK. One address serves the API, uploads and share links.
 */
class ServerConfig(context: Context) {
    private val prefs = context.getSharedPreferences("server", Context.MODE_PRIVATE)
    private val builtIn: HttpUrl = BuildConfig.API_BASE.toHttpUrlOrNull()!!

    fun override(): String? = prefs.getString("base", null)

    fun apiBase(): HttpUrl = override()?.toHttpUrlOrNull() ?: builtIn

    /** Links point at the viewer: the override (single-address mode), or the built-in web address. */
    fun webBase(): String = override() ?: BuildConfig.WEB_BASE.trimEnd('/')

    /** Returns false if it isn't a usable address. Blank resets to the built-in one. */
    fun set(raw: String): Boolean {
        val t = raw.trim().trimEnd('/')
        if (t.isEmpty()) { prefs.edit().remove("base").apply(); return true }
        val withScheme = if (t.startsWith("http://") || t.startsWith("https://")) t else "https://$t"
        val url = withScheme.toHttpUrlOrNull() ?: return false
        prefs.edit().putString("base", url.toString().trimEnd('/')).apply()
        return true
    }

    /** Sends requests built against the compiled-in address to the current one instead. */
    fun interceptor() = redirect(builtIn) { apiBase() }

    companion object {
        fun redirect(builtIn: HttpUrl, target: () -> HttpUrl) = Interceptor { chain ->
            val req = chain.request()
            val to = target()
            val url = req.url
            val moved = if (url.host == builtIn.host && url.port == builtIn.port && to != builtIn) {
                url.newBuilder().scheme(to.scheme).host(to.host).port(to.port).build()
            } else url
            chain.proceed(req.newBuilder().url(moved).build())
        }
    }
}
