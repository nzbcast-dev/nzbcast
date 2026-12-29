package nzbcast.jellyfin.items

import nzbcast.jellyfin.FakeCore
import nzbcast.jellyfin.http.JellyfinJson
import nzbcast.jellyfin.items.images.ItemImages
import nzbcast.shared.catalog.MediaType
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class ExternalUrlTest {
    private val images = ItemImages()

    @Test
    fun `maps IMDb provider id and external urls on movie and series details`() {
        val core = FakeCore()
        val movie = core.addTitle(
            type = MediaType.MOVIE,
            tmdbId = 42,
        ).copy(imdbId = "tt0000042")
        val show = core.addTitle(
            type = MediaType.SHOW,
            tmdbId = 99,
        ).copy(imdbId = "tt0000099")

        val movieJson = JellyfinJson.encodeToString<JellyfinItem>(movie.toMovieItem(images))
        val showJson = JellyfinJson.encodeToString<JellyfinItem>(show.toSeriesItem(images))

        assertTrue(
            actual = """"ProviderIds":{"Tmdb":"42","Imdb":"tt0000042"}""" in movieJson,
            message = movieJson,
        )
        val expectedMovieUrls = """"ExternalUrls":[""" +
            """{"Name":"IMDb","Url":"https://www.imdb.com/title/tt0000042"},""" +
            """{"Name":"TheMovieDb","Url":"https://www.themoviedb.org/movie/42"}]"""
        assertTrue(
            actual = expectedMovieUrls in movieJson,
            message = movieJson,
        )

        assertTrue(
            actual = """"ProviderIds":{"Tmdb":"99","Imdb":"tt0000099"}""" in showJson,
            message = showJson,
        )
        val expectedShowUrls = """"ExternalUrls":[""" +
            """{"Name":"IMDb","Url":"https://www.imdb.com/title/tt0000099"},""" +
            """{"Name":"TheMovieDb","Url":"https://www.themoviedb.org/tv/99"}]"""
        assertTrue(
            actual = expectedShowUrls in showJson,
            message = showJson,
        )
    }

    @Test
    fun `omits IMDb provider id and link when IMDb id is absent`() {
        val core = FakeCore()
        val movie = core.addTitle(
            type = MediaType.MOVIE,
            tmdbId = 42,
        )
        val show = core.addTitle(
            type = MediaType.SHOW,
            tmdbId = 99,
        )

        val movieJson = JellyfinJson.encodeToString<JellyfinItem>(movie.toMovieItem(images))
        val showJson = JellyfinJson.encodeToString<JellyfinItem>(show.toSeriesItem(images))

        assertTrue(
            actual = """"ProviderIds":{"Tmdb":"42"}""" in movieJson,
            message = movieJson,
        )
        assertFalse(
            actual = """"Imdb"""" in movieJson,
            message = movieJson,
        )
        val expectedMovieUrls =
            """"ExternalUrls":[{"Name":"TheMovieDb","Url":"https://www.themoviedb.org/movie/42"}]"""
        assertTrue(
            actual = expectedMovieUrls in movieJson,
            message = movieJson,
        )

        assertTrue(
            actual = """"ProviderIds":{"Tmdb":"99"}""" in showJson,
            message = showJson,
        )
        assertFalse(
            actual = """"Imdb"""" in showJson,
            message = showJson,
        )
        val expectedShowUrls =
            """"ExternalUrls":[{"Name":"TheMovieDb","Url":"https://www.themoviedb.org/tv/99"}]"""
        assertTrue(
            actual = expectedShowUrls in showJson,
            message = showJson,
        )
    }
}
