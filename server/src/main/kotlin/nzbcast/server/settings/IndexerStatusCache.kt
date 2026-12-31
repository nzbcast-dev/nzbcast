package nzbcast.server.settings

import com.github.benmanes.caffeine.cache.Caffeine
import com.github.benmanes.caffeine.cache.Expiry
import com.sksamuel.aedile.core.asCache
import io.ktor.client.HttpClient
import kotlinx.coroutines.withTimeoutOrNull
import nzbcast.server.UserAgentSettings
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

/** Runs Newznab status checks with a short in-memory cache keyed by URL, API key, and query User-Agent. */
internal class IndexerStatusCache(
    private val http: Lazy<HttpClient>,
    clock: () -> Long = System::currentTimeMillis,
) {
    private data class CacheKey(
        val url: String,
        val apiKey: String,
        val queryUserAgent: String,
    )

    private val entries = Caffeine.newBuilder()
        .maximumSize(MAX_INDEXERS)
        .expireAfter(
            Expiry.writing<CacheKey, IndexerStatus> { _, status ->
                when (status) {
                    is IndexerStatus.Working -> WORKING_STATUS_TTL
                    is IndexerStatus.Failed -> FAILED_STATUS_TTL
                }
            },
        )
        .ticker(millisTicker(clock))
        .asCache<CacheKey, IndexerStatus>()

    suspend fun status(
        url: String,
        apiKey: String,
        timeout: Duration,
        queryUserAgent: String = UserAgentSettings.DEFAULT_INDEXER_QUERY,
    ): IndexerStatus {
        val key = CacheKey(
            url = url,
            apiKey = apiKey,
            queryUserAgent = queryUserAgent,
        )
        return entries.get(key) {
            withTimeoutOrNull(timeout) {
                NewznabClient(
                    http = http.value,
                    baseUrl = url,
                    apiKey = apiKey,
                    queryUserAgent = queryUserAgent,
                ).status()
            } ?: IndexerStatus.Failed("No answer in ${timeout.inWholeSeconds} seconds")
        }
    }
}
