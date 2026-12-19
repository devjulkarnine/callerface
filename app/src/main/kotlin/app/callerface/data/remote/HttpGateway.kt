package app.callerface.data.remote

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton

/**
 * The one place HTTP happens.
 *
 * Every call is bounded by a timeout, the response body is read with a hard size
 * limit, and no exception escapes: a dead source returns a failure the caller can
 * circuit-break, never a crash.
 *
 * All work is moved to the IO dispatcher. The caller card is built while the phone
 * is ringing, and a blocking call on the main thread would be an
 * `NetworkOnMainThreadException` in production.
 */
@Singleton
class HttpGateway @Inject constructor() {

    val client: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(8, TimeUnit.SECONDS)
        .readTimeout(8, TimeUnit.SECONDS)
        .callTimeout(12, TimeUnit.SECONDS)
        .retryOnConnectionFailure(true)
        .build()

    val json: Json = Json {
        ignoreUnknownKeys = true
        isLenient = true
        coerceInputValues = true
        explicitNulls = false
    }

    /** Result of a raw request. */
    sealed interface RawResult {
        data class Success(val body: String) : RawResult
        data class Failure(val reason: String, val cause: Throwable? = null) : RawResult
    }

    /** Result of a request whose body is binary. */
    sealed interface BinaryResult {
        data class Success(val body: ByteArray) : BinaryResult
        data class Failure(val reason: String, val cause: Throwable? = null) : BinaryResult
    }

    /**
     * Performs a GET and returns the body as text.
     *
     * @param maxBytes hard cap on the body. A source that starts streaming
     *   megabytes is treated as broken rather than allowed to exhaust memory.
     */
    suspend fun get(
        url: String,
        headers: Map<String, String> = emptyMap(),
        maxBytes: Int = 512 * 1024,
    ): RawResult = execute(
        Request.Builder()
            .url(url)
            .apply { headers.forEach { (k, v) -> header(k, v) } }
            .get()
            .build(),
        maxBytes,
    )

    /** Performs a POST with a JSON body. */
    suspend fun postJson(
        url: String,
        body: JsonElement,
        headers: Map<String, String> = emptyMap(),
        maxBytes: Int = 512 * 1024,
    ): RawResult = execute(
        Request.Builder()
            .url(url)
            .apply { headers.forEach { (k, v) -> header(k, v) } }
            .post(body.toString().toRequestBody(JSON_MEDIA))
            .build(),
        maxBytes,
    )

    /** Performs a POST with an empty body. */
    suspend fun postEmpty(
        url: String,
        headers: Map<String, String> = emptyMap(),
        maxBytes: Int = 512 * 1024,
    ): RawResult = execute(
        Request.Builder()
            .url(url)
            .apply { headers.forEach { (k, v) -> header(k, v) } }
            .post(ByteArray(0).toRequestBody(null))
            .build(),
        maxBytes,
    )

    /**
     * Performs a GET and returns the raw body as bytes.
     *
     * Used for image endpoints, where decoding the body as text would corrupt it.
     */
    suspend fun getBytes(
        url: String,
        headers: Map<String, String> = emptyMap(),
        maxBytes: Int = 4 * 1024 * 1024,
    ): BinaryResult = withContext(Dispatchers.IO) {
        try {
            client.newCall(
                Request.Builder()
                    .url(url)
                    .apply { headers.forEach { (k, v) -> header(k, v) } }
                    .get()
                    .build(),
            ).execute().use { response ->
                if (!response.isSuccessful) {
                    BinaryResult.Failure("HTTP ${response.code}")
                } else {
                    val bytes = response.body?.byteStream()?.use { stream ->
                        val buffer = ByteArray(16 * 1024)
                        val out = java.io.ByteArrayOutputStream()
                        var total = 0
                        while (true) {
                            val read = stream.read(buffer)
                            if (read == -1) break
                            total += read
                            if (total > maxBytes) {
                                return@withContext BinaryResult.Failure(
                                    "Response exceeded $maxBytes bytes",
                                )
                            }
                            out.write(buffer, 0, read)
                        }
                        out.toByteArray()
                    } ?: ByteArray(0)

                    BinaryResult.Success(bytes)
                }
            }
        } catch (e: Exception) {
            BinaryResult.Failure(e.message ?: e::class.simpleName ?: "Request failed", e)
        }
    }

    private suspend fun execute(request: Request, maxBytes: Int): RawResult =
        withContext(Dispatchers.IO) {
            try {
                client.newCall(request).execute().use { response ->
                    if (!response.isSuccessful) {
                        RawResult.Failure("HTTP ${response.code}")
                    } else {
                        val bytes = response.body?.byteStream()?.use { stream ->
                            val buffer = ByteArray(16 * 1024)
                            val out = java.io.ByteArrayOutputStream()
                            var total = 0
                            while (true) {
                                val read = stream.read(buffer)
                                if (read == -1) break
                                total += read
                                if (total > maxBytes) {
                                    return@withContext RawResult.Failure(
                                        "Response exceeded $maxBytes bytes",
                                    )
                                }
                                out.write(buffer, 0, read)
                            }
                            out.toByteArray()
                        } ?: ByteArray(0)

                        RawResult.Success(String(bytes, Charsets.UTF_8))
                    }
                }
            } catch (e: Exception) {
                RawResult.Failure(e.message ?: e::class.simpleName ?: "Request failed", e)
            }
        }

    private companion object {
        val JSON_MEDIA = "application/json; charset=utf-8".toMediaType()
    }
}
