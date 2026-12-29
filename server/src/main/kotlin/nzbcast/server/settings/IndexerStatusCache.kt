package nzbcast.server.settings

import com.github.benmanes.caffeine.cache.Caffeine
import com.github.benmanes.caffeine.cache.Expiry
import com.sksamuel.aedile.core.asCache
import io.ktor.client.HttpClient
import kotlinx.coroutines.withTimeoutOrNull
import nzbcast.server.millisTicker
import nzbcast.server.sources.IndexerStatus
import nzbcast.server.sources.NewznabClient
import kotlin.time.Duration
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds
import kotlin.time.toJavaDuration

private val WORKING_STATUS_TTL = 3.minutes.toJavaDuration()
private val FAILED_STATUS_TTL = 15.seconds.toJavaDuration()
private const val MAX_INDEXERS = 64L

/** Runs Newznab status checks with a short in-memory cache keyed by URL and API key. */
internal class IndexerStatusCache(
    private val http: Lazy<HttpClient>,
    clock: () -> Long = System::currentTimeMillis,
) {
    private val entries = Caffeine.newBuilder()
        .maximumSize(MAX_INDEXERS)
        .expireAfter(
            Expiry.writing<Pair<String, String>, IndexerStatus> { _, status ->
                when (status) {
                    is IndexerStatus.Working -> WORKING_STATUS_TTL
                    is IndexerStatus.Failed -> FAILED_STATUS_TTL
                }
            },
        )
        .ticker(millisTicker(clock))
        .asCache<Pair<String, String>, IndexerStatus>()

    suspend fun status(
        url: String,
        apiKey: String,
        timeout: Duration,
    ): IndexerStatus = entries.get(url to apiKey) {
        withTimeoutOrNull(timeout) {
            NewznabClient(
                http = http.value,
                baseUrl = url,
                apiKey = apiKey,
            ).status()
        } ?: IndexerStatus.Failed("No answer in ${timeout.inWholeSeconds} seconds")
    }
}
