package com.sapnaskitchen.aiagent.integrations.common

import com.sapnaskitchen.aiagent.domain.model.ConnectionTestResult
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.Call
import okhttp3.Callback
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import java.io.IOException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import javax.inject.Inject
import javax.inject.Singleton
import javax.net.ssl.SSLException
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/** Base URLs of providers. Overridable so tests can point at a local mock server. */
data class IntegrationEndpoints(
    val openAi: String = "https://api.openai.com",
    val googleMaps: String = "https://maps.googleapis.com",
    val metaGraph: String = "https://graph.facebook.com",
    val gemini: String = "https://generativelanguage.googleapis.com",
)

data class HttpResult(val code: Int, val body: String) {
    val isSuccessful: Boolean get() = code in 200..299
}

@Singleton
class HttpExecutor @Inject constructor(private val client: OkHttpClient) {
    suspend fun execute(request: Request, maxBodyChars: Int = 8_000): HttpResult = withContext(Dispatchers.IO) {
        val call = client.newCall(request)
        suspendCancellableCoroutine { cont ->
            cont.invokeOnCancellation { call.cancel() }
            call.enqueue(object : Callback {
                override fun onFailure(call: Call, e: IOException) {
                    if (cont.isActive) cont.resumeWithException(e)
                }

                override fun onResponse(call: Call, response: Response) {
                    val result = response.use { HttpResult(it.code, it.body?.string().orEmpty().take(maxBodyChars)) }
                    if (cont.isActive) cont.resume(result)
                }
            })
        }
    }
}

private val lenientJson = Json { ignoreUnknownKeys = true; isLenient = true }

fun parseJsonObject(body: String): JsonObject? =
    runCatching { lenientJson.parseToJsonElement(body).jsonObject }.getOrNull()

/** Pulls a provider error message out of the common JSON error shapes. */
fun extractErrorMessage(body: String): String? {
    val obj = parseJsonObject(body) ?: return null
    val nested = (obj["error"] as? JsonObject)?.get("message")?.jsonPrimitive?.contentOrNull
    val flat = obj["error_message"]?.jsonPrimitive?.contentOrNull ?: obj["message"]?.jsonPrimitive?.contentOrNull
    return (nested ?: flat)?.take(240)
}

fun networkFailure(e: Throwable): ConnectionTestResult = ConnectionTestResult(
    success = false,
    networkError = e is IOException,
    message = when (e) {
        is UnknownHostException -> "No internet connection or the server could not be found."
        is SocketTimeoutException -> "The server did not respond in time. Try again."
        is SSLException -> "Secure connection failed (${e.message ?: "SSL error"})."
        is IOException -> "Network error: ${e.message ?: e.javaClass.simpleName}"
        else -> "Unexpected error: ${e.message ?: e.javaClass.simpleName}"
    },
)

fun httpFailure(provider: String, result: HttpResult): ConnectionTestResult {
    val detail = extractErrorMessage(result.body)
    val hint = when (result.code) {
        400 -> "$provider rejected the request (400)."
        401 -> "$provider rejected the credentials (401). Check that they are correct and active."
        403 -> "$provider denied access (403). The credentials lack the required permission."
        404 -> "$provider could not find the resource (404). Check IDs and URLs."
        429 -> "$provider rate limit or quota exceeded (429)."
        in 500..599 -> "$provider is having server problems (${result.code}). Try again later."
        else -> "$provider responded with HTTP ${result.code}."
    }
    return ConnectionTestResult(false, if (detail != null) "$hint $detail" else hint)
}
