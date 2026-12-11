package com.sbdev.project.wishvault.data.remote

import com.sbdev.project.wishvault.data.push.DeviceRemote
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runInterruptible
import kotlinx.coroutines.withContext
import kotlinx.serialization.KSerializer
import kotlinx.serialization.SerializationException
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import java.io.IOException

/**
 * Typed client for the WishVault backend (`/api/v1`). Calls are authenticated with the signed-in
 * user's Firebase ID token by [FirebaseAuthInterceptor] (installed on [client]) and never throw:
 * failures come back as [ApiResult.Failure] with an [ApiError].
 *
 * @param baseUrl the server root, e.g. `https://wishvault-api.onrender.com/`.
 */
class WishVaultApi(
    private val client: OkHttpClient,
    baseUrl: String,
    private val io: CoroutineDispatcher = Dispatchers.IO,
    /** Called when the server says the account was deleted (410), from any call. */
    private val onAccountDeleted: () -> Unit = {},
) : SyncRemote, DeviceRemote, PriceRemote, AccountRemote {
    private val apiRoot: HttpUrl = baseUrl.toHttpUrl().newBuilder().addPathSegments("api/v1").build()

    // --- Account -------------------------------------------------------------------------------

    suspend fun me(): ApiResult<MeDto> = send(request("me").get().build(), MeDto.serializer())

    /** Deletes the account and all of its data on the server. */
    override suspend fun deleteAccount(): ApiResult<Unit> = send(request("me").delete().build(), null)

    /** Registers this device's FCM token (after sign-in and when the token changes). */
    override suspend fun registerDeviceToken(token: String, deviceModel: String?): ApiResult<Unit> {
        val body = json(DeviceTokenBody.serializer(), DeviceTokenBody(token, deviceModel))
        return send(request("devices", "token").post(body).build(), null)
    }

    /** Unregisters it (on sign-out). */
    override suspend fun unregisterDeviceToken(token: String): ApiResult<Unit> {
        val body = json(DeviceTokenRemoval.serializer(), DeviceTokenRemoval(token))
        return send(request("devices", "token").delete(body).build(), null)
    }

    // --- Sync ----------------------------------------------------------------------------------

    override suspend fun putList(id: String, body: WishlistBody): ApiResult<UpsertResult<WishlistDto>> = send(
        request("lists", id).put(json(WishlistBody.serializer(), body)).build(),
        UpsertResult.serializer(WishlistDto.serializer()),
    )

    override suspend fun putCategory(id: String, body: CategoryBody): ApiResult<UpsertResult<CategoryDto>> = send(
        request("categories", id).put(json(CategoryBody.serializer(), body)).build(),
        UpsertResult.serializer(CategoryDto.serializer()),
    )

    override suspend fun putItem(id: String, body: ItemBody): ApiResult<UpsertResult<ItemDto>> = send(
        request("items", id).put(json(ItemBody.serializer(), body)).build(),
        UpsertResult.serializer(ItemDto.serializer()),
    )

    /** Soft-deletes (tombstones) a list as of [deletedAt]. Idempotent. */
    override suspend fun deleteList(id: String, deletedAt: Long): ApiResult<Unit> = tombstone("lists", id, deletedAt)

    override suspend fun deleteCategory(id: String, deletedAt: Long): ApiResult<Unit> = tombstone("categories", id, deletedAt)

    override suspend fun deleteItem(id: String, deletedAt: Long): ApiResult<Unit> = tombstone("items", id, deletedAt)

    /** Everything changed after [since] (0 = from the start), tombstones included. */
    override suspend fun changes(since: Long, limit: Int?): ApiResult<ChangesResponse> {
        val url = url("changes").newBuilder()
            .addQueryParameter("since", since.toString())
            .apply { if (limit != null) addQueryParameter("limit", limit.toString()) }
            .build()
        return send(Request.Builder().url(url).get().build(), ChangesResponse.serializer())
    }

    /** An item's price points, oldest first. */
    override suspend fun itemHistory(id: String, limit: Int?): ApiResult<List<PricePointDto>> {
        val url = url("items", id, "history").newBuilder()
            .apply { if (limit != null) addQueryParameter("limit", limit.toString()) }
            .build()
        return send(Request.Builder().url(url).get().build(), ListSerializer(PricePointDto.serializer()))
    }

    // --- Prices --------------------------------------------------------------------------------

    override suspend fun reportPrices(observations: List<PriceObservationDto>): ApiResult<PriceObservationsResult> = send(
        request("prices", "observations").post(json(PriceObservationsBody.serializer(), PriceObservationsBody(observations))).build(),
        PriceObservationsResult.serializer(),
    )

    override suspend fun dueItems(): ApiResult<DueItemsResponse> =
        send(request("prices", "due").get().build(), DueItemsResponse.serializer())

    override suspend fun takeManualCheck(): ApiResult<ManualCheckResponse> =
        send(request("prices", "manual-check").post(ByteArray(0).toRequestBody(null)).build(), ManualCheckResponse.serializer())

    override suspend fun reportCheck(manual: Boolean, finishedAt: Long): ApiResult<Unit> = send(
        request("prices", "checks")
            .post(json(PriceCheckRunBody.serializer(), PriceCheckRunBody(if (manual) "MANUAL" else "AUTO", finishedAt)))
            .build(),
        null,
    )

    override suspend fun checkStatus(): ApiResult<PriceCheckStatusResponse> =
        send(request("prices", "status").get().build(), PriceCheckStatusResponse.serializer())

    // --- Plumbing ------------------------------------------------------------------------------

    private suspend fun tombstone(collection: String, id: String, deletedAt: Long): ApiResult<Unit> {
        val url = url(collection, id).newBuilder().addQueryParameter("deletedAt", deletedAt.toString()).build()
        return send(Request.Builder().url(url).delete().build(), null)
    }

    private fun url(vararg segments: String): HttpUrl =
        apiRoot.newBuilder().apply { segments.forEach { addPathSegment(it) } }.build()

    private fun request(vararg segments: String): Request.Builder = Request.Builder().url(url(*segments))

    private fun <T> json(serializer: KSerializer<T>, body: T): RequestBody =
        ApiJson.encodeToString(serializer, body).toRequestBody(JSON)

    /** Runs [request] and decodes the body with [serializer]; a null serializer means no body (`204`). */
    @Suppress("UNCHECKED_CAST")
    private suspend fun <T> send(request: Request, serializer: KSerializer<T>?): ApiResult<T> = withContext(io) {
        try {
            runInterruptible { client.newCall(request).execute() }.use { response ->
                when {
                    !response.isSuccessful -> ApiResult.Failure(response.toApiError())
                    serializer == null -> ApiResult.Success(Unit as T)
                    else -> decode(response, serializer)
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: NotSignedInException) {
            ApiResult.Failure(ApiError.NotSignedIn)
        } catch (e: IOException) {
            ApiResult.Failure(ApiError.Network(e))
        }
    }

    private fun <T> decode(response: Response, serializer: KSerializer<T>): ApiResult<T> = try {
        ApiResult.Success(ApiJson.decodeFromString(serializer, response.body?.string().orEmpty()))
    } catch (e: SerializationException) {
        ApiResult.Failure(ApiError.Unexpected(response.code, e))
    } catch (e: IllegalArgumentException) {
        ApiResult.Failure(ApiError.Unexpected(response.code, e))
    }

    private fun Response.toApiError(): ApiError {
        val problem = runCatching {
            body?.string()?.takeIf { it.isNotBlank() }?.let { ApiJson.decodeFromString(ProblemDetail.serializer(), it) }
        }.getOrNull()
        val detail = problem?.detail ?: problem?.title
        val requestId = problem?.requestId ?: header("X-Request-Id")
        return when (code) {
            401, 403 -> ApiError.Unauthorized(detail, requestId)
            404 -> ApiError.NotFound(detail, requestId)
            410 -> ApiError.AccountDeleted(requestId).also { onAccountDeleted() }
            429 -> ApiError.RateLimited(header("Retry-After")?.trim()?.toLongOrNull(), requestId)
            400, 409, 413, 415, 422 -> ApiError.Rejected(code, detail, requestId)
            in 500..599 -> ApiError.Server(code, detail, requestId)
            else -> ApiError.Unexpected(code, null)
        }
    }

    companion object {
        private val JSON = "application/json".toMediaType()

        /** Unknown fields are ignored so the server can add fields without breaking older apps. */
        val ApiJson: Json = Json {
            ignoreUnknownKeys = true
            explicitNulls = false
            encodeDefaults = true
        }
    }
}
