package app.sendu.net

import app.sendu.BuildConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody
import okhttp3.RequestBody.Companion.asRequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.File
import java.io.IOException

class UploadException(message: String, val retryable: Boolean) : IOException(message)

/** PUTs ciphertext straight to blob storage (R2) via a presigned URL. Streams from disk; never loads the file. */
class BlobUploader(private val http: OkHttpClient, private val server: app.sendu.settings.ServerConfig) {
    suspend fun put(target: UploadTarget, file: File) = put(target, file.asRequestBody(OCTET))

    suspend fun put(target: UploadTarget, bytes: ByteArray) = put(target, bytes.toRequestBody(OCTET))

    private suspend fun put(target: UploadTarget, body: RequestBody) = withContext(Dispatchers.IO) {
        // The dev server may return path-only URLs ("/dev-blob/..."); resolve them against the API base.
        val url = server.apiBase().resolve(target.url) ?: throw UploadException("bad upload url", retryable = false)
        val req = Request.Builder().url(url).put(body).apply {
            target.headers.forEach { (k, v) -> header(k, v) }
        }.build()
        http.newCall(req).execute().use { r ->
            // 403 = presigned URL expired: a retry will ask the API for a fresh one.
            if (!r.isSuccessful) throw UploadException("blob PUT ${r.code}", retryable = r.code == 403 || r.code >= 500 || r.code == 429)
        }
    }

    private companion object {
        val OCTET = "application/octet-stream".toMediaType()
    }
}
