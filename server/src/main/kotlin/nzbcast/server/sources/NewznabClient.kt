package nzbcast.server.sources

import io.ktor.client.HttpClient
import io.ktor.client.plugins.HttpRequestTimeoutException
import io.ktor.client.request.get
import io.ktor.client.request.parameter
import io.ktor.client.statement.bodyAsText
import io.ktor.client.statement.readRawBytes
import kotlinx.coroutines.CancellationException
import nzbcast.server.UserAgentSettings
import nzbcast.server.applyUserAgent
import nzbcast.server.logs.redactedMessage
import nzbcast.server.requestTimeout
import org.w3c.dom.Element
import java.io.IOException
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import javax.xml.parsers.DocumentBuilderFactory
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds

/** Searches one Newznab indexer. Results come back as RSS XML, parsed with the JDK. */
class NewznabClient(
    private val http: HttpClient,
    private val baseUrl: String,
    private val apiKey: String,
    private val timeout: Duration = 15.seconds,
    private val queryUserAgent: String = UserAgentSettings.DEFAULT_INDEXER_QUERY,
    private val grabUserAgent: String = UserAgentSettings.DEFAULT_INDEXER_GRAB,
) {
    suspend fun movie(imdbId: String): List<NewznabItem> = search(
        PARAM_TYPE to TYPE_MOVIE,
        PARAM_IMDB_ID to imdbId.removePrefix(IMDB_PREFIX),
    )

    suspend fun episode(
        tvdbId: Int,
        season: Int,
        episode: Int,
    ): List<NewznabItem> = search(
        PARAM_TYPE to TYPE_TV_SEARCH,
        PARAM_TVDB_ID to tvdbId.toString(),
        PARAM_SEASON to season.toString(),
        PARAM_EPISODE to episode.toString(),
    )

    /** A free-text search, for releases the indexer has not tied to a show. */
    suspend fun text(query: String): List<NewznabItem> = search(
        PARAM_TYPE to TYPE_SEARCH,
        PARAM_QUERY to query,
    )

    /**
     * Asks the indexer its name, then runs one search: indexers answer their capabilities without a key, so only a
     * search shows whether the key works.
     */
    suspend fun status(): IndexerStatus = try {
        mapTimeout {
            val caps = http.get(baseUrl) {
                requestTimeout(timeout)
                applyUserAgent(queryUserAgent)
                parameter(
                    key = PARAM_TYPE,
                    value = TYPE_CAPS,
                )
            }.bodyAsText()
            val name = SERVER_TITLE_REGEX
                .find(caps)
                ?.groupValues
                ?.get(1)
                ?.takeIf { it.isNotBlank() }
                ?: DEFAULT_INDEXER_NAME

            search(
                PARAM_TYPE to TYPE_SEARCH,
                PARAM_QUERY to TEST_SEARCH_QUERY,
            )
            IndexerStatus.Working(name)
        }
    } catch (exception: CancellationException) {
        throw exception
    } catch (exception: Exception) {
        IndexerStatus.Failed(exception.redactedMessage())
    }

    /** The NZB behind a result's link, which already carries the API key. */
    suspend fun nzb(link: String): ByteArray = mapTimeout {
        http.get(link) {
            requestTimeout(timeout)
            applyUserAgent(grabUserAgent)
        }.readRawBytes()
    }

    private suspend fun search(vararg params: Pair<String, String>): List<NewznabItem> = mapTimeout {
        val xml = http.get(baseUrl) {
            requestTimeout(timeout)
            applyUserAgent(queryUserAgent)
            params.forEach { [name, value] ->
                parameter(
                    key = name,
                    value = value,
                )
            }
            parameter(
                key = PARAM_LIMIT,
                value = DEFAULT_SEARCH_LIMIT,
            )
            parameter(
                key = PARAM_API_KEY,
                value = apiKey,
            )
        }.bodyAsText()
        parseNewznab(xml)
    }

    private inline fun <T> mapTimeout(block: () -> T): T = try {
        block()
    } catch (exception: HttpRequestTimeoutException) {
        throw IOException(
            "Indexer request timed out after ${timeout.inWholeSeconds}s",
            exception,
        )
    }

    private companion object {
        const val PARAM_TYPE = "t"
        const val TYPE_CAPS = "caps"
        const val TYPE_MOVIE = "movie"
        const val TYPE_TV_SEARCH = "tvsearch"
        const val TYPE_SEARCH = "search"
        const val PARAM_IMDB_ID = "imdbid"
        const val IMDB_PREFIX = "tt"
        const val PARAM_TVDB_ID = "tvdbid"
        const val PARAM_SEASON = "season"
        const val PARAM_EPISODE = "ep"
        const val PARAM_QUERY = "q"
        const val TEST_SEARCH_QUERY = "test"
        const val PARAM_LIMIT = "limit"
        const val DEFAULT_SEARCH_LIMIT = "100"
        const val PARAM_API_KEY = "apikey"
        const val DEFAULT_INDEXER_NAME = "Indexer"
        val SERVER_TITLE_REGEX = Regex("""<server[^>]*\btitle="([^"]*)"""")
    }
}

private const val DISALLOW_DOCTYPE_FEATURE = "http://apache.org/xml/features/disallow-doctype-decl"

internal fun parseNewznab(xml: String): List<NewznabItem> {
    val factory = DocumentBuilderFactory.newInstance()
    // An indexer's answer must not make the server read its own files or expand entities without end.
    factory.setFeature(
        DISALLOW_DOCTYPE_FEATURE,
        true,
    )
    val document = factory.newDocumentBuilder().parse(xml.byteInputStream())
    val root = document.documentElement
    if (root.tagName == "error") error("Indexer error: ${root.getAttribute("description")}")
    val items = document.getElementsByTagName("item")
    return (0 until items.length).mapNotNull { index ->
        val item = items.item(index) as Element
        NewznabItem(
            guid = item.text("guid") ?: return@mapNotNull null,
            title = item.text("title") ?: return@mapNotNull null,
            link = item.text("link") ?: return@mapNotNull null,
            sizeBytes = (item.getElementsByTagName("enclosure").item(0) as? Element)
                ?.getAttribute("length")?.toLongOrNull() ?: 0,
            published = item.text("pubDate")?.let {
                runCatching {
                    ZonedDateTime.parse(
                        it,
                        DateTimeFormatter.RFC_1123_DATE_TIME,
                    )
                }.getOrNull()
            },
        )
    }
}

private fun Element.text(tag: String): String? = getElementsByTagName(tag).item(0)?.textContent?.trim()
