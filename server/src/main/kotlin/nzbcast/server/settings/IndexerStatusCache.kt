package nzbcast.server.settings

import io.ktor.client.HttpClient
import kotlinx.coroutines.withTimeoutOrNull
import nzbcast.server.sources.IndexerStatus
import nzbcast.server.sources.NewznabClient
import java.util.concurrent.ConcurrentHashMap
import kotlin.time.Duration
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds

private val WORKING_STATUS_TTL = 3.minutes
private val FAILED_STATUS_TTL = 15.seconds

/** Runs Newznab status checks with a short in-memory cache keyed by URL and API key. */
internal class IndexerStatusCache(
    private val http: Lazy<HttpClient>,
    private val clock: () -> Long = System::currentTimeMillis,
) {
    private val entries = ConcurrentHashMap<Pair<String, String>, Entry>()

    suspend fun status(
        url: String,
        apiKey: String,
        timeout: Duration,
    ): IndexerStatus {
        val key = url to apiKey
        val now = clock()
        entries[key]?.takeIf { it.isFreshAt(now) }?.let { return it.status }

        val status = withTimeoutOrNull(timeout) {
            NewznabClient(
                http = http.value,
                baseUrl = url,
                apiKey = apiKey,
            ).status()
        } ?: IndexerStatus.Failed("No answer in ${timeout.inWholeSeconds} seconds")

        entries[key] = Entry(
            status = status,
            checkedAtMillis = clock(),
        )
        return status
    }

    private data class Entry(
        val status: IndexerStatus,
        val checkedAtMillis: Long,
    ) {
        fun isFreshAt(nowMillis: Long): Boolean {
            val ttl = when (status) {
                is IndexerStatus.Working -> WORKING_STATUS_TTL
                is IndexerStatus.Failed -> FAILED_STATUS_TTL
            }
            return nowMillis - checkedAtMillis < ttl.inWholeMilliseconds
        }
    }
}
