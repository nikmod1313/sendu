package app.sendu.net

import kotlinx.serialization.Serializable
import retrofit2.Response
import retrofit2.http.Body
import retrofit2.http.DELETE
import retrofit2.http.POST
import retrofit2.http.Path

@Serializable data class CreateMemoryResponse(val memoryId: String)

@Serializable data class UploadTarget(val method: String, val url: String, val headers: Map<String, String> = emptyMap())

@Serializable
data class CreateItemRequest(val itemId: String, val kind: String, val ciphertextSize: Long, val thumbCiphertextSize: Long)

@Serializable
data class CreateItemResponse(
    val itemId: String,
    val alreadyComplete: Boolean,
    val originalUpload: UploadTarget? = null,
    val thumbUpload: UploadTarget? = null,
)

@Serializable data class ManifestRequest(val ciphertextSize: Long)
@Serializable data class ManifestResponse(val version: Int, val upload: UploadTarget)
@Serializable data class ManifestCompleteResponse(val manifestVersion: Int)

/** Sender API (see /server). All calls carry the user's bearer token via [AuthInterceptor]. */
interface SenduApi {
    @POST("v1/memories")
    suspend fun createMemory(): CreateMemoryResponse

    @POST("v1/memories/{id}/items")
    suspend fun createItem(@Path("id") memoryId: String, @Body body: CreateItemRequest): Response<CreateItemResponse>

    @POST("v1/memories/{id}/items/{itemId}/complete")
    suspend fun completeItem(@Path("id") memoryId: String, @Path("itemId") itemId: String): Response<Unit>

    @POST("v1/memories/{id}/manifest")
    suspend fun requestManifest(@Path("id") memoryId: String, @Body body: ManifestRequest): Response<ManifestResponse>

    @POST("v1/memories/{id}/manifest/{version}/complete")
    suspend fun completeManifest(@Path("id") memoryId: String, @Path("version") version: Int): Response<ManifestCompleteResponse>

    @POST("v1/memories/{id}/end")
    suspend fun endMemory(@Path("id") memoryId: String): Response<Unit>

    @DELETE("v1/memories/{id}/items/{itemId}")
    suspend fun deleteItem(@Path("id") memoryId: String, @Path("itemId") itemId: String): Response<Unit>

    @DELETE("v1/memories/{id}")
    suspend fun deleteMemory(@Path("id") memoryId: String): Response<Unit>

    @DELETE("v1/account")
    suspend fun deleteAccount(): Response<Unit>
}
