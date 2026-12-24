package jp.neco222.dynamiclyrics.discord

import java.io.ByteArrayOutputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URI
import java.net.URL
import java.util.concurrent.atomic.AtomicReference
import javax.net.ssl.HttpsURLConnection
import kotlin.coroutines.CoroutineContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONObject

internal interface DiscordTransport {
    suspend fun status(token: String): DiscordStatus
    suspend fun publish(token: String, payload: DiscordPayload): DiscordStatus
    suspend fun uploadArtwork(token: String, bytes: ByteArray, mimeType: String): DiscordArtwork
    suspend fun clear(token: String)
}

internal class DiscordApiException(val httpStatus: Int? = null) : IOException("Discord request failed") {
    val accessDenied get() = httpStatus == 401 || httpStatus == 403
}

internal class DiscordApi(
    private val openConnection: (URL) -> HttpURLConnection = { it.openConnection() as HttpsURLConnection },
) : DiscordTransport {
    override suspend fun status(token: String): DiscordStatus =
        request(token, "GET", decode = ::decodeStatus)

    override suspend fun publish(token: String, payload: DiscordPayload): DiscordStatus =
        request(
            token,
            "POST",
            requestContentType = "application/json; charset=utf-8",
            body = payload::encode,
            decode = ::decodeStatus,
        )

    override suspend fun uploadArtwork(token: String, bytes: ByteArray, mimeType: String): DiscordArtwork =
        request(
            token,
            "POST",
            path = "$PLAYBACK_PATH/artwork",
            requestContentType = mimeType,
            body = {
                require(bytes.size in 1..MAX_IMAGE_BYTES)
                require(mimeType == "image/png" || mimeType == "image/jpeg" || mimeType == "image/webp")
                bytes
            },
        ) { json ->
            val url = json.getString("artwork_url")
            val ttl = json.getLong("expires_in")
            require(url.isDiscordArtworkUrl() && ttl > 0)
            DiscordArtwork(url, ttl)
        }

    override suspend fun clear(token: String) {
        request(token, "DELETE") { Unit }
    }

    private fun decodeStatus(json: JSONObject): DiscordStatus {
        val social = json.optJSONObject("social")
        return DiscordStatus(
            active = json.getBoolean("active"),
            connected = social?.opt("connected") as? Boolean,
            workerState = social?.optJSONObject("worker")?.opt("state") as? String,
        )
    }

    private suspend fun <T : Any> request(
        token: String,
        method: String,
        path: String = PLAYBACK_PATH,
        requestContentType: String? = null,
        body: (() -> ByteArray)? = null,
        decode: (JSONObject) -> T,
    ): T = withTimeoutOrNull(REQUEST_TIMEOUT_MS) {
        suspendCancellableCoroutine<T> { continuation ->
            val connection = AtomicReference<HttpURLConnection?>()
            // HttpURLConnection has no write timeout. Disconnect on cancellation even during an upload.
            continuation.invokeOnCancellation {
                connection.getAndSet(null)?.let { pending ->
                    Dispatchers.IO.dispatch(continuation.context, Runnable { runCatching { pending.disconnect() } })
                }
            }
            Dispatchers.IO.dispatch(continuation.context, Runnable {
                val result: Result<T> = try {
                    if (!continuation.isActive) return@Runnable
                    val credential = token.trim(' ')
                    require(credential.length in 1..4096 && credential.all { it in '!'..'~' })
                    val endpoint = URI(DiscordEndpoint.ORIGIN + path)
                    require(endpoint.scheme == "https" && !endpoint.host.isNullOrEmpty())
                    require(endpoint.rawUserInfo == null && endpoint.rawQuery == null && endpoint.rawFragment == null)
                    require(endpoint.rawPath == path)
                    val bytes = body?.invoke()
                    continuation.context.ensureActive()
                    val client = openConnection(endpoint.toURL())
                    connection.set(client)
                    if (!continuation.isActive) return@Runnable
                    client.apply {
                        requestMethod = method
                        instanceFollowRedirects = false
                        useCaches = false
                        connectTimeout = IO_TIMEOUT_MS
                        readTimeout = IO_TIMEOUT_MS
                        setRequestProperty("Accept", "application/json")
                        setRequestProperty("Accept-Encoding", "identity")
                        setRequestProperty("User-Agent", "DynamicLyrics")
                        setRequestProperty("Authorization", "Bearer $credential")
                        if (bytes != null) {
                            doOutput = true
                            setRequestProperty("Content-Type", requireNotNull(requestContentType))
                            setFixedLengthStreamingMode(bytes.size)
                            outputStream.use {
                                // Opening the stream can block until after the request is cancelled.
                                continuation.context.ensureActive()
                                it.write(bytes)
                            }
                        }
                    }
                    continuation.context.ensureActive()
                    val status = client.responseCode
                    if (status !in 200..299) throw DiscordApiException(status.takeIf { it in 100..599 })
                    val response = client.readResponse(continuation.context)
                    require(response.opt("ok") == true)
                    Result.success(decode(response))
                } catch (failure: Exception) {
                    // Neither parser errors nor transport exceptions may expose response text or credentials.
                    Result.failure(failure as? DiscordApiException ?: DiscordApiException())
                } finally {
                    runCatching { connection.getAndSet(null)?.disconnect() }
                }
                continuation.resumeWith(result)
            })
        }
    } ?: throw DiscordApiException()

    private fun HttpURLConnection.readResponse(context: CoroutineContext): JSONObject {
        require(contentLengthLong <= RESPONSE_LIMIT)
        val output = ByteArrayOutputStream()
        inputStream.use { input ->
            val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
            while (true) {
                context.ensureActive()
                val count = input.read(buffer)
                if (count < 0) break
                require(output.size() + count <= RESPONSE_LIMIT)
                output.write(buffer, 0, count)
            }
        }
        return JSONObject(output.toString(Charsets.UTF_8.name()))
    }

    private companion object {
        const val PLAYBACK_PATH = "/api/now-playing"
        const val MAX_IMAGE_BYTES = 2 * 1024 * 1024
        const val RESPONSE_LIMIT = 1024 * 1024
        const val IO_TIMEOUT_MS = 10_000
        const val REQUEST_TIMEOUT_MS = 25_000L
    }
}
