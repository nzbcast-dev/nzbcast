package nzbcast.jellyfin.items.types

import kotlinx.serialization.Serializable
import nzbcast.shared.catalog.MediaType

private const val EXTERNAL_URL_NAME_IMDB = "IMDb"
private const val EXTERNAL_URL_NAME_TMDB = "TheMovieDb"
private const val IMDB_TITLE_BASE_URL = "https://www.imdb.com/title/"
private const val TMDB_MOVIE_BASE_URL = "https://www.themoviedb.org/movie/"
private const val TMDB_TV_BASE_URL = "https://www.themoviedb.org/tv/"

/** An external metadata link in Jellyfin's `ExternalUrls` list. */
@Serializable
internal data class ExternalUrl(
    val name: String,
    val url: String,
)

/** Builds Jellyfin's external links for a movie or show (IMDb when known, plus TMDB). */
internal fun externalUrls(
    type: MediaType,
    tmdbId: Int,
    imdbId: String?,
): List<ExternalUrl> = buildList {
    imdbId?.let { id ->
        add(
            ExternalUrl(
                name = EXTERNAL_URL_NAME_IMDB,
                url = "$IMDB_TITLE_BASE_URL$id",
            ),
        )
    }

    val tmdbBase = when (type) {
        MediaType.MOVIE -> TMDB_MOVIE_BASE_URL
        MediaType.SHOW -> TMDB_TV_BASE_URL
    }
    add(
        ExternalUrl(
            name = EXTERNAL_URL_NAME_TMDB,
            url = "$tmdbBase$tmdbId",
        ),
    )
}
