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
class IndexerStatusCache(
    private val http: Lazy<HttpClient>,
    private val clock: () -> Long = System::currentTimeMillis,
) {
    private data class CacheKey(
        val url: String,
        val apiKey: String,
        val queryUserAgent: String,
    )

    private val entries = Caffeine.newBuilder()
        .maximumSize(MAX_INDEXERS)
        .expireAfter(
            Expiry.writing<CacheKey, CachedIndexerStatus> { _, entry ->
                when (entry.status) {
                    is IndexerStatus.Working -> WORKING_STATUS_TTL
                    is IndexerStatus.Failed -> FAILED_STATUS_TTL
                }
            },
        )
        .ticker(millisTicker(clock))
        .asCache<CacheKey, CachedIndexerStatus>()

    /** The cached status and its timestamp, or null when none is fresh. Never asks the indexer or waits for a check. */
    fun cachedStatus(
        url: String,
        apiKey: String,
        queryUserAgent: String = UserAgentSettings.DEFAULT_INDEXER_QUERY,
    ): CachedIndexerStatus? {
        val key = CacheKey(
            url = url,
            apiKey = apiKey,
            queryUserAgent = queryUserAgent,
        )
        return entries.getOrNull(key)
    }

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
            val status = withTimeoutOrNull(timeout) {
                NewznabClient(
                    http = http.value,
                    baseUrl = url,
                    apiKey = apiKey,
                    queryUserAgent = queryUserAgent,
                ).status()
            } ?: IndexerStatus.Failed("No answer in ${timeout.inWholeSeconds} seconds")

            CachedIndexerStatus(
                status = status,
                checkedAtEpochMs = clock(),
            )
        }.status
    }
}
