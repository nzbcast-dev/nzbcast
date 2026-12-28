package nzbcast.server

import io.ktor.client.HttpClient
import io.ktor.client.call.body
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.client.plugins.ResponseException
import io.ktor.client.plugins.pluginOrNull
import io.ktor.client.request.HttpRequestBuilder
import io.ktor.client.request.get
import io.ktor.client.statement.HttpResponse
import io.ktor.client.statement.bodyAsText
import io.ktor.http.HttpStatusCode
import io.ktor.http.isSuccess
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.Json
import kotlin.time.Duration

internal val LenientJson = Json { ignoreUnknownKeys = true }

/**
 * Runs [block] on this client's engine dispatcher within [timeout]. A local timeout invokes [onTimeout] after
 * verifying the caller's coroutine is still active, so parent cancellation always propagates.
 */
internal suspend fun <T> HttpClient.withRequestTimeout(
    timeout: Duration,
    onTimeout: (TimeoutCancellationException) -> T,
    block: suspend () -> T,
): T = try {
    withContext(engine.dispatcher) {
        withTimeout(timeout) {
            block()
        }
    }
} catch (exception: TimeoutCancellationException) {
    currentCoroutineContext().ensureActive()
    onTimeout(exception)
} catch (exception: CancellationException) {
    throw exception
}

/** Issues a GET request and returns its status and body text, even when `expectSuccess` throws [ResponseException]. */
internal suspend fun HttpClient.getStatusAndBody(
    url: String,
    request: HttpRequestBuilder.() -> Unit = {},
): Pair<HttpStatusCode, String> = try {
    val response = get(url) { request() }
    response.status to response.bodyAsTextSafe()
} catch (exception: ResponseException) {
    exception.response.status to exception.response.bodyAsTextSafe()
}

/**
 * Best-effort JSON GET within [timeout]: returns [onNotFound] on HTTP 404 and `null` on other HTTP errors, timeouts,
 * or parse failures. Parent coroutine cancellation always propagates.
 */
internal suspend inline fun <reified T, R> HttpClient.fetchJsonOrNull(
    url: String,
    timeout: Duration,
    onNotFound: R,
    crossinline request: HttpRequestBuilder.() -> Unit = {},
    crossinline transform: (T) -> R,
): R? = try {
    withRequestTimeout(
        timeout = timeout,
        onTimeout = { null },
    ) {
        val response = get(url) { request() }
        if (response.status == HttpStatusCode.NotFound) return@withRequestTimeout onNotFound
        if (!response.status.isSuccess()) return@withRequestTimeout null

        val parsed = decodeJsonOrNull<T>(response) ?: return@withRequestTimeout null
        transform(parsed)
    }
} catch (exception: ResponseException) {
    if (exception.response.status == HttpStatusCode.NotFound) onNotFound else null
} catch (exception: CancellationException) {
    throw exception
} catch (_: Exception) {
    null
}

internal suspend inline fun <reified T> HttpClient.decodeJsonOrNull(response: HttpResponse): T? = try {
    if (pluginOrNull(ContentNegotiation) != null) {
        response.body<T>()
    } else {
        LenientJson.decodeFromString<T>(response.bodyAsText())
    }
} catch (exception: CancellationException) {
    throw exception
} catch (_: Exception) {
    null
}

private suspend fun HttpResponse.bodyAsTextSafe(): String = try {
    bodyAsText()
} catch (exception: CancellationException) {
    throw exception
} catch (_: Exception) {
    ""
}
