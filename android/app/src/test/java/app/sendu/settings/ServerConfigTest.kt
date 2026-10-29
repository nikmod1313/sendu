package app.sendu.settings

import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.Assert.assertEquals
import org.junit.Test

class ServerConfigTest {
    @Test
    fun redirectsCompiledInAddressToTheSavedOne() {
        MockWebServer().use { server ->
            server.enqueue(MockResponse().setBody("ok"))
            server.enqueue(MockResponse().setBody("ok"))
            val builtIn = "https://old-tunnel.trycloudflare.com".toHttpUrl()
            val client = OkHttpClient.Builder().addInterceptor(ServerConfig.redirect(builtIn) { server.url("/") }).build()

            // API call built against the old address lands on the new server, path and query intact
            client.newCall(Request.Builder().url("https://old-tunnel.trycloudflare.com/v1/memories?x=1").build()).execute().close()
            assertEquals("/v1/memories?x=1", server.takeRequest().path)

            // an upload URL resolved against the new base also arrives there
            client.newCall(Request.Builder().url(server.url("/").resolve("/dev-blob/m/a/o")!!).put(okhttp3.RequestBody.create(null, ByteArray(3))).build()).execute().close()
            assertEquals("/dev-blob/m/a/o", server.takeRequest().path)
        }
    }
}
