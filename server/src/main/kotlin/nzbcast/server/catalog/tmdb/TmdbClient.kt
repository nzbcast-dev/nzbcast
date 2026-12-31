package nzbcast.server.catalog.tmdb

import io.ktor.client.HttpClient
import io.ktor.client.call.body
import io.ktor.client.engine.HttpClientEngine
import io.ktor.client.engine.cio.CIO
import io.ktor.client.plugins.HttpRequestTimeoutException
import io.ktor.client.plugins.HttpTimeout
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.client.plugins.defaultRequest
import io.ktor.client.request.HttpRequestBuilder
import io.ktor.client.request.bearerAuth
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.request.parameter
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.isSuccess
import io.ktor.serialization.kotlinx.json.json
import kotlinx.coroutines.CancellationException
import nzbcast.server.LenientJson
import nzbcast.server.UserAgentSettings
import nzbcast.server.applyUserAgent
import nzbcast.server.catalog.ConnectionCheck
import nzbcast.server.catalog.ConnectionCheckFailed
import nzbcast.server.catalog.ConnectionCheckOk
import nzbcast.server.catalog.TMDB_MEDIA_TYPE_MOVIE
import nzbcast.server.catalog.TMDB_MEDIA_TYPE_TV
import nzbcast.server.getStatusAndBody
import nzbcast.server.logs.redactedMessage
import nzbcast.server.requestTimeout
import nzbcast.shared.catalog.MediaType
import nzbcast.shared.catalog.TitleOrder
import nzbcast.shared.catalog.TitleSort
import java.io.Closeable
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds

/** Fetched with a title's detail in the same call: the IMDb id for ratings, titles for "More like this", and
 * age ratings (release_dates holds a movie's, content_ratings a show's). */
private const val DETAIL_EXTRAS = "external_ids,recommendations,images,release_dates,content_ratings"

class TmdbClient(
    private val http: HttpClient,
    val artworkLanguage: String? = null,
) : Closeable {
    /** This week's trending titles worldwide, 20 to a page. */
    suspend fun trending(
        type: MediaType,
        page: Int,
    ): TmdbPage = http.get("trending/${type.path}/week") {
        parameter(
            key = PARAM_PAGE,
            value = page,
        )
    }.body()

    suspend fun watchProviders(
        type: MediaType,
        id: Int,
    ): TmdbWatchProviders = http.get("${type.path}/$id/watch/providers").body()

    suspend fun movieGenres(): TmdbGenreList = http.get("genre/movie/list").body()

    suspend fun showGenres(): TmdbGenreList = http.get("genre/tv/list").body()

    /** Movies or shows in every one of [genreIds], 20 to a page. */
    suspend fun discover(
        type: MediaType,
        genreIds: List<Int>,
        animeOnly: Boolean,
        order: TitleOrder,
        page: Int,
    ): TmdbPage = http.get("discover/${type.path}") {
        val genres = if (animeOnly) (genreIds + ANIMATION_GENRE_ID).distinct() else genreIds
        val direction = if (order.ascending) SORT_ASCENDING else SORT_DESCENDING

        parameter(
            key = PARAM_WITH_GENRES,
            value = genres.joinToString(separator = ","),
        )
        parameter(
            key = PARAM_SORT_BY,
            value = "${order.sort.field(type)}.$direction",
        )
        parameter(
            key = PARAM_PAGE,
            value = page,
        )
        // Null leaves a parameter out.
        parameter(
            key = PARAM_MIN_VOTES,
            value = order.sort.minVotes,
        )
        parameter(
            key = PARAM_ORIGINAL_LANGUAGE,
            value = LANGUAGE_JAPANESE.takeIf { animeOnly },
        )
    }.body()

    /** Titles matching [query], 20 to a page; people are among them when [type] is null. */
    suspend fun search(
        query: String,
        type: MediaType?,
        page: Int,
    ): TmdbPage = http.get("search/${type?.path ?: SEARCH_ALL}") {
        parameter(
            key = PARAM_QUERY,
            value = query,
        )
        parameter(
            key = PARAM_PAGE,
            value = page,
        )
    }.body()

    suspend fun movie(id: Int): TmdbDetail = http.get("movie/$id") { detailExtras(artworkLanguage) }.body()

    suspend fun season(
        showId: Int,
        season: Int,
    ): TmdbSeasonDetail = http.get("tv/$showId/season/$season").body()

    suspend fun show(id: Int): TmdbDetail = http.get("tv/$id") { detailExtras(artworkLanguage) }.body()

    suspend fun episodeGroups(showId: Int): TmdbEpisodeGroups = http.get("tv/$showId/episode_groups").body()

    suspend fun episodeGroup(id: String): TmdbEpisodeGroup = http.get("tv/episode_group/$id").body()

    override fun close() {
        http.close()
    }

    companion object {
        private const val AUTH_URL = "https://api.themoviedb.org/3/authentication"
        private const val BASE_URL = "https://api.themoviedb.org/3/"
        private const val BEARER_PREFIX = "Bearer "
        private const val PARAM_QUERY = "query"
        val DEFAULT_REQUEST_TIMEOUT: Duration = 15.seconds
        val VERIFY_TIMEOUT: Duration = 10.seconds

        suspend fun verify(
            http: HttpClient,
            readToken: String,
            userAgent: String = UserAgentSettings.DEFAULT_BROWSER,
            timeout: Duration = VERIFY_TIMEOUT,
        ): ConnectionCheck = try {
            val [status, body] = http.getStatusAndBody(AUTH_URL) {
                requestTimeout(timeout)
                applyUserAgent(userAgent)
                header(
                    key = HttpHeaders.Authorization,
                    value = "$BEARER_PREFIX$readToken",
                )
            }
            when {
                status.isSuccess() -> ConnectionCheckOk(message = "TMDB token verified.")
                status == HttpStatusCode.Unauthorized || status == HttpStatusCode.Forbidden ->
                    ConnectionCheckFailed(message = "TMDB rejected the token (HTTP ${status.value}).")
                else -> ConnectionCheckFailed(
                    message = "TMDB returned HTTP ${status.value}.",
                    detail = body.takeIf { it.isNotBlank() },
                )
            }
        } catch (_: HttpRequestTimeoutException) {
            ConnectionCheckFailed(message = "Timed out reaching TMDB after ${timeout.inWholeSeconds}s.")
        } catch (exception: CancellationException) {
            throw exception
        } catch (exception: Exception) {
            ConnectionCheckFailed(message = "TMDB unreachable: ${exception.redactedMessage()}")
        }

        fun httpClient(
            readToken: String,
            engine: HttpClientEngine = CIO.create(),
            requestTimeout: Duration = DEFAULT_REQUEST_TIMEOUT,
            userAgent: String = UserAgentSettings.DEFAULT_BROWSER,
        ) = HttpClient(engine) {
            expectSuccess = true
            install(HttpTimeout) {
                requestTimeoutMillis = requestTimeout.inWholeMilliseconds
            }
            install(ContentNegotiation) { json(LenientJson) }
            defaultRequest {
                url(BASE_URL)
                bearerAuth(readToken)
                applyUserAgent(userAgent)
            }
        }
    }
}

