package nzbcast.server.catalog

import com.github.benmanes.caffeine.cache.Caffeine
import com.sksamuel.aedile.core.expireAfterWrite
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import nzbcast.api.DEFAULT_TITLE_COUNT
import nzbcast.server.catalog.tmdb.TmdbPage
import nzbcast.server.instantTicker
import nzbcast.shared.catalog.TitleList
import nzbcast.shared.catalog.TitleSummary
import java.time.Instant
import kotlin.time.Duration.Companion.hours

/** TMDB answers for no page past this one. */
internal const val TMDB_MAX_PAGES = 500

private const val MAX_LISTS = 500L
private const val MAX_PARALLEL_PAGES = 10
private val LIST_TTL = 1.hours

/**
 * TMDB lists read page by page, only as far as asked for, and kept for [LIST_TTL], so a client that scrolls sees one
 * list that does not shift under it.
 */
class TitleListCache(clock: () -> Instant = Instant::now) {
    private class ReadList {
        val lock = Mutex()
        val titles = LinkedHashMap<Any, TitleSummary>()
        var pagesRead = 0
        var lastPage = 1
        var totalResults = 0
    }

    /** Bounded lists kept for [LIST_TTL], keyed by what was asked for. */
    private val lists = Caffeine.newBuilder()
        .maximumSize(MAX_LISTS)
        .expireAfterWrite(LIST_TTL)
        .ticker(instantTicker(clock))
        .build<Any, ReadList>()

    /**
     * At least the first [count] titles of the list [key] names, or all it has within [maxPages]. [readPage] gets one
     * page, numbered from 1, and [titlesOf] the titles wanted from it.
     */
    suspend fun load(
        key: Any,
        count: Int,
        maxPages: Int = TMDB_MAX_PAGES,
        readPage: suspend (Int) -> TmdbPage,
        titlesOf: (TmdbPage) -> List<TitleSummary>,
    ): TitleList {
        val list = lists.get(key) { ReadList() }

        // Held while loading, so requests that arrive together share one load.
        return list.lock.withLock {
            while (list.titles.size < count && list.pagesRead < list.lastPage) {
                val missingPages = (count - list.titles.size + DEFAULT_TITLE_COUNT - 1) / DEFAULT_TITLE_COUNT
                val until = minOf(list.pagesRead + minOf(missingPages, MAX_PARALLEL_PAGES), list.lastPage)
                val pages = coroutineScope {
                    (list.pagesRead + 1..until).map { async { readPage(it) } }.awaitAll()
                }

                // A title can move to the next page between requests.
                for (title in pages.flatMap(titlesOf)) list.titles.putIfAbsent(title.type to title.tmdbId, title)
                list.pagesRead = until
                list.lastPage = minOf(pages.last().totalPages, maxPages)
                list.totalResults = pages.last().totalResults
            }

            val titles = list.titles.values.toList()
            TitleList(
                titles = titles,
                total = if (list.pagesRead >= list.lastPage) {
                    titles.size
                } else {
                    list.totalResults.coerceIn(titles.size + 1, maxPages * DEFAULT_TITLE_COUNT)
                },
            )
        }
    }
}