internal const val ANIMATION_GENRE_ID = 16

private const val PARAM_APPEND_TO_RESPONSE = "append_to_response"
private const val PARAM_INCLUDE_IMAGE_LANGUAGE = "include_image_language"
private const val INCLUDE_IMAGE_LANGUAGES = "en,null"
private const val PARAM_PAGE = "page"
private const val PARAM_WITH_GENRES = "with_genres"
private const val PARAM_SORT_BY = "sort_by"
private const val SORT_ASCENDING = "asc"
private const val SORT_DESCENDING = "desc"
private const val PARAM_MIN_VOTES = "vote_count.gte"
private const val PARAM_ORIGINAL_LANGUAGE = "with_original_language"
private const val SEARCH_ALL = "multi"

private val MediaType.path: String
    get() = when (this) {
        MediaType.MOVIE -> TMDB_MEDIA_TYPE_MOVIE
        MediaType.SHOW -> TMDB_MEDIA_TYPE_TV
    }

private fun TitleSort.field(type: MediaType): String = when (this) {
    TitleSort.POPULARITY -> "popularity"
    TitleSort.RATING -> "vote_average"
    TitleSort.RELEASE_DATE -> when (type) {
        MediaType.MOVIE -> "primary_release_date"
        MediaType.SHOW -> "first_air_date"
    }
}

/** Votes a title needs to be listed; without them, the ends of these orders are titles hardly anyone has seen. */
private val TitleSort.minVotes: Int?
    get() = when (this) {
        TitleSort.POPULARITY -> null
        TitleSort.RELEASE_DATE -> 10
        TitleSort.RATING -> 200
    }

private fun HttpRequestBuilder.detailExtras(artworkLanguage: String?) {
    parameter(
        key = PARAM_APPEND_TO_RESPONSE,
        value = DETAIL_EXTRAS,
    )
    val imageLanguages = if (!artworkLanguage.isNullOrBlank() && artworkLanguage != DEFAULT_IMAGE_LANGUAGE) {
        "$artworkLanguage,$INCLUDE_IMAGE_LANGUAGES"
    } else {
        INCLUDE_IMAGE_LANGUAGES
    }
    // Images come back only in these languages; null is a logo without words in any language.
    parameter(
        key = PARAM_INCLUDE_IMAGE_LANGUAGE,
        value = imageLanguages,
    )
}

private const val DEFAULT_IMAGE_LANGUAGE = "en"
